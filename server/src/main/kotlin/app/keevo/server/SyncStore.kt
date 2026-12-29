package app.keevo.server

import app.keevo.core.sync.*
import app.keevo.core.attachment.*
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import org.sqlite.SQLiteConfig
import java.nio.file.Path
import java.security.MessageDigest
import java.security.SecureRandom
import java.sql.Connection
import java.sql.PreparedStatement
import java.sql.ResultSet
import java.sql.SQLException
import java.time.Clock
import java.util.Base64
import java.util.UUID

internal class Denied : RuntimeException()
internal class PermissionDenied(val permissions: SyncPermissions) : RuntimeException()
internal class Conflicting(val keys: List<AggregateKey>) : RuntimeException()
internal class OperationReused : RuntimeException()
internal class CursorAhead : RuntimeException()
internal class AttachmentMissing : RuntimeException()
internal class AttachmentConflict : RuntimeException()
internal data class Device(val id: String, val name: String, val active: Boolean, val permissions: SyncPermissions)

/** One private dataset per deployment. Each request owns an SQLite transaction. */
internal class SyncStore(private val path: Path, private val clock: Clock = Clock.systemUTC()) {
    private val config = SQLiteConfig().apply {
        enforceForeignKeys(true)
        setBusyTimeout(5000)
        setTransactionMode(SQLiteConfig.TransactionMode.IMMEDIATE)
    }
    private val random = SecureRandom()
    val datasetId: String

    init {
        datasetId = transaction { db ->
            val version = db.first("PRAGMA user_version") { it.getInt(1) }!!
            require(version in 0..3) { "Unsupported server database schema" }
            if (version == 0) {
                schema.forEach { db.execute(it) }
                db.execute("INSERT INTO dataset VALUES (1, ?)", UUID.randomUUID().toString())
            }
            if (version < 2) {
                db.createStatement().use { migration ->
                    for (table in listOf("devices", "invitations")) {
                        migration.execute("ALTER TABLE $table ADD COLUMN permissions INTEGER NOT NULL DEFAULT 15 CHECK (permissions BETWEEN 0 AND 15)")
                    }
                    migration.execute("PRAGMA user_version = 2")
                }
            }
            if (version < 3) {
                db.execute("""CREATE TABLE IF NOT EXISTS attachment_refs (
                    id TEXT PRIMARY KEY NOT NULL, expense_id TEXT NOT NULL, sha256 TEXT NOT NULL,
                    name TEXT NOT NULL, mime TEXT NOT NULL, size INTEGER NOT NULL CHECK (size > 0),
                    added_at TEXT NOT NULL, owner_id TEXT NOT NULL REFERENCES devices(id),
                    cursor INTEGER UNIQUE, deleted INTEGER NOT NULL DEFAULT 0 CHECK (deleted IN (0, 1)))""")
                db.execute("PRAGMA user_version = 3")
            }
            db.first("SELECT id FROM dataset WHERE singleton = 1") { it.getString(1) }!!
        }
    }

    fun invite(permissions: SyncPermissions = SyncPermissions.ALL): String = transaction { db ->
        issueInvitation(db, permissions)
    }

    fun replaceDevice(id: String, confirmed: Boolean, permissions: SyncPermissions? = null): String {
        require(confirmed && UUID.fromString(id).toString() == id) { "Confirm replacement using the device UUID" }
        return transaction { db ->
            val previous = db.first("UPDATE devices SET active = 0 WHERE id = ? AND active = 1 RETURNING permissions", id) {
                SyncPermissions(it.getInt(1))
            } ?: throw IllegalArgumentException("Device not active")
            issueInvitation(db, permissions ?: previous)
        }
    }

    private fun issueInvitation(db: Connection, permissions: SyncPermissions): String {
        val secret = secret()
        val time = clock.instant().epochSecond
        db.execute("DELETE FROM invitations WHERE expires_at <= ?", time)
        db.execute("INSERT INTO invitations (digest, expires_at, permissions) VALUES (?, ?, ?)", digest(secret), time + 600, permissions.mask)
        return secret
    }

    fun pair(request: PairRequest): PairResult {
        require(secretPattern.matches(request.invitation))
        val name = request.deviceName.trim()
        require(name.length in 1..60 && name.none(Char::isISOControl))
        return transaction { db ->
            val permissions = db.first("DELETE FROM invitations WHERE digest = ? AND expires_at > ? RETURNING permissions",
                digest(request.invitation), clock.instant().epochSecond) { it.getInt(1) } ?: throw Denied()
            val deviceId = UUID.randomUUID().toString()
            val token = secret()
            db.execute("INSERT INTO devices (id, name, token_digest, active, permissions) VALUES (?, ?, ?, 1, ?)",
                deviceId, name, digest(token), permissions)
            PairResult(datasetId, deviceId, token)
        }
    }
    fun devices(): List<Device> = transaction { db ->
        db.rows("SELECT id, name, active, permissions FROM devices ORDER BY id", read = ::device)
    }
    fun revoke(id: String): Boolean = transaction { db -> db.execute("UPDATE devices SET active = 0 WHERE id = ? AND active = 1", id) == 1 }

    fun devicePermissions(id: String): SyncPermissions? = transaction { db ->
        db.first("SELECT permissions FROM devices WHERE id = ?", id) { SyncPermissions(it.getInt(1)) }
    }

    fun setPermissions(id: String, permissions: SyncPermissions): Boolean = transaction { db ->
        db.execute("UPDATE devices SET permissions = ? WHERE id = ? AND active = 1", permissions.mask, id) == 1
    }

    fun permissions(dataset: String, token: String): SyncPermissions = transaction { db ->
        authorize(db, dataset, token).permissions
    }

    fun stageAttachment(dataset: String, token: String, value: Attachment, limit: Long): AttachmentStage = transaction { db ->
        val device = attachmentAccess(db, dataset, token, DevicePermission.CREATE)
        value.validate()
        if (value.size > limit) throw AttachmentLimit()
        requireLiveExpense(db, value.expenseId)
        val existing = attachment(db, value.id)
        if (existing != null) {
            if (existing.file != value || existing.owner != device.id || existing.deleted) throw AttachmentConflict()
            return@transaction AttachmentStage(existing.cursor != null)
        }
        if (db.first("SELECT count(*) FROM attachment_refs") { it.getInt(1) }!! >= 10_000) throw AttachmentLimit()
        db.execute("""INSERT INTO attachment_refs (id, expense_id, sha256, name, mime, size, added_at, owner_id)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?)""", value.id, value.expenseId, value.sha256, value.name, value.mime,
            value.size, value.addedAt, device.id)
        AttachmentStage(false)
    }

    fun pendingAttachment(dataset: String, token: String, id: String): Attachment = transaction { db ->
        val row = authorizedUpload(db, dataset, token, id)
        row.file
    }

    fun confirmAttachment(dataset: String, token: String, id: String, install: (Attachment) -> Unit): AttachmentStage = transaction { db ->
        val row = authorizedUpload(db, dataset, token, id)
        // Install and fsync the object before publishing the reference. A rollback can leave
        // an orphan object, while no transaction can leave a reference to an incomplete file.
        install(row.file)
        if (row.cursor == null) db.execute("UPDATE attachment_refs SET cursor = ? WHERE id = ?", nextAttachmentCursor(db), id)
        AttachmentStage(true)
    }

    fun listAttachments(dataset: String, token: String, after: Long): AttachmentPage = transaction { db ->
        attachmentAccess(db, dataset, token, DevicePermission.READ)
        require(after >= 0)
        val head = db.first("SELECT coalesce(max(cursor), 0) FROM attachment_refs") { it.getLong(1) }!!
        if (after > head) throw CursorAhead()
        AttachmentPage(db.rows("SELECT * FROM attachment_refs WHERE cursor > ? ORDER BY cursor LIMIT ?",
            after, ATTACHMENT_PAGE_SIZE, read = ::attachmentRow).map {
            AttachmentChange(it.file, checkNotNull(it.cursor), if (it.deleted) 2 else 1)
        })
    }

    fun readAttachment(dataset: String, token: String, id: String): Attachment = transaction { db ->
        attachmentAccess(db, dataset, token, DevicePermission.READ)
        val row = attachment(db, id)?.takeIf { it.cursor != null && !it.deleted } ?: throw AttachmentMissing()
        requireLiveExpense(db, row.file.expenseId)
        row.file
    }

    fun deleteAttachment(dataset: String, token: String, id: String, expected: Int): AttachmentStage = transaction { db ->
        attachmentAccess(db, dataset, token, DevicePermission.DELETE)
        require(expected == 1)
        val row = attachment(db, id) ?: throw AttachmentMissing()
        if (!row.deleted) {
            val cursor = row.cursor?.let { nextAttachmentCursor(db) }
            db.execute("UPDATE attachment_refs SET deleted = 1, cursor = ? WHERE id = ?", cursor, id)
        }
        AttachmentStage(row.cursor != null)
    }

    private data class AttachmentRow(val file: Attachment, val owner: String, val cursor: Long?, val deleted: Boolean)
    private fun attachmentRow(row: ResultSet) = AttachmentRow(
        Attachment(row.getString("id"), row.getString("expense_id"), row.getString("sha256"), row.getString("name"),
            row.getString("mime"), row.getLong("size"), row.getString("added_at")),
        row.getString("owner_id"), row.getLong("cursor").let { if (row.wasNull()) null else it }, row.getBoolean("deleted"))
    private fun attachment(db: Connection, id: String): AttachmentRow? {
        requireAttachmentId(id)
        return db.first("SELECT * FROM attachment_refs WHERE id = ?", id, read = ::attachmentRow)
    }
    private fun nextAttachmentCursor(db: Connection): Long =
        Math.addExact(db.first("SELECT coalesce(max(cursor), 0) FROM attachment_refs") { it.getLong(1) }!!, 1)

    private fun attachmentAccess(db: Connection, dataset: String, token: String, permission: DevicePermission): Device {
        val device = authorize(db, dataset, token)
        if (permission !in device.permissions) throw PermissionDenied(device.permissions)
        return device
    }

    private fun requireLiveExpense(db: Connection, id: String) {
        if (db.first("SELECT 1 FROM aggregates WHERE kind = 'EXPENSE' AND id = ? AND payload IS NOT NULL", id) { it.getInt(1) } == null)
            throw AttachmentMissing()
    }

    private fun authorizedUpload(db: Connection, dataset: String, token: String, id: String): AttachmentRow {
        val device = attachmentAccess(db, dataset, token, DevicePermission.CREATE)
        val row = attachment(db, id)?.takeIf { it.owner == device.id && !it.deleted } ?: throw AttachmentMissing()
        requireLiveExpense(db, row.file.expenseId)
        return row
    }

    fun pull(dataset: String, token: String, after: Long): PullResult = transaction { db ->
        val permissions = authorize(db, dataset, token).permissions
        if (DevicePermission.READ !in permissions) throw PermissionDenied(permissions)
        require(after >= 0)
        val head = db.first("SELECT COALESCE(MAX(cursor), 0) FROM change_batches") { it.getLong(1) }!!
        if (after > head) throw CursorAhead()
        val next = db.first("SELECT payload FROM change_batches WHERE cursor > ? ORDER BY cursor LIMIT 1", after) {
            syncJson.decodeFromString<ChangeBatch>(it.getString(1))
        }
        val cursor = next?.cursor ?: after
        PullResult(cursor, listOfNotNull(next), cursor < head)
    }

    fun push(dataset: String, token: String, request: PushRequest): PushResult = transaction { db ->
        val device = authorize(db, dataset, token)
        require(UUID.fromString(request.operationId).toString() == request.operationId)
        val mutations = request.mutations
        require(mutations.size in 1..SYNC_MAX_MUTATIONS && mutations.map { it.key }.toSet().size == mutations.size)
        val fingerprint = digest(syncJson.encodeToString(request))
        val replay = db.first("SELECT digest, cursor FROM operations WHERE device_id = ? AND operation_id = ?", device.id, request.operationId) {
            it.getString(1) to it.getLong(2)
        }
        if (replay != null) {
            if (replay.first != fingerprint) throw OperationReused()
            return@transaction PushResult(replay.second)
        }
        // The intent check is cheap, and prevents an unauthorized verb from probing revisions.
        if (mutations.any { it.requiredPermission() !in device.permissions }) throw PermissionDenied(device.permissions)
        mutations.forEach { mutation ->
            require(mutation.key.id.isNotBlank() && mutation.key.id.length <= 1500)
            require((mutation.baseRevision ?: 1) > 0)
            require(mutation.value?.let { syncJson.encodeToString(it).encodeToByteArray().size <= SYNC_MAX_AGGREGATE_BYTES } != false)
        }
        if (request.requireEmpty && db.first("SELECT EXISTS(SELECT 1 FROM change_batches)") { it.getBoolean(1) } == true) throw Conflicting(emptyList())
        val current = db.rows("SELECT kind, id, revision, payload FROM aggregates") {
            val key = AggregateKey(AggregateKind.valueOf(it.getString(1)), it.getString(2))
            VersionedAggregate(key, it.getLong(3), it.getString(4)?.let(syncJson::decodeFromString))
        }.associateBy { it.key }
        val conflicts = mutations.filter { current[it.key]?.revision != it.baseRevision }.map { it.key }
        if (conflicts.isNotEmpty()) throw Conflicting(conflicts)
        val candidate = current.values.mapNotNull { row -> row.value?.let { row.key to it } }.toMap().toMutableMap()
        for (mutation in mutations) {
            val value = mutation.value
            val existing = current[mutation.key]
            val required = when {
                value == null -> DevicePermission.DELETE
                existing == null -> DevicePermission.CREATE
                else -> DevicePermission.UPDATE
            }
            if (required !in device.permissions) throw PermissionDenied(device.permissions)
            if (value == null) {
                require(candidate.remove(mutation.key) != null)
            } else {
                // IDs cannot be reused after a deletion, even with its known revision.
                require(existing?.let { it.value != null } != false)
                candidate[mutation.key] = value
            }
        }
        SharedLedger.assemble(candidate)
        val changes = mutations.map { VersionedAggregate(it.key, Math.addExact(it.baseRevision ?: 0, 1), it.value) }
        val cursor = Math.addExact(db.first("SELECT COALESCE(MAX(cursor), 0) FROM change_batches") { it.getLong(1) }!!, 1)
        val batch = syncJson.encodeToString(ChangeBatch(cursor, changes, device.id, request.operationId))
        require(batch.toByteArray().size <= SYNC_MAX_BYTES)
        changes.forEach {
            db.execute("""INSERT INTO aggregates VALUES (?, ?, ?, ?)
                ON CONFLICT(kind, id) DO UPDATE SET revision = excluded.revision, payload = excluded.payload""",
                it.key.kind.name, it.key.id, it.revision, it.value?.let { value -> syncJson.encodeToString(value) })
        }
        db.execute("INSERT INTO change_batches VALUES (?, ?)", cursor, batch)
        db.execute("INSERT INTO operations VALUES (?, ?, ?, ?)", device.id, request.operationId, fingerprint, cursor)
        PushResult(cursor)
    }

    private fun authorize(db: Connection, dataset: String, token: String): Device {
        if (dataset != datasetId || !secretPattern.matches(token)) throw Denied()
        return db.first("SELECT id, name, active, permissions FROM devices WHERE token_digest = ? AND active = 1",
            digest(token), read = ::device) ?: throw Denied()
    }
    private fun device(row: ResultSet) = Device(row.getString(1), row.getString(2), row.getBoolean(3), SyncPermissions(row.getInt(4)))
    private fun secret() = Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(32).also(random::nextBytes))
    private fun digest(value: String) = Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-256").digest(value.toByteArray()))
    private fun <T> transaction(block: (Connection) -> T): T = config.createConnection("jdbc:sqlite:${path.toAbsolutePath()}").use { db ->
        db.autoCommit = false
        try {
            val result = block(db)
            db.commit()
            result
        } catch (failure: Throwable) {
            try { db.rollback() } catch (rollback: SQLException) { failure.addSuppressed(rollback) }
            throw failure
        }
    }
    private fun Connection.execute(sql: String, vararg values: Any?): Int = prepareStatement(sql).use { statement ->
        statement.bind(values); statement.executeUpdate()
    }
    private fun <T> Connection.rows(sql: String, vararg values: Any?, read: (ResultSet) -> T): List<T> = prepareStatement(sql).use { statement ->
        statement.bind(values)
        statement.executeQuery().use { cursor -> buildList { while (cursor.next()) add(read(cursor)) } }
    }
    private fun <T> Connection.first(sql: String, vararg values: Any?, read: (ResultSet) -> T): T? = rows(sql, *values, read = read).singleOrNull()
    private fun PreparedStatement.bind(values: Array<out Any?>) = values.forEachIndexed { index, value -> setObject(index + 1, value) }

    companion object {
        private val secretPattern = Regex("[A-Za-z0-9_-]{43}")
        private val schema = listOf(
            "CREATE TABLE dataset (singleton INTEGER PRIMARY KEY CHECK (singleton = 1), id TEXT NOT NULL UNIQUE)",
            "CREATE TABLE invitations (digest TEXT PRIMARY KEY NOT NULL, expires_at INTEGER NOT NULL)",
            "CREATE TABLE devices (id TEXT PRIMARY KEY NOT NULL, name TEXT NOT NULL, token_digest TEXT NOT NULL UNIQUE, active INTEGER NOT NULL CHECK (active IN (0, 1)))",
            "CREATE TABLE aggregates (kind TEXT NOT NULL, id TEXT NOT NULL, revision INTEGER NOT NULL CHECK (revision > 0), payload TEXT, PRIMARY KEY (kind, id))",
            "CREATE TABLE change_batches (cursor INTEGER PRIMARY KEY, payload TEXT NOT NULL)",
            "CREATE TABLE operations (device_id TEXT NOT NULL REFERENCES devices(id), operation_id TEXT NOT NULL, digest TEXT NOT NULL, cursor INTEGER NOT NULL REFERENCES change_batches(cursor), PRIMARY KEY (device_id, operation_id))"
        )
    }
}
