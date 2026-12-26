package app.keevo.data

import android.content.Context
import androidx.room.withTransaction
import app.keevo.core.*
import app.keevo.sync.markLocalChanges
import app.keevo.sync.PrivateSync
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

internal enum class StorageCheckpoint { RECOVERY_COPIED, ACTIVE_WRITTEN }

/** Ledger facade retained for existing UI/domain; live persistence is entirely relational. */
class LedgerStore internal constructor(
    private val context: Context,
    private val db: KeevoDatabase,
    private val checkpoint: (StorageCheckpoint) -> Unit = {},
    private val onSharedWrite: suspend () -> Unit = {}
) : java.io.Closeable {
    override fun close() = db.close()
    internal fun observeSyncDiagnostic() = db.sync().observeDiagnostic()
    private val mutex = Mutex()
    private suspend fun activeRows(): LedgerRows {
        val dao = db.ledger()
        check(dao.hasSlot(ACTIVE_SLOT)) { "Os dados ativos estão ausentes. Eles não serão substituídos por dados iniciais." }
        return dao.readRows(ACTIVE_SLOT)
    }
    private fun LedgerRows.validated(): Ledger = toLedger().also(Backups::validate)
    suspend fun load(): Ledger = withContext(Dispatchers.IO) { mutex.withLock {
        db.withTransaction { Schema2Sql.checkReferences(db.openHelper.writableDatabase); activeRows().validated() }
    } }
    suspend fun update(transform: (Ledger) -> Ledger): Ledger = withContext(Dispatchers.IO) {
        val (saved, sharedWrite) = mutex.withLock { db.withTransaction {
            Schema2Sql.checkReferences(db.openHelper.writableDatabase)
            val before = activeRows()
            val previous = before.validated()
            val next = transform(previous)
            Backups.validate(next)
            val changed = db.sync().markLocalChanges(previous, next)
            db.ledger().writeRows(before, LedgerRows.from(next, ACTIVE_SLOT))
            Schema2Sql.checkReferences(db.openHelper.writableDatabase)
            next to changed
        } }
        if (sharedWrite) onSharedWrite()
        saved
    }
    suspend fun restore(replacement: Ledger): Ledger = withContext(Dispatchers.IO) { mutex.withLock {
        // No JSON encoding here: live/recovery states aren't limited by export size.
        Backups.validate(replacement)
        db.withTransaction {
            check(db.sync().session() == null) { "Desvincule a sincronização antes de restaurar um backup." }
            Schema2Sql.checkReferences(db.openHelper.writableDatabase)
            val before = activeRows()
            val previous = before.validated()
            val dao = db.ledger()
            val recovery = if (dao.hasSlot(RECOVERY_SLOT)) dao.readRows(RECOVERY_SLOT) else null
            dao.putSlot(StorageSlotRow(RECOVERY_SLOT))
            dao.writeRows(recovery, LedgerRows.from(previous, RECOVERY_SLOT))
            checkpoint(StorageCheckpoint.RECOVERY_COPIED)
            dao.writeRows(before, LedgerRows.from(replacement, ACTIVE_SLOT))
            checkpoint(StorageCheckpoint.ACTIVE_WRITTEN)
            Schema2Sql.checkReferences(db.openHelper.writableDatabase)
            replacement
        }
    } }
    suspend fun recovery(): Ledger = withContext(Dispatchers.IO) { mutex.withLock {
        db.withTransaction {
            Schema2Sql.checkReferences(db.openHelper.writableDatabase)
            if (db.ledger().hasSlot(RECOVERY_SLOT)) db.ledger().readRows(RECOVERY_SLOT).validated()
            else {
                // Compatibility with pre-Room-2 recovery. Never rewrite or silently fall back
                // when an existing relational recovery is invalid.
                val file = File(context.noBackupFilesDir, "before-restore.json")
                require(file.exists()) { "Não há cópia anterior a uma restauração." }
                require(file.length() <= Backups.MAX_BYTES) { "A cópia anterior excede 20 MB." }
                Backups.decode(file.readText())
            }
        }
    } }
    companion object {
        fun create(context: Context): LedgerStore = LedgerStore(context, KeevoDatabase.builder(context).build(),
            onSharedWrite = { PrivateSync.requestAutomatic(context) })
    }
}
