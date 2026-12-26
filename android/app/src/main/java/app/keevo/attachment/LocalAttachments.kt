package app.keevo.attachment

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.room.withTransaction
import androidx.core.content.FileProvider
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
    context.getSharedPreferences("attachment_settings", Context.MODE_PRIVATE).edit().putBoolean("wifi_download", enabled).apply()
}

internal data class VisibleAttachment(val row: AttachmentRow, val available: Boolean)

class KeevoAttachmentProvider : FileProvider()

internal class LocalAttachments(private val context: Context, private val db: KeevoDatabase) {
    private val dao = db.attachments()
    private val files = attachmentFiles(context)

    suspend fun list(expenseId: String): List<VisibleAttachment> = withContext(Dispatchers.IO) {
        dao.forExpense(expenseId, db.sync().session()?.datasetId).map {
            VisibleAttachment(it, files.objectFile(it.sha256).let { file -> file.isFile && file.length() == it.size })
        }
    }

    suspend fun add(expenseId: String, uri: Uri, nameOverride: String? = null): Attachment = withContext(Dispatchers.IO) {
        val job = currentCoroutineContext()
        val resolver = context.contentResolver
        val suppliedName = nameOverride ?: resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
        val name = suppliedName.orEmpty().filterNot { it.isISOControl() || it == '/' || it == '\\' }.trim().take(180).ifBlank { "Anexo" }
        requireNotNull(resolver.openInputStream(uri)) { "Não foi possível abrir o arquivo escolhido." }.use { input ->
            files.receive(MAX_ATTACHMENT_BYTES) { buffer -> job.ensureActive(); input.read(buffer) }.use { staged ->
                val attachment = Attachment(UUID.randomUUID().toString(), expenseId, staged.sha256, name,
                    staged.mime, staged.size, Instant.now().toString()).also { it.validate() }
                db.withTransaction {
                    val session = db.sync().session()
                    require(dao.hasExpense(expenseId)) { "Salve o lançamento antes de anexar um arquivo." }
                    require(session == null || DevicePermission.CREATE in session.editPermissions()) {
                        "Este aparelho não tem permissão para adicionar anexos."
                    }
                    files.install(staged, durable = true, checkActive = { job.ensureActive() })
                    job.ensureActive()
                    dao.save(AttachmentRow.from(attachment, session?.datasetId))
                }
                attachment
            }
        }
    }

    suspend fun remove(id: String) = db.withTransaction {
        val row = dao.get(id) ?: return@withTransaction
        val session = db.sync().session()
        require(session == null || row.datasetId in setOf(null, session.datasetId))
        require(session == null || DevicePermission.DELETE in session.editPermissions()) {
            "Este aparelho não tem permissão para excluir anexos."
        }
        dao.save(row.copy(deleted = true, downloadRequested = false))
    }

    suspend fun openOrRequest(id: String): File? = withContext(Dispatchers.IO) {
        val job = currentCoroutineContext()
        val scope = db.sync().session()?.datasetId
        val row = requireNotNull(dao.visible(id, scope)) { "Este anexo não está disponível." }
        val file = files.objectFile(row.sha256)
        if (files.verified(row.sha256, row.size) { job.ensureActive() }) return@withContext file
        db.withTransaction {
            val currentScope = db.sync().session()?.datasetId
            val current = dao.visible(id, currentScope)
            require(current != null && current.revision == 1 && currentScope != null &&
                current.datasetId == currentScope) { "O original local não está disponível para abrir." }
            dao.save(current.copy(downloadRequested = true))
        }
        null
    }
}
