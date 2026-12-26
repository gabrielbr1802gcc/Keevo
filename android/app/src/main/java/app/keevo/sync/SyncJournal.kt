package app.keevo.sync

import androidx.room.withTransaction
import app.keevo.core.*
import app.keevo.core.sync.*
import app.keevo.data.*
import kotlinx.serialization.encodeToString
import java.util.UUID

internal const val PUBLISH = "publish"
internal const val JOIN = "join"
internal const val ACTIVE = "active"

/** Called by LedgerStore inside its transaction. Only shared entities enter the outbox. */
internal suspend fun SyncDao.markLocalChanges(previous: Ledger, next: Ledger): Boolean {
    val session = session() ?: return false
    if (previous.copy(preferences = next.preferences, filters = next.filters, presets = next.presets) == next) return false
    val before = SharedLedger.project(previous)
    val after = SharedLedger.project(next)
    // Reindexing neighbors after deletion or editing does not mutate those aggregates.
    val changed = (before.keys + after.keys).filter { before[it]?.body != after[it]?.body }
    if (changed.isEmpty()) return false
    val granted = session.editPermissions()
    require(changed.all {
        when {
            it !in after -> DevicePermission.DELETE
            it !in before -> DevicePermission.CREATE
            else -> DevicePermission.UPDATE
        } in granted
    }) {
        if (session.mode == JOIN) "Aguarde a primeira sincronização antes de alterar dados compartilhados."
        else "As permissões deste aparelho não permitem salvar todas as alterações. Consulte o operador do servidor."
    }
    mark(changed.map { OutboxKey(it.kind.name, it.id) })
    return true
}

internal class SyncJournal(private val db: KeevoDatabase) {
    private val dao get() = db.sync()
    suspend fun session(): SyncSession? = dao.session()
    private suspend fun live() = db.ledger().readRows(ACTIVE_SLOT).toLedger()

    suspend fun start(pair: PairResult, publish: Boolean) = db.withTransaction {
        check(dao.session() == null)
        val mode = if (publish) PUBLISH else JOIN
        if (publish) dao.mark(SharedLedger.project(live()).keys.map { OutboxKey(it.kind.name, it.id) })
        dao.save(SyncSession(datasetId = pair.datasetId, deviceId = pair.deviceId, mode = mode))
    }
    suspend fun detach() = db.withTransaction { reset(); dao.clearSession() }
    suspend fun acceptServer() = db.withTransaction {
        val state = checkNotNull(dao.session())
        check(state.blocked == "conflict")
        reset()
        dao.save(state.copy(mode = JOIN, cursor = 0, pending = null, acknowledged = null, blocked = null))
    }
    /** Revalidate the same origin before updating the paired profile. No journal data is replaced. */
    suspend fun replaceTrust(
        old: ConnectionProfile,
        candidate: ServerTrust,
        probe: suspend (ServerTrust) -> Unit,
        save: (ConnectionProfile) -> Unit
    ) {
        val state = checkNotNull(dao.session())
        check(old.pairing.datasetId == state.datasetId && old.pairing.deviceId == state.deviceId)
        val updated = old.withTrust(candidate)
        probe(updated.trust())
        save(updated)
        retryTls()
    }

    suspend fun retryTls() = db.withTransaction {
        val state = checkNotNull(dao.session())
        if (state.blocked == "tls") dao.save(state.copy(blocked = null))
    }

    suspend fun refreshPermissions(expected: SyncSession, granted: SyncPermissions?): SyncSession? = db.withTransaction {
        val state = current(expected) ?: return@withTransaction null
        if (granted == null) return@withTransaction state
        val blocked = when {
            state.blocked != null && state.blocked != "permissions" -> state.blocked
            DevicePermission.READ !in granted -> "permissions"
            state.permissionsMask != granted.mask -> null
            else -> state.blocked
        }
        state.copy(permissionsMask = granted.mask, blocked = blocked).also { if (it != state) dao.save(it) }
    }
    private suspend fun reset() { dao.clearOutbox(); dao.clearRemote(); dao.clearPendingChunks() }

    suspend fun prepare(expected: SyncSession): PushRequest? = db.withTransaction {
        val state = current(expected) ?: return@withTransaction null
        if (state.blocked != null || state.mode == JOIN || state.acknowledged != null) return@withTransaction null
        state.pending?.let { operationId ->
            val bytes = java.io.ByteArrayOutputStream()
            dao.pendingChunks().forEach { bytes.write(it.bytes) }
            val request = syncJson.decodeFromString<PushRequest>(bytes.toByteArray().decodeToString())
            check(request.operationId == operationId)
            return@withTransaction request
        }
        val remote = dao.remote().associateBy { it.key }
        val outbox = dao.dirty()
        val desired = SharedLedger.project(live())
        val changes = mutableListOf<Mutation>()
        val clean = mutableListOf<OutboxKey>()
        for (entry in outbox) {
            val old = remote[entry.key]
            val value = desired[entry.key]
            if (old?.value()?.body == value?.body) clean += entry
            else changes += Mutation(entry.key, old?.revision, value)
        }
        dao.clear(clean)
        if (changes.isEmpty()) return@withTransaction null
        if (changes.any { it.requiredPermission() !in state.editPermissions() }) {
            dao.save(state.copy(blocked = "permissions"))
            return@withTransaction null
        }
        val request = PushRequest(UUID.randomUUID().toString(), changes, requireEmpty = state.mode == PUBLISH)
        val payload = syncJson.encodeToString(request).encodeToByteArray()
        if (changes.size > SYNC_MAX_MUTATIONS || payload.size > SYNC_MAX_BYTES || changes.any { change ->
                change.value?.let { syncJson.encodeToString(it).encodeToByteArray().size > SYNC_MAX_AGGREGATE_BYTES } == true
            }) {
            dao.save(state.copy(blocked = "limit"))
            return@withTransaction null
        }
        // Keep retries below Android's per-row CursorWindow capacity even for large batches.
        val chunkSize = 128 * 1024
        dao.insertPendingChunks((payload.indices step chunkSize).map { start ->
            PendingChunk(start / chunkSize, payload.copyOfRange(start, (start + chunkSize).coerceAtMost(payload.size)))
        })
        dao.save(state.copy(pending = request.operationId))
        request
    }

    suspend fun acknowledge(expected: SyncSession, operation: PushRequest, result: PushResult) = db.withTransaction {
        val state = current(expected) ?: return@withTransaction
        check(state.pending == operation.operationId)
        require(result.cursor > state.cursor)
        dao.save(state.copy(acknowledged = result.cursor))
    }

    suspend fun block(expected: SyncSession, reason: String, rejected: Boolean = false, granted: SyncPermissions? = null) = db.withTransaction {
        val state = current(expected) ?: return@withTransaction
        if (rejected) dao.clearPendingChunks()
        dao.save(state.copy(blocked = reason, pending = if (rejected) null else state.pending,
            permissionsMask = granted?.mask ?: state.permissionsMask))
    }

    suspend fun applyPage(expected: SyncSession, page: PullResult): Boolean = db.withTransaction {
        val state = current(expected) ?: return@withTransaction false
        if (state.cursor != expected.cursor || state.blocked != null) return@withTransaction false
        require(page.batches.size <= 1)
        val batch = page.batches.singleOrNull()
        if (batch == null) {
            require(page.cursor == state.cursor && !page.hasMore)
            return@withTransaction state.mode != JOIN
        }
        require(batch.cursor == page.cursor && batch.cursor == Math.addExact(state.cursor, 1))
        require(batch.aggregates.isNotEmpty() && batch.aggregates.map { it.key }.toSet().size == batch.aggregates.size)
        val remote = dao.remote().associateBy { it.key }.toMutableMap()
        val local = live()
        val active = SharedLedger.project(local).toMutableMap()
        val dirty = dao.dirty().associateBy { it.key }
        val own = state.acknowledged == batch.cursor && batch.deviceId == state.deviceId && state.pending == batch.operationId
        if (state.acknowledged == batch.cursor) require(own)
        val clean = mutableListOf<OutboxKey>()
        for (change in batch.aggregates) {
            require(change.revision == Math.addExact(remote[change.key]?.revision ?: 0, 1))
            val encoded = change.value?.let { syncJson.encodeToString(it) }
            require(encoded?.encodeToByteArray()?.size?.let { it <= SYNC_MAX_AGGREGATE_BYTES } != false)
            val pending = dirty[change.key]
            val previousLocal = active[change.key]
            val matches = previousLocal?.body == change.value?.body
            val localDiverged = pending != null && previousLocal?.body != remote[change.key]?.value()?.body
            if (state.mode != JOIN && !own && localDiverged && !matches) {
                dao.save(state.copy(blocked = "conflict"))
                return@withTransaction false
            }
            if (pending != null && (matches || (!own && !localDiverged))) clean += pending
            if (state.mode != JOIN && !(own && pending != null && !matches)) {
                change.value?.let { active[change.key] = it } ?: active.remove(change.key)
            }
            remote[change.key] = RemoteAggregate(change.key.kind.name, change.key.id, change.revision, encoded)
        }
        val finishJoin = state.mode == JOIN && !page.hasMore
        if (state.mode != JOIN || finishJoin) {
            val selected = if (finishJoin) remote.values.mapNotNull { row -> row.value()?.let { row.key to it } }.toMap() else active
            val next = try { SharedLedger.assemble(selected, local) }
            catch (_: IllegalArgumentException) {
                dao.save(state.copy(blocked = "conflict"))
                return@withTransaction false
            }
            if (finishJoin) saveRecovery(local)
            val ledgerDao = db.ledger()
            ledgerDao.writeRows(ledgerDao.readRows(ACTIVE_SLOT), LedgerRows.from(next, ACTIVE_SLOT))
            Schema2Sql.checkReferences(db.openHelper.writableDatabase)
        }
        dao.saveRemote(batch.aggregates.map { remote.getValue(it.key) })
        dao.clear(clean)
        if (own) dao.clearPendingChunks()
        dao.save(state.copy(
            mode = if (finishJoin || own) ACTIVE else state.mode,
            cursor = page.cursor,
            pending = if (own) null else state.pending,
            acknowledged = if (own) null else state.acknowledged
        ))
        true
    }

    private suspend fun saveRecovery(local: Ledger) {
        val ledger = db.ledger()
        val old = if (ledger.hasSlot(RECOVERY_SLOT)) ledger.readRows(RECOVERY_SLOT) else null
        ledger.putSlot(StorageSlotRow(RECOVERY_SLOT))
        ledger.writeRows(old, LedgerRows.from(local, RECOVERY_SLOT))
    }
    private suspend fun current(expected: SyncSession): SyncSession? = dao.session()?.takeIf {
        it.datasetId == expected.datasetId && it.deviceId == expected.deviceId
    }
}
