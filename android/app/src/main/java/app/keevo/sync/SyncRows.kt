package app.keevo.sync

import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import app.keevo.core.sync.*
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "sync_session")
internal data class SyncSession(
    @PrimaryKey val id: Int = 1,
    val datasetId: String,
    val deviceId: String,
    val mode: String,
    val cursor: Long = 0,
    val pending: String? = null,
    val acknowledged: Long? = null,
    val blocked: String? = null,
    val permissionsMask: Int? = null,
    val lastSuccessAt: Long? = null,
    val lastFailure: String? = null
) {
    fun editPermissions(): SyncPermissions {
        val granted = permissionsMask?.let(::SyncPermissions) ?: SyncPermissions.ALL
        return if (mode == JOIN || DevicePermission.READ !in granted) SyncPermissions.NONE else granted
    }
}

@Entity(tableName = "sync_remote", primaryKeys = ["kind", "aggregateId"])
internal data class RemoteAggregate(val kind: String, val aggregateId: String, val revision: Long, val payload: String?) {
    val key: AggregateKey get() = AggregateKey(AggregateKind.valueOf(kind), aggregateId)
    fun value(): AggregateValue? = payload?.let { syncJson.decodeFromString<AggregateValue>(it) }
}

@Entity(tableName = "sync_outbox", primaryKeys = ["kind", "aggregateId"])
internal data class OutboxKey(val kind: String, val aggregateId: String) {
    val key: AggregateKey get() = AggregateKey(AggregateKind.valueOf(kind), aggregateId)
}

@Entity(tableName = "sync_pending_chunks")
internal data class PendingChunk(@PrimaryKey val position: Int, val bytes: ByteArray)

@Entity(tableName = "sync_conflict_chunks")
internal data class ConflictChunk(@PrimaryKey val position: Int, val bytes: ByteArray)

internal data class SyncDiagnostic(
    val mode: String,
    val blocked: String?,
    val permissionsMask: Int?,
    val lastSuccessAt: Long?,
    val lastFailure: String?,
    val pendingCount: Int,
    val canCompare: Boolean
)

internal enum class SyncAttemptFailure { NO_NETWORK, CONNECTION, SERVER_UNAVAILABLE, RATE_LIMIT }

@Dao internal interface SyncDao {
    @Query("SELECT * FROM sync_session WHERE id = 1") suspend fun session(): SyncSession?
    @Upsert suspend fun save(session: SyncSession)
    @Query("SELECT * FROM sync_remote") suspend fun remote(): List<RemoteAggregate>
    @Upsert suspend fun saveRemote(rows: List<RemoteAggregate>)
    @Query("SELECT * FROM sync_outbox ORDER BY kind, aggregateId") suspend fun dirty(): List<OutboxKey>
    @Upsert suspend fun mark(rows: List<OutboxKey>)
    @Delete suspend fun clear(rows: List<OutboxKey>)
    @Query("SELECT * FROM sync_pending_chunks ORDER BY position") suspend fun pendingChunks(): List<PendingChunk>
    @Insert suspend fun insertPendingChunks(rows: List<PendingChunk>)
    @Query("DELETE FROM sync_pending_chunks") suspend fun clearPendingChunks()
    @Query("DELETE FROM sync_session") suspend fun clearSession()
    @Query("DELETE FROM sync_remote") suspend fun clearRemote()
    @Query("DELETE FROM sync_outbox") suspend fun clearOutbox()
    @Insert suspend fun insertConflictChunks(rows: List<ConflictChunk>)
    @Query("SELECT * FROM sync_conflict_chunks ORDER BY position") suspend fun conflictChunks(): List<ConflictChunk>
    @Query("DELETE FROM sync_conflict_chunks") suspend fun clearConflictChunks()
    @Query("""SELECT mode, blocked, permissionsMask, lastSuccessAt, lastFailure,
        (SELECT count(*) FROM sync_outbox) AS pendingCount,
        EXISTS(SELECT 1 FROM sync_conflict_chunks) AS canCompare FROM sync_session WHERE id = 1""")
    fun observeDiagnostic(): Flow<SyncDiagnostic?>
}

internal object SyncMigration : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("""CREATE TABLE IF NOT EXISTS `sync_session` (`id` INTEGER NOT NULL, `datasetId` TEXT NOT NULL, `deviceId` TEXT NOT NULL, `mode` TEXT NOT NULL, `cursor` INTEGER NOT NULL, `pending` TEXT, `acknowledged` INTEGER, `blocked` TEXT, PRIMARY KEY(`id`))""")
        db.execSQL("""CREATE TABLE IF NOT EXISTS `sync_remote` (`kind` TEXT NOT NULL, `aggregateId` TEXT NOT NULL, `revision` INTEGER NOT NULL, `payload` TEXT, PRIMARY KEY(`kind`, `aggregateId`))""")
        db.execSQL("CREATE TABLE IF NOT EXISTS `sync_pending_chunks` (`position` INTEGER NOT NULL, `bytes` BLOB NOT NULL, PRIMARY KEY(`position`))")
        db.execSQL("""CREATE TABLE IF NOT EXISTS `sync_outbox` (`kind` TEXT NOT NULL, `aggregateId` TEXT NOT NULL, PRIMARY KEY(`kind`, `aggregateId`))""")
    }
}

internal object SyncPermissionsMigration : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE sync_session ADD COLUMN `permissionsMask` INTEGER")
    }
}

internal object SyncRecoveryMigration : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE sync_session ADD COLUMN `lastSuccessAt` INTEGER")
        db.execSQL("ALTER TABLE sync_session ADD COLUMN `lastFailure` TEXT")
        db.execSQL("CREATE TABLE IF NOT EXISTS `sync_conflict_chunks` (`position` INTEGER NOT NULL, `bytes` BLOB NOT NULL, PRIMARY KEY(`position`))")
    }
}
