package app.keevo.server

import app.keevo.core.sync.*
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
            require(version in 0..2) { "Unsupported server database schema" }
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
            db.first("SELECT id FROM dataset WHERE singleton = 1") { it.getString(1) }!!
        }
    }

    fun invite(permissions: SyncPermissions = SyncPermissions.ALL): String = transaction { db ->
        val secret = secret()
        val time = clock.instant().epochSecond
        db.execute("DELETE FROM invitations WHERE expires_at <= ?", time)
        db.execute("INSERT INTO invitations (digest, expires_at, permissions) VALUES (?, ?, ?)", digest(secret), time + 600, permissions.mask)
        secret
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
