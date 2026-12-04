package app.keevo.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import app.keevo.KeevoViewModel
import app.keevo.core.*

@Composable fun SettingsScreen(ledger: Ledger, vm: KeevoViewModel, onExport: () -> Unit, onImport: () -> Unit, onDrivvo: () -> Unit = {}) {
    val p = ledger.preferences
    var section by remember { mutableStateOf("") }
    var paymentOpen by remember { mutableStateOf(false) }
    var editingPayment by remember { mutableStateOf<PaymentMethod?>(null) }
    var vehicleOpen by remember { mutableStateOf(false) }
    var editingVehicle by remember { mutableStateOf<Vehicle?>(null) }
    var categoryOpen by remember { mutableStateOf(false) }
    var editingCategory by remember { mutableStateOf<Category?>(null) }
    var editingMerchant by remember { mutableStateOf<Merchant?>(null) }
    fun prefs(change: (Preferences) -> Preferences) { vm.update { it.copy(preferences = change(it.preferences)) } }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(20.dp, 8.dp, 20.dp, 30.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Heading("Do seu jeito", "Seus dados ficam neste dispositivo.") }
        item { Heading("Aparência e início") }
        item { Choice("Tema", p.theme, listOf("dark" to "Escuro", "light" to "Claro", "system" to "Usar o sistema"), { theme -> prefs { it.copy(theme = theme) } }) }
        item { Choice("Tela ao abrir", p.startScreen, listOf("history" to "Histórico", "reports" to "Relatórios"), { value -> prefs { it.copy(startScreen = value) } }) }
        item { Choice("Espaço padrão", p.defaultSpace, Space.entries.map { it to it.label() }, { space -> vm.update { it.copy(preferences = it.preferences.copy(defaultSpace = space), filters = it.filters.copy(space = space, categoryIds = emptySet(), vehicleIds = emptySet())) } }) }
        item { Toggle("Ocultar valores", p.hideAmounts, { v -> prefs { it.copy(hideAmounts = v) } }) }
        item { Heading("Histórico") }
        item { Toggle("Mais recentes primeiro", p.newestFirst, { v -> prefs { it.copy(newestFirst = v) } }) }
        item { Toggle("Exibir estabelecimento", p.showMerchant, { v -> prefs { it.copy(showMerchant = v) } }) }
        item { Toggle("Exibir forma de pagamento", p.showPayment, { v -> prefs { it.copy(showPayment = v) } }) }
        item { Toggle("Exibir horário", p.showTime, { v -> prefs { it.copy(showTime = v) } }) }
        item { HorizontalDivider() }
        item { Heading("Cadastros", "Arquivar impede novos usos e preserva lançamentos antigos.") }
        item { Choice("Gerenciar", section, listOf("" to "Selecione um cadastro", "payments" to "Pagamentos", "categories" to "Categorias", "vehicles" to "Veículos", "merchants" to "Estabelecimentos"), { section = it }) }
        when (section) {
            "payments" -> {
                item { FilledTonalButton(onClick = { editingPayment = null; paymentOpen = true }) { Text("Novo pagamento") } }
                items(ledger.payments, key = { "pay-${it.id}" }) { payment -> ManagementRow(payment.label, payment.archived, { editingPayment = payment; paymentOpen = true }, { vm.update { l -> l.copy(payments = l.payments.map { if (it.id == payment.id) it.copy(archived = !it.archived, updatedAt = now()) else it }) } }, payment) }
            }
            "categories" -> {
                item { FilledTonalButton(onClick = { editingCategory = null; categoryOpen = true }) { Text("Nova categoria") } }
                items(ledger.categories, key = { "cat-${it.id}" }) { category -> ManagementRow("${category.space.label()} · ${category.group} · ${category.name}", category.archived, { editingCategory = category; categoryOpen = true }, { vm.update { l -> l.copy(categories = l.categories.map { if (it.id == category.id) it.copy(archived = !it.archived, updatedAt = now()) else it }) } }) }
            }
            "vehicles" -> {
                item { FilledTonalButton(onClick = { editingVehicle = null; vehicleOpen = true }) { Text("Novo veículo") } }
                items(ledger.vehicles, key = { "car-${it.id}" }) { vehicle -> ManagementRow(vehicle.name, vehicle.archived, { editingVehicle = vehicle; vehicleOpen = true }, { vm.update { l -> l.copy(vehicles = l.vehicles.map { if (it.id == vehicle.id) it.copy(archived = !it.archived, updatedAt = now()) else it }) } }) }
            }
            "merchants" -> {
                item { Text("Os estabelecimentos aparecem ao salvar compras. Renomeie mantendo o histórico agrupado.", style = MaterialTheme.typography.bodySmall) }
                items(ledger.merchants, key = { "merchant-${it.id}" }) { merchant -> OutlinedButton(onClick = { editingMerchant = merchant }, modifier = Modifier.fillMaxWidth()) { Text(merchant.name, Modifier.weight(1f)); Icon(Icons.Rounded.Edit, "Renomear estabelecimento") } }
            }
        }
        item { HorizontalDivider() }
        item { Heading("Trazer do Drivvo", "Importe o CSV de um veículo, confira as colunas e a prévia antes de salvar.") }
        item { OutlinedButton(onClick = onDrivvo, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Rounded.DirectionsCar, null); Text(" Importar CSV do Drivvo") } }
        item { Heading("Backup e recuperação", "Atualizações preservam os dados. O JSON serve como cópia extra e permite trocar de instalação.") }
        item { Button(onClick = onExport, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Rounded.FileUpload, null); Text(" Exportar backup JSON") } }
        item { OutlinedButton(onClick = onImport, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Rounded.FileDownload, null); Text(" Restaurar backup JSON") } }
        item { TextButton(onClick = vm::previewRecovery) { Text("Recuperar dados anteriores à última restauração") } }
        item { Text("O backup inclui locais registrados e não é criptografado. O backup automático do Android está desativado. Exporte antes de desinstalar ou trocar de aparelho.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        item { HorizontalDivider() }
        item { Heading("Keevo", "Versão ${app.keevo.BuildConfig.VERSION_NAME} · GPL-3.0-only") }
        item { Text("Feito para cuidar dos gastos da casa e do carro. Sem anúncios, sem conta e sem permissão de internet. Localização só quando você pedir.\n\nExportação CSV, parcelas, receitas e sincronização ficam para versões futuras.", style = MaterialTheme.typography.bodyMedium) }
    }
    if (paymentOpen) PaymentEditor(editingPayment, { paymentOpen = false }) { saved -> vm.update("Pagamento salvo.") { it.copy(payments = it.payments.filterNot { p -> p.id == saved.id } + saved) }; paymentOpen = false }
    if (vehicleOpen) NameEditor(if (editingVehicle == null) "Novo veículo" else "Editar veículo", editingVehicle?.name ?: "", { vehicleOpen = false }) { name -> val vehicle = editingVehicle?.copy(name = name, updatedAt = now()) ?: Vehicle(name = name); vm.update("Veículo salvo.") { it.copy(vehicles = it.vehicles.filterNot { v -> v.id == vehicle.id } + vehicle) }; vehicleOpen = false }
    if (categoryOpen) CategoryEditor(editingCategory, { categoryOpen = false }) { category -> vm.update("Categoria salva.") { it.copy(categories = it.categories.filterNot { c -> c.id == category.id } + category) }; categoryOpen = false }
    editingMerchant?.let { merchant -> NameEditor("Renomear estabelecimento", merchant.name, { editingMerchant = null }) { name -> vm.update("Estabelecimento atualizado.") { l -> require(l.merchants.none { it.id != merchant.id && it.name.equals(name, true) }) { "Já existe um estabelecimento com esse nome." }; l.copy(merchants = l.merchants.map { if (it.id == merchant.id) it.copy(name = name, updatedAt = now()) else it }) }; editingMerchant = null } }
}

@Composable private fun ManagementRow(name: String, archived: Boolean, onEdit: () -> Unit, onArchive: () -> Unit, payment: PaymentMethod? = null) {
    Card(Modifier.fillMaxWidth()) { Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (payment != null) PaymentDot(payment)
        Column(Modifier.weight(1f)) { Text(name); if (archived) Text("Arquivado", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall) }
        IconButton(onClick = onEdit) { Icon(Icons.Rounded.Edit, "Editar $name") }
        IconButton(onClick = onArchive) { Icon(if (archived) Icons.Rounded.Unarchive else Icons.Rounded.Archive, if (archived) "Reativar $name" else "Arquivar $name") }
    } }
}
@Composable fun NameEditor(title: String, initial: String, onClose: () -> Unit, onSave: (String) -> Unit) {
    var name by remember { mutableStateOf(initial) }
    AlertDialog(onDismissRequest = onClose, title = { Text(title) }, text = { TextEntry(name, { name = it.take(120) }, "Nome") }, confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = { onSave(name.trim()) }) { Text("Salvar") } }, dismissButton = { TextButton(onClick = onClose) { Text("Cancelar") } })
}
@Composable fun PaymentEditor(existing: PaymentMethod?, onClose: () -> Unit, onSave: (PaymentMethod) -> Unit) {
    var type by remember { mutableStateOf(existing?.type ?: PaymentType.CARD) }
    var name by remember { mutableStateOf(existing?.name ?: "") }
    var lastFour by remember { mutableStateOf(existing?.lastFour ?: "") }
    var color by remember { mutableStateOf(existing?.color?.toString(16)?.takeLast(6)?.uppercase() ?: "B8B2FF") }
    var error by remember { mutableStateOf("") }
    AlertDialog(onDismissRequest = onClose, title = { Text(if (existing == null) "Novo pagamento" else "Editar pagamento") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Choice("Tipo", type, listOf(PaymentType.CARD to "Cartão", PaymentType.PIX to "Pix", PaymentType.CASH to "Dinheiro", PaymentType.UNKNOWN to "Não informado"), { type = it })
            TextEntry(name, { name = it.take(120) }, "Apelido")
            if (type == PaymentType.CARD) OutlinedTextField(lastFour, { lastFour = it.filter(Char::isDigit).take(4) }, label = { Text("Somente os 4 últimos dígitos") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true, modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { listOf("B8B2FF", "6ED7B5", "87CEEB", "FFBD80", "FF8FA3").forEach { hex -> Box(Modifier.size(36.dp).background(Color(0xFF000000 or hex.toLong(16)), CircleShape).border(if (color == hex) 3.dp else 0.dp, MaterialTheme.colorScheme.onSurface, CircleShape).clickable { color = hex }) } }
            TextEntry(color, { color = it.removePrefix("#").take(6).uppercase() }, "Cor hexadecimal", supporting = "Ex.: B8B2FF")
            if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
        }
    }, confirmButton = { TextButton(onClick = {
        if (name.isBlank() || !color.matches(Regex("[0-9A-Fa-f]{6}")) || (type == PaymentType.CARD && !lastFour.matches(Regex("[0-9]{4}")))) error = "Preencha o apelido, a cor e os 4 dígitos do cartão."
        else onSave(PaymentMethod(id = existing?.id ?: newId(), type = type, name = name.trim(), color = 0xFF000000 or color.toLong(16), lastFour = if (type == PaymentType.CARD) lastFour else "", archived = existing?.archived ?: false))
    }) { Text("Salvar") } }, dismissButton = { TextButton(onClick = onClose) { Text("Cancelar") } })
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
