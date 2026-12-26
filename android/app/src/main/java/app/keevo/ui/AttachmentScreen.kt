package app.keevo.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.ClipData
import android.content.Context
import android.net.Uri
import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.keevo.KeevoViewModel
import app.keevo.attachment.AttachmentStatus
import app.keevo.attachment.VisibleAttachment
import app.keevo.attachment.attachmentFiles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import java.io.File

private object CaptureAttachment : ActivityResultContracts.TakePicture() {
    override fun createIntent(context: Context, input: Uri): Intent =
        super.createIntent(context, input).apply {
            clipData = ClipData.newRawUri("Foto", input)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        }
}

@Composable internal fun AttachmentScreen(
    vm: KeevoViewModel, expenseId: String, canAdd: Boolean, canDelete: Boolean, close: () -> Unit
) {
    val context = LocalContext.current
    val authority = "${context.packageName}.attachments"
    val changed by vm.attachmentChanges.collectAsStateWithLifecycle()
    val status by vm.attachmentStatus.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val sync by vm.sync.collectAsStateWithLifecycle()
    var rows by remember(expenseId) { mutableStateOf<List<VisibleAttachment>>(emptyList()) }
    var captureName by rememberSaveable { mutableStateOf<String?>(null) }
    var remove by remember { mutableStateOf<VisibleAttachment?>(null) }
    val captureFolder = remember(context) { File(context.cacheDir, "attachment-capture") }
    LaunchedEffect(expenseId, changed, sync?.datasetId) {
        try { rows = vm.attachmentsFor(expenseId) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { vm.notify("Não foi possível carregar os anexos.") }
    }
    val choose = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { vm.addAttachment(expenseId, it) }
    }
    val capture = rememberLauncherForActivityResult(CaptureAttachment) { success ->
        val file = captureName?.let { File(captureFolder, it) }
        captureName = null
        if (file != null) {
            if (success) vm.addAttachment(expenseId, FileProvider.getUriForFile(context, authority, file), file)
            else file.delete()
        }
    }

    FullPage("Anexos", close) { padding ->
        LazyColumn(Modifier.padding(padding).fillMaxSize(), contentPadding = PaddingValues(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (canAdd) item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(onClick = { choose.launch(arrayOf("image/*", "application/pdf")) }, enabled = !busy) {
                        Icon(Icons.Rounded.AttachFile, null); Text(" Escolher imagem ou PDF")
                    }
                    OutlinedButton(enabled = !busy && captureName == null, onClick = {
                        try {
                            check(captureFolder.isDirectory || captureFolder.mkdirs())
                            val file = File.createTempFile("capture-", ".jpg", captureFolder)
                            captureName = file.name
                            capture.launch(FileProvider.getUriForFile(context, authority, file))
                        } catch (_: Exception) {
                            captureName?.let { File(captureFolder, it).delete() }
                            captureName = null
                            vm.notify("Não foi possível abrir a câmera.")
                        }
                    }) { Icon(Icons.Rounded.PhotoCamera, null); Text(" Tirar foto") }
                }
            }
            message?.let { item { Text(it, style = MaterialTheme.typography.bodySmall) } }
            if (status != AttachmentStatus.IDLE && sync != null) item {
                Text(when (status) {
                    AttachmentStatus.RUNNING -> "Transferindo anexos…"
                    AttachmentStatus.OFFLINE -> "Rede indisponível. A fila foi preservada."
                    AttachmentStatus.UNSUPPORTED -> "Este servidor ainda não sincroniza anexos."
                    AttachmentStatus.PAUSED -> "Transferência pausada. Confira as permissões, os limites ou o servidor."
                    AttachmentStatus.IDLE -> ""
                }, style = MaterialTheme.typography.bodySmall)
                if (status != AttachmentStatus.RUNNING) TextButton(enabled = !busy, onClick = vm::retryAttachments) { Text("Tentar novamente") }
            }
            if (rows.isEmpty()) item { Text("Nenhum anexo neste lançamento.") }
            items(rows, key = { it.row.id }) { item ->
                val row = item.row
                ListItem(headlineContent = { Text(row.name) }, supportingContent = {
                    Text(when {
                        row.downloadRequested && !item.available -> "Download na fila"
                        !item.available -> "Baixar para abrir"
                        row.revision == null -> if (sync == null) "Original local" else "Envio pendente · original local"
                        else -> "Disponível offline"
                    })
                }, leadingContent = {
                    AttachmentThumbnail(item)
                }, trailingContent = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(enabled = !busy, onClick = {
                            vm.openAttachment(row) { file ->
                                val uri = FileProvider.getUriForFile(context, authority, file)
                                val intent = Intent(Intent.ACTION_VIEW).setDataAndType(uri, row.mime)
                                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                try { context.startActivity(intent) }
                                catch (_: ActivityNotFoundException) { vm.notify("Nenhum aplicativo disponível para abrir este formato.") }
                            }
                        }) { Icon(if (item.available) Icons.AutoMirrored.Rounded.OpenInNew else Icons.Rounded.Download,
                            if (item.available) "Abrir anexo" else "Baixar anexo") }
                        if (canDelete) IconButton(enabled = !busy, onClick = { remove = item }) {
                            Icon(Icons.Rounded.DeleteOutline, "Excluir anexo")
                        }
                    }
                })
            }
        }
    }
    remove?.let { item ->
        AlertDialog(onDismissRequest = { remove = null }, title = { Text("Excluir anexo?") },
            text = { Text(item.row.name) },
            confirmButton = { TextButton(onClick = { remove = null; vm.removeAttachment(item.row.id) }) { Text("Excluir") } },
            dismissButton = { TextButton(onClick = { remove = null }) { Text("Cancelar") } })
    }
}

@Composable private fun AttachmentThumbnail(item: VisibleAttachment) {
    val context = LocalContext.current
    val mime = item.row.mime
    val image by produceState<ImageBitmap?>(null, item.row.sha256, item.available) {
        value = if (!item.available || !mime.startsWith("image/")) null else withContext(Dispatchers.IO) {
            val file = attachmentFiles(context).objectFile(item.row.sha256)
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.path, bounds)
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 160) sample *= 2
            BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })?.asImageBitmap()
        }
    }
    val thumbnail = image
    if (thumbnail != null) Image(thumbnail, null, Modifier.size(42.dp), contentScale = ContentScale.Crop)
    else Icon(if (mime == "application/pdf") Icons.Rounded.PictureAsPdf else Icons.Rounded.Image, null, Modifier.size(34.dp))
}
