package app.keevo.data

import android.content.Context
import androidx.room.withTransaction
import app.keevo.attachment.AttachmentRow
import app.keevo.attachment.archiveAccess
import app.keevo.attachment.AttachmentPolicy
import app.keevo.attachment.LocalAttachments
import app.keevo.attachment.attachmentFiles
import app.keevo.attachment.saveRecovery
import app.keevo.core.*
import app.keevo.core.attachment.Attachment
import app.keevo.core.attachment.KeevoArchive
import app.keevo.core.attachment.PreparedArchive
import app.keevo.sync.markLocalChanges
import app.keevo.sync.PrivateSync
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.OutputStream

internal enum class StorageCheckpoint { RECOVERY_COPIED, ACTIVE_WRITTEN }
internal data class LedgerRecovery(val ledger: Ledger, val attachments: List<AttachmentRow>?)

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
    suspend fun update(transform: (Ledger) -> Ledger): Ledger = write(transform)

    internal suspend fun updateExpense(expenseId: String, additions: List<Attachment>, removals: Set<String>,
                                       transform: (Ledger) -> Ledger): Ledger = write(transform) {
        if (additions.isNotEmpty() || removals.isNotEmpty()) {
            check(db.attachments().hasExpense(expenseId)) { "O lançamento não está disponível para anexar arquivos." }
            LocalAttachments(context, db).applyDraft(expenseId, additions, removals)
        }
    }

    private suspend fun write(transform: (Ledger) -> Ledger, writeAttachments: suspend () -> Unit = {}): Ledger =
        withContext(Dispatchers.IO) {
        val (saved, sharedWrite) = mutex.withLock { db.withTransaction {
            Schema2Sql.checkReferences(db.openHelper.writableDatabase)
            val before = activeRows()
            val previous = before.validated()
            val next = transform(previous)
            Backups.validate(next)
            val changed = db.sync().markLocalChanges(previous, next)
            db.ledger().writeRows(before, LedgerRows.from(next, ACTIVE_SLOT))
            writeAttachments()
            Schema2Sql.checkReferences(db.openHelper.writableDatabase)
            next to changed
        } }
        if (sharedWrite) onSharedWrite()
        saved
    }
    suspend fun restore(replacement: Ledger): Ledger = replace(replacement, null)

    internal suspend fun restoreArchive(archive: PreparedArchive): Ledger = withContext(Dispatchers.IO) {
        requireUnpaired()
        // Originals are immutable and installed before the database commit references them.
        // An interruption can leave unreferenced CAS bytes, never a partial active restoration.
        val job = currentCoroutineContext()
        archive.installObjects(attachmentFiles(context)) { job.ensureActive() }
        AttachmentPolicy(context).restored(archive.attachments.mapTo(hashSetOf()) { it.sha256 })
        replace(archive.ledger, archive.attachments.map { AttachmentRow.from(it, null) })
    }

    internal suspend fun restoreRecovery(snapshot: LedgerRecovery): Ledger = replace(snapshot.ledger, snapshot.attachments)

    internal suspend fun exportArchive(output: OutputStream) = withContext(Dispatchers.IO) { archiveAccess.withLock {
        val (ledger, refs) = mutex.withLock { db.withTransaction {
            val ledger = activeRows().validated()
            val refs = db.attachments().backupRefs(db.sync().session()?.datasetId).map(AttachmentRow::file)
            ledger to refs
        } }
        val job = currentCoroutineContext()
        KeevoArchive.write(output, ledger, refs, attachmentFiles(context)) { job.ensureActive() }
    } }

    private suspend fun requireUnpaired() {
        check(db.sync().session() == null) { "Desvincule a sincronização antes de restaurar um backup." }
    }

    private suspend fun replace(replacement: Ledger, refs: List<AttachmentRow>?): Ledger = withContext(Dispatchers.IO) { mutex.withLock {
        // No JSON encoding here: live/recovery states aren't limited by export size.
        Backups.validate(replacement)
        db.withTransaction {
            requireUnpaired()
            Schema2Sql.checkReferences(db.openHelper.writableDatabase)
            val before = activeRows()
            val previous = before.validated()
            val dao = db.ledger()
            val recovery = if (dao.hasSlot(RECOVERY_SLOT)) dao.readRows(RECOVERY_SLOT) else null
            dao.putSlot(StorageSlotRow(RECOVERY_SLOT))
            dao.writeRows(recovery, LedgerRows.from(previous, RECOVERY_SLOT))
            val attachments = db.attachments()
            attachments.saveRecovery()
            checkpoint(StorageCheckpoint.RECOVERY_COPIED)
            dao.writeRows(before, LedgerRows.from(replacement, ACTIVE_SLOT))
            if (refs != null) {
                attachments.clear()
                attachments.insertAll(refs)
                attachments.clearCursors()
            }
            checkpoint(StorageCheckpoint.ACTIVE_WRITTEN)
            Schema2Sql.checkReferences(db.openHelper.writableDatabase)
            replacement
        }
    } }
    suspend fun recovery(): Ledger = recoverySnapshot().ledger

    internal suspend fun recoverySnapshot(): LedgerRecovery = withContext(Dispatchers.IO) { mutex.withLock {
        db.withTransaction {
            Schema2Sql.checkReferences(db.openHelper.writableDatabase)
            if (db.ledger().hasSlot(RECOVERY_SLOT)) {
                val attachments = db.attachments()
                LedgerRecovery(db.ledger().readRows(RECOVERY_SLOT).validated(),
                    if (attachments.hasRecovery()) attachments.recoveryRows().map { it.row } else null)
            }
            else {
                // Compatibility with pre-Room-2 recovery. Never rewrite or silently fall back
                // when an existing relational recovery is invalid.
                val file = File(context.noBackupFilesDir, "before-restore.json")
                require(file.exists()) { "Não há cópia anterior a uma restauração." }
                require(file.length() <= Backups.MAX_BYTES) { "A cópia anterior excede 20 MB." }
                LedgerRecovery(Backups.decode(file.readText()), null)
            }
        }
    } }
    companion object {
        fun create(context: Context): LedgerStore = LedgerStore(context, KeevoDatabase.builder(context).build(),
            onSharedWrite = { PrivateSync.requestAutomatic(context) })
    }
}
