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
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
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

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable fun ExpenseEditor(ledger: Ledger, existing: Expense?, onClose: () -> Unit, onSave: (Expense, String) -> Unit, onDelete: (String) -> Unit, onPayment: (PaymentMethod) -> Unit = {}, onManage: (String) -> Unit = {}, initialKind: EntryKind? = null, saving: Boolean = false, saveMessage: String? = null) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val kind by rememberSaveable { mutableStateOf(existing?.let { kindOf(ledger, it) } ?: initialKind ?: EntryKind.HOME) }
    val space = if (kind in listOf(EntryKind.FUEL, EntryKind.SERVICE)) Space.CAR else Space.HOME
    val group = when (kind) { EntryKind.FOOD -> "Alimentação"; EntryKind.OTHER -> "Outras"; EntryKind.HOME -> "Contas da casa"; else -> "Carro" }
    var categoryId by rememberSaveable { mutableStateOf(existing?.categoryId ?: ledger.categories.firstOrNull { it.space == space && it.group == group && !it.archived && (kind != EntryKind.FUEL || it.name == "Combustível") && (kind != EntryKind.SERVICE || it.name == "Manutenção") }?.id ?: "") }
    var paymentId by rememberSaveable { mutableStateOf(existing?.paymentId ?: ledger.expenses.sortedByDescending { it.createdAt }.firstOrNull { e -> e.space == space && ledger.payments.any { it.id == e.paymentId && !it.archived } }?.paymentId ?: ledger.payments.firstOrNull { !it.archived }?.id ?: "") }
    var vehicleId by rememberSaveable { mutableStateOf(existing?.vehicleId ?: ledger.preferences.selectedVehicleId ?: ledger.vehicles.firstOrNull { !it.archived }?.id ?: "") }
    var amount by rememberSaveable { mutableStateOf(existing?.let { Money.input(it.amountCents) } ?: "") }
    var merchant by rememberSaveable { mutableStateOf(existing?.merchantId?.let { id -> ledger.merchants.find { it.id == id }?.name } ?: "") }
    var note by rememberSaveable { mutableStateOf(existing?.note ?: "") }
    var place by rememberSaveable { mutableStateOf(existing?.place ?: "") }
    var time by rememberSaveable(stateSaver = Saver<LocalDateTime, String>(save = { it.toString() }, restore = { LocalDateTime.parse(it) })) { mutableStateOf(existing?.let { OffsetDateTime.parse(it.occurredAt).atZoneSameInstant(ZoneId.of(it.zoneId)).toLocalDateTime() } ?: LocalDateTime.now()) }
    var timeKnown by rememberSaveable { mutableStateOf(existing?.timeKnown ?: true) }
    var latitude by rememberSaveable { mutableStateOf(existing?.latitude) }
    var longitude by rememberSaveable { mutableStateOf(existing?.longitude) }
    var liters by rememberSaveable { mutableStateOf(existing?.fuelLiters?.replace('.', ',') ?: "") }
    var price by rememberSaveable { mutableStateOf(existing?.unitPrice?.replace('.', ',') ?: existing?.let { Money.perLiter(it) } ?: "") }
    var sources by rememberSaveable { mutableStateOf(if (existing?.fuelLiters != null) listOf("VOLUME", "TOTAL") else emptyList<String>()) }
    var odometer by rememberSaveable { mutableStateOf(existing?.odometer?.replace('.', ',') ?: "") }
    var fuelType by rememberSaveable { mutableStateOf(existing?.fuelType?.ifBlank { "Gasolina" } ?: ledger.expenses.lastOrNull { it.vehicleId == vehicleId && it.fuelLiters != null }?.fuelType?.ifBlank { "Gasolina" } ?: "Gasolina") }
    var driverId by rememberSaveable { mutableStateOf(existing?.driverId ?: ledger.preferences.defaultDriverId ?: "") }
    var reasonId by rememberSaveable { mutableStateOf(existing?.reasonId ?: "") }
    var discount by rememberSaveable { mutableStateOf(existing?.discountCents?.takeIf { it > 0 }?.let(Money::input).orEmpty()) }
    var merchantId by rememberSaveable { mutableStateOf(existing?.merchantId) }
    var itemDrafts by rememberSaveable { mutableStateOf(existing?.serviceItems?.map { listOf(it.id, it.serviceTypeId.orEmpty(), it.name, Money.input(it.amountCents), it.sourceId.orEmpty()) } ?: emptyList<List<String>>()) }
    val itemTotal = runCatching { itemDrafts.fold(0L) { a, item -> Math.addExact(a, Money.parseNonNegative(item[3])) } }.getOrNull()
    var fullTank by rememberSaveable { mutableStateOf(existing?.fullTank ?: false) }
    var missed by rememberSaveable { mutableStateOf(existing?.missedPrevious ?: false) }
    var error by remember { mutableStateOf("") }
    var delete by remember { mutableStateOf(false) }
    var advanced by rememberSaveable { mutableStateOf(false) }
    var locating by remember { mutableStateOf(false) }
    var paymentDialog by remember { mutableStateOf(false) }
    var vehiclePicker by remember { mutableStateOf(false) }
    var stationPicker by remember { mutableStateOf(false) }
    fun changeFuel(field: FuelField, value: String) {
        when (field) { FuelField.PRICE -> price = value; FuelField.VOLUME -> liters = value; FuelField.TOTAL -> amount = value }
        val valid = runCatching { if (field == FuelField.TOTAL) Money.parse(value) else FuelMath.decimal(value) }.isSuccess
        if (!valid) return
        sources = (sources - field.name + field.name).takeLast(2)
        if (sources.size == 2) {
            val target = FuelField.entries.first { it.name !in sources }
            val completed = runCatching { FuelMath.complete(price, liters, amount, target) }.getOrNull()
            if (completed != null) { price = completed.price; liters = completed.volume; amount = completed.total }

        }
    }
    fun requestPosition() { scope.launch { locating = true; try { val location = locate(context); latitude = location.latitude; longitude = location.longitude; error = "" } catch (_: Exception) { error = "Não foi possível obter a localização. Você pode salvar sem ela." } finally { locating = false } } }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result -> if (result.values.any { it }) requestPosition() else error = "Localização não autorizada. Você pode salvar sem ela." }
    val categories = ledger.categories.filter { it.space == space && it.group == group && (!it.archived || it.id == existing?.categoryId) }
    val payments = ledger.payments.filter { !it.archived || it.id == existing?.paymentId }
    val vehicles = ledger.vehicles.filter { !it.archived || it.id == existing?.vehicleId }
    LaunchedEffect(kind, categories) {
        if (existing == null && kind == EntryKind.FUEL) categoryId = categories.firstOrNull { it.name == "Combustível" }?.id ?: categories.firstOrNull()?.id ?: ""
        else if (categories.none { it.id == categoryId }) categoryId = categories.firstOrNull { kind != EntryKind.SERVICE || it.name == "Manutenção" }?.id ?: categories.firstOrNull()?.id ?: ""
    }
    LaunchedEffect(vehicles) { if (vehicles.none { it.id == vehicleId }) vehicleId = vehicles.firstOrNull()?.id ?: "" }
    LaunchedEffect(payments) { if (payments.none { it.id == paymentId }) paymentId = payments.firstOrNull()?.id ?: "" }
    var submitted by remember { mutableStateOf(false) }
    LaunchedEffect(saving) { if (!saving) { if (submitted) error = saveMessage ?: "Não foi possível salvar. Tente novamente."; submitted = false } }
    val bringers = remember { listOf("top", "items", "fuel", "amount", "odometer", "options").associateWith { BringIntoViewRequester() } }
    val fieldFocus = remember { listOf("amount", "odometer", "PRICE", "VOLUME", "TOTAL").associateWith { FocusRequester() } }
    val draft = listOf(categoryId, timeKnown.toString(), latitude.toString(), longitude.toString(), amount, merchant, note, place, time.toString(), liters, price, odometer, driverId, paymentId, vehicleId, fullTank.toString(), missed.toString(), discount, reasonId, itemDrafts.toString())
    val initialDraft = rememberSaveable { ArrayList(draft) }
    var discard by remember { mutableStateOf(false) }
    fun close() { if (!saving && !submitted) { if (draft != initialDraft) discard = true else onClose() } }
    fun save() {
        if (saving || submitted) return
        try {
            require(categoryId.isNotEmpty()) { "Cadastre uma categoria nos ajustes." }
            require(paymentId.isNotEmpty()) { "Cadastre uma forma de pagamento." }
            require(space != Space.CAR || vehicleId.isNotEmpty()) { "Cadastre um veículo em Configurações → Veículos." }
            require(kind != EntryKind.FUEL || ledger.fuels.find { it.name == fuelType }?.unit.let { it == null || it == FuelUnit.LITER }) { "Unidade de combustível ainda não suportada." }

            val zone = ZoneId.of(existing?.zoneId ?: ZoneId.systemDefault().id)
            val candidate = Expense(id = existing?.id ?: newId(), space = space, categoryId = categoryId, amountCents = if (kind == EntryKind.SERVICE && itemDrafts.isNotEmpty()) itemTotal ?: error("Preencha os valores dos procedimentos.") else Money.parse(amount), occurredAt = ZonedDateTime.ofLocal(time, zone, existing?.let { OffsetDateTime.parse(it.occurredAt).offset }).toOffsetDateTime().toString(), zoneId = zone.id, paymentId = paymentId,
                vehicleId = vehicleId.takeIf { space == Space.CAR }, merchantId = merchantId, driverId = driverId.takeIf { space == Space.CAR && it.isNotBlank() }, reasonId = reasonId.takeIf(String::isNotBlank), discountCents = discount.takeIf(String::isNotBlank)?.let(Money::parseNonNegative) ?: 0,
                fuelId = ledger.fuels.find { it.name == fuelType && it.unit == FuelUnit.LITER }?.id.takeIf { kind == EntryKind.FUEL }, distanceUnit = vehicles.find { it.id == vehicleId }?.distanceUnit ?: DistanceUnit.KM,
                serviceItems = if (kind == EntryKind.SERVICE) itemDrafts.map { ServiceItem(id = it[0], serviceTypeId = it[1].takeIf(String::isNotBlank), name = it[2], amountCents = Money.parseNonNegative(it[3]), sourceId = it[4].takeIf(String::isNotBlank)) } else emptyList(),
                externalSource = existing?.externalSource, timeKnown = timeKnown, note = note.trim(), place = place.trim(), latitude = latitude, longitude = longitude,
                fuelLiters = liters.replace(',', '.').takeIf { kind == EntryKind.FUEL }, odometer = odometer.replace(',', '.').takeIf { space == Space.CAR && it.isNotBlank() }, fuelType = if (kind == EntryKind.FUEL) fuelType else "", fullTank = kind == EntryKind.FUEL && fullTank == true,
                unitPrice = price.replace(',', '.').takeIf { kind == EntryKind.FUEL && it.isNotBlank() }, missedPrevious = kind == EntryKind.FUEL && missed, entryKind = kind, importKey = existing?.importKey, createdAt = existing?.createdAt ?: now())
            Backups.validate(ledger.copy(expenses = ledger.expenses.filterNot { it.id == candidate.id } + candidate))
            submitted = true
            onSave(candidate, merchant)
        } catch (e: Exception) {
            submitted = false
            error = e.message ?: "Confira os dados do lançamento."
            val target = when { categoryId.isBlank() || paymentId.isBlank() || (space == Space.CAR && vehicleId.isBlank()) -> "top"; odometer.isNotBlank() && (odometer.replace(',', '.').toBigDecimalOrNull()?.let { it.signum() >= 0 } != true) -> "odometer"; kind == EntryKind.SERVICE && itemDrafts.isNotEmpty() -> "items"; kind == EntryKind.FUEL && runCatching { FuelMath.decimal(price); FuelMath.decimal(liters) }.isFailure -> "fuel"; runCatching { Money.parse(amount) }.isFailure -> if (kind == EntryKind.FUEL) "fuel" else "amount"; else -> "options" }
            if (target == "options") advanced = true
            scope.launch {
                kotlinx.coroutines.yield()
                val focus = if (target == "fuel") when {
                    runCatching { Money.parse(amount) }.isFailure -> "TOTAL"
                    runCatching { FuelMath.decimal(liters) }.isFailure -> "VOLUME"
                    else -> "PRICE"
                } else target
                fieldFocus[focus]?.requestFocus()
                bringers.getValue(target).bringIntoView()
            }
        }

    }
    FullPage(if (existing == null) kind.title() else "Editar ${kind.title().lowercase()}", ::close, actions = {
        if (existing != null) IconButton(enabled = !saving && !submitted, onClick = { delete = true }) { Icon(Icons.Rounded.DeleteOutline, "Excluir lançamento") }
        IconButton(enabled = !saving && !submitted, onClick = ::save) { Icon(Icons.Rounded.Check, "Salvar") }
    }) { padding ->
        Column(Modifier.padding(padding)) {
            if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 20.dp).semantics { contentDescription = "Erro: $error" })
            Column(Modifier.verticalScroll(rememberScrollState()).imePadding().padding(horizontal = 20.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(if (kind == EntryKind.FUEL) 10.dp else 12.dp)) {
                Row(Modifier.fillMaxWidth().bringIntoViewRequester(bringers.getValue("top")), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    if (space == Space.CAR) TextButton(onClick = { if (vehicles.isEmpty()) onManage("vehicles") else vehiclePicker = true }, modifier = Modifier.weight(1f)) { Icon(Icons.Rounded.DirectionsCar, null, Modifier.size(17.dp)); Text(" " + (vehicles.find { it.id == vehicleId }?.name ?: "Configurações → Veículos"), style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f)); Icon(Icons.Rounded.ExpandMore, null, Modifier.size(16.dp)) }
                    else Text("Despesas", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row {
                        TextButton(onClick = { DatePickerDialog(context, { _, year, month, day -> time = time.withDayOfMonth(1).withYear(year).withMonth(month + 1).withDayOfMonth(day) }, time.year, time.monthValue - 1, time.dayOfMonth).show() }) { Text(time.format(DateTimeFormatter.ofPattern("dd/MM/yy")), style = MaterialTheme.typography.labelMedium) }
                        TextButton(onClick = { TimePickerDialog(context, { _, hour, minute -> time = time.withHour(hour).withMinute(minute); timeKnown = true }, time.hour, time.minute, true).show() }) { Text(if (timeKnown) time.format(DateTimeFormatter.ofPattern("HH:mm")) else "Sem hora", style = MaterialTheme.typography.labelMedium) }
                    }
                }
                if (kind == EntryKind.FUEL) {
                    val vehicleUnit = vehicles.find { it.id == vehicleId }?.distanceUnit ?: DistanceUnit.KM
                    val lastKm = Reminders.odometerBefore(ledger, vehicleId, time, existing?.id, ZoneId.of(existing?.zoneId ?: ZoneId.systemDefault().id))?.let { java.text.NumberFormat.getNumberInstance(java.util.Locale.forLanguageTag("pt-BR")).format(it) }
                    OutlinedTextField(odometer, { odometer = it.take(16) }, placeholder = { Text("Hodômetro (${vehicleUnit.symbol})") }, leadingIcon = { Icon(Icons.Rounded.Speed, null) }, modifier = Modifier.fillMaxWidth().focusRequester(fieldFocus.getValue("odometer")).bringIntoViewRequester(bringers.getValue("odometer")).semantics { contentDescription = "Hodômetro (${vehicleUnit.symbol})" }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), supportingText = lastKm?.let { { Text("Último: $it ${vehicleUnit.symbol}", style = MaterialTheme.typography.labelSmall) } })
                    val compatible = vehicles.find { it.id == vehicleId }?.fuelIds.orEmpty()
                    val catalog = ledger.fuels.filter { !it.archived || it.id == existing?.fuelId }.sortedBy { if (it.id in compatible) 0 else 1 }
                    CompactPicker("Combustível", fuelType, Icons.Rounded.LocalGasStation, (catalog.map { it.name to "${it.name} · ${it.unit.symbol}" } + (fuelType to fuelType)).distinctBy { it.first }, { fuelType = it }, Modifier.fillMaxWidth())
                    val selectedFuel = catalog.find { it.name == fuelType }
                    if (selectedFuel != null && selectedFuel.unit != FuelUnit.LITER) Text("Esta unidade está no catálogo, mas lançamentos e médias ainda não são suportados. Selecione um combustível líquido.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    Box(Modifier.bringIntoViewRequester(bringers.getValue("fuel"))) { FuelInputRow(price, liters, amount, ::changeFuel, fieldFocus) }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Text("Tanque cheio", Modifier.weight(1f))
                        Switch(checked = fullTank, onCheckedChange = { fullTank = it }, modifier = Modifier.semantics { contentDescription = "Tanque cheio" })
                    }
                } else {
                    Choice(if (kind == EntryKind.SERVICE) "Tipo de serviço / despesa" else "Categoria", categoryId, categories.filter { kind != EntryKind.SERVICE || it.name != "Combustível" || it.id == existing?.categoryId }.map { it.id to it.name }, { categoryId = it })
                    if (kind == EntryKind.SERVICE) {
                        Spacer(Modifier.bringIntoViewRequester(bringers.getValue("items")))
                        itemDrafts.forEachIndexed { index, item ->
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Choice("Procedimento ${index + 1}", item[1], listOf("" to item[2].ifBlank { "Selecione" }) + ledger.serviceTypes.filter { !it.archived || it.id == item[1] }.map { it.id to it.name }, { id -> val service = ledger.serviceTypes.firstOrNull { it.id == id }; itemDrafts = itemDrafts.mapIndexed { i, old -> if (i == index) listOf(old[0], id, service?.name ?: old[2], old[3], old[4]) else old } })
                                DecimalEntry(item[3], { value -> itemDrafts = itemDrafts.mapIndexed { i, old -> if (i == index) old.toMutableList().apply { set(3, value) } else old } }, "Valor do procedimento (R$)")
                                TextButton(onClick = { itemDrafts = itemDrafts.filterIndexed { i, _ -> i != index } }) { Text("Remover procedimento") }
                            }
                        }
                        Row { TextButton(onClick = { val first = ledger.serviceTypes.firstOrNull { !it.archived }; itemDrafts = itemDrafts + listOf(listOf(newId(), first?.id.orEmpty(), first?.name.orEmpty(), "", "")) }) { Text("Adicionar procedimento") }; TextButton(onClick = { onManage("services") }) { Text("Catálogo") } }
                    }
                    if (kind == EntryKind.SERVICE && itemDrafts.isNotEmpty()) Text("Total: ${itemTotal?.let(Money::format) ?: "preencha os procedimentos"}", style = MaterialTheme.typography.titleMedium)
                    else OutlinedTextField(amount, { amount = it.take(16) }, label = { Text("Valor (R$)") }, modifier = Modifier.fillMaxWidth().focusRequester(fieldFocus.getValue("amount")).bringIntoViewRequester(bringers.getValue("amount")), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
                }
                Box {
                if (kind != EntryKind.FUEL) TextEntry(merchant, { merchant = it.take(120); merchantId = null }, "Estabelecimento (opcional)")
                else OutlinedTextField(merchant, { merchant = it.take(120); merchantId = null }, label = { Text(if (kind == EntryKind.FUEL) "Posto (opcional)" else "Estabelecimento (opcional)") }, leadingIcon = { Icon(Icons.Rounded.LocationOn, null) }, trailingIcon = if (kind == EntryKind.FUEL) { { IconButton(onClick = { stationPicker = true }) { Icon(Icons.Rounded.ExpandMore, "Selecionar posto") } } } else null, modifier = Modifier.fillMaxWidth(), singleLine = true)
                    DropdownMenu(stationPicker, { stationPicker = false }) {
                        val stations = ledger.merchants.filter { !it.archived && it.kind == MerchantKind.STATION }
                        if (stations.isEmpty()) DropdownMenuItem(text = { Text("Nenhum posto cadastrado") }, enabled = false, onClick = {})
                        stations.forEach { station -> DropdownMenuItem(text = { Column { Text(station.name); if (station.address.isNotBlank()) Text(station.address, style = MaterialTheme.typography.labelSmall) } }, onClick = { merchant = station.name; merchantId = station.id; place = station.address; latitude = station.latitude; longitude = station.longitude; stationPicker = false }) }
                    }
                }

                ledger.merchants.filter { !it.archived && merchant.isNotBlank() && it.name.contains(merchant, true) && it.id != merchantId }.take(4).forEach { suggestion -> TextButton(onClick = { merchant = suggestion.name; merchantId = suggestion.id; place = suggestion.address; latitude = suggestion.latitude; longitude = suggestion.longitude }) { Text(suggestion.name + suggestion.address.takeIf(String::isNotBlank)?.let { " · $it" }.orEmpty()) } }
                if (space == Space.CAR) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val drivers = ledger.drivers.filter { !it.archived || it.id == existing?.driverId }
                        CompactPicker("Motorista", compactDriverName(drivers, driverId), Icons.Rounded.PersonOutline, listOf("" to "Nenhum") + drivers.map { it.id to it.name }, { driverId = it }, Modifier.weight(1f), onManage = { onManage("drivers") })
                        val payment = payments.find { it.id == paymentId }
                        CompactPicker("Pagamento", compactPayment(payment), paymentIcon(payment), payments.map { it.id to it.label }, { paymentId = it }, Modifier.weight(1f))
                    }
                }
                TextButton(onClick = { advanced = !advanced }, modifier = Modifier.fillMaxWidth()) { Icon(if (advanced) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null); Text(if (advanced) " Menos opções" else " Mais opções") }
                if (advanced) {
                    Spacer(Modifier.bringIntoViewRequester(bringers.getValue("options")))
                    if (space != Space.CAR) Choice("Pagamento", paymentId, payments.map { it.id to it.label }, { paymentId = it })
                    DecimalEntry(discount, { discount = it }, "Desconto já incluído no total (R$, opcional)")
                    Choice("Motivo (opcional)", reasonId, listOf("" to "Nenhum") + ledger.reasons.filter { !it.archived || it.id == existing?.reasonId }.map { it.id to it.name }, { reasonId = it })
                    existing?.externalSource?.let { source -> Text("Importado do Drivvo${if (source.volumeDerived) " · volume derivado" else ""}" + source.originalDriver?.let { " · motorista de origem: $it" }.orEmpty() + source.originalPayment?.let { " · pagamento de origem: $it" }.orEmpty(), style = MaterialTheme.typography.bodySmall) }
                    if (space == Space.CAR && kind != EntryKind.FUEL) OutlinedTextField(odometer, { odometer = it.take(16) }, label = { Text("Hodômetro (${vehicles.find { it.id == vehicleId }?.distanceUnit?.symbol ?: "km"}, opcional)") }, modifier = Modifier.fillMaxWidth().focusRequester(fieldFocus.getValue("odometer")).bringIntoViewRequester(bringers.getValue("odometer")), singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                    if (kind == EntryKind.FUEL) Toggle("Não registrei o abastecimento anterior", missed, { missed = it }, "Reinicia o cálculo para não distorcer a média.")
                    TextEntry(place, { place = it.take(500) }, "Local / endereço (opcional)")
                    OutlinedButton(enabled = !locating, onClick = { if (context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED || context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) requestPosition() else permission.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION)) }, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Rounded.MyLocation, null); Text(if (locating) " Buscando…" else " Usar minha localização") }
                    if (latitude != null) { Text("Localização registrada", style = MaterialTheme.typography.bodySmall); TextButton(onClick = { latitude = null; longitude = null }) { Text("Remover localização") } }
                    OutlinedTextField(note, { note = it.take(2000) }, label = { Text("Observações (opcional)") }, modifier = Modifier.fillMaxWidth(), minLines = 2, maxLines = 5)
                    TextButton(onClick = { paymentDialog = true }) { Text("Cadastrar pagamento") }
                }
                Spacer(Modifier.height(12.dp))
            }
        }
    }
    if (discard) AlertDialog(onDismissRequest = { discard = false }, title = { Text("Descartar alterações?") }, confirmButton = { TextButton(onClick = onClose) { Text("Descartar") } }, dismissButton = { TextButton(onClick = { discard = false }) { Text("Continuar editando") } })
    if (delete && existing != null) AlertDialog(onDismissRequest = { delete = false }, title = { Text("Excluir lançamento?") }, text = { Text("Ele será removido do histórico e dos relatórios.") }, confirmButton = { TextButton(onClick = { onDelete(existing.id) }) { Text("Excluir") } }, dismissButton = { TextButton(onClick = { delete = false }) { Text("Cancelar") } })
    if (paymentDialog) PaymentEditor(null, { paymentDialog = false }) { paymentId = it.id; onPayment(it); paymentDialog = false }
    if (vehiclePicker) AlertDialog(onDismissRequest = { vehiclePicker = false }, title = { Text("Veículo") }, text = { Column { vehicles.forEach { vehicle -> TextButton(onClick = { vehicleId = vehicle.id; vehiclePicker = false }) { Text(vehicle.name) } } } }, confirmButton = { TextButton(onClick = { vehiclePicker = false; onManage("vehicles") }) { Text("Gerenciar veículos") } })
}

@Composable private fun FuelInputRow(price: String, liters: String, total: String, onChange: (FuelField, String) -> Unit, focus: Map<String, FocusRequester>) {
    val fontScale = androidx.compose.ui.platform.LocalDensity.current.fontScale
    BoxWithConstraints {
        val compact = maxWidth < 300.dp || fontScale > 1.35f
        @Composable fun Field(field: FuelField, value: String, label: String, modifier: Modifier) {
            OutlinedTextField(value, { onChange(field, it.take(16)) }, label = { Text(label, maxLines = 1) }, modifier = modifier.focusRequester(focus.getValue(field.name)), singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), textStyle = MaterialTheme.typography.bodyMedium)
        }
        if (compact) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Field(FuelField.PRICE, price, "R$/L", Modifier.weight(1f)); Field(FuelField.VOLUME, liters, "Litros", Modifier.weight(1f)) }
            Field(FuelField.TOTAL, total, "Total R$", Modifier.fillMaxWidth())
        } else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Field(FuelField.PRICE, price, "R$/L", Modifier.weight(1f)); Field(FuelField.VOLUME, liters, "Litros", Modifier.weight(1f)); Field(FuelField.TOTAL, total, "Total R$", Modifier.weight(1f)) }
    }
}
