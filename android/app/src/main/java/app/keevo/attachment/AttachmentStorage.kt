package app.keevo.attachment

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import androidx.room.withTransaction
import app.keevo.core.sync.DevicePermission
import app.keevo.data.KeevoDatabase
import app.keevo.sync.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS

/** A single private CAS. Missing policy (including every RC.4 object) means persistent.
 * A released object is excluded from automatic downloads until explicitly requested again. */
internal class AttachmentPolicy(context: Context) {
    private val prefs = context.getSharedPreferences("attachment_settings", Context.MODE_PRIVATE)
    var keepViews: Boolean
        get() = prefs.getBoolean("keep_views", false)
        set(value) { prefs.edit { putBoolean("keep_views", value) } }
    fun temporary(hash: String) = prefs.getBoolean("temp:$hash", false)
    fun released(hash: String) = prefs.getBoolean("released:$hash", false)
    fun preview(hash: String) = prefs.getBoolean("preview:$hash", false)
    // The KTX edit helper discards the Boolean. Stop if a durable policy write fails.
    private fun persist(change: SharedPreferences.Editor.() -> Unit) {
        check(prefs.edit().apply(change).commit())
    }
    fun request(hash: String, temporary: Boolean) = persist {
        putBoolean("preview:$hash", temporary)
    }
    fun stored(hash: String, temporary: Boolean) = persist {
        remove("preview:$hash").remove("released:$hash")
        if (temporary) putBoolean("temp:$hash", true) else remove("temp:$hash")
    }
    fun restored(hashes: Set<String>) = persist {
        hashes.forEach { remove("temp:$it").remove("preview:$it").remove("released:$it") }
    }
    fun release(hash: String) = persist {
        remove("temp:$hash").remove("preview:$hash").putBoolean("released:$hash", true)
    }
}

internal data class ReleaseCandidate(val row: AttachmentRow, val temporary: Boolean, val deviceId: String)
internal data class AttachmentUsage(val occupied: Long, val candidates: List<ReleaseCandidate>) {
    fun bytes(temporary: Boolean) = candidates.filter { it.temporary == temporary }.sumOf { it.row.size }
}

// Serializes deletion with a ZIP snapshot, including the streaming phase outside Room.
internal val archiveAccess = Mutex()

internal class AttachmentStorage(private val context: Context, private val db: KeevoDatabase) {
    private val dao = db.attachments()
    private val files = attachmentFiles(context)
    private val policy = AttachmentPolicy(context)

    suspend fun usage(): AttachmentUsage {
        val root = File(context.filesDir, "attachment-objects")
        val total = root.walkTopDown().maxDepth(2).onEnter { Files.isDirectory(it.toPath(), NOFOLLOW_LINKS) }
            .filter { it.name.length == 64 && Files.isRegularFile(it.toPath(), NOFOLLOW_LINKS) }.sumOf { it.length() }
        return AttachmentUsage(total, db.withTransaction { candidates() })
    }

    private suspend fun candidates(): List<ReleaseCandidate> {
        val session = db.sync().session() ?: return emptyList()
        if (session.mode != ACTIVE || session.blocked != null || session.pending != null ||
            DevicePermission.READ !in session.editPermissions()) return emptyList()
        val recovery = dao.recoveryRows().mapTo(hashSetOf()) { it.row.sha256 }
        File(context.cacheDir, "attachment-drafts").walkTopDown().maxDepth(3)
            .onEnter { Files.isDirectory(it.toPath(), NOFOLLOW_LINKS) }
            .filter { it.name.length == 64 }.forEach { recovery.add(it.name) }
        val dirty = db.sync().dirty().filter { it.kind == "EXPENSE" }.mapTo(hashSetOf()) { it.aggregateId }
        val active = dao.backupRefs(session.datasetId).mapTo(hashSetOf()) { it.id }
        return dao.localState().groupBy { it.sha256 }.mapNotNull { (hash, links) ->
            // A shared, hidden or tombstoned link may still be needed for recovery.
            val row = links.singleOrNull() ?: return@mapNotNull null
            if (row.id !in active || hash in recovery || row.expenseId in dirty ||
                row.datasetId != session.datasetId || row.revision != 1 || row.deleted ||
                row.remoteDeleted || row.downloadRequested || Downloads.active(hash)) return@mapNotNull null
            val file = files.objectFile(hash)
            if (!Files.isRegularFile(file.toPath(), NOFOLLOW_LINKS) || file.length() != row.size) return@mapNotNull null
            ReleaseCandidate(row, policy.temporary(hash), session.deviceId)
        }
    }

    suspend fun release(selected: List<ReleaseCandidate>): Long {
        val network = localSyncNetwork(context) ?: error("Conecte-se à rede do servidor para verificar os originais.")
        val profile = SyncCredentials(context).read() ?: error("Confira o pareamento.")
        return SyncTransport(profile.trust(), network).use { client ->
            releaseVerified(selected) { candidate ->
                val pair = profile.pairing
                candidate.deviceId == pair.deviceId && candidate.row.datasetId == pair.datasetId &&
                    client.verifyRemote(pair, candidate.row.file())
            }
        }
    }

    /** Recheck the exact reviewed links after network I/O. No database lock during HTTPS. */
    internal suspend fun releaseVerified(selected: List<ReleaseCandidate>, verify: suspend (ReleaseCandidate) -> Boolean): Long {
        val eligible = db.withTransaction { candidates().toSet() }
        var freed = 0L
        for (batch in selected.distinct().filter { it in eligible }.chunked(16)) {
            val confirmed = batch.filter {
                try { verify(it) }
                catch (e: CancellationException) { throw e }
                catch (e: SyncHttpFailure) { if (e.status == 404) false else throw e }
            }.toSet()
            archiveAccess.withLock {
                db.withTransaction {
                    for (item in candidates()) {
                        if (item !in confirmed) continue
                        currentCoroutineContext().ensureActive()
                        val hash = item.row.sha256
                        policy.release(hash)
                        if (files.objectFile(hash).delete()) freed += item.row.size
                    }
                }
            }
        }
        return freed
    }
}
