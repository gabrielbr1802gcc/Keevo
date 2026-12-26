package app.keevo.attachment

import android.content.Context
import android.net.Uri
import app.keevo.core.attachment.Attachment
import app.keevo.core.attachment.CasFiles
import app.keevo.core.attachment.requireAttachmentId
import java.io.File

/** Temporary originals are owned by one form and are invisible to the sync workers. */
internal class DraftAttachmentFiles(private val context: Context) {
    private fun directory(draftId: String): File {
        requireAttachmentId(draftId)
        return File(context.cacheDir, "attachment-drafts/$draftId")
    }

    private fun files(draftId: String) = CasFiles(directory(draftId), useHardLinks = false)

    suspend fun add(draftId: String, uri: Uri, nameOverride: String?): Attachment {
        val destination = files(draftId)
        return destination.importAttachment(context, draftId, uri, nameOverride) { _, staged, checkActive ->
            destination.install(staged, repairLocalCopy = true, checkActive = checkActive)
        }
    }

    fun original(draft: Attachment): File {
        val source = files(draft.expenseId).objectFile(draft.sha256)
        require(source.isFile) { "Um anexo do rascunho está indisponível. Remova-o e adicione o arquivo novamente." }
        return source
    }

    fun remove(draft: Attachment, remaining: List<Attachment>) {
        if (remaining.none { it.expenseId == draft.expenseId && it.sha256 == draft.sha256 }) {
            files(draft.expenseId).objectFile(draft.sha256).delete()
        }
    }

    fun clear(draftId: String) {
        directory(draftId).deleteRecursively()
    }
}
