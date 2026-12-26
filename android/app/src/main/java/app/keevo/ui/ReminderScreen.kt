package app.keevo.ui

import android.Manifest
import android.app.DatePickerDialog
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.keevo.core.*
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter

@Composable fun ReminderScreen(ledger: Ledger, onNew: () -> Unit, update: ((Ledger) -> Ledger) -> Unit, onEdit: (Reminder) -> Unit = {}, canCreate: Boolean = true, canUpdate: Boolean = true) {
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> update { it.copy(preferences = it.preferences.copy(notificationsEnabled = granted)) } }
    val vehicleIds = Automotive.effectiveFilters(ledger).vehicleIds
    val rows = ledger.reminders.filter { !it.completed && (ledger.filters.space == null || it.space == ledger.filters.space) && (it.space != Space.CAR || ledger.filters.space == null || it.vehicleId in vehicleIds) }.sortedWith(compareByDescending<Reminder> { Reminders.isDue(ledger, it) }.thenBy { it.dueDate ?: "9999" })
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item { Heading("Para lembrar depois", "Sem pressa, sem preencher mais formulários.") }
        item { Toggle("Avisos no celular", ledger.preferences.notificationsEnabled, { enabled -> if (enabled && Build.VERSION.SDK_INT >= 33) permission.launch(Manifest.permission.POST_NOTIFICATIONS) else update { it.copy(preferences = it.preferences.copy(notificationsEnabled = enabled)) } }, "Uma conferência diária, sem horário exato. Cada vencimento avisa uma única vez.") }
        item { Text("Quilometragem usa o último hodômetro que você registrou. O Keevo não acompanha seus trajetos.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        item { FilledTonalButton(onClick = onNew, enabled = canCreate, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Rounded.Add, null); Text(" Novo lembrete") } }
        if (rows.isEmpty()) item { EmptyState("Tudo em dia", "Adicione um lembrete por data ou quilometragem.") }
        items(rows, key = { it.id }) { reminder ->
            Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Icon(Icons.Rounded.NotificationsNone, null, tint = if (Reminders.isDue(ledger, reminder)) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary); Text(reminder.title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f)); IconButton(enabled = canUpdate, onClick = { onEdit(reminder) }) { Icon(Icons.Rounded.Edit, "Editar lembrete") } }
                Text(ledger.vehicles.find { it.id == reminder.vehicleId }?.name ?: "Despesas", style = MaterialTheme.typography.bodySmall)
                Text(listOfNotNull(reminder.dueDate?.let { LocalDate.parse(it).format(DateTimeFormatter.ofPattern("dd/MM/yyyy")) }, reminder.dueOdometer?.let { "$it ${reminder.distanceUnit.symbol}" }).joinToString(" · ") + if (Reminders.isDue(ledger, reminder)) " · Venceu" else "", color = MaterialTheme.colorScheme.onSurfaceVariant)
                reminder.repeatDays?.let { Text("A cada $it dias", style = MaterialTheme.typography.bodySmall) }
                Row {
                    TextButton(enabled = canUpdate, onClick = { update { l -> l.copy(reminders = l.reminders.map { if (it.id != reminder.id) it else if (it.repeatDays != null) it.copy(dueDate = LocalDate.now().plusDays(it.repeatDays!!.toLong()).toString()) else it.copy(completed = true) }) } }) { Text(if (reminder.repeatDays != null) "Lembrar em ${reminder.repeatDays} dias" else "Concluir") }
                    TextButton(enabled = canUpdate, onClick = { update { l -> l.copy(reminders = l.reminders.map { if (it.id == reminder.id) it.copy(completed = true) else it }) } }) { Text("Desativar") }
                }
            } }
        }
        if (ledger.reminders.any { it.completed }) item { TextButton(enabled = canUpdate, onClick = { update { l -> l.copy(reminders = l.reminders.map { if (it.completed) it.copy(completed = false, dueDate = it.repeatDays?.let { days -> LocalDate.now().plusDays(days.toLong()).toString() } ?: it.dueDate) else it }) } }) { Text("Reativar todos os lembretes desativados") } }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable fun ReminderEditor(ledger: Ledger, onClose: () -> Unit, onSave: (Reminder) -> Unit, existing: Reminder? = null, onManageVehicles: () -> Unit = {}, saving: Boolean = false, saveMessage: String? = null, canSave: Boolean = true) {
    val context = LocalContext.current
    var title by rememberSaveable { mutableStateOf(existing?.title ?: "") }
    var space by rememberSaveable { mutableStateOf(existing?.space ?: ledger.filters.space ?: Space.CAR) }
    var vehicle by rememberSaveable { mutableStateOf(existing?.vehicleId ?: ledger.preferences.selectedVehicleId ?: ledger.vehicles.firstOrNull { !it.archived }?.id ?: "") }
    var date by rememberSaveable { mutableStateOf(existing?.dueDate ?: if (existing == null) LocalDate.now().plusDays(30).toString() else "") }
    var km by rememberSaveable { mutableStateOf(existing?.dueOdometer ?: "") }
    var repeat by rememberSaveable { mutableStateOf(existing?.repeatDays?.toString() ?: "") }
    var error by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val fields = remember { listOf("title", "date", "km", "repeat").associateWith { FocusRequester() to BringIntoViewRequester() } }
    var submitted by remember { mutableStateOf(false) }
    LaunchedEffect(saving) { if (!saving) { if (submitted) error = saveMessage ?: "Não foi possível salvar. Tente novamente."; submitted = false } }
    var discard by remember { mutableStateOf(false) }
    val draft = listOf(title, space.name, vehicle, date, km, repeat)
    val initialDraft = rememberSaveable { ArrayList(draft) }
    fun close() { if (!submitted && !saving) { if (draft != initialDraft) discard = true else onClose() } }
    fun save() {
        if (!canSave || submitted || saving) return
        try {
            val reminder = Reminder(distanceUnit = existing?.distanceUnit ?: ledger.vehicles.find { it.id == vehicle }?.distanceUnit ?: DistanceUnit.KM, id = existing?.id ?: newId(), createdAt = existing?.createdAt ?: now(), title = title.trim(), space = space, vehicleId = vehicle.takeIf { space == Space.CAR }, dueDate = date.takeIf { it.isNotBlank() }, dueOdometer = km.replace(',', '.').takeIf { space == Space.CAR && it.isNotBlank() }, repeatDays = repeat.takeIf { it.isNotBlank() }?.toInt())
            Backups.validate(ledger.copy(reminders = ledger.reminders.filterNot { it.id == reminder.id } + reminder)); submitted = true; onSave(reminder)
        } catch (e: Exception) {
            submitted = false; error = e.message ?: "Confira os dados do lembrete."
            val target = when {
                title.isBlank() -> "title"
                date.isNotBlank() && runCatching { LocalDate.parse(date) }.isFailure -> "date"
                space == Space.CAR && km.isNotBlank() && km.replace(',', '.').toBigDecimalOrNull()?.let { it.signum() >= 0 } != true -> "km"
                repeat.isNotBlank() && repeat.toIntOrNull()?.let { it > 0 } != true -> "repeat"
                else -> "title"
            }
            scope.launch { fields.getValue(target).first.requestFocus(); fields.getValue(target).second.bringIntoView() }
        }

    }
    FullPage(if (existing == null) "Novo lembrete" else "Editar lembrete", ::close, actions = { IconButton(enabled = canSave && !submitted && !saving, onClick = ::save) { Icon(Icons.Rounded.Check, "Salvar") } }) { padding ->
        Column(Modifier.padding(padding)) {
            if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 20.dp))
            Column(Modifier.verticalScroll(rememberScrollState()).imePadding().padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                TextEntry(title, { title = it.take(120) }, "O que lembrar?", Modifier.focusRequester(fields.getValue("title").first).bringIntoViewRequester(fields.getValue("title").second))
                Choice("Onde", space, Space.entries.map { it to it.label() }, { space = it })
                if (space == Space.CAR) Choice("Veículo", vehicle, ledger.vehicles.filter { !it.archived }.map { it.id to it.name }, { vehicle = it })
                if (space == Space.CAR) TextButton(onClick = onManageVehicles) { Text("Configurações → Veículos") }
                TextEntry(date, { date = it }, "Data (AAAA-MM-DD, opcional)", Modifier.focusRequester(fields.getValue("date").first).bringIntoViewRequester(fields.getValue("date").second))
                TextButton(onClick = { val initial = runCatching { LocalDate.parse(date) }.getOrDefault(LocalDate.now()); DatePickerDialog(context, { _, y, m, d -> date = LocalDate.of(y, m + 1, d).toString() }, initial.year, initial.monthValue - 1, initial.dayOfMonth).show() }) { Text("Escolher data") }
                if (space == Space.CAR) OutlinedTextField(km, { km = it.take(16) }, label = { Text("Ao chegar a (${ledger.vehicles.find { it.id == vehicle }?.distanceUnit?.symbol ?: "km"}, opcional)") }, modifier = Modifier.fillMaxWidth().focusRequester(fields.getValue("km").first).bringIntoViewRequester(fields.getValue("km").second), singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                OutlinedTextField(repeat, { repeat = it.filter(Char::isDigit).take(4) }, label = { Text("Repetir a cada (dias, opcional)") }, modifier = Modifier.fillMaxWidth().focusRequester(fields.getValue("repeat").first).bringIntoViewRequester(fields.getValue("repeat").second), singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                Text("Com data e km, o lembrete vence quando a primeira condição chegar. A repetição por dias é reagendada quando você pedir para lembrar novamente.", style = MaterialTheme.typography.bodySmall)

            }
        }
    }
    if (discard) AlertDialog(onDismissRequest = { discard = false }, title = { Text("Descartar alterações?") }, confirmButton = { TextButton(onClick = onClose) { Text("Descartar") } }, dismissButton = { TextButton(onClick = { discard = false }) { Text("Continuar editando") } })

}
