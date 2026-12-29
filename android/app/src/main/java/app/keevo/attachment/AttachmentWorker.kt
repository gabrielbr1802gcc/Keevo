package app.keevo.attachment

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.room.withTransaction
import androidx.work.*
import app.keevo.core.attachment.*
import app.keevo.core.sync.DevicePermission
import app.keevo.core.sync.PairResult
import app.keevo.data.KeevoDatabase
import app.keevo.sync.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

internal enum class AttachmentStatus { IDLE, RUNNING, OFFLINE, UNSUPPORTED, PAUSED }

internal object AttachmentSync {
    private const val WORK = "keevo-attachment-sync"
    private val state = MutableStateFlow(AttachmentStatus.IDLE)
    val status = state.asStateFlow()
    private val versions = MutableStateFlow(0L)
    private val activeClient = AtomicReference<SyncTransport?>()
    val updates = versions.asStateFlow()
    fun changed() { versions.update { it + 1 } }

    suspend fun schedule(context: Context) = withContext(Dispatchers.IO) {
        try {
            if (PrivateSync.status(context)?.mode == ACTIVE) {
                val request = OneTimeWorkRequestBuilder<AttachmentWorker>().setInitialDelay(3, TimeUnit.SECONDS).build()
                WorkManager.getInstance(context).enqueueUniqueWork(WORK, ExistingWorkPolicy.KEEP, request).await()
            }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { /* Room keeps the queue for the next financial sync or manual request. */ }
    }

    fun cancel(context: Context) {
        Downloads.cancel()
        activeClient.get()?.cancelInFlight()
        WorkManager.getInstance(context).cancelUniqueWork(WORK)
    }

    suspend fun run(context: Context): ListenableWorker.Result = withContext(Dispatchers.IO) {
        val db = KeevoDatabase.builder(context).build()
        try {
            val session = db.sync().session()?.takeIf { it.mode == ACTIVE } ?: return@withContext ListenableWorker.Result.success()
            if (session.blocked in setOf("credentials", "tls", "cursor", "protocol")) return@withContext ListenableWorker.Result.success()
            val profile = SyncCredentials(context).read()?.takeIf {
                it.pairing.datasetId == session.datasetId && it.pairing.deviceId == session.deviceId
            } ?: return@withContext ListenableWorker.Result.success()
            val network = localSyncNetwork(context)
            if (network == null) {
                state.value = AttachmentStatus.OFFLINE
                return@withContext ListenableWorker.Result.retry()
            }
            val wifi = context.getSystemService(ConnectivityManager::class.java)?.getNetworkCapabilities(network)
                ?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
            state.value = AttachmentStatus.RUNNING
            val result = SyncTransport(profile.trust(), network).use { client ->
                activeClient.set(client)
                try {
                    AttachmentExchange(context, db, attachmentFiles(context), profile.pairing, client)
                        .sync(wifi && wifiAttachments(context))
                } finally { activeClient.compareAndSet(client, null) }
            }
            state.value = result.status
            if (result.more) ListenableWorker.Result.retry() else ListenableWorker.Result.success()
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: SyncHttpFailure) {
            state.value = AttachmentStatus.PAUSED
            if (failure.status >= 500 || failure.status == 429 || failure.status == 408) ListenableWorker.Result.retry()
            else ListenableWorker.Result.success()
        } catch (_: javax.net.ssl.SSLException) {
            state.value = AttachmentStatus.PAUSED
            ListenableWorker.Result.success()
        } catch (_: IOException) {
            state.value = AttachmentStatus.OFFLINE
            ListenableWorker.Result.retry()
        } catch (_: IllegalArgumentException) {
            state.value = AttachmentStatus.PAUSED
            ListenableWorker.Result.success()
        } catch (_: java.security.GeneralSecurityException) {
            state.value = AttachmentStatus.PAUSED
            ListenableWorker.Result.success()
        } finally {
            if (state.value == AttachmentStatus.RUNNING) state.value = AttachmentStatus.IDLE
            db.close()
            changed()
        }
    }
}

internal data class AttachmentRun(val status: AttachmentStatus, val more: Boolean = false)

internal suspend fun applyAttachmentPage(db: KeevoDatabase, pairing: PairResult, after: Long, page: AttachmentPage) =
    db.withTransaction {
        val dao = db.attachments()
        val session = db.sync().session()
        if (session?.datasetId != pairing.datasetId || session.deviceId != pairing.deviceId) return@withTransaction false
        check((dao.cursor(pairing.datasetId) ?: 0) == after)
        require(page.changes.size <= ATTACHMENT_PAGE_SIZE)
        var cursor = after
        for (change in page.changes) {
            val metadata = change.attachment.also { it.validate() }
            require(change.cursor > cursor && change.revision in 1..2)
            val existing = dao.get(metadata.id)
            require(existing == null || (existing.file() == metadata &&
                existing.datasetId in setOf(null, pairing.datasetId) && (existing.revision ?: 0) <= change.revision))
            val row = existing ?: AttachmentRow.from(metadata, pairing.datasetId)
            dao.save(row.copy(datasetId = pairing.datasetId, revision = change.revision, deleted = row.deleted || change.deleted,
                remoteDeleted = change.deleted, downloadRequested = row.downloadRequested && !change.deleted))
            cursor = change.cursor
        }
        if (cursor != after) dao.saveCursor(AttachmentCursor(pairing.datasetId, cursor))
        true
    }

private class AttachmentExchange(
    private val context: Context,
    private val db: KeevoDatabase, private val files: CasFiles,
    private val profile: PairResult, private val client: SyncTransport
) {
    private val dao = db.attachments()
    private val dataset = profile.datasetId
    private val deadline = System.nanoTime() + 55_000_000_000L
    private var paused = false
    private var processed = 0

    suspend fun sync(automatic: Boolean): AttachmentRun {
        if (!stillPaired()) return AttachmentRun(AttachmentStatus.IDLE)
        val session = db.sync().session() ?: return AttachmentRun(AttachmentStatus.IDLE)
        val granted = session.editPermissions()
        if (DevicePermission.READ !in granted) return AttachmentRun(AttachmentStatus.PAUSED)
        // Drain durable manual requests even if paging, uploads or automatic transfers have a backlog.
        val manualBacklog = !downloads(automatic = false)
        // Always refresh the cursor. Otherwise a full batch of removed files could
        // repeatedly return 404 before their tombstones were ever received.
        for (i in 1..8) {
            val after = dao.cursor(dataset) ?: 0
            val page = client.attachmentPage(profile, after) ?: return AttachmentRun(AttachmentStatus.UNSUPPORTED)
            if (!applyAttachmentPage(db, profile, after, page)) return AttachmentRun(AttachmentStatus.IDLE)
            if (page.changes.size < ATTACHMENT_PAGE_SIZE) break
            if (i == 8 || System.nanoTime() >= deadline) return AttachmentRun(AttachmentStatus.IDLE, more = true)
        }
        // An explicit removal cancels an in-flight or acknowledged upload before any new transfer.
        if (DevicePermission.DELETE in granted) for (row in dao.deletes(dataset)) {
            if (!stillPaired()) return AttachmentRun(AttachmentStatus.IDLE)
            if (budgetSpent()) return AttachmentRun(AttachmentStatus.IDLE, more = true)
            update(row.id) { it.copy(lastAttemptAt = System.currentTimeMillis()) }
            try { client.deleteAttachment(profile, row.id) }
            catch (failure: SyncHttpFailure) { if (failure.status != 404) throw failure }
            update(row.id) { it.copy(remoteDeleted = true) }
        }
        if (DevicePermission.CREATE in granted) for (row in dao.uploads(dataset)) {
            if (budgetSpent()) return AttachmentRun(AttachmentStatus.IDLE, more = true)
            val local = claim(row.id) ?: continue
            val value = local.file()
            try {
                val stage = client.stageAttachment(profile, value)
                if (!stage.confirmed) {
                    if (!files.verified(value.sha256, value.size)) { paused = true; continue }
                    client.uploadAttachment(profile, value, files.objectFile(value.sha256))
                }
                update(row.id) { it.copy(revision = maxOf(it.revision ?: 0, 1)) }
            } catch (failure: SyncHttpFailure) {
                if (failure.status !in listOf(404, 409, 413)) throw failure
                paused = true
            }
        }
        if (manualBacklog || (automatic && !downloads(automatic = true))) return AttachmentRun(AttachmentStatus.IDLE, more = true)
        return AttachmentRun(if (paused) AttachmentStatus.PAUSED else AttachmentStatus.IDLE)
    }

    private val attempted = hashSetOf<String>()
    private suspend fun downloads(automatic: Boolean): Boolean {
        val policy = AttachmentPolicy(context)
        for (row in dao.downloads(dataset, automatic)) {
            if (!attempted.add(row.sha256)) continue
            if (!row.downloadRequested) {
                if (!wifiAttachments(context)) break
                if (policy.released(row.sha256)) continue
                val file = files.objectFile(row.sha256)
                if (file.isFile && file.length() == row.size) {
                    if (policy.temporary(row.sha256)) db.withTransaction {
                        if (!policy.released(row.sha256) && files.verified(row.sha256, row.size)) policy.stored(row.sha256, false)
                    }
                    continue
                }
            }
            if (!stillPaired()) return true
            // Reserve part of the worker budget for uploads/deletions even after repeated failures.
            if ((!automatic && processed >= 4) || budgetSpent()) return false
            update(row.id) { it.copy(lastAttemptAt = System.currentTimeMillis()) }
            try {
                Downloads.fetch(context, db, profile, row, automatic && !row.downloadRequested) { current, progress, publish ->
                    client.downloadAttachment(profile, current.file(), files, progress, publish)
                }
            } catch (failure: SyncHttpFailure) {
                if (failure.status != 404) throw failure
                paused = true
            } catch (e: CancellationException) { throw e }
            catch (_: InvalidAttachment) { paused = true }
            catch (_: IllegalStateException) { paused = true }
        }
        return true
    }

    private fun budgetSpent(): Boolean = processed++ >= 8 || System.nanoTime() >= deadline

    private suspend fun stillPaired(): Boolean = db.sync().session()?.let {
        it.datasetId == dataset && it.deviceId == profile.deviceId && it.mode == ACTIVE
    } == true

    private suspend fun claim(id: String): AttachmentRow? = db.withTransaction {
        if (!stillPaired()) return@withTransaction null
        val row = dao.get(id)?.takeIf { !it.deleted && it.datasetId in setOf(null, dataset) } ?: return@withTransaction null
        row.copy(datasetId = dataset, lastAttemptAt = System.currentTimeMillis()).also { dao.save(it) }
    }

    private suspend fun update(id: String, transform: (AttachmentRow) -> AttachmentRow) = db.withTransaction {
        if (stillPaired()) dao.get(id)?.takeIf { it.datasetId == dataset }?.let { dao.save(transform(it)) }
    }
}

class AttachmentWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = AttachmentSync.run(applicationContext)
}
