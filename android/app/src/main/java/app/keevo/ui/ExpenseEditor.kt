package app.keevo.ui

import android.Manifest
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.Saver
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.keevo.core.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout
import java.time.*
import java.time.format.DateTimeFormatter
import kotlin.coroutines.resume

@Suppress("DEPRECATION", "MissingPermission")
private suspend fun locate(context: Context): Location = withTimeout(20_000) {
    suspendCancellableCoroutine { continuation ->
        val manager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        val precise = context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val providers = if (precise) listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER) else listOf(LocationManager.NETWORK_PROVIDER)
        val provider = providers.firstOrNull { manager.isProviderEnabled(it) }
        if (provider == null) { continuation.resumeWith(Result.failure(IllegalStateException("Ative a localização do celular ou informe o local manualmente."))); return@suspendCancellableCoroutine }
        val listener = object : LocationListener {
            override fun onLocationChanged(location: Location) { manager.removeUpdates(this); if (continuation.isActive) continuation.resume(location) }
            override fun onProviderDisabled(provider: String) {}
            override fun onProviderEnabled(provider: String) {}
            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
        }
        continuation.invokeOnCancellation { manager.removeUpdates(listener) }
        try { manager.requestSingleUpdate(provider, listener, Looper.getMainLooper()) } catch (e: Exception) { if (continuation.isActive) continuation.resumeWith(Result.failure(e)) }
    }
}

@Composable fun ExpenseEditor(ledger: Ledger, existing: Expense?, onClose: () -> Unit, onSave: (Expense, String) -> Unit, onDelete: (String) -> Unit, onPayment: (PaymentMethod) -> Unit = {}, onVehicle: (Vehicle) -> Unit = {}) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var space by rememberSaveable { mutableStateOf(existing?.space ?: ledger.filters.space ?: ledger.preferences.defaultSpace) }
    var group by rememberSaveable { mutableStateOf(existing?.let { e -> ledger.categories.find { it.id == e.categoryId }?.group } ?: if (space == Space.CAR) "Carro" else "Contas da casa") }
    var categoryId by rememberSaveable { mutableStateOf(existing?.categoryId ?: "") }
    var paymentId by rememberSaveable { mutableStateOf(existing?.paymentId ?: ledger.payments.firstOrNull { !it.archived }?.id ?: "") }
    var vehicleId by rememberSaveable { mutableStateOf(existing?.vehicleId ?: ledger.vehicles.firstOrNull { !it.archived }?.id ?: "") }
    var amount by rememberSaveable { mutableStateOf(existing?.let { Money.input(it.amountCents) } ?: "") }
    var merchant by rememberSaveable { mutableStateOf(existing?.merchantId?.let { id -> ledger.merchants.find { it.id == id }?.name } ?: "") }
    var note by rememberSaveable { mutableStateOf(existing?.note ?: "") }
    var place by rememberSaveable { mutableStateOf(existing?.place ?: "") }
    var time by rememberSaveable(stateSaver = Saver<LocalDateTime, String>(save = { it.toString() }, restore = { LocalDateTime.parse(it) })) { mutableStateOf(existing?.let { OffsetDateTime.parse(it.occurredAt).atZoneSameInstant(ZoneId.of(it.zoneId)).toLocalDateTime() } ?: LocalDateTime.now()) }
    var latitude by rememberSaveable { mutableStateOf(existing?.latitude) }
    var longitude by rememberSaveable { mutableStateOf(existing?.longitude) }
    var fuel by rememberSaveable { mutableStateOf(existing?.fuelLiters != null) }
    var liters by rememberSaveable { mutableStateOf(existing?.fuelLiters?.replace('.', ',') ?: "") }
    var odometer by rememberSaveable { mutableStateOf(existing?.odometer?.replace('.', ',') ?: "") }
    var fuelType by rememberSaveable { mutableStateOf(existing?.fuelType ?: "") }
    var fullTank by rememberSaveable { mutableStateOf(existing?.fullTank ?: false) }
    var error by remember { mutableStateOf("") }
    var delete by remember { mutableStateOf(false) }
    var locating by remember { mutableStateOf(false) }
    var paymentDialog by remember { mutableStateOf(false) }
    var vehicleDialog by remember { mutableStateOf(false) }
    fun requestPosition() { scope.launch { locating = true; try { val location = locate(context); latitude = location.latitude; longitude = location.longitude; error = "" } catch (_: Exception) { error = "Não foi possível obter a localização. Você pode informar o local e salvar normalmente." } finally { locating = false } } }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        if (result.values.any { it }) requestPosition() else error = "Localização não autorizada. Você pode salvar sem ela."
    }
    val categories = ledger.categories.filter { it.space == space && it.group == group && (!it.archived || it.id == existing?.categoryId) }
    val payments = ledger.payments.filter { !it.archived || it.id == existing?.paymentId }
    val vehicles = ledger.vehicles.filter { !it.archived || it.id == existing?.vehicleId }
    LaunchedEffect(space, group, categories) { if (categories.none { it.id == categoryId }) categoryId = categories.firstOrNull()?.id ?: "" }
    LaunchedEffect(vehicles) { if (vehicles.none { it.id == vehicleId }) vehicleId = vehicles.firstOrNull()?.id ?: "" }
    LaunchedEffect(payments) { if (payments.none { it.id == paymentId }) paymentId = payments.firstOrNull()?.id ?: "" }
    FullPage(if (existing == null) "Novo lançamento" else "Editar lançamento", onClose, actions = { if (existing != null) IconButton(onClick = { delete = true }) { Icon(Icons.Rounded.DeleteOutline, "Excluir lançamento") } }) { padding ->
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState()).imePadding().padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Heading("Cada detalhe conta", "Registre agora. Entenda depois.")
            Choice("Espaço", space, Space.entries.map { it to it.label() }, { space = it; group = if (it == Space.CAR) "Carro" else "Contas da casa"; categoryId = "" })
            if (space == Space.HOME) Choice("Tipo de gasto", group, listOf("Contas da casa" to "Contas da casa", "Alimentação" to "Alimentação"), { group = it; categoryId = "" })
            Choice("Categoria", categoryId, categories.map { it.id to it.name }, { categoryId = it })
            OutlinedTextField(amount, { amount = it.take(16) }, label = { Text("Valor (R$)") }, modifier = Modifier.fillMaxWidth(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, supportingText = { Text("Ex.: 125,90 · sem separador de milhar") })
            Choice("Forma de pagamento", paymentId, payments.map { it.id to it.label }, { paymentId = it })
            TextButton(onClick = { paymentDialog = true }) { Icon(Icons.Rounded.Add, null); Text(" Cadastrar pagamento") }
            if (space == Space.CAR) {
                Choice("Veículo", vehicleId, vehicles.map { it.id to it.name }, { vehicleId = it })
                TextButton(onClick = { vehicleDialog = true }) { Icon(Icons.Rounded.Add, null); Text(" Cadastrar veículo") }
                Toggle("Detalhes de abastecimento", fuel, { fuel = it })
                if (fuel) {
                    OutlinedTextField(liters, { liters = it.take(16) }, label = { Text("Litros") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth(), singleLine = true)
                    OutlinedTextField(odometer, { odometer = it.take(16) }, label = { Text("Hodômetro (km, opcional)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth(), singleLine = true)
                    TextEntry(fuelType, { fuelType = it.take(80) }, "Combustível (opcional)")
                    Toggle("Tanque completo", fullTank, { fullTank = it })
                    val unit = runCatching { Money.perLiter(Expense(space = space, categoryId = categoryId, paymentId = paymentId, amountCents = Money.parse(amount), fuelLiters = liters.replace(',', '.'))) }.getOrNull()
                    if (unit != null) Text("R$ $unit / litro", color = MaterialTheme.colorScheme.secondary)
                }
            }
            TextEntry(merchant, { merchant = it.take(120) }, if (space == Space.CAR) "Posto / estabelecimento (opcional)" else "Estabelecimento (opcional)")
            val suggestions = ledger.merchants.filter { merchant.isNotBlank() && it.name.contains(merchant, true) && !it.name.equals(merchant, true) }.take(3)
            suggestions.forEach { suggestion -> TextButton(onClick = { merchant = suggestion.name }) { Text(suggestion.name) } }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { DatePickerDialog(context, { _, year, month, day -> time = time.withDayOfMonth(1).withYear(year).withMonth(month + 1).withDayOfMonth(day) }, time.year, time.monthValue - 1, time.dayOfMonth).show() }, modifier = Modifier.weight(1f)) { Text(time.format(DateTimeFormatter.ofPattern("dd/MM/yyyy"))) }
                OutlinedButton(onClick = { TimePickerDialog(context, { _, hour, minute -> time = time.withHour(hour).withMinute(minute) }, time.hour, time.minute, true).show() }, modifier = Modifier.weight(1f)) { Text(time.format(DateTimeFormatter.ofPattern("HH:mm"))) }
            }
            Text("Horário em ${existing?.zoneId ?: ZoneId.systemDefault().id}", style = MaterialTheme.typography.bodySmall)
            TextEntry(place, { place = it.take(500) }, "Local / endereço (opcional)")
            Text("A localização é coletada só ao tocar abaixo. Ela não preenche o nome da loja.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedButton(enabled = !locating, onClick = {
                if (context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED || context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) requestPosition()
                else permission.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION))
            }, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Rounded.MyLocation, null); Text(if (locating) " Buscando localização…" else " Usar minha localização") }
            if (latitude != null) { Text("Coordenadas registradas: %.5f, %.5f".format(latitude, longitude), style = MaterialTheme.typography.bodySmall); TextButton(onClick = { latitude = null; longitude = null }) { Text("Remover coordenadas") } }
            OutlinedTextField(note, { note = it.take(2000) }, label = { Text("Observações (opcional)") }, modifier = Modifier.fillMaxWidth(), minLines = 2, maxLines = 5)
            if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
            Button(onClick = {
                try {
                    require(categoryId.isNotEmpty()) { "Cadastre ou selecione uma categoria nos ajustes." }
                    require(paymentId.isNotEmpty()) { "Cadastre uma forma de pagamento." }
                    require(space != Space.CAR || vehicleId.isNotEmpty()) { "Cadastre um veículo para registrar gastos do carro." }
                    val zone = ZoneId.of(existing?.zoneId ?: ZoneId.systemDefault().id)
                    val candidate = Expense(id = existing?.id ?: newId(), space = space, categoryId = categoryId, amountCents = Money.parse(amount), occurredAt = ZonedDateTime.ofLocal(time, zone, existing?.let { OffsetDateTime.parse(it.occurredAt).offset }).toOffsetDateTime().toString(), zoneId = zone.id, paymentId = paymentId,
                        vehicleId = vehicleId.takeIf { space == Space.CAR }, note = note.trim(), place = place.trim(), latitude = latitude, longitude = longitude,
                        fuelLiters = liters.replace(',', '.').takeIf { space == Space.CAR && fuel }, odometer = odometer.replace(',', '.').takeIf { space == Space.CAR && fuel && it.isNotBlank() }, fuelType = if (space == Space.CAR && fuel) fuelType.trim() else "", fullTank = space == Space.CAR && fuel && fullTank,
                        createdAt = existing?.createdAt ?: now())
                    Backups.validate(ledger.copy(expenses = ledger.expenses.filterNot { it.id == candidate.id } + candidate))
                    onSave(candidate, merchant)
                } catch (e: Exception) { error = e.message ?: "Confira os dados do lançamento." }
            }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text("Salvar lançamento") }
            Spacer(Modifier.height(16.dp))
        }
    }
    if (delete && existing != null) AlertDialog(onDismissRequest = { delete = false }, title = { Text("Excluir lançamento?") }, text = { Text("Ele será removido do histórico e dos relatórios.") }, confirmButton = { TextButton(onClick = { onDelete(existing.id) }) { Text("Excluir") } }, dismissButton = { TextButton(onClick = { delete = false }) { Text("Cancelar") } })
    if (paymentDialog) PaymentEditor(null, { paymentDialog = false }) { paymentId = it.id; onPayment(it); paymentDialog = false }
    if (vehicleDialog) NameEditor("Novo veículo", "", { vehicleDialog = false }) { val vehicle = Vehicle(name = it); vehicleId = vehicle.id; onVehicle(vehicle); vehicleDialog = false }
}
