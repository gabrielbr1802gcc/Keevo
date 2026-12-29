package app.keevo.ui

import android.text.format.Formatter
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.keevo.KeevoViewModel
import app.keevo.attachment.VisibleAttachment
import app.keevo.attachment.permitsDownload
import app.keevo.core.attachment.Attachment
import kotlinx.coroutines.CancellationException
import java.util.Locale

@Composable internal fun ExpenseAttachmentOptions(
    vm: KeevoViewModel, draftId: String, expenseId: String?, draft: List<Attachment>,
    removed: List<String>, removeSaved: (String) -> Unit, canAdd: Boolean, canRemove: Boolean, enabled: Boolean
) {
    val context = LocalContext.current
    val status by vm.attachmentStatus.collectAsStateWithLifecycle()
    val changes by vm.attachmentChanges.collectAsStateWithLifecycle()
    val sync by vm.sync.collectAsStateWithLifecycle()
    val error by vm.draftAttachmentError.collectAsStateWithLifecycle()
    var saved by remember(expenseId) { mutableStateOf(emptyList<VisibleAttachment>()) }
    var menu by remember { mutableStateOf(false) }
    val picker = rememberAttachmentPicker({ uri, camera -> vm.stageExpenseAttachment(draftId, uri, camera) },
        vm::reportDraftAttachmentError)
    LaunchedEffect(expenseId, changes, sync?.datasetId) {
        if (expenseId != null) {
            try { saved = vm.attachmentsFor(expenseId) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { vm.reportDraftAttachmentError("Não foi possível carregar os anexos.") }
        }
    }
    if (canAdd) Box {
        TextButton(onClick = { menu = true }, enabled = enabled && !picker.capturing) {
            Icon(Icons.Rounded.AttachFile, null)
            Text(" Adicionar anexo")
        }
        DropdownMenu(menu, { menu = false }) {
            DropdownMenuItem(text = { Text("Escolher imagem ou PDF") }, leadingIcon = { Icon(Icons.Rounded.Image, null) },
                onClick = { menu = false; picker.choose() })
            DropdownMenuItem(text = { Text("Tirar foto") }, leadingIcon = { Icon(Icons.Rounded.PhotoCamera, null) },
                onClick = { menu = false; picker.photo() })
        }
    }
    error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
    saved.filterNot { it.row.id in removed }.forEach { item ->
        key(item.row.id) {
            ExpenseAttachmentRow(item.row.file(), enabled, if (canRemove) ({ removeSaved(item.row.id) }) else null,
                if (item.available) null else attachmentLabel(item, transferState(item.row.sha256), sync?.permitsDownload() == true, status),
                rememberOpenAttachment(vm, item.row))
        }
    }
    draft.forEach { file ->
        key(file.id) {
            ExpenseAttachmentRow(file, enabled, { vm.removeExpenseAttachment(file) }) {
                vm.openDraftAttachment(file) { openAttachmentFile(context, it, file.mime, vm::reportDraftAttachmentError) }
            }
        }
    }
}

@Composable private fun ExpenseAttachmentRow(file: Attachment, enabled: Boolean, remove: (() -> Unit)?, state: String? = null, open: () -> Unit) {
    val context = LocalContext.current
    val type = file.mime.substringAfter('/').uppercase(Locale.ROOT)
    val size = Formatter.formatShortFileSize(context, file.size)
    ListItem(
        modifier = Modifier.fillMaxWidth().clickable(enabled = enabled, onClickLabel = "Abrir anexo", onClick = open),
        headlineContent = { Text(file.name) },
        supportingContent = { Text(listOfNotNull("$type · $size", state).joinToString(" · ")) },
        leadingContent = { Icon(if (file.mime == "application/pdf") Icons.Rounded.PictureAsPdf else Icons.Rounded.Image, null) },
        trailingContent = if (remove != null) { {
            IconButton(onClick = remove, enabled = enabled) {
                Icon(Icons.Rounded.DeleteOutline, "Excluir anexo ${file.name}")
            }
        } } else null
    )
}
