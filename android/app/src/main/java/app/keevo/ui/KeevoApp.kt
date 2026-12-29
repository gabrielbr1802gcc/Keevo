package app.keevo.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.BackHandler
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.keevo.KeevoViewModel
import app.keevo.attachment.Downloads
import app.keevo.attachment.permitsDownload
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.keevo.core.*
import app.keevo.core.sync.DevicePermission
import app.keevo.core.sync.SyncPermissions
import java.time.LocalDate

private enum class BackupExport { FINANCIAL, COMPLETE }
internal const val RESTORE_PAIRED_WARNING = "Desvincule a sincronização antes de restaurar um backup."

@OptIn(ExperimentalMaterial3Api::class)
@Composable fun KeevoApp(vm: KeevoViewModel, ledger: Ledger?, openReminders: Boolean = false) {
    val message by vm.message.collectAsStateWithLifecycle()
    val drivvoJson by vm.drivvoJson.collectAsStateWithLifecycle()
    val csv by vm.csv.collectAsStateWithLifecycle()
    val pending by vm.pending.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val loadError by vm.loadError.collectAsStateWithLifecycle()
    val sync by vm.sync.collectAsStateWithLifecycle()
    if (sync?.permitsDownload() == true) {
        val owner = LocalLifecycleOwner.current
        val application = vm.getApplication<android.app.Application>()
        LaunchedEffect(owner, sync?.deviceId) {
            owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { Downloads.resumeOnNetwork(application) }
        }
    }
    val access = sync?.editPermissions() ?: SyncPermissions.ALL
    val canCreate = DevicePermission.CREATE in access
    val canUpdate = DevicePermission.UPDATE in access
    val canDelete = DevicePermission.DELETE in access
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(message) { message?.let { snackbar.showSnackbar(it); vm.clearMessage() } }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(vm::readBackup) }
    val archiveImporter = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(vm::readArchive) }
    val openJson: () -> Unit = { importer.launch(arrayOf("application/json", "text/*", "application/octet-stream")) }
    val openArchive: () -> Unit = { archiveImporter.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")) }
    val csvPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(vm::readDrivvo) }
    val jsonPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { if (it.isNotEmpty()) vm.readDrivvoJson(it) }
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { it?.let(vm::export) }
    val archiveExporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { it?.let(vm::exportArchive) }
    var exportNotice by remember { mutableStateOf<BackupExport?>(null) }
    var managementPage by rememberSaveable { mutableStateOf<String?>(null) }
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    val searchFocus = remember { FocusRequester() }
    var hub by rememberSaveable { mutableStateOf(false) }
    var selectedKind by rememberSaveable { mutableStateOf(EntryKind.HOME) }
    var editedReminderId by rememberSaveable { mutableStateOf<String?>(null) }
    var reminderEditor by rememberSaveable { mutableStateOf(false) }
    var scopeMenu by remember { mutableStateOf(false) }
    var editor by rememberSaveable { mutableStateOf(false) }
    var editedId by rememberSaveable { mutableStateOf<String?>(null) }
    var attachmentExpense by rememberSaveable { mutableStateOf<String?>(null) }
    var filterOpen by remember { mutableStateOf(false) }
    var previousTab by rememberSaveable { mutableStateOf("history") }
    var tab by rememberSaveable { mutableStateOf<String?>(if (openReminders) "reminders" else null) }
    val tabStates = rememberSaveableStateHolder()
    val selectedTab = tab ?: ledger?.preferences?.startScreen ?: "history"
    LaunchedEffect(searching, selectedTab) { if (searching && selectedTab == "history") searchFocus.requestFocus() }
    BackHandler(enabled = searching && selectedTab == "history") { searching = false; query = "" }
    LaunchedEffect(openReminders, ledger != null) {
        if (openReminders && ledger != null) vm.update { it.copy(filters = Filters(space = null)) }
    }
    if (selectedTab == "settings" && ledger != null) Box(Modifier.fillMaxSize()) {
        SettingsScreen(ledger, vm, { exportNotice = BackupExport.FINANCIAL }, openJson, { csvPicker.launch(arrayOf("text/*", "application/csv", "application/vnd.ms-excel", "application/octet-stream")) }, { jsonPicker.launch(arrayOf("application/json", "text/*", "application/octet-stream")) }, onExit = { tab = previousTab }, onExportArchive = { exportNotice = BackupExport.COMPLETE }, onImportArchive = openArchive)
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding())
    }
    else Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = { if (selectedTab != "settings") TopAppBar(
            title = {
                if (searching && selectedTab == "history") TextField(query, { query = it.take(200) }, modifier = Modifier.fillMaxWidth().focusRequester(searchFocus), placeholder = { Text("Pesquisar histórico") }, singleLine = true, trailingIcon = { IconButton(onClick = { query = ""; searching = false }) { Icon(Icons.Rounded.Close, "Limpar e fechar pesquisa") } })
                else Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (ledger != null && ledger.filters.space == Space.CAR && selectedTab != "reports") VehicleHeader(ledger, { managementPage = "vehicles" }, Modifier.weight(1f))
                    else Text("Keevo", Modifier.weight(1f), fontWeight = FontWeight.ExtraBold, style = MaterialTheme.typography.titleLarge)
                if (selectedTab != "reports") Box {
                    TextButton(onClick = { scopeMenu = true }, enabled = ledger != null) {
                        Text(ledger?.filters?.space?.label() ?: if (ledger == null) "Keevo" else "Visão conjunta", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                        Icon(Icons.Rounded.ExpandMore, "Alterar entre Carro e Despesas", Modifier.size(20.dp))
                    }
                    DropdownMenu(scopeMenu, { scopeMenu = false }) {
                        listOf(Space.CAR, Space.HOME).forEach { space -> DropdownMenuItem(text = { Text(space.label()) }, leadingIcon = { Icon(if (space == Space.CAR) Icons.Rounded.DirectionsCar else Icons.Rounded.AccountBalanceWallet, null) }, onClick = { scopeMenu = false; vm.update { it.copy(filters = Filters(space = space, vehicleIds = if (space == Space.CAR) it.preferences.selectedVehicleId?.let { setOf(it) } ?: emptySet() else emptySet()), preferences = it.preferences.copy(defaultSpace = space)) } }) }
                    }
                }
                }
            },
            navigationIcon = { if (searching && selectedTab == "history") IconButton(onClick = { searching = false; query = "" }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Fechar pesquisa") } },
            actions = {
                if (ledger != null && selectedTab == "history" && !searching) IconButton(onClick = { searching = true }) { Icon(Icons.Rounded.Search, "Pesquisar histórico") }
            }, colors = TopAppBarDefaults.centerAlignedTopAppBarColors(containerColor = MaterialTheme.colorScheme.background)
        ) },
        bottomBar = { if (ledger != null) KeevoBottomBar(selectedTab, { if (it == "settings") previousTab = selectedTab; tab = it }, { hub = true }, canCreate) }
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 20.dp).clip(CircleShape), color = MaterialTheme.colorScheme.secondary)
            if (sync?.blocked == "permissions") Text("Sincronização pausada por permissões. Dados locais preservados.",
                Modifier.padding(horizontal = 20.dp, vertical = 6.dp), style = MaterialTheme.typography.bodySmall)
            if (ledger == null) {
                if (loadError) Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Heading("Seus dados foram preservados", "Não conseguimos abrir o banco. Tente novamente ou escolha um backup.")
                    Button(onClick = vm::load) { Text("Tentar novamente") }
                    if (sync != null) Text(RESTORE_PAIRED_WARNING)
                    OutlinedButton(onClick = openArchive, enabled = !busy && sync == null) { Text("Restaurar backup completo") }
                    OutlinedButton(onClick = openJson, enabled = !busy && sync == null) { Text("Restaurar JSON financeiro") }
                } else Box(Modifier.padding(40.dp)) { CircularProgressIndicator() }
            } else tabStates.SaveableStateProvider(selectedTab) { when (selectedTab) {
                "reports" -> ReportsScreen(ledger, { filterOpen = true }, { vm.update(transform = it) })
                "reminders" -> ReminderScreen(ledger, { editedReminderId = null; reminderEditor = true }, { vm.update(transform = it) }, { reminder -> editedReminderId = reminder.id; reminderEditor = true }, canCreate, canUpdate)
                "settings" -> SettingsScreen(ledger, vm, { exportNotice = BackupExport.FINANCIAL }, openJson, { csvPicker.launch(arrayOf("text/*", "application/csv", "application/vnd.ms-excel", "application/octet-stream")) }, { jsonPicker.launch(arrayOf("application/json", "text/*", "application/octet-stream")) }, onExportArchive = { exportNotice = BackupExport.COMPLETE }, onImportArchive = openArchive)
                else -> HistoryScreen(ledger, { id -> editedId = id; editor = true }, { hub = true }.takeIf { canCreate }, { filterOpen = true }, { space -> vm.update { it.copy(filters = it.filters.copy(space = space, categoryIds = emptySet(), vehicleIds = emptySet())) } }, onManageVehicles = { managementPage = "vehicles" }, query = query)
            } }
        }
    }
    if (ledger != null && hub && canCreate) EntryHub(ledger.filters.space, { hub = false }, { kind -> selectedKind = kind; editedId = null; hub = false; editor = true }, { hub = false; editedReminderId = null; reminderEditor = true })
    if (ledger != null && reminderEditor) ReminderEditor(ledger, { reminderEditor = false }, { reminder -> vm.saveReminder(reminder) { reminderEditor = false; tab = "reminders" } }, existing = editedReminderId?.let { id -> ledger.reminders.find { it.id == id } }, onManageVehicles = { managementPage = "vehicles" }, saving = busy, saveMessage = message, canSave = if (editedReminderId == null) canCreate else canUpdate)
    if (ledger != null && csv != null) DrivvoImportScreen(ledger, csv!!, busy, vm::cancelCsv, vm::importCsv) { managementPage = "vehicles" }
    if (ledger != null && editor) {
        val draftId = rememberSaveable { newId() }
        var removedAttachments by rememberSaveable { mutableStateOf(emptyList<String>()) }
        val draftAttachments by vm.draftAttachments.collectAsStateWithLifecycle()
        val files = draftAttachments.filter { it.expenseId == draftId }
        val canSaveExpense = if (editedId == null) canCreate else canUpdate
        fun closeEditor() {
            vm.discardExpenseDraft(draftId)
            editor = false
        }
        ExpenseEditor(
            ledger, editedId?.let { id -> ledger.expenses.find { it.id == id } }, ::closeEditor,
            onSave = { expense, merchant -> vm.saveExpense(expense, merchant, draftId, removedAttachments.toSet()) { editor = false } },
            onDelete = { id -> vm.deleteExpense(id, ::closeEditor) },
            onPayment = { payment -> vm.update { it.copy(payments = it.payments + payment) } },
            onManage = { managementPage = it }, initialKind = selectedKind, saving = busy, saveMessage = message,
            onMerchant = vm::saveMerchant, canSave = canSaveExpense, canDelete = canDelete,
            canCreateRelated = canCreate, onAttachments = { attachmentExpense = editedId },
            draftExpenseId = draftId, hasAttachmentChanges = files.isNotEmpty() || removedAttachments.isNotEmpty()
        ) {
            ExpenseAttachmentOptions(
                vm, draftId, editedId, files, removedAttachments,
                removeSaved = { removedAttachments = removedAttachments + it },
                canAdd = canSaveExpense && canCreate, canRemove = canSaveExpense && canDelete, enabled = !busy
            )
        }
    }
    attachmentExpense?.let { id -> AttachmentScreen(vm, id, canCreate, canDelete) { attachmentExpense = null } }
    if (ledger != null && drivvoJson != null) DrivvoJsonImportScreen(ledger, drivvoJson!!, busy, vm::cancelDrivvoJson, vm::importDrivvoJson) { managementPage = "vehicles" }
    if (ledger != null && managementPage != null) Dialog(onDismissRequest = { managementPage = null }, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        SettingsScreen(ledger, vm, { exportNotice = BackupExport.FINANCIAL }, openJson, { csvPicker.launch(arrayOf("text/*", "application/octet-stream")) }, { jsonPicker.launch(arrayOf("application/json", "text/*", "application/octet-stream")) }, initialPage = managementPage!!, onExit = { managementPage = null }, onExportArchive = { exportNotice = BackupExport.COMPLETE }, onImportArchive = openArchive)
    }
    if (ledger != null && filterOpen) FilterEditor(ledger, { filterOpen = false }) { filters -> vm.update { it.copy(filters = filters) }; filterOpen = false }
    exportNotice?.let { format ->
        val complete = format == BackupExport.COMPLETE
        AlertDialog(onDismissRequest = { exportNotice = null }, title = { Text("Seu backup é pessoal") }, text = {
            Text(if (complete) "O ZIP inclui o histórico e os anexos. O arquivo não é criptografado. Salve em um local de sua confiança."
                else "O JSON inclui seu histórico financeiro, sem os anexos. O arquivo não é criptografado. Salve em um local de sua confiança.")
        }, confirmButton = { TextButton(onClick = {
            exportNotice = null
            if (complete) archiveExporter.launch("Keevo-${LocalDate.now()}.keevo.zip")
            else exporter.launch("Keevo-${LocalDate.now()}.json")
        }) { Text("Escolher onde salvar") } }, dismissButton = {
            TextButton(onClick = { exportNotice = null }) { Text("Cancelar") }
        })
    }
    pending?.let { candidate ->
        val attachmentCount = candidate.attachmentCount
        val preview = candidate.ledger
        AlertDialog(onDismissRequest = { if (!busy) vm.cancelRestore() }, title = { Text("Substituir os dados atuais?") }, text = {
            val summary = "${preview.expenses.size} lançamentos, ${preview.payments.size} pagamentos e ${preview.vehicles.size} veículos"
            val impact = if (attachmentCount != null)
                "O backup contém $summary e $attachmentCount anexos. O histórico e os vínculos dos anexos serão substituídos. Uma cópia anterior ficará neste aparelho."
                else "O backup contém $summary. Ele substitui o histórico financeiro e preserva os arquivos locais de anexos. Uma cópia anterior ficará neste aparelho."
            Text(if (sync == null) impact else "$impact\n\n$RESTORE_PAIRED_WARNING")
        }, confirmButton = { TextButton(enabled = !busy && sync == null, onClick = vm::confirmRestore) { Text("Restaurar backup") } },
            dismissButton = { TextButton(enabled = !busy, onClick = vm::cancelRestore) { Text("Cancelar") } })
    }
}

@Composable private fun KeevoBottomBar(selected: String, onTab: (String) -> Unit, onAdd: () -> Unit, canCreate: Boolean) {
    val compact = LocalDensity.current.fontScale > 1.3f || androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp < 360
    Surface(Modifier.navigationBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp).fillMaxWidth(), shape = RoundedCornerShape(30.dp), color = MaterialTheme.colorScheme.surface, tonalElevation = 4.dp, shadowElevation = 10.dp) {
        Row(Modifier.heightIn(min = 76.dp).padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            listOf("history", "reports", "add", "reminders", "settings").forEach { key ->
                val title = when (key) { "history" -> "Histórico"; "reports" -> "Relatórios"; "reminders" -> "Lembretes"; "settings" -> "Ajustes"; else -> "Adicionar" }
                val icon = when (key) { "history" -> Icons.Rounded.ReceiptLong; "reports" -> Icons.Rounded.BarChart; "reminders" -> Icons.Rounded.NotificationsNone; "settings" -> Icons.Rounded.Settings; else -> Icons.Rounded.Add }
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    if (key == "add") Surface(onClick = onAdd, enabled = canCreate, modifier = Modifier.size(56.dp).semantics { contentDescription = "Adicionar lançamento" }, shape = CircleShape, color = if (canCreate) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant, shadowElevation = 5.dp) { Box(contentAlignment = Alignment.Center) { Icon(icon, null, Modifier.size(36.dp), tint = if (canCreate) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant) } }
                    else Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).clickable(role = Role.Tab, onClick = { onTab(key) }).padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Icon(icon, title, Modifier.size(24.dp), tint = if (selected == key) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                        if (!compact) Text(title, style = MaterialTheme.typography.labelSmall, color = if (selected == key) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                    }
                }
            }
        }
    }
}
