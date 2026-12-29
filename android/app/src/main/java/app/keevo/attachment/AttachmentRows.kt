package app.keevo.attachment

import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import app.keevo.core.attachment.Attachment

// Kept outside the active/recovery Ledger slots. Tombstones, restoring JSON or changing
// a financial projection never destroy a private object or a pending attachment.
@Entity(tableName = "attachment_refs", indices = [Index("expenseId"), Index("datasetId")])
internal data class AttachmentRow(
    @PrimaryKey val id: String,
    val expenseId: String, val sha256: String, val name: String, val mime: String, val size: Long, val addedAt: String,
    val datasetId: String? = null, val revision: Int? = null, val deleted: Boolean = false,
    val remoteDeleted: Boolean = false, val downloadRequested: Boolean = false,
    val lastAttemptAt: Long? = null
) {
    fun file() = Attachment(id, expenseId, sha256, name, mime, size, addedAt)

    companion object {
        fun from(value: Attachment, dataset: String?) = with(value) {
            AttachmentRow(id, expenseId, sha256, name, mime, size, addedAt, dataset)
        }
    }
}

@Entity(tableName = "attachment_cursors")
internal data class AttachmentCursor(@PrimaryKey val datasetId: String, val cursor: Long)

@Entity(tableName = "archive_recovery_refs", primaryKeys = ["id"])
internal data class RecoveryAttachment(@Embedded val row: AttachmentRow)

@Entity(tableName = "archive_recovery_state")
internal data class AttachmentRecoveryState(@PrimaryKey val id: Int = 1)

@Dao
internal interface AttachmentDao {
    @Query("SELECT * FROM attachment_refs WHERE id = :id") suspend fun get(id: String): AttachmentRow?
    @Query("""SELECT * FROM attachment_refs WHERE id = :id AND deleted = 0
        AND (:dataset IS NULL OR datasetId IS NULL OR datasetId = :dataset)
        AND EXISTS (SELECT 1 FROM expenses WHERE slotId = 0 AND id = attachment_refs.expenseId)""")
    suspend fun visible(id: String, dataset: String?): AttachmentRow?
    @Query("""SELECT * FROM attachment_refs WHERE expenseId = :expenseId AND deleted = 0
        AND (:dataset IS NULL OR datasetId IS NULL OR datasetId = :dataset)
        AND EXISTS (SELECT 1 FROM expenses WHERE slotId = 0 AND id = :expenseId) ORDER BY addedAt, id""")
    suspend fun forExpense(expenseId: String, dataset: String?): List<AttachmentRow>
    @Query("""SELECT * FROM attachment_refs WHERE deleted = 0 AND revision IS NULL
        AND (datasetId IS NULL OR datasetId = :dataset)
        AND EXISTS (SELECT 1 FROM expenses WHERE slotId = 0 AND id = attachment_refs.expenseId)
        ORDER BY coalesce(lastAttemptAt, 0), addedAt, id""")
    suspend fun uploads(dataset: String): List<AttachmentRow>
    @Query("""SELECT * FROM attachment_refs WHERE deleted = 1 AND remoteDeleted = 0
        AND datasetId = :dataset ORDER BY coalesce(lastAttemptAt, 0), addedAt, id""")
    suspend fun deletes(dataset: String): List<AttachmentRow>
    @Query("""SELECT * FROM attachment_refs WHERE deleted = 0 AND revision = 1 AND datasetId = :dataset
        AND (downloadRequested = 1 OR :automatic)
        AND EXISTS (SELECT 1 FROM expenses WHERE slotId = 0 AND id = attachment_refs.expenseId)
        ORDER BY downloadRequested DESC, coalesce(lastAttemptAt, 0), addedAt, id""")
    suspend fun downloads(dataset: String, automatic: Boolean): List<AttachmentRow>
    @Query("SELECT EXISTS(SELECT 1 FROM expenses WHERE slotId = 0 AND id = :expenseId)")
    suspend fun hasExpense(expenseId: String): Boolean
    @Query("SELECT * FROM attachment_refs WHERE datasetId = :dataset AND sha256 = :hash AND downloadRequested = 1 AND deleted = 0")
    suspend fun requests(dataset: String, hash: String): List<AttachmentRow>
    @Upsert suspend fun save(row: AttachmentRow)
    @Query("SELECT cursor FROM attachment_cursors WHERE datasetId = :dataset") suspend fun cursor(dataset: String): Long?
    @Upsert suspend fun saveCursor(cursor: AttachmentCursor)
    @Query("""SELECT * FROM attachment_refs WHERE deleted = 0
        AND (:dataset IS NULL OR datasetId IS NULL OR datasetId = :dataset)
        AND EXISTS (SELECT 1 FROM expenses WHERE slotId = 0 AND id = attachment_refs.expenseId)
        ORDER BY id""")
    suspend fun backupRefs(dataset: String?): List<AttachmentRow>
    @Query("SELECT * FROM attachment_refs") suspend fun localState(): List<AttachmentRow>
    @Query("DELETE FROM attachment_refs") suspend fun clear()
    @Query("DELETE FROM attachment_cursors") suspend fun clearCursors()
    @Insert suspend fun insertAll(rows: List<AttachmentRow>)
    @Query("SELECT * FROM archive_recovery_refs") suspend fun recoveryRows(): List<RecoveryAttachment>
    @Query("DELETE FROM archive_recovery_refs") suspend fun clearRecovery()
    @Insert suspend fun insertRecovery(rows: List<RecoveryAttachment>)
    @Query("SELECT EXISTS(SELECT 1 FROM archive_recovery_state WHERE id = 1)") suspend fun hasRecovery(): Boolean
    @Upsert suspend fun markRecovery(state: AttachmentRecoveryState)
}

/** Called in the same transaction that saves the preceding financial snapshot. */
internal suspend fun AttachmentDao.saveRecovery() {
    val previous = localState().map(::RecoveryAttachment)
    clearRecovery()
    insertRecovery(previous)
    markRecovery(AttachmentRecoveryState())
}

private const val ATTACHMENT_COLUMNS = """`id` TEXT NOT NULL, `expenseId` TEXT NOT NULL, `sha256` TEXT NOT NULL, `name` TEXT NOT NULL, `mime` TEXT NOT NULL, `size` INTEGER NOT NULL, `addedAt` TEXT NOT NULL, `datasetId` TEXT, `revision` INTEGER, `deleted` INTEGER NOT NULL, `remoteDeleted` INTEGER NOT NULL, `downloadRequested` INTEGER NOT NULL, `lastAttemptAt` INTEGER, PRIMARY KEY(`id`)"""

internal object AttachmentMigration : Migration(5, 6) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS `attachment_refs` ($ATTACHMENT_COLUMNS)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_attachment_refs_expenseId` ON `attachment_refs` (`expenseId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_attachment_refs_datasetId` ON `attachment_refs` (`datasetId`)")
        db.execSQL("CREATE TABLE IF NOT EXISTS `attachment_cursors` (`datasetId` TEXT NOT NULL, `cursor` INTEGER NOT NULL, PRIMARY KEY(`datasetId`))")
    }
}

internal object ArchiveRecoveryMigration : Migration(6, 7) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS `archive_recovery_refs` ($ATTACHMENT_COLUMNS)")
        db.execSQL("CREATE TABLE IF NOT EXISTS `archive_recovery_state` (`id` INTEGER NOT NULL, PRIMARY KEY(`id`))")
    }
}
