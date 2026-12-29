package app.keevo.attachment

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import androidx.room.withTransaction
import app.keevo.core.attachment.PreparedAttachment
import app.keevo.core.sync.DevicePermission
import app.keevo.core.sync.PairResult
import app.keevo.data.KeevoDatabase
import app.keevo.sync.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.File
import java.util.concurrent.ConcurrentHashMap

internal enum class TransferState { QUEUED, WAITING, DOWNLOADING, FAILED }
internal data class Transfer(val state: TransferState, val percent: Int? = null)

internal fun SyncSession.permitsDownload() = mode == ACTIVE &&
    blocked !in setOf("credentials", "tls", "cursor", "protocol") && DevicePermission.READ in editPermissions()

/** Both the foreground and WorkManager use one flight per object. The Room flag is the durable queue. */
internal object Downloads {
    private val states = MutableStateFlow<Map<String, Transfer>>(emptyMap())
    val progress = states.asStateFlow()
    private val flights = ConcurrentHashMap<String, CompletableDeferred<Unit>>()
    private val foreground = Semaphore(2)
    private val clients = ConcurrentHashMap.newKeySet<SyncTransport>()

    fun active(hash: String) = flights.containsKey(hash)
    fun cancel() {
        clients.forEach { it.cancelInFlight() }
        states.value = emptyMap()
    }
    fun show(hash: String, transfer: Transfer?) {
        states.update { if (transfer == null) it - hash else it + (hash to transfer) }
    }

    // Android can consider a LAN "unconnected" without Internet validation. Observe transport
    // changes while the paired activity is visible, using the same selection as SyncTransport.
    suspend fun resumeOnNetwork(context: Context) = withContext(Dispatchers.IO) {
        val manager = context.getSystemService(ConnectivityManager::class.java) ?: return@withContext
        callbackFlow {
            val callback = object : ConnectivityManager.NetworkCallback() {
                override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) { trySend(Unit) }
                override fun onLost(network: Network) { trySend(Unit) }
            }
            val request = NetworkRequest.Builder()
                .removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .addTransportType(NetworkCapabilities.TRANSPORT_ETHERNET)
                .addTransportType(NetworkCapabilities.TRANSPORT_VPN).build()
            try { manager.registerNetworkCallback(request, callback) }
            catch (_: RuntimeException) { close(); return@callbackFlow }
            trySend(Unit)
            awaitClose { manager.unregisterNetworkCallback(callback) }
        }.conflate().map { localSyncNetwork(context) }.distinctUntilChanged().collect { network ->
            val db = KeevoDatabase.builder(context).build()
            try {
                val session = db.sync().session()?.takeIf { it.permitsDownload() } ?: return@collect
                for (row in db.attachments().downloads(session.datasetId, false).distinctBy { it.sha256 }) {
                    if (active(row.sha256)) continue
                    if (network == null) show(row.sha256, Transfer(TransferState.WAITING))
                    else if (immediate(context, db, row) == null) break
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { /* WorkManager retains the retry path. */ }
            finally { db.close() }
        }
    }

    suspend fun immediate(context: Context, db: KeevoDatabase, row: AttachmentRow): File? {
        val hash = row.sha256
        if (!active(hash)) show(hash, Transfer(TransferState.QUEUED))
        AttachmentSync.changed()
        try {
            foreground.withPermit {
                val session = checkNotNull(db.sync().session())
                check(session.permitsDownload() && session.datasetId == row.datasetId)
                val network = localSyncNetwork(context)
                if (network == null) {
                    show(hash, Transfer(TransferState.WAITING))
                    return null
                }
                val profile = checkNotNull(SyncCredentials(context).read())
                check(profile.pairing.datasetId == session.datasetId && profile.pairing.deviceId == session.deviceId)
                SyncTransport(profile.trust(), network).use { client ->
                    clients.add(client)
                    try {
                        fetch(context, db, profile.pairing, row, automatic = false) { current, progress, publish ->
                            client.downloadAttachment(profile.pairing, current.file(), attachmentFiles(context), progress, publish)
                        }
                    } finally { clients.remove(client) }
                }
            }
            val result = LocalAttachments(context, db).verified(row.id)
            if (result != null) show(hash, null)
            return result
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) {
            show(hash, Transfer(if (localSyncNetwork(context) == null) TransferState.WAITING else TransferState.FAILED))
            return null
        } finally {
            AttachmentSync.changed()
            withContext(NonCancellable) {
                if (db.attachments().get(row.id)?.downloadRequested == true) AttachmentSync.schedule(context)
            }
        }
    }

    suspend fun fetch(context: Context, db: KeevoDatabase, pair: PairResult, row: AttachmentRow,
                      automatic: Boolean, download: suspend (AttachmentRow, (Int) -> Unit, suspend (PreparedAttachment) -> Unit) -> Unit) {
        val hash = row.sha256
        val flight = CompletableDeferred<Unit>()
        val owner = flights.putIfAbsent(hash, flight)
        if (owner != null) {
            try { owner.await() }
            catch (e: CancellationException) {
                currentCoroutineContext().ensureActive()
                throw java.io.IOException("Transferência interrompida.")
            }
            return
        }
        try {
            val dao = db.attachments()
            val policy = AttachmentPolicy(context)
            val files = attachmentFiles(context)
            val session = db.sync().session() ?: return
            if (!session.permitsDownload() || session.datasetId != pair.datasetId || session.deviceId != pair.deviceId) return
            val live = dao.visible(row.id, pair.datasetId) ?: return
            if (live.file() != row.file() || live.datasetId != pair.datasetId || live.revision != 1 || live.remoteDeleted) return
            if (!live.downloadRequested && (!automatic || policy.released(hash))) return
            val job = currentCoroutineContext()
            suspend fun commit(staged: PreparedAttachment?) = db.withTransaction {
                val now = checkNotNull(db.sync().session())
                check(now.permitsDownload() && now.datasetId == pair.datasetId && now.deviceId == pair.deviceId)
                val current = dao.visible(live.id, pair.datasetId)
                check(current?.file() == live.file() && current.revision == 1 && current.datasetId == pair.datasetId)
                val requested = dao.requests(pair.datasetId, hash)
                // A user can pin a preview in flight. A newly added local original must also win.
                val alreadyStored = files.verified(hash, live.size) { job.ensureActive() }
                if (!alreadyStored) {
                    checkNotNull(staged).verify(live.file())
                    files.install(staged, durable = true, repairLocalCopy = true) { job.ensureActive() }
                }
                val temporary = !automatic && requested.isNotEmpty() && policy.preview(hash) &&
                    (!alreadyStored || policy.temporary(hash))
                policy.stored(hash, temporary)
                requested.forEach { dao.save(it.copy(downloadRequested = false)) }
            }
            if (files.verified(hash, live.size) { job.ensureActive() }) commit(null)
            else {
                show(hash, Transfer(TransferState.DOWNLOADING))
                download(live, { percent -> show(hash, Transfer(TransferState.DOWNLOADING, percent)) }, ::commit)
            }
            show(hash, null)
            flight.complete(Unit)
        } catch (e: CancellationException) {
            show(hash, Transfer(TransferState.QUEUED))
            flight.cancel(e)
            throw e
        } catch (e: Exception) {
            show(hash, Transfer(TransferState.FAILED))
            flight.completeExceptionally(e)
            throw e
        } finally {
            flights.remove(hash, flight)
            flight.complete(Unit)
            AttachmentSync.changed()
        }
    }
}
