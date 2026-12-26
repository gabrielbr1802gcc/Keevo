package app.keevo.sync

import android.content.Context
import androidx.work.*
import app.keevo.core.sync.AggregateKey
import app.keevo.core.sync.PairResult
import app.keevo.attachment.AttachmentSync
import app.keevo.data.KeevoDatabase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.UUID
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLPeerUnverifiedException

internal object PrivateSync {
    private val runs = Mutex()
    private val generation = MutableStateFlow(0L)
    val updates = generation.asStateFlow()
    private val running = MutableStateFlow(false)
    val isRunning = running.asStateFlow()
    private fun changed() { generation.update { it + 1 } }
    suspend fun pair(context: Context, trust: ServerTrust, invitation: String, deviceName: String, publish: Boolean) = runs.withLock {
        withDatabase(context) { db ->
            val journal = SyncJournal(db)
            check(journal.session() == null)
            val selected = trust.canonical()
            check(ServerTrustDraft(context).read() == selected) { "Teste esta configuração antes de parear." }
            val pair = client(context, selected).use { it.pair(invitation.trim(), deviceName.trim()) }
            require(UUID.fromString(pair.datasetId).toString() == pair.datasetId && UUID.fromString(pair.deviceId).toString() == pair.deviceId)
            require(pair.token.matches(Regex("[A-Za-z0-9_-]{43}")))
            val vault = SyncCredentials(context)
            vault.save(ConnectionProfile(selected.endpoint, pair, selected.caDer))
            try { journal.start(pair, publish) }
            catch (e: Exception) { vault.clear(); throw e }
            ServerTrustDraft(context).clear()
        }
        changed()
        requestAutomatic(context, periodic = true)
    }
    private fun client(context: Context, trust: ServerTrust): SyncTransport {
        val network = localSyncNetwork(context) ?: throw IOException("Sem rede local disponível.")
        return SyncTransport(trust, network)
    }

    suspend fun readTrust(context: Context, paired: Boolean): ServerTrust? = runs.withLock {
        if (paired) SyncCredentials(context).read()?.trust() else ServerTrustDraft(context).read()
    }

    suspend fun saveDraft(context: Context, trust: ServerTrust) = runs.withLock {
        check(status(context) == null)
        ServerTrustDraft(context).save(trust)
    }

    suspend fun testTrust(context: Context, trust: ServerTrust) = runs.withLock {
        val candidate = trust.canonical()
        val paired = status(context) != null
        if (paired) checkNotNull(SyncCredentials(context).read()).withTrust(candidate)
        client(context, candidate).use { it.probe() }
        if (!paired) ServerTrustDraft(context).save(candidate)
    }

    suspend fun applyTrust(context: Context, trust: ServerTrust) = runs.withLock {
        withDatabase(context) { db ->
            val journal = SyncJournal(db)
            val vault = SyncCredentials(context)
            journal.replaceTrust(checkNotNull(vault.read()), trust, { client(context, it).use { transport -> transport.probe() } }, vault::save)
        }
        changed()
        SyncWorkSchedule.request(context, delay = 0)
    }

    suspend fun detach(context: Context) = runs.withLock {
        withDatabase(context) { SyncJournal(it).detach() }
        SyncCredentials(context).clear()
        ServerTrustDraft(context).clear()
        SyncWorkSchedule.cancel(context)
        AttachmentSync.cancel(context)
        changed()
    }
    suspend fun acceptServer(context: Context) = runs.withLock {
        withDatabase(context) { SyncJournal(it).acceptServer() }
        changed()
        SyncWorkSchedule.request(context, delay = 0)
    }

    suspend fun previewConflicts(context: Context): ConflictPreview? = withDatabase(context) { SyncJournal(it).previewConflicts() }

    suspend fun resolveConflicts(context: Context, preview: ConflictPreview, choices: Map<AggregateKey, ConflictChoice>) = runs.withLock {
        withDatabase(context) { SyncJournal(it).resolveConflicts(preview, choices) }
        changed()
        requestAutomatic(context)
    }

    suspend fun requestAutomatic(context: Context, periodic: Boolean = false) = withContext(Dispatchers.IO) {
        try { SyncWorkSchedule.request(context, periodic) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { /* Room already committed the outbox; periodic/foreground can retry scheduling. */ }
    }

    suspend fun retryTls(context: Context) = runs.withLock {
        withDatabase(context) { SyncJournal(it).retryTls() }
        changed()
        SyncWorkSchedule.request(context, delay = 0)
    }

    private suspend inline fun <T> withDatabase(context: Context, block: (KeevoDatabase) -> T): T {
        val database = KeevoDatabase.builder(context).build()
        try { return block(database) } finally { database.close() }
    }

    suspend fun status(context: Context): SyncSession? = withDatabase(context) { SyncJournal(it).session() }

    suspend fun run(context: Context): ListenableWorker.Result = try { runLocked(context) } finally { changed() }

    private suspend fun runLocked(context: Context): ListenableWorker.Result = runs.withLock {
        withDatabase(context) { db ->
            val journal = SyncJournal(db)
            val session = journal.session() ?: return@withLock ListenableWorker.Result.success()
            if (session.blocked !in setOf(null, "conflict", "permissions")) return@withLock ListenableWorker.Result.success()
            try {
                val profile = SyncCredentials(context).read()
                if (profile == null || profile.pairing.datasetId != session.datasetId || profile.pairing.deviceId != session.deviceId) {
                    journal.block(session, "credentials")
                    return@withLock ListenableWorker.Result.success()
                }
                val network = localSyncNetwork(context)
                if (network == null) {
                    journal.recordAttempt(session, SyncAttemptFailure.NO_NETWORK)
                    return@withLock ListenableWorker.Result.retry()
                }
                running.value = true
                val more = SyncTransport(profile.trust(), network).use {
                    exchange(journal, session, profile.pairing, it)
                }
                AttachmentSync.schedule(context)
                if (more) ListenableWorker.Result.retry() else ListenableWorker.Result.success()
            } catch (e: CancellationException) { throw e }
            catch (e: SyncHttpFailure) {
                when (e.status) {
                    401, 403 -> journal.block(session, "credentials")
                    409 -> journal.block(session, when {
                        e.revisionConflict -> "conflict"
                        e.code == "cursor_ahead" -> "cursor"
                        else -> "protocol"
                    }, rejected = e.revisionConflict)
                    400, 413 -> journal.block(session, if (e.status == 413) "limit" else "invalid")
                    in 500..599, 429 -> {
                        journal.recordAttempt(session, if (e.status == 429) SyncAttemptFailure.RATE_LIMIT else SyncAttemptFailure.SERVER_UNAVAILABLE)
                        return@withLock ListenableWorker.Result.retry()
                    }
                    else -> journal.block(session, "protocol")
                }
                ListenableWorker.Result.success()
            } catch (_: SSLHandshakeException) { journal.block(session, "tls"); ListenableWorker.Result.success() }
            catch (_: SSLPeerUnverifiedException) { journal.block(session, "tls"); ListenableWorker.Result.success() }
            catch (_: java.security.cert.CertificateException) { journal.block(session, "tls"); ListenableWorker.Result.success() }
            catch (_: IOException) { journal.recordAttempt(session, SyncAttemptFailure.CONNECTION); ListenableWorker.Result.retry() }
            catch (_: kotlinx.serialization.SerializationException) {
                journal.block(session, "protocol"); ListenableWorker.Result.success()
            } catch (_: java.security.GeneralSecurityException) {
                journal.block(session, "credentials"); ListenableWorker.Result.success()
            } catch (_: IllegalArgumentException) {
                journal.block(session, "protocol"); ListenableWorker.Result.success()
            } finally {
                running.value = false
            }
        }
    }

    /** True when the run used its time/page budget and still needs a continuation. */
    internal suspend fun exchange(journal: SyncJournal, session: SyncSession, pairing: PairResult, client: SyncTransport): Boolean =
        try {
            val more = exchangePages(journal, session, pairing, client)
            val state = journal.session()
            if (!more && state?.mode == ACTIVE && state.blocked == null && state.pending == null) {
                journal.recordAttempt(session, completedAt = System.currentTimeMillis())
            }
            more
        }
        catch (failure: SyncHttpFailure) {
            if (failure.status != 403 || failure.code != "permission_denied") throw failure
            journal.block(session, "permissions", granted = failure.permissions)
            false
        }

    private suspend fun exchangePages(journal: SyncJournal, session: SyncSession, pairing: PairResult, client: SyncTransport): Boolean {
        val started = System.nanoTime()
        val refreshed = journal.refreshPermissions(session, client.permissions(pairing)) ?: return false
        journal.resumeIfResolved(refreshed)
        var rebased = false
        suspend fun send(state: SyncSession) {
            val request = journal.prepare(state) ?: return
            try { journal.acknowledge(state, request, client.push(pairing, request)) }
            catch (failure: SyncHttpFailure) {
                if (!failure.revisionConflict || state.mode != ACTIVE) throw failure
                journal.rejectForRebase(state, request)
                rebased = true
            }
        }
        repeat(32) {
            if (System.nanoTime() - started >= 60_000_000_000L) return true
            val state = journal.session()?.takeIf { it.blocked == null } ?: return false
            // Recover a previously sent operation before consuming remote state.
            if (state.acknowledged == null && (state.mode == PUBLISH || state.pending != null)) {
                send(state)
                if (journal.session()?.pending == null && !rebased) return false
            } else {
                val page = client.pull(pairing, state.cursor)
                if (!journal.applyPage(state, page)) return false
                if (page.batches.isEmpty()) {
                    // A rejected operation must see new revisions before preparing another UUID.
                    if (rebased) return true
                    send(state)
                    if (journal.session()?.pending == null && !rebased) return false
                }
            }
            if (rebased && journal.session()?.cursor != state.cursor) rebased = false
        }
        return true
    }
}

class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = PrivateSync.run(applicationContext)
}
