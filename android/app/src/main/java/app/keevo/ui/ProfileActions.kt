package app.keevo.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.keevo.KeevoViewModel
import app.keevo.sync.PortableProfile
import app.keevo.sync.ServerTrust

@Composable internal fun ProfileActions(
    vm: KeevoViewModel, configured: ServerTrust?, paired: Boolean, busy: Boolean,
    resetForm: (ServerTrust) -> Unit
) {
    var pending by remember { mutableStateOf<PortableProfile?>(null) }
    var checked by remember { mutableStateOf(false) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null && configured != null) vm.exportProfile(uri, configured)
    }
    val load = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.previewProfile(uri) { checked = false; pending = it }
    }
    if (configured != null) TextButton(enabled = !busy, onClick = { save.launch("keevo-perfil.json") }) {
        Text("Exportar perfil de conexão")
    }
    if (!paired) TextButton(enabled = !busy, onClick = { load.launch(arrayOf("*/*")) }) {
        Text("Importar perfil de conexão")
    }
    if (configured != null) Text("O arquivo contém o endereço, a CA pública (se houver) e preferências locais. Guarde-o em local privado.",
        style = MaterialTheme.typography.bodySmall)
    pending?.takeUnless { paired }?.let { profile ->
        val fingerprint = remember(profile) { profile.trust().certificate()?.fingerprint }
        AlertDialog(onDismissRequest = { pending = null }, title = { Text("Conferir perfil de conexão") },
            text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(profile.origin)
                Text(fingerprint?.let { "CA · SHA-256 $it" } ?: "Confiança padrão do Android")
                Text("Download no Wi-Fi " + if (profile.wifiDownloads) "ativado" else "desativado")
                Text(if (profile.keepOffline) "Manter visualizações offline" else "Visualizar com cache temporário")
                Text("Confira os dados por um canal confiável. Depois, teste a conexão e use um novo convite.")
                Toggle(if (fingerprint != null) "Conferi o endereço e a impressão digital" else "Conferi o endereço", checked, { checked = it })
            } },
            confirmButton = { TextButton(enabled = checked && !busy, onClick = {
                vm.importProfile(profile) { trust -> pending = null; resetForm(trust) }
            }) { Text("Importar") } },
            dismissButton = { TextButton(onClick = { pending = null }) { Text("Cancelar") } })
    }
}
