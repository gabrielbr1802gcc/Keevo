package app.keevo.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.keevo.KeevoViewModel
import app.keevo.sync.ACTIVE

@Composable internal fun SyncSettings(vm: KeevoViewModel) {
    val state by vm.sync.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    var host by remember { mutableStateOf("") }
    var invitation by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var mode by remember { mutableStateOf<String?>(null) }
    val current = state
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (current == null) {
            Text("Pareie com seu servidor usando um convite criado pelo administrador.")
            OutlinedTextField(host, { host = it.take(300) }, label = { Text("Endereço HTTPS") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(invitation, { invitation = it.take(80) }, label = { Text("Convite") }, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(name, { name = it.take(60) }, label = { Text("Nome do dispositivo") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            val enabled = !busy && host.isNotBlank() && invitation.isNotBlank() && name.isNotBlank()
            Button(onClick = { mode = "publish" }, enabled = enabled) { Text("Publicar em servidor vazio") }
            OutlinedButton(onClick = { mode = "join" }, enabled = enabled) { Text("Entrar em conjunto existente") }
        } else {
            Text(when (current.blocked) {
                "conflict" -> "Sincronização pausada por conflito. Seus dados locais foram preservados."
                "credentials" -> "Credencial indisponível ou revogada. Desvincule este aparelho para parear novamente."
                "tls" -> "O certificado do servidor não pôde ser validado. Confira a identidade e a confiança do certificado."
                "limit" -> "O lote excede o limite de sincronização. Seus dados permanecem no aparelho."
                "invalid" -> "O servidor recusou o lote. Seus dados permanecem no aparelho."
                "protocol" -> "O servidor e o aparelho precisam ser reconciliados antes de continuar."
                else -> if (current.mode == ACTIVE) "Aparelho pareado. A sincronização usa a conexão disponível." else "Primeira sincronização pendente."
            })
            if (current.blocked == null || current.blocked == "tls") Button(onClick = vm::syncNow, enabled = !busy) { Text("Sincronizar agora") }
            if (current.blocked == "conflict") OutlinedButton(onClick = { mode = "accept" }, enabled = !busy) { Text("Receber versão do servidor") }
            OutlinedButton(onClick = { mode = "detach" }, enabled = !busy) { Text("Desvincular e manter dados locais") }
        }
    }
    mode?.let { action ->
        AlertDialog(onDismissRequest = { mode = null }, title = { Text("Confirmar sincronização") }, text = {
            Text(when (action) {
                "publish" -> "Seus lançamentos e cadastros serão enviados ao servidor privado. Essa opção exige um conjunto vazio."
                "detach" -> "Este aparelho conserva os dados atuais e interrompe a sincronização. A credencial do servidor pode ser revogada pelo administrador."
                else -> "O aparelho receberá os dados compartilhados do servidor. Quando terminar, os dados locais anteriores estarão em Dados e privacidade, na recuperação de estado anterior."
            })
        }, confirmButton = { TextButton(onClick = {
            mode = null
            when (action) {
                "detach" -> vm.detachSync()
                "accept" -> vm.acceptSyncServer()
                else -> { vm.pairSync(host, invitation, name, action == "publish"); invitation = "" }
            }
        }) { Text("Confirmar") } }, dismissButton = { TextButton(onClick = { mode = null }) { Text("Cancelar") } })
    }
}
