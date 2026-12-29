package app.keevo.ui

import androidx.compose.foundation.*
import androidx.activity.compose.BackHandler
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import app.keevo.KeevoViewModel
import app.keevo.core.*
import app.keevo.core.sync.DevicePermission
import app.keevo.core.sync.SyncPermissions
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@OptIn(ExperimentalMaterial3Api::class)
@Composable fun SettingsScreen(ledger: Ledger, vm: KeevoViewModel, onExport: () -> Unit, onImport: () -> Unit, onDrivvo: () -> Unit = {}, onDrivvoJson: () -> Unit = {}, initialPage: String = "", onExit: (() -> Unit)? = null, onExportArchive: () -> Unit = {}, onImportArchive: () -> Unit = {}) {
    var page by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(initialPage) }
    LaunchedEffect(initialPage) { if (initialPage.isNotEmpty()) page = initialPage }
    var vehicleForm by remember { mutableStateOf(false) }; var vehicle by remember { mutableStateOf<Vehicle?>(null) }
    var driverForm by remember { mutableStateOf(false) }; var driver by remember { mutableStateOf<Driver?>(null) }
    var fuelForm by remember { mutableStateOf(false) }; var fuel by remember { mutableStateOf<Fuel?>(null) }
    var merchantForm by remember { mutableStateOf(false) }; var merchant by remember { mutableStateOf<Merchant?>(null) }
    var paymentForm by remember { mutableStateOf(false) }; var payment by remember { mutableStateOf<PaymentMethod?>(null) }
    var categoryForm by remember { mutableStateOf(false) }; var category by remember { mutableStateOf<Category?>(null) }
    var namedForm by remember { mutableStateOf(false) }; var namedId by remember { mutableStateOf<String?>(null) }; var namedValue by remember { mutableStateOf("") }
    val titles = mapOf("general" to "Preferências gerais", "vehicles" to "Veículos", "drivers" to "Motoristas", "fuels" to "Combustíveis", "stations" to "Postos", "merchants" to "Locais e estabelecimentos", "services" to "Tipos de serviço", "payments" to "Formas de pagamento", "categories" to "Categorias e despesas", "data" to "Dados e privacidade", "reminders" to "Lembretes", "about" to "Sobre", "attachments" to "Anexos", "sync" to "Sincronização privada")
    val sync by vm.sync.collectAsStateWithLifecycle()
    val showSyncDiagnostic by vm.showSyncDiagnostic.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val access = sync?.editPermissions() ?: SyncPermissions.ALL
    val canCreate = DevicePermission.CREATE in access
    val canUpdate = DevicePermission.UPDATE in access
    fun maySave(existing: String?): Boolean = (if (existing == null) canCreate else canUpdate).also {
        if (!it) vm.notify("As permissões deste aparelho foram alteradas. Consulte o operador do servidor.")
    }
    val merchantAssociations = remember(ledger) { MerchantCatalog.associations(ledger) }
    val merchantSections = remember(ledger) { MerchantCatalog.sections(ledger) }
    val settingsScroll = rememberLazyListState()
    val pageScroll = if (page == "sync") rememberLazyListState() else settingsScroll
    fun prefs(transform: (Preferences) -> Preferences) { vm.update { it.copy(preferences = transform(it.preferences)) } }
    fun back() { if (initialPage.isNotEmpty() && onExit != null) onExit() else page = "" }
    BackHandler(enabled = page.isNotEmpty() || onExit != null) { if (page.isEmpty()) onExit?.invoke() else back() }
    Scaffold(modifier = Modifier.fillMaxSize(), topBar = { TopAppBar(title = { Text(titles[page] ?: "Configurações") }, navigationIcon = {
        if (page.isNotEmpty() || onExit != null) IconButton(onClick = { if (page.isEmpty()) onExit?.invoke() else back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Voltar") }
    }, actions = {
        if (page == "sync") SyncDiagnosticMenu(showSyncDiagnostic, vm::setShowSyncDiagnostic)
    }) }) { padding ->
        LazyColumn(Modifier.padding(padding).consumeWindowInsets(padding).imePadding().fillMaxSize(), state = pageScroll, contentPadding = PaddingValues(20.dp, 8.dp, 20.dp, 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (page.isEmpty()) {
                val groups = listOf("Geral" to listOf("general"), "Gestão automotiva" to listOf("vehicles", "drivers", "fuels", "stations", "merchants", "services"), "Gestão financeira" to listOf("payments", "categories"), "Seus dados" to listOf("data", "sync", "attachments", "reminders", "about"))
                groups.forEach { (title, pages) ->
                    item { Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 12.dp)) }
                    items(pages) { key -> ListItem(headlineContent = { Text(titles.getValue(key)) }, trailingContent = { Icon(Icons.Rounded.ChevronRight, null) }, modifier = Modifier.clickable { page = key }) }
                }
            }
            when (page) {
                "general" -> {
                    item { Choice("Tema", ledger.preferences.theme, listOf("dark" to "Escuro", "light" to "Claro", "system" to "Sistema"), { v -> prefs { it.copy(theme = v) } }) }
                    item { Choice("Tela inicial", ledger.preferences.startScreen, listOf("history" to "Histórico", "reports" to "Relatórios"), { v -> prefs { it.copy(startScreen = v) } }) }
                    item { Toggle("Ocultar valores", ledger.preferences.hideAmounts, { v -> prefs { it.copy(hideAmounts = v) } }) }
                    item { Toggle("Mais recentes primeiro", ledger.preferences.newestFirst, { v -> prefs { it.copy(newestFirst = v) } }) }
                    item { Toggle("Exibir estabelecimento", ledger.preferences.showMerchant, { v -> prefs { it.copy(showMerchant = v) } }) }
                    item { Toggle("Exibir pagamento", ledger.preferences.showPayment, { v -> prefs { it.copy(showPayment = v) } }) }
                    item { Toggle("Exibir motorista", ledger.preferences.showDriver, { v -> prefs { it.copy(showDriver = v) } }) }
                    item { Toggle("Exibir horário", ledger.preferences.showTime, { v -> prefs { it.copy(showTime = v) } }) }
                    item { Text("Moeda: BRL · Formato brasileiro. Unidade de distância configurada por veículo.", style = MaterialTheme.typography.bodySmall) }
                }
                "vehicles" -> {
                    item { Button(enabled = canCreate, onClick = { vehicle = null; vehicleForm = true }) { Text("Novo veículo") } }
                    items(ledger.vehicles, key = { it.id }) { v ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = ledger.preferences.selectedVehicleId == v.id, enabled = !v.archived, onClick = { vm.selectVehicle(v.id) }, modifier = Modifier.semantics { contentDescription = "Ativar veículo ${v.name}" })
                            Box(Modifier.weight(1f)) { ManagementRow(v.name + if (ledger.preferences.selectedVehicleId == v.id) " · ativo" else "", v.archived, { vehicle = v; vehicleForm = true }, { vm.update { Automotive.archiveVehicle(it, v.id, !v.archived) } }, canEdit = canUpdate) }
                        }
                    }
                }
                "drivers" -> {
                    item { Button(enabled = canCreate, onClick = { driver = null; driverForm = true }) { Text("Novo motorista") } }
                    item { Choice("Motorista padrão", ledger.preferences.defaultDriverId ?: "", listOf("" to "Nenhum") + ledger.drivers.filter { !it.archived }.map { it.id to it.name }, { id -> prefs { it.copy(defaultDriverId = id.takeIf(String::isNotBlank)) } }) }
                    items(ledger.drivers, key = { it.id }) { d -> ManagementRow(d.name, d.archived, { driver = d; driverForm = true }, { vm.update { l -> l.copy(drivers = l.drivers.map { if (it.id == d.id) it.copy(archived = !it.archived) else it }, preferences = if (l.preferences.defaultDriverId == d.id && !d.archived) l.preferences.copy(defaultDriverId = null) else l.preferences) } }, canEdit = canUpdate) }
                }
                "fuels" -> {
                    item { Button(enabled = canCreate, onClick = { fuel = null; fuelForm = true }) { Text("Novo combustível") } }
                    items(ledger.fuels, key = { it.id }) { f -> ManagementRow("${f.name} · ${f.unit.symbol}", f.archived, { fuel = f; fuelForm = true }, { vm.update { l -> l.copy(fuels = l.fuels.map { if (it.id == f.id) it.copy(archived = !it.archived) else it }) } }, canEdit = canUpdate) }
                }
                "stations", "merchants" -> {
                    item { Button(enabled = canCreate, onClick = { merchant = null; merchantForm = true }) { Text(if (page == "stations") "Novo posto" else "Novo estabelecimento") } }
                    if (page == "stations") {
                        items(ledger.merchants.filter { MerchantCatalog.isStation(it, merchantAssociations) }, key = { "station-${it.id}" }) { m -> ManagementRow(m.name + m.address.takeIf(String::isNotBlank)?.let { " · $it" }.orEmpty(), m.archived, { merchant = m; merchantForm = true }, { vm.update { l -> l.copy(merchants = l.merchants.map { if (it.id == m.id) it.copy(archived = !it.archived) else it }) } }, canEdit = canUpdate) }
                    } else merchantSections.forEach { section ->
                        item(key = "section-${section.key}") { Text(section.title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        items(section.merchants, key = { "${section.key}-${it.id}" }) { m -> ManagementRow(m.name + m.address.takeIf(String::isNotBlank)?.let { " · $it" }.orEmpty(), m.archived, { merchant = m; merchantForm = true }, { vm.update { l -> l.copy(merchants = l.merchants.map { if (it.id == m.id) it.copy(archived = !it.archived) else it }) } }, canEdit = canUpdate) }
                    }
                }
                "services" -> {
                    item { Button(enabled = canCreate, onClick = { namedId = null; namedValue = ""; namedForm = true }) { Text("Novo tipo de serviço") } }
                    items(ledger.serviceTypes, key = { it.id }) { t -> ManagementRow(t.name, t.archived, { namedId = t.id; namedValue = t.name; namedForm = true }, { vm.update { l -> l.copy(serviceTypes = l.serviceTypes.map { if (it.id == t.id) it.copy(archived = !it.archived) else it }) } }, canEdit = canUpdate) }
                }
                "payments" -> {
                    item { Button(enabled = canCreate, onClick = { payment = null; paymentForm = true }) { Text("Novo pagamento") } }
                    items(ledger.payments, key = { it.id }) { p -> ManagementRow(p.label, p.archived, { payment = p; paymentForm = true }, { vm.update { l -> l.copy(payments = l.payments.map { if (it.id == p.id) it.copy(archived = !it.archived) else it }) } }, p, canUpdate) }
                }
                "categories" -> {
                    item { Button(enabled = canCreate, onClick = { category = null; categoryForm = true }) { Text("Nova categoria") } }
                    items(ledger.categories, key = { it.id }) { c -> ManagementRow("${c.space.label()} · ${c.name}", c.archived, { category = c; categoryForm = true }, { vm.update { l -> l.copy(categories = l.categories.map { if (it.id == c.id) it.copy(archived = !it.archived) else it }) } }, canEdit = canUpdate) }
                }
                "attachments" -> item { AttachmentSettings(vm) }
                "sync" -> {
                    item("sync-form") { SyncSettings(vm) }
                    if (showSyncDiagnostic) item("sync-diagnostic") { SyncDiagnosticPanel(vm) }
                }
                "data" -> {
                    val canRestore = !busy && sync == null
                    if (busy) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                    if (sync != null) item { Text(RESTORE_PAIRED_WARNING, style = MaterialTheme.typography.bodySmall) }
                    item { Button(enabled = !busy, onClick = onExportArchive, modifier = Modifier.fillMaxWidth()) { Text("Exportar backup completo") } }
                    item { OutlinedButton(enabled = canRestore, onClick = onImportArchive, modifier = Modifier.fillMaxWidth()) { Text("Restaurar backup completo") } }
                    item { Text("O backup completo inclui os anexos. Baixe os originais remotos antes de exportar.", style = MaterialTheme.typography.bodySmall) }
                    item { OutlinedButton(enabled = !busy, onClick = onExport, modifier = Modifier.fillMaxWidth()) { Text("Exportar JSON financeiro") } }
                    item { OutlinedButton(enabled = canRestore, onClick = onImport, modifier = Modifier.fillMaxWidth()) { Text("Restaurar JSON financeiro") } }
                    item { Text("O JSON tradicional não inclui os anexos.", style = MaterialTheme.typography.bodySmall) }
                    item { OutlinedButton(enabled = canCreate, onClick = onDrivvo, modifier = Modifier.fillMaxWidth()) { Text("Importar CSV do Drivvo") } }
                    item { OutlinedButton(enabled = canCreate, onClick = onDrivvoJson, modifier = Modifier.fillMaxWidth()) { Text("Importar JSON do Drivvo") } }
                    item { TextButton(enabled = canRestore, onClick = vm::previewRecovery) { Text("Recuperar estado anterior à restauração") } }
                    item { Text("Arquivos são processados neste aparelho. A sincronização é opcional e não há telemetria. Backups não são criptografados pelo Keevo. Exportação CSV ainda não disponível.", style = MaterialTheme.typography.bodySmall) }
                }
                "reminders" -> {
                    item { Text("Avisos opcionais são ativados na aba Lembretes. A antecedência não projeta o hodômetro.") }
                    item { var days by remember(ledger.preferences.reminderLeadDays) { mutableStateOf(ledger.preferences.reminderLeadDays.toString()) }; TextEntry(days, { days = it.filter(Char::isDigit).take(4) }, "Antecedência (dias)"); TextButton(onClick = { days.toIntOrNull()?.takeIf { it in 0..3650 }?.let { value -> prefs { it.copy(reminderLeadDays = value) } } }) { Text("Salvar antecedência por dias") } }
                    item { var distance by remember(ledger.preferences.reminderLeadDistance) { mutableStateOf(ledger.preferences.reminderLeadDistance) }; DecimalEntry(distance, { distance = it }, "Antecedência de distância (unidade do veículo)"); TextButton(onClick = { if (runCatching { distance.replace(',', '.').toBigDecimal() >= java.math.BigDecimal.ZERO }.getOrDefault(false)) prefs { it.copy(reminderLeadDistance = distance.replace(',', '.')) } }) { Text("Salvar antecedência por distância") } }
                }
                "about" -> { item { Text("Keevo ${app.keevo.BuildConfig.VERSION_NAME} · GPL-3.0-only") }; item { Text("github.com/gabrielbr1802gcc/Keevo") }; item { Text("Despesas pessoais e manutenção, offline e sem anúncios.") } }
            }
        }
    }
    if (vehicleForm) VehicleEditor(ledger, vehicle, { vehicleForm = false }) { saved -> if (!maySave(vehicle?.id)) return@VehicleEditor; vm.saveVehicle(saved); vehicleForm = false }
    if (driverForm) DriverEditor(driver, { driverForm = false }) { saved -> if (!maySave(driver?.id)) return@DriverEditor; vm.update { it.copy(drivers = it.drivers.filterNot { d -> d.id == saved.id } + saved) }; driverForm = false }
    if (fuelForm) FuelEditor(fuel, { fuelForm = false }) { saved -> if (!maySave(fuel?.id)) return@FuelEditor; vm.update { it.copy(fuels = it.fuels.filterNot { f -> f.id == saved.id } + saved) }; fuelForm = false }
    if (merchantForm) MerchantEditor(merchant, if (page == "stations") MerchantKind.STATION else MerchantKind.GENERAL, { merchantForm = false }, initialSectors = merchant?.let { merchantAssociations[it.id] }.orEmpty() + if (page == "stations") setOf(EntryKind.FUEL) else emptySet()) { saved -> if (!maySave(merchant?.id)) return@MerchantEditor; vm.update { it.copy(merchants = it.merchants.filterNot { m -> m.id == saved.id } + saved) }; merchantForm = false }
    if (paymentForm) PaymentEditor(payment, { paymentForm = false }) { saved -> if (!maySave(payment?.id)) return@PaymentEditor; vm.update { it.copy(payments = it.payments.filterNot { p -> p.id == saved.id } + saved) }; paymentForm = false }
    if (categoryForm) CategoryEditor(category, { categoryForm = false }) { saved -> if (!maySave(category?.id)) return@CategoryEditor; vm.update { it.copy(categories = it.categories.filterNot { c -> c.id == saved.id } + saved) }; categoryForm = false }
    if (namedForm) NameEditor("Tipo de serviço", namedValue, { namedForm = false }) { name ->
        if (!maySave(namedId)) return@NameEditor
        vm.update { l -> val existing = l.serviceTypes.find { it.id == namedId }; l.copy(serviceTypes = l.serviceTypes.filterNot { it.id == namedId } + (existing?.copy(name = name) ?: ServiceType(name = name))) }; namedForm = false
    }
}

@Composable private fun ManagementRow(name: String, archived: Boolean, onEdit: () -> Unit, onArchive: () -> Unit, payment: PaymentMethod? = null, canEdit: Boolean = true) {
    Card(Modifier.fillMaxWidth()) { Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (payment != null) PaymentDot(payment)
        Column(Modifier.weight(1f)) { Text(name); if (archived) Text("Arquivado", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall) }
        IconButton(enabled = canEdit, onClick = onEdit) { Icon(Icons.Rounded.Edit, "Editar $name") }
        IconButton(enabled = canEdit, onClick = onArchive) { Icon(if (archived) Icons.Rounded.Unarchive else Icons.Rounded.Archive, if (archived) "Reativar $name" else "Arquivar $name") }
    } }
}
@Composable fun NameEditor(title: String, initial: String, onClose: () -> Unit, onSave: (String) -> Unit) {
    var name by remember { mutableStateOf(initial) }
    AlertDialog(onDismissRequest = onClose, title = { Text(title) }, text = { TextEntry(name, { name = it.take(120) }, "Nome") }, confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = { onSave(name.trim()) }) { Text("Salvar") } }, dismissButton = { TextButton(onClick = onClose) { Text("Cancelar") } })
}
@Composable fun PaymentEditor(existing: PaymentMethod?, onClose: () -> Unit, onSave: (PaymentMethod) -> Unit) {
    var type by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(existing?.type ?: PaymentType.CARD) }
    var name by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(existing?.name.orEmpty()) }
    var lastFour by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(existing?.lastFour.orEmpty()) }
    var color by androidx.compose.runtime.saveable.rememberSaveable { mutableLongStateOf(existing?.color ?: 0xFFB8B2FFL) }
    var colorDialog by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var submitted by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val submit: () -> Unit = {
        if (!submitted) {
            if (name.isBlank() || (type == PaymentType.CARD && !lastFour.matches(Regex("[0-9]{4}")))) {
                error = "Preencha o apelido e os 4 dígitos do cartão."
            } else {
                submitted = true
                onSave((existing ?: PaymentMethod(type = type, name = name.trim())).copy(type = type, name = name.trim(), color = color, lastFour = if (type == PaymentType.CARD) lastFour else "", updatedAt = now()))
            }
        }
    }
    FullPage(if (existing == null) "Novo pagamento" else "Editar pagamento", onClose, actions = {
        IconButton(enabled = !submitted, onClick = submit) { Icon(Icons.Rounded.Check, "Salvar") }
    }) { padding ->
        Column(Modifier.padding(padding).consumeWindowInsets(padding).imePadding().fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            CompactPicker("Tipo", when (type) { PaymentType.CARD -> "Cartão"; PaymentType.PIX -> "Pix"; PaymentType.CASH -> "Dinheiro"; PaymentType.UNKNOWN -> "Não informado" }, Icons.Rounded.Payment, listOf(PaymentType.CARD to "Cartão", PaymentType.PIX to "Pix", PaymentType.CASH to "Dinheiro", PaymentType.UNKNOWN to "Não informado").map { it.first.name to it.second }, { type = PaymentType.valueOf(it) })
            TextEntry(name, { name = it.take(120) }, "Apelido")
            if (type == PaymentType.CARD) OutlinedTextField(lastFour, { lastFour = it.filter(Char::isDigit).take(4) }, label = { Text("Somente os 4 últimos dígitos") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedButton(onClick = { colorDialog = true }, modifier = Modifier.fillMaxWidth()) {
                Box(Modifier.size(24.dp).background(Color(color), CircleShape).border(1.dp, MaterialTheme.colorScheme.outline, CircleShape))
                Spacer(Modifier.width(10.dp)); Text("Escolher cor")
            }
            if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
        }
    }
    if (colorDialog) PaymentColorPicker(color, { colorDialog = false }) { chosen -> color = chosen; colorDialog = false }
}
@Composable private fun CategoryEditor(existing: Category?, onClose: () -> Unit, onSave: (Category) -> Unit) {
    var name by remember { mutableStateOf(existing?.name ?: "") }
    var space by remember { mutableStateOf(existing?.space ?: Space.HOME) }
    var group by remember { mutableStateOf(existing?.group ?: "Contas da casa") }
    AlertDialog(onDismissRequest = onClose, title = { Text(if (existing == null) "Nova categoria" else "Editar categoria") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (existing == null) {
                Choice("Espaço", space, Space.entries.map { it to it.label() }, { space = it; group = if (it == Space.CAR) "Carro" else "Contas da casa" })
                if (space == Space.HOME) Choice("Grupo", group, listOf("Contas da casa" to "Contas da casa", "Alimentação" to "Alimentação", "Outras" to "Outras"), { group = it })
            } else Text("${space.label()} · $group")
            TextEntry(name, { name = it.take(120) }, "Nome")
        }
    }, confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = { onSave(Category(id = existing?.id ?: newId(), space = space, group = group, name = name.trim(), archived = existing?.archived ?: false)) }) { Text("Salvar") } }, dismissButton = { TextButton(onClick = onClose) { Text("Cancelar") } })
}
