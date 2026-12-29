package app.keevo.ui

import android.text.format.Formatter
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.keevo.KeevoViewModel
import app.keevo.attachment.*
import kotlinx.coroutines.CancellationException

@Composable internal fun AttachmentSettings(vm: KeevoViewModel) {
    val wifi by vm.wifiAttachmentDownloads.collectAsStateWithLifecycle()
    val keep by vm.keepViews.collectAsStateWithLifecycle()
    val version by vm.attachmentChanges.collectAsStateWithLifecycle()
    val session by vm.sync.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var usage by remember { mutableStateOf<AttachmentUsage?>(null) }
    var confirmation by remember { mutableStateOf<List<ReleaseCandidate>?>(null) }
    var error by remember { mutableStateOf(false) }
    LaunchedEffect(version, session) {
        try { usage = vm.attachmentUsage(); error = false }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { error = true }
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Toggle("Baixar anexos automaticamente no Wi-Fi", wifi, vm::setWifiAttachmentDownloads)
        Toggle("Manter arquivos visualizados offline", keep, vm::keepViewedOffline)
        if (!keep) Text("Visualizações novas usam cache temporário.", style = MaterialTheme.typography.bodySmall)
        if (error) Text("Não foi possível consultar o armazenamento.")
        else usage?.let { info ->
            Text("Anexos no aparelho · " + Formatter.formatShortFileSize(context, info.occupied))
            for (temporary in listOf(true, false)) {
                val bytes = info.bytes(temporary)
                val label = if (temporary) "Limpar cache temporário" else "Liberar cópias offline"
                OutlinedButton(enabled = !busy && bytes > 0, onClick = {
                    confirmation = info.candidates.filter { it.temporary == temporary }
                }) { Text("$label · " + Formatter.formatShortFileSize(context, bytes)) }
            }
            Text("Somente cópias verificadas no servidor podem ser removidas. Arquivos compartilhados, pendentes e de recuperação ficam protegidos.",
                style = MaterialTheme.typography.bodySmall)
        } ?: LinearProgressIndicator(Modifier.fillMaxWidth())
    }
    confirmation?.let { selected -> ReleaseDialog(vm, selected) { confirmation = null } }
}

@Composable internal fun ReleaseDialog(vm: KeevoViewModel, selected: List<ReleaseCandidate>, dismiss: () -> Unit) {
    val size = Formatter.formatShortFileSize(LocalContext.current, selected.sumOf { it.row.size })
    AlertDialog(onDismissRequest = dismiss, title = { Text("Liberar até $size?") },
        text = { Text("A verificação lê até $size pela rede do servidor. Os vínculos ficam no lançamento. Para usar offline de novo, baixe o arquivo manualmente.") },
        confirmButton = { TextButton(onClick = { dismiss(); vm.releaseAttachments(selected) }) { Text("Verificar e liberar") } },
        dismissButton = { TextButton(onClick = dismiss) { Text("Cancelar") } })
}
