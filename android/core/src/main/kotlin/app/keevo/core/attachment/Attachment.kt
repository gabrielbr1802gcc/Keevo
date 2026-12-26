package app.keevo.core.attachment

import kotlinx.serialization.Serializable
import java.time.Instant
import java.util.UUID

const val ATTACHMENT_API = "attachments-v1"
const val MAX_ATTACHMENT_BYTES = 20L * 1024 * 1024
const val ATTACHMENT_PAGE_SIZE = 100
val attachmentMimeTypes = setOf("image/jpeg", "image/png", "image/gif", "image/webp", "image/heic", "image/heif", "application/pdf")
private val hashPattern = Regex("[0-9a-f]{64}")

fun requireAttachmentHash(hash: String) = require(hashPattern.matches(hash)) { "Identidade de arquivo inválida." }
fun requireAttachmentId(id: String) = require(UUID.fromString(id).toString() == id) { "Identidade de anexo inválida." }

@Serializable data class Attachment(
    val id: String, val expenseId: String, val sha256: String, val name: String,
    val mime: String, val size: Long, val addedAt: String
) {
    fun validate(maxSize: Long = MAX_ATTACHMENT_BYTES) {
        requireAttachmentId(id)
        requireAttachmentHash(sha256)
        require(expenseId.isNotBlank() && expenseId.length <= 200 && expenseId.none(Char::isISOControl))
        require(name.isNotBlank() && name.length <= 180 && name.none { it.isISOControl() || it == '/' || it == '\\' })
        require(mime in attachmentMimeTypes && size in 1..maxSize) { "Formato ou tamanho de anexo inválido." }
        require(runCatching { Instant.parse(addedAt) }.isSuccess)
    }
}

@Serializable data class AttachmentChange(val attachment: Attachment, val cursor: Long, val revision: Int) {
    val deleted: Boolean get() = revision == 2
}
@Serializable data class AttachmentPage(val changes: List<AttachmentChange>)
@Serializable data class AttachmentStage(val confirmed: Boolean)
