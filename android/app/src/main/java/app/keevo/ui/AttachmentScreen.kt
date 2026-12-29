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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.keevo.KeevoViewModel
import app.keevo.attachment.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.launch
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

internal data class AttachmentPicker(val choose: () -> Unit, val photo: () -> Unit, val capturing: Boolean)

@Composable internal fun rememberAttachmentPicker(
    onSelected: (Uri, File?) -> Unit, onError: (String) -> Unit
): AttachmentPicker {
    val context = LocalContext.current
    val authority = "${context.packageName}.attachments"
    val captureFolder = remember(context) { File(context.cacheDir, "attachment-capture") }
    var captureName by rememberSaveable { mutableStateOf<String?>(null) }
    val choose = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { onSelected(it, null) }
    }
    val capture = rememberLauncherForActivityResult(CaptureAttachment) { success ->
        val file = captureName?.let { File(captureFolder, it) }
        captureName = null
        if (file != null) {
            if (success && file.length() > 0) {
                try { onSelected(FileProvider.getUriForFile(context, authority, file), file) }
                catch (_: Exception) {
                    file.delete()
                    onError("Não foi possível ler a foto.")
                }
            } else {
                file.delete()
                if (success) onError("A câmera não entregou uma foto.")
            }
        }
    }
    return AttachmentPicker(
        choose = {
            try { choose.launch(arrayOf("image/*", "application/pdf")) }
            catch (_: ActivityNotFoundException) { onError("Nenhum seletor de arquivos disponível.") }
        },
        photo = {
            try {
                check(captureFolder.isDirectory || captureFolder.mkdirs())
                val file = File.createTempFile("capture-", ".jpg", captureFolder)
                captureName = file.name
                capture.launch(FileProvider.getUriForFile(context, authority, file))
            } catch (_: Exception) {
                captureName?.let { File(captureFolder, it).delete() }
                captureName = null
                onError("Não foi possível abrir a câmera.")
            }
        },
        capturing = captureName != null
    )
}

internal fun openAttachmentFile(context: Context, file: File, mime: String, onError: (String) -> Unit) {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.attachments", file)
    val intent = Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    try { context.startActivity(intent) }
    catch (_: ActivityNotFoundException) { onError("Nenhum aplicativo disponível para abrir este formato.") }
}

@Composable internal fun AttachmentScreen(
    vm: KeevoViewModel, expenseId: String, canAdd: Boolean, canDelete: Boolean, close: () -> Unit
) {
    val changed by vm.attachmentChanges.collectAsStateWithLifecycle()
    val status by vm.attachmentStatus.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val sync by vm.sync.collectAsStateWithLifecycle()
    var rows by remember(expenseId) { mutableStateOf<List<VisibleAttachment>>(emptyList()) }
    var remove by remember { mutableStateOf<VisibleAttachment?>(null) }
    LaunchedEffect(expenseId, changed, sync?.datasetId) {
        try { rows = vm.attachmentsFor(expenseId) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { vm.notify("Não foi possível carregar os anexos.") }
    }
    val picker = rememberAttachmentPicker({ uri, camera -> vm.addAttachment(expenseId, uri, camera) }, vm::notify)

    FullPage("Anexos", close) { padding ->
        LazyColumn(Modifier.padding(padding).fillMaxSize(), contentPadding = PaddingValues(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (canAdd) item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(onClick = picker.choose, enabled = !busy) {
                        Icon(Icons.Rounded.AttachFile, null); Text(" Escolher imagem ou PDF")
                    }
                    OutlinedButton(onClick = picker.photo, enabled = !busy && !picker.capturing) {
                        Icon(Icons.Rounded.PhotoCamera, null); Text(" Tirar foto")
                    }
                }
            }
            message?.let { item { Text(it, style = MaterialTheme.typography.bodySmall) } }
            if (rows.isEmpty()) item { Text("Nenhum anexo neste lançamento.") }
            items(rows, key = { it.row.id }) { item ->
                AttachmentCard(vm, item, busy, status, sync?.permitsDownload() == true, canDelete) { remove = item }
            }
            if (status in listOf(AttachmentStatus.UNSUPPORTED, AttachmentStatus.PAUSED) && sync != null) item {
                Text(if (status == AttachmentStatus.UNSUPPORTED) "Este servidor ainda não sincroniza anexos."
                    else "Transferência pausada. Confira as permissões, os limites ou o servidor.",
                    style = MaterialTheme.typography.bodySmall)
                TextButton(enabled = !busy, onClick = vm::retryAttachments) { Text("Tentar novamente") }
            }
        }
    }
    remove?.let { item ->
        AlertDialog(onDismissRequest = { remove = null }, title = { Text("Excluir vínculo do anexo?") },
            text = { Text(item.row.name + "\nA exclusão será sincronizada com os outros aparelhos pareados.") },
            confirmButton = { TextButton(onClick = { remove = null; vm.removeAttachment(item.row.id) }) { Text("Excluir") } },
            dismissButton = { TextButton(onClick = { remove = null }) { Text("Cancelar") } })
    }
}

@Composable internal fun rememberOpenAttachment(vm: KeevoViewModel, row: AttachmentRow): () -> Unit {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    var opening by remember(row.id) { mutableStateOf(false) }
    return {
        if (!opening) {
            opening = true
            vm.requestAttachment(row, offline = false) { file ->
                opening = false
                if (file != null) scope.launch {
                    if (owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                        openAttachmentFile(context, file, row.mime, vm::notify)
                    }
                }
            }
        }
    }
}

@Composable internal fun transferState(hash: String): Transfer? {
    val progress = Downloads.progress.collectAsStateWithLifecycle()
    return remember(hash, progress) { derivedStateOf { progress.value[hash] } }.value
}

internal fun attachmentLabel(item: VisibleAttachment, transfer: Transfer?, paired: Boolean, status: AttachmentStatus): String {
    val row = item.row
    return when {
        transfer?.state == TransferState.DOWNLOADING -> transfer.percent?.let { "Baixando · $it%" } ?: "Baixando…"
        item.available && item.temporary -> "Cache temporário"
        item.available && row.revision == null && paired -> "Envio pendente · disponível offline"
        item.available -> "Disponível offline"
        transfer?.state == TransferState.FAILED -> "Falha no download · tente novamente"
        !paired -> "Para baixar, confira a conexão e a permissão de leitura"
        transfer?.state == TransferState.WAITING || (row.downloadRequested && status == AttachmentStatus.OFFLINE) -> "Aguardando conexão para baixar"
        row.downloadRequested || transfer?.state == TransferState.QUEUED -> "Na fila"
        row.revision == 1 -> "Disponível no servidor"
        else -> "Original indisponível"
    }
}

@Composable internal fun AttachmentCard(
    vm: KeevoViewModel, item: VisibleAttachment, busy: Boolean, status: AttachmentStatus,
    paired: Boolean, canDelete: Boolean, remove: () -> Unit
) {
    val row = item.row
    val transfer = transferState(row.sha256)
    val scope = rememberCoroutineScope()
    var release by remember { mutableStateOf<ReleaseCandidate?>(null) }
    val open = rememberOpenAttachment(vm, row)
    val offline = item.available && !item.temporary
    val downloading = transfer?.state == TransferState.DOWNLOADING
    val failed = transfer?.state == TransferState.FAILED
    val label = attachmentLabel(item, transfer, paired, status)
    Card(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            AttachmentThumbnail(item)
            Column(Modifier.weight(1f)) {
                Text(row.name, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(label, style = MaterialTheme.typography.bodySmall)
                if (downloading) {
                    val percent = transfer?.percent
                    if (percent == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                    else LinearProgressIndicator(progress = { percent / 100f }, modifier = Modifier.fillMaxWidth())
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = open, enabled = !busy && (item.available || paired)) {
                Icon(Icons.AutoMirrored.Rounded.OpenInNew, null)
                Spacer(Modifier.width(4.dp))
                Text("Visualizar")
            }
            Spacer(Modifier.weight(1f))
            if (!offline) IconButton(enabled = !busy && (item.available || (paired && row.revision == 1)), onClick = {
                vm.requestAttachment(row, offline = true)
            }) { Icon(if (failed) Icons.Rounded.Refresh else Icons.Rounded.Download,
                if (failed) "Tentar baixar novamente" else "Baixar para uso offline") }
            else if (paired && row.revision == 1) IconButton(enabled = !busy, onClick = {
                scope.launch {
                    try { release = vm.attachmentUsage().candidates.singleOrNull { it.row.id == row.id } }
                    catch (e: CancellationException) { throw e }
                    catch (_: Exception) { release = null }
                    if (release == null) vm.notify("Cópia protegida por outro vínculo, recuperação ou pendência.")
                }
            }) { Icon(Icons.Rounded.FileDownloadDone, "Liberar cópia offline") }
            if (canDelete) IconButton(enabled = !busy, onClick = remove) {
                Icon(Icons.Rounded.DeleteOutline, "Excluir vínculo do anexo")
            }
        }
    }
    release?.let { ReleaseDialog(vm, listOf(it)) { release = null } }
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
