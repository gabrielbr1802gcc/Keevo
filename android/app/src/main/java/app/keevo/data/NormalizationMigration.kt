package app.keevo.data

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import app.keevo.core.*

internal const val ACTIVE_SLOT = 0
internal const val RECOVERY_SLOT = 1
internal enum class MigrationCheckpoint { SCHEMA_CREATED, DATA_COPIED, VERIFIED }

/** SQLiteOpenHelper/Room owns the upgrade transaction, including DDL and user_version. */
class NormalizationMigration internal constructor(
    private val checkpoint: (MigrationCheckpoint) -> Unit
) : Migration(1, 2) {
    constructor() : this({})
    override fun migrate(db: SupportSQLiteDatabase) {
        // Reading the old JSON as one cursor row can exceed Android's CursorWindow.
        // Inspect size first and copy Unicode-safe SQLite substr chunks instead.
        val size = db.query("SELECT id, length(json), length(CAST(json AS BLOB)) FROM ledger ORDER BY id").use { cursor ->
            if (!cursor.moveToFirst()) null else {
                check(cursor.getLong(0) == 1L) { "Documento legado inválido; migração cancelada." }
                val characters = cursor.getInt(1)
                val bytes = cursor.getLong(2)
                check(bytes <= Backups.MAX_BYTES) { "O documento legado excede 20 MB; dados preservados." }
                check(!cursor.moveToNext()) { "Há documentos legados inesperados; migração cancelada." }
                characters to bytes
            }
        }
        val source = size?.let { (characters, bytes) ->
            buildString {
                var offset = 1
                while (offset <= characters) {
                    db.query("SELECT substr(json, ?, ?) FROM ledger WHERE id = 1", arrayOf(offset, 131072)).use { cursor ->
                        check(cursor.moveToFirst()) { "Documento legado ausente; migração cancelada." }
                        append(cursor.getString(0))
                    }
                    offset += 131072
                }
            }.also { check(it.toByteArray().size.toLong() == bytes) { "Documento legado incompleto; migração cancelada." } }
        }
        val original = source?.let(Backups::decode) ?: initialLedger()
        // Rename, don't reserialize: the original envelope and bytes remain private and intact.
        db.execSQL("ALTER TABLE ledger RENAME TO legacy_ledger")
        Schema2Sql.create(db)
        checkpoint(MigrationCheckpoint.SCHEMA_CREATED)
        db.execSQL("INSERT INTO storage_slots(id) VALUES (?)", arrayOf(ACTIVE_SLOT))
        Schema2Sql.insertSnapshot(db, LedgerRows.from(original, ACTIVE_SLOT))
        checkpoint(MigrationCheckpoint.DATA_COPIED)
        val restored = Schema2Sql.readSnapshot(db, ACTIVE_SLOT).toLedger()
        Backups.validate(restored)
        Schema2Sql.checkReferences(db)
        check(restored == original && Money.sum(restored.expenses) == Money.sum(original.expenses)) {
            "Os dados copiados não correspondem à origem; migração cancelada."
        }
        checkpoint(MigrationCheckpoint.VERIFIED)
    }
}
