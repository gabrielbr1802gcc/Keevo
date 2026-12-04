package app.keevo.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.keevo.KeevoViewModel
import app.keevo.core.*
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class)
@Composable fun KeevoApp(vm: KeevoViewModel, ledger: Ledger?) {
    val message by vm.message.collectAsStateWithLifecycle()
    val pending by vm.pending.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val loadError by vm.loadError.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(message) { message?.let { snackbar.showSnackbar(it); vm.clearMessage() } }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(vm::readBackup) }
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { it?.let(vm::export) }
    var exportNotice by remember { mutableStateOf(false) }
    var editor by remember { mutableStateOf(false) }
    var editedId by rememberSaveable { mutableStateOf<String?>(null) }
    var filterOpen by remember { mutableStateOf(false) }
    var tab by rememberSaveable { mutableStateOf<String?>(null) }
    val selectedTab = tab ?: ledger?.preferences?.startScreen ?: "history"
    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = { TopAppBar(title = { Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Text("keevo", fontWeight = FontWeight.ExtraBold, style = MaterialTheme.typography.headlineMedium); Text("•", color = MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.headlineMedium) } }, actions = {
            if (ledger != null) {
                IconButton(onClick = { vm.update { it.copy(preferences = it.preferences.copy(hideAmounts = !it.preferences.hideAmounts)) } }) { Icon(if (ledger.preferences.hideAmounts) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility, "Mostrar ou ocultar valores") }
                if (selectedTab != "settings") IconButton(onClick = { filterOpen = true }) { Icon(Icons.Rounded.Tune, "Filtrar lançamentos") }
            }
        }) },
        bottomBar = { if (ledger != null) NavigationBar {
            listOf(Triple("history", "Histórico", Icons.Rounded.ReceiptLong), Triple("reports", "Relatórios", Icons.Rounded.BarChart), Triple("settings", "Ajustes", Icons.Rounded.Settings)).forEach { (key, title, icon) ->
                NavigationBarItem(selected = selectedTab == key, onClick = { tab = key }, icon = { Icon(icon, title) }, label = { Text(title) })
            }
        } },
        floatingActionButton = { if (ledger != null && selectedTab != "settings") ExtendedFloatingActionButton(onClick = { editedId = null; editor = true }, icon = { Icon(Icons.Rounded.Add, null) }, text = { Text("Lançamento") }) }
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (ledger == null) {
                if (loadError) Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Heading("Seus dados foram preservados", "Não conseguimos abrir o banco. Tente novamente ou escolha um backup JSON.")
                    Button(onClick = vm::load) { Text("Tentar novamente") }
                    OutlinedButton(onClick = { importer.launch(arrayOf("application/json", "text/*", "application/octet-stream")) }) { Text("Restaurar JSON") }
                } else Box(Modifier.padding(40.dp)) { CircularProgressIndicator() }
            } else when (selectedTab) {
                "reports" -> ReportsScreen(ledger, { filterOpen = true }, { vm.update(transform = it) })
                "settings" -> SettingsScreen(ledger, vm, { exportNotice = true }, { importer.launch(arrayOf("application/json", "text/*", "application/octet-stream")) })
                else -> HistoryScreen(ledger, { id -> editedId = id; editor = true }, { editedId = null; editor = true }, { filterOpen = true }, { space -> vm.update { it.copy(filters = it.filters.copy(space = space, categoryIds = emptySet(), vehicleIds = emptySet())) } })
            }
        }
    }
    if (ledger != null && editor) ExpenseEditor(ledger, editedId?.let { id -> ledger.expenses.find { it.id == id } }, { editor = false }, { expense, merchant -> vm.saveExpense(expense, merchant) { editor = false } }, { id -> vm.deleteExpense(id) { editor = false } }, onPayment = { payment -> vm.update { it.copy(payments = it.payments + payment) } }, onVehicle = { vehicle -> vm.update { it.copy(vehicles = it.vehicles + vehicle) } })
    if (ledger != null && filterOpen) FilterEditor(ledger, { filterOpen = false }) { filters -> vm.update { it.copy(filters = filters) }; filterOpen = false }
    if (exportNotice) AlertDialog(onDismissRequest = { exportNotice = false }, title = { Text("Seu backup é pessoal") }, text = { Text("O JSON inclui seus gastos, pagamentos e locais registrados. Ele não é criptografado. Salve em um local de sua confiança.") }, confirmButton = { TextButton(onClick = { exportNotice = false; exporter.launch("Keevo-${LocalDate.now()}.json") }) { Text("Escolher onde salvar") } }, dismissButton = { TextButton(onClick = { exportNotice = false }) { Text("Cancelar") } })
    pending?.let { candidate -> AlertDialog(onDismissRequest = vm::cancelRestore, title = { Text("Substituir os dados atuais?") }, text = { Text("Este backup contém ${candidate.expenses.size} lançamentos, ${candidate.payments.size} pagamentos e ${candidate.vehicles.size} veículos.\n\nA restauração substitui todos os dados e ajustes. Uma cópia anterior ficará neste dispositivo para recuperação.") }, confirmButton = { TextButton(enabled = !busy, onClick = vm::confirmRestore) { Text("Restaurar backup") } }, dismissButton = { TextButton(onClick = vm::cancelRestore) { Text("Cancelar") } }) }
}
