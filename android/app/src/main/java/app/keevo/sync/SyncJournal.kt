package app.keevo.sync

import androidx.room.withTransaction
import app.keevo.attachment.saveRecovery
import app.keevo.core.*
import app.keevo.core.sync.*
import app.keevo.data.*
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.decodeFromJsonElement
import java.io.ByteArrayOutputStream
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
        dao.save(state.copy(mode = JOIN, cursor = 0, pending = null, acknowledged = null, blocked = null, lastFailure = null))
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
    private suspend fun reset() {
        dao.clearOutbox()
        dao.clearRemote()
        dao.clearPendingChunks()
        dao.clearConflictChunks()
    }

    suspend fun recordAttempt(expected: SyncSession, failure: SyncAttemptFailure? = null, completedAt: Long? = null) = db.withTransaction {
        val state = current(expected) ?: return@withTransaction
        val next = state.copy(lastFailure = failure?.name, lastSuccessAt = completedAt ?: state.lastSuccessAt)
        if (state != next) dao.save(next)
    }

    suspend fun rejectForRebase(expected: SyncSession, operation: PushRequest) = db.withTransaction {
        val state = checkNotNull(current(expected))
        check(state.mode == ACTIVE && state.pending == operation.operationId && state.acknowledged == null)
        dao.clearPendingChunks()
        dao.save(state.copy(pending = null))
    }

    suspend fun prepare(expected: SyncSession): PushRequest? = db.withTransaction {
        val state = current(expected) ?: return@withTransaction null
        if (state.blocked != null || state.mode == JOIN || state.acknowledged != null) return@withTransaction null
        state.pending?.let { operationId ->
            val bytes = ByteArrayOutputStream()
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
        applyPage(state, page, emptyMap())
    }

    suspend fun previewConflicts(): ConflictPreview? = db.withTransaction {
        val state = dao.session()?.takeIf { it.blocked == "conflict" } ?: return@withTransaction null
        val page = storedConflictPage() ?: return@withTransaction null
        preview(state, page, SharedLedger.project(live()), dao.dirty().associateBy { it.key }, dao.remote().associateBy { it.key })
    }

    suspend fun resolveConflicts(expected: ConflictPreview, choices: Map<AggregateKey, ConflictChoice>) = db.withTransaction {
        val state = dao.session()
        require(state?.blocked == "conflict" && state.datasetId == expected.datasetId && state.deviceId == expected.deviceId) {
            "A sessão mudou. Abra a comparação novamente."
        }
        require(DevicePermission.READ in state.editPermissions()) { "Este aparelho precisa de permissão de leitura." }
        val page = requireNotNull(storedConflictPage()) { "A comparação mudou. Abra novamente." }
        val actual = preview(state, page, SharedLedger.project(live()), dao.dirty().associateBy { it.key }, dao.remote().associateBy { it.key })
        require(actual == expected && choices.keys == expected.expenses.map { it.key }.toSet()) {
            "Os lançamentos ou as permissões mudaram. Abra a comparação novamente."
        }
        require(expected.expenses.all { choices[it.key] != ConflictChoice.LOCAL || it.localAllowed }) {
            "A versão local exige uma permissão de escrita deste aparelho."
        }
        require(applyPage(state, page, choices)) {
            "Essas escolhas deixariam referências inválidas. Revise a seleção ou use a recuperação integral."
        }
        dao.clearConflictChunks()
    }

    suspend fun resumeIfResolved(state: SyncSession) = db.withTransaction {
        if (state.blocked != "conflict" || DevicePermission.READ !in state.editPermissions()) return@withTransaction
        val page = storedConflictPage() ?: return@withTransaction
        val remaining = collisions(page.batches.single(), SharedLedger.project(live()),
            dao.dirty().associateBy { it.key }, dao.remote().associateBy { it.key })
        if (remaining.isEmpty() && applyPage(state, page, emptyMap())) dao.clearConflictChunks()
    }

    private fun collisions(
        batch: ChangeBatch, active: Map<AggregateKey, AggregateValue>, dirty: Map<AggregateKey, OutboxKey>,
        remote: Map<AggregateKey, RemoteAggregate>
    ): List<VersionedAggregate> = batch.aggregates.filter { change ->
        val body = active[change.key]?.body
        val base = remote[change.key]?.value()?.body
        val incoming = change.value?.body
        change.key in dirty && body != base && incoming != base && body != incoming
    }

    private fun preview(
        state: SyncSession, page: PullResult, active: Map<AggregateKey, AggregateValue>,
        dirty: Map<AggregateKey, OutboxKey>, remote: Map<AggregateKey, RemoteAggregate>
    ): ConflictPreview? {
        val batch = page.batches.singleOrNull() ?: return null
        if (batch.cursor != state.cursor + 1 || DevicePermission.READ !in state.editPermissions()) return null
        val clashes = collisions(batch, active, dirty, remote)
        if (clashes.isEmpty() || clashes.any { it.key.kind != AggregateKind.EXPENSE }) return null
        return ConflictPreview(state.datasetId, state.deviceId, batch.cursor, clashes.map {
            it.compareExpense(active[it.key], state.editPermissions())
        })
    }

    private suspend fun storedConflictPage(): PullResult? {
        val chunks = dao.conflictChunks()
        if (chunks.isEmpty()) return null
        val bytes = ByteArrayOutputStream()
        chunks.forEach { bytes.write(it.bytes) }
        return syncJson.decodeFromString<PullResult>(bytes.toByteArray().decodeToString())
    }

    private suspend fun saveConflictPage(page: PullResult) {
        val data = syncJson.encodeToString(page).encodeToByteArray()
        require(data.size <= SYNC_MAX_BYTES + 4096)
        val size = 128 * 1024
        dao.clearConflictChunks()
        dao.insertConflictChunks((data.indices step size).map { i ->
            ConflictChunk(i / size, data.copyOfRange(i, (i + size).coerceAtMost(data.size)))
        })
    }

    private suspend fun applyPage(state: SyncSession, page: PullResult, choices: Map<AggregateKey, ConflictChoice>): Boolean {
        require(page.batches.size <= 1)
        val batch = page.batches.singleOrNull()
        if (batch == null) {
            require(page.cursor == state.cursor && !page.hasMore)
            return state.mode != JOIN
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
        val added = mutableListOf<OutboxKey>()
        val clashes = if (own || state.mode == JOIN) emptyList() else collisions(batch, active, dirty, remote)
        if (clashes.isNotEmpty() && choices.isEmpty()) {
            // Only a rendered expense comparison needs a durable copy of the blocked page.
            if (clashes.all { it.key.kind == AggregateKind.EXPENSE }) {
                batch.aggregates.forEach { require(it.revision == Math.addExact(remote[it.key]?.revision ?: 0, 1)) }
                clashes.forEach { change ->
                    change.value?.let { value ->
                        require(syncJson.decodeFromJsonElement<Expense>(value.body).id == change.key.id)
                    }
                }
                saveConflictPage(page)
            }
            dao.save(state.copy(blocked = "conflict"))
            return false
        }
        for (change in batch.aggregates) {
            require(change.revision == Math.addExact(remote[change.key]?.revision ?: 0, 1))
            val encoded = change.value?.let { syncJson.encodeToString(it) }
            require(encoded?.encodeToByteArray()?.size?.let { it <= SYNC_MAX_AGGREGATE_BYTES } != false)
            val pending = dirty[change.key]
            val previousLocal = active[change.key]
            val matches = previousLocal?.body == change.value?.body
            val base = remote[change.key]?.value()?.body
            val localDiverged = pending != null && previousLocal?.body != base
            val incomingDiverged = change.value?.body != base
            val keepLocal = choices[change.key] == ConflictChoice.LOCAL
            val keepPendingEdit = pending != null && !matches && (own || (localDiverged && !incomingDiverged))
            if (keepLocal && change.value == null && previousLocal != null) {
                val newKey = change.key.copy(id = UUID.randomUUID().toString())
                check(newKey !in active && newKey !in remote)
                active[newKey] = previousLocal.copy(body = JsonObject(previousLocal.body + ("id" to JsonPrimitive(newKey.id))))
                added += OutboxKey(newKey.kind.name, newKey.id)
                active.remove(change.key)
                clean += checkNotNull(pending)
            } else if (state.mode != JOIN && !keepLocal && !keepPendingEdit) {
                change.value?.let { active[change.key] = it } ?: active.remove(change.key)
                if (choices[change.key] == ConflictChoice.SERVER) clean += checkNotNull(pending)
            }
            if (pending != null && (matches || (!own && !localDiverged))) clean += pending
            remote[change.key] = RemoteAggregate(change.key.kind.name, change.key.id, change.revision, encoded)
        }
        val finishJoin = state.mode == JOIN && !page.hasMore
        if (state.mode != JOIN || finishJoin) {
            val selected = if (finishJoin) remote.values.mapNotNull { row -> row.value()?.let { row.key to it } }.toMap() else active
            val next = try { SharedLedger.assemble(selected, local) }
            catch (_: IllegalArgumentException) {
                if (choices.isEmpty()) dao.save(state.copy(blocked = "conflict"))
                return false
            }
            if (finishJoin) saveRecovery(local)
            val ledgerDao = db.ledger()
            ledgerDao.writeRows(ledgerDao.readRows(ACTIVE_SLOT), LedgerRows.from(next, ACTIVE_SLOT))
            Schema2Sql.checkReferences(db.openHelper.writableDatabase)
        }
        dao.saveRemote(batch.aggregates.map { remote.getValue(it.key) })
        dao.clear(clean)
        dao.mark(added)
        if (own) dao.clearPendingChunks()
        dao.save(state.copy(
            mode = if (finishJoin || own) ACTIVE else state.mode,
            cursor = page.cursor,
            pending = if (own) null else state.pending,
            acknowledged = if (own) null else state.acknowledged,
            blocked = null
        ))
        return true
    }

    private suspend fun saveRecovery(local: Ledger) {
        val ledger = db.ledger()
        val old = if (ledger.hasSlot(RECOVERY_SLOT)) ledger.readRows(RECOVERY_SLOT) else null
        ledger.putSlot(StorageSlotRow(RECOVERY_SLOT))
        ledger.writeRows(old, LedgerRows.from(local, RECOVERY_SLOT))
        db.attachments().saveRecovery()
    }
    private suspend fun current(expected: SyncSession): SyncSession? = dao.session()?.takeIf {
        it.datasetId == expected.datasetId && it.deviceId == expected.deviceId
    }
}
