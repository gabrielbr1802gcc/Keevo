package app.keevo.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.keevo.KeevoViewModel
import app.keevo.core.sync.DevicePermission
import app.keevo.core.sync.SyncPermissions
import app.keevo.sync.ACTIVE
import app.keevo.sync.ImportedCa
import app.keevo.sync.ServerTrust
import app.keevo.sync.SyncTransport

@Composable internal fun SyncSettings(vm: KeevoViewModel) {
    val state by vm.sync.collectAsStateWithLifecycle()
    val configured by vm.serverTrust.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val current = state
    var host by remember(configured) { mutableStateOf(configured?.endpoint.orEmpty()) }
    var caDer by remember(configured) { mutableStateOf(configured?.caDer) }
    var privateMode by remember(configured) { mutableStateOf(configured?.caDer != null) }
    var tested by remember(configured) { mutableStateOf<ServerTrust?>(null) }
    var invitation by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var action by remember { mutableStateOf<String?>(null) }
    var imported by remember { mutableStateOf<Pair<String, ImportedCa>?>(null) }
    var compared by remember { mutableStateOf(false) }
    val endpoint = remember(host) { runCatching { SyncTransport.validateEndpoint(host).toString() }.getOrNull() }
    val candidate = endpoint?.takeIf { !privateMode || caDer != null }?.let { ServerTrust(it, caDer.takeIf { privateMode }) }
    val ca = remember(caDer) { caDer?.let { runCatching { ServerTrust("", it).certificate() }.getOrNull() } }
    var importFor by remember { mutableStateOf<String?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        val origin = importFor
        if (uri != null && origin != null && endpoint == origin) vm.importSyncCa(uri) {
            compared = false
            imported = origin to it
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val paired = current != null
        OutlinedTextField(host, { next ->
            if (runCatching { SyncTransport.validateEndpoint(next).toString() }.getOrNull() != endpoint) {
                caDer = null
                tested = null
            }
            host = next.take(300)
        }, label = { Text("Endereço HTTPS") }, singleLine = true, enabled = !busy && !paired, modifier = Modifier.fillMaxWidth())
        if (paired) Text("Para mudar o endereço, desvincule este aparelho e pareie com o outro servidor.", style = MaterialTheme.typography.bodySmall)
        Choice("Tipo de confiança", privateMode, listOf(false to "Padrão do sistema", true to "CA privada"), { usePrivate ->
            if (!usePrivate && caDer != null) action = "remove"
            else { privateMode = usePrivate; tested = null }
        })
        if (privateMode) {
            OutlinedButton(enabled = !busy && endpoint != null, onClick = {
                importFor = endpoint
                picker.launch("*/*")
            }) { Text(if (caDer == null) "Importar certificado CA" else "Substituir certificado CA") }
            ca?.let {
                Text(it.name.take(240))
                Text("SHA-256: ${it.fingerprint}", style = MaterialTheme.typography.bodySmall)
                TextButton(enabled = !busy, onClick = { action = "remove" }) { Text("Remover CA privada") }
            }
            if (caDer != null && ca == null) Text("CA inválida ou expirada. Substitua o certificado.")
        }
        OutlinedButton(enabled = !busy && candidate != null && (!privateMode || ca != null), onClick = {
            val selected = candidate ?: return@OutlinedButton
            tested = null
            vm.testSyncTrust(selected) { tested = it }
        }) { Text("Testar conexão") }
        val validated = candidate != null && candidate == tested
        if (validated) Text("Identidade TLS validada.")
        if (current == null) {
            Text("Use um convite criado pelo administrador do servidor.")
            OutlinedTextField(invitation, { invitation = it.take(80) }, label = { Text("Convite") }, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(name, { name = it.take(60) }, label = { Text("Nome do dispositivo") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            val enabled = !busy && validated && invitation.isNotBlank() && name.isNotBlank()
            Button(onClick = { action = "publish" }, enabled = enabled) { Text("Publicar em servidor vazio") }
            OutlinedButton(onClick = { action = "join" }, enabled = enabled) { Text("Entrar em conjunto existente") }
        } else {
            if (candidate != configured && validated) Button(enabled = !busy, onClick = { action = "apply" }) { Text("Aplicar confiança testada") }
            Text(when (current.blocked) {
                "conflict" -> "Sincronização pausada por conflito. Seus dados locais foram preservados."
                "permissions" -> "Sincronização pausada por permissões. Seus dados e envios pendentes continuam no aparelho."
                "credentials" -> "Credencial indisponível ou revogada. Desvincule este aparelho para parear novamente."
                "tls" -> "O certificado do servidor não pôde ser validado. Confira o endereço e a confiança do certificado."
                "limit" -> "O lote excede o limite de sincronização. Seus dados permanecem no aparelho."
                "invalid" -> "O servidor recusou o lote. Seus dados permanecem no aparelho."
                "protocol" -> "O servidor e o aparelho precisam ser reconciliados antes de continuar."
                else -> if (current.mode == ACTIVE) "Aparelho pareado." else "Primeira sincronização pendente."
            })
            val granted = current.permissionsMask?.let(::SyncPermissions)
            val actions = mapOf(DevicePermission.READ to "ler", DevicePermission.CREATE to "criar",
                DevicePermission.UPDATE to "editar", DevicePermission.DELETE to "excluir")
            Text(granted?.let { permissions ->
                "Permissões do servidor · " + actions.filterKeys { it in permissions }.values.joinToString(", ").ifEmpty { "nenhuma" }
            } ?: "Permissões do servidor ainda não consultadas.", style = MaterialTheme.typography.bodySmall)
            if (granted != null && DevicePermission.READ !in granted) Text("A leitura é necessária para sincronizar no Android.")
            if (current.blocked in setOf(null, "tls", "permissions") && candidate == configured) {
                Button(onClick = vm::syncNow, enabled = !busy) { Text("Sincronizar agora") }
            }
            if (current.blocked == "conflict") OutlinedButton(onClick = { action = "accept" }, enabled = !busy) { Text("Receber versão do servidor") }
            OutlinedButton(onClick = { action = "detach" }, enabled = !busy) { Text("Desvincular e manter dados locais") }
        }
    }
    imported?.let { (origin, certificate) ->
        AlertDialog(onDismissRequest = { imported = null }, title = { Text("Confirmar certificado CA") }, text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(origin)
                Text(certificate.name.take(240))
                Text("SHA-256: ${certificate.fingerprint}")
                Text("Compare a impressão digital com a fornecida pelo administrador por um canal confiável.")
                Row { Checkbox(compared, { compared = it }); Text("A impressão digital é idêntica.", Modifier.padding(top = 12.dp)) }
            }
        }, confirmButton = { TextButton(enabled = compared && endpoint == origin && !busy, onClick = {
            caDer = certificate.encoded
            privateMode = true
            tested = null
            imported = null
            if (current == null) vm.saveSyncDraft(ServerTrust(origin, certificate.encoded))
        }) { Text("Confiar nesta CA") } }, dismissButton = { TextButton(onClick = { imported = null }) { Text("Cancelar") } })
    }
    action?.let { selectedAction ->
        AlertDialog(onDismissRequest = { action = null }, title = { Text("Confirmar configuração") }, text = {
            Text(when (selectedAction) {
                "publish" -> "Seus lançamentos e cadastros serão enviados ao servidor privado. Essa opção exige um conjunto vazio."
                "detach" -> "O aparelho mantém os dados locais e encerra o pareamento. O cursor e a fila de envio deste perfil serão descartados. O administrador pode revogar a credencial do lado do servidor."
                "remove" -> if (current == null) "Remover a CA importada e usar a confiança padrão do Android?" else "Preparar a troca para confiança padrão? A confiança atual continua ativa até você testar e aplicar a nova configuração."
                "apply" -> "O certificado será verificado novamente. O mesmo pareamento e as operações pendentes serão mantidos."
                else -> "O aparelho receberá os dados compartilhados. Os dados locais anteriores ficarão na recuperação de estado anterior."
            })
        }, confirmButton = { TextButton(enabled = !busy, onClick = {
            action = null
            when (selectedAction) {
                "detach" -> vm.detachSync()
                "accept" -> vm.acceptSyncServer()
                "remove" -> {
                    caDer = null; privateMode = false; tested = null
                    if (current == null) endpoint?.let { vm.saveSyncDraft(ServerTrust(it)) }
                }
                "apply" -> candidate?.takeIf { it == tested }?.let(vm::applySyncTrust)
                else -> candidate?.takeIf { it == tested }?.let {
                    vm.pairSync(it, invitation, name, selectedAction == "publish")
                    invitation = ""
                }
            }
        }) { Text("Confirmar") } }, dismissButton = { TextButton(onClick = { action = null }) { Text("Cancelar") } })
    }
}
