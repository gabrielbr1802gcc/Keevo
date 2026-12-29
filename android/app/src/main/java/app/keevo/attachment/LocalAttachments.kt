package app.keevo.attachment

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.room.withTransaction
import androidx.core.content.FileProvider
import androidx.core.content.edit
import app.keevo.core.attachment.*
import app.keevo.core.sync.DevicePermission
import app.keevo.data.KeevoDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant
import java.util.UUID

internal fun attachmentFiles(context: Context) = CasFiles(File(context.filesDir, "attachment-objects"), useHardLinks = false)
internal fun wifiAttachments(context: Context): Boolean =
    context.getSharedPreferences("attachment_settings", Context.MODE_PRIVATE).getBoolean("wifi_download", false)

internal fun setWifiAttachments(context: Context, enabled: Boolean) {
    context.getSharedPreferences("attachment_settings", Context.MODE_PRIVATE).edit { putBoolean("wifi_download", enabled) }
}

internal data class VisibleAttachment(val row: AttachmentRow, val available: Boolean, val temporary: Boolean = false)

class KeevoAttachmentProvider : FileProvider()

internal class LocalAttachments(private val context: Context, private val db: KeevoDatabase) {
    private val dao = db.attachments()
    private val files = attachmentFiles(context)
    private val policy = AttachmentPolicy(context)

    suspend fun list(expenseId: String): List<VisibleAttachment> = withContext(Dispatchers.IO) {
        dao.forExpense(expenseId, db.sync().session()?.datasetId).map {
            VisibleAttachment(it, files.verified(it.sha256, it.size), policy.temporary(it.sha256))
        }
    }

    suspend fun add(expenseId: String, uri: Uri, nameOverride: String? = null): Attachment = withContext(Dispatchers.IO) {
        files.importAttachment(context, expenseId, uri, nameOverride) { attachment, staged, checkActive ->
            db.withTransaction {
                val session = db.sync().session()
                require(dao.hasExpense(expenseId)) { "Salve o lançamento antes de anexar um arquivo." }
                require(session == null || DevicePermission.CREATE in session.editPermissions()) {
                    "Este aparelho não tem permissão para adicionar anexos."
                }
                files.install(staged, durable = true, checkActive = checkActive)
                policy.stored(attachment.sha256, false)
                dao.save(AttachmentRow.from(attachment, session?.datasetId))
            }
        }
    }

    /** Called inside the same Room transaction that writes the expense and financial outbox. */
    suspend fun applyDraft(expenseId: String, additions: List<Attachment>, removals: Set<String>) {
        val session = db.sync().session()
        require(additions.isEmpty() || session == null || DevicePermission.CREATE in session.editPermissions()) {
            "Este aparelho não tem permissão para adicionar anexos."
        }
        for (id in removals) {
            val row = dao.get(id) ?: continue
            require(row.expenseId == expenseId) { "O anexo pertence a outro lançamento." }
            if (!row.deleted) markRemoved(row)
        }
        val job = currentCoroutineContext()
        val drafts = DraftAttachmentFiles(context)
        for (draft in additions) {
            val attachment = draft.copy(expenseId = expenseId)
            val source = drafts.original(draft)
            source.inputStream().use { input ->
                files.receive(draft.size) { buffer -> job.ensureActive(); input.read(buffer) }.use { staged ->
                    staged.verify(draft)
                    files.install(staged, durable = true, repairLocalCopy = true) { job.ensureActive() }
                }
            }
            policy.stored(attachment.sha256, false)
            dao.save(AttachmentRow.from(attachment, session?.datasetId))
        }
    }

    suspend fun remove(id: String) = db.withTransaction {
        val row = dao.get(id) ?: return@withTransaction
        markRemoved(row)
    }

    private suspend fun markRemoved(row: AttachmentRow) {
        val session = db.sync().session()
        require(session == null || row.datasetId in setOf(null, session.datasetId))
        require(session == null || DevicePermission.DELETE in session.editPermissions()) {
            "Este aparelho não tem permissão para excluir anexos."
        }
        dao.save(row.copy(deleted = true, downloadRequested = false))
    }

    val storage = AttachmentStorage(context, db)

    suspend fun request(row: AttachmentRow, offline: Boolean): File? {
        val local = openOrRequest(row.id, offline || policy.keepViews)
        if (local != null) {
            if (offline || policy.keepViews) AttachmentSync.changed()
            return local
        }
        return Downloads.immediate(context, db, row)
    }

    suspend fun verified(id: String): File? {
        val row = dao.visible(id, db.sync().session()?.datasetId) ?: return null
        val job = currentCoroutineContext()
        return if (files.verified(row.sha256, row.size) { job.ensureActive() }) files.objectFile(row.sha256) else null
    }

    suspend fun openOrRequest(id: String, retain: Boolean = policy.keepViews): File? = withContext(Dispatchers.IO) {
        db.withTransaction {
            val session = db.sync().session()
            val row = requireNotNull(dao.visible(id, session?.datasetId)) { "Este anexo não está disponível." }
            val file = verified(id)
            if (file != null) {
                if (retain) policy.stored(row.sha256, false)
                return@withTransaction file
            }
            require(session != null && session.permitsDownload() && row.revision == 1 &&
                !row.remoteDeleted && row.datasetId == session.datasetId) {
                "Original indisponível. Confira o pareamento e a permissão de leitura."
            }
            val hash = row.sha256
            val pending = dao.requests(session.datasetId, hash)
            policy.request(hash, !retain && (pending.isEmpty() || policy.preview(hash)))
            if (!row.downloadRequested) dao.save(row.copy(downloadRequested = true))
            null
        }
    }
}

internal suspend fun CasFiles.importAttachment(
    context: Context, expenseId: String, uri: Uri, nameOverride: String?,
    install: suspend (Attachment, PreparedAttachment, checkActive: () -> Unit) -> Unit
): Attachment {
    val job = currentCoroutineContext()
    val resolver = context.contentResolver
    val suppliedName = nameOverride ?: resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
        if (it.moveToFirst()) it.getString(0) else null
    }
    val name = suppliedName.orEmpty().filterNot { it.isISOControl() || it == '/' || it == '\\' }
        .trim().take(180).ifBlank { "Anexo" }
    return requireNotNull(resolver.openInputStream(uri)) { "Não foi possível abrir o arquivo escolhido." }.use { input ->
        receive(MAX_ATTACHMENT_BYTES) { buffer -> job.ensureActive(); input.read(buffer) }.use { staged ->
            val attachment = Attachment(UUID.randomUUID().toString(), expenseId, staged.sha256, name,
                staged.mime, staged.size, Instant.now().toString()).also { it.validate() }
            install(attachment, staged) { job.ensureActive() }
            attachment
        }
    }
}
