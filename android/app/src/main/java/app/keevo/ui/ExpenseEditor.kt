package app.keevo.ui

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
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
import java.time.*
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable fun ExpenseEditor(ledger: Ledger, existing: Expense?, onClose: () -> Unit, onSave: (Expense, String) -> Unit, onDelete: (String) -> Unit, onPayment: (PaymentMethod) -> Unit = {}, onManage: (String) -> Unit = {}, initialKind: EntryKind? = null, saving: Boolean = false, saveMessage: String? = null, onMerchant: (Merchant, (Merchant) -> Unit) -> Unit = { merchant, selected -> selected(merchant) },
    canSave: Boolean = true, canDelete: Boolean = true, canCreateRelated: Boolean = true, onAttachments: (() -> Unit)? = null,
    draftExpenseId: String? = null, hasAttachmentChanges: Boolean = false,
    attachmentOptions: @Composable () -> Unit = {}) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val kind by rememberSaveable { mutableStateOf(existing?.let { kindOf(ledger, it) } ?: initialKind ?: EntryKind.HOME) }
    val space = if (kind in listOf(EntryKind.FUEL, EntryKind.SERVICE)) Space.CAR else Space.HOME
    val group = when (kind) { EntryKind.FOOD -> "Alimentação"; EntryKind.OTHER -> "Outras"; EntryKind.HOME -> "Contas da casa"; else -> "Carro" }
    var categoryId by rememberSaveable { mutableStateOf(existing?.categoryId ?: ledger.categories.firstOrNull { it.space == space && it.group == group && !it.archived && (kind != EntryKind.FUEL || it.name == "Combustível") && (kind != EntryKind.SERVICE || it.name == "Manutenção") }?.id ?: "") }
    val initialVehicle = existing?.vehicleId ?: ledger.preferences.selectedVehicleId ?: ledger.vehicles.firstOrNull { !it.archived }?.id.orEmpty()
    val defaults = remember { EntryContext.defaults(ledger, initialVehicle) }
    val defaultMerchant = defaults.merchant.takeIf { existing == null && kind == EntryKind.FUEL }
    var paymentId by rememberSaveable { mutableStateOf(existing?.paymentId ?: EntryPayments.missingId) }
    var vehicleId by rememberSaveable { mutableStateOf(initialVehicle) }
    var amount by rememberSaveable { mutableStateOf(existing?.let { Money.input(it.amountCents) } ?: "") }
    var merchant by rememberSaveable { mutableStateOf(existing?.merchantId?.let { id -> ledger.merchants.find { it.id == id }?.name } ?: defaultMerchant?.name.orEmpty()) }
    var note by rememberSaveable { mutableStateOf(existing?.note ?: "") }
    var place by rememberSaveable { mutableStateOf(existing?.place ?: defaultMerchant?.address.orEmpty()) }
    var time by rememberSaveable(stateSaver = Saver<LocalDateTime, String>(save = { it.toString() }, restore = { LocalDateTime.parse(it) })) { mutableStateOf(existing?.let { OffsetDateTime.parse(it.occurredAt).atZoneSameInstant(ZoneId.of(it.zoneId)).toLocalDateTime() } ?: LocalDateTime.now()) }
    var timeKnown by rememberSaveable { mutableStateOf(existing?.timeKnown ?: true) }
    var latitude by rememberSaveable { mutableStateOf(existing?.latitude ?: defaultMerchant?.latitude) }
    var longitude by rememberSaveable { mutableStateOf(existing?.longitude ?: defaultMerchant?.longitude) }
    var liters by rememberSaveable { mutableStateOf(existing?.fuelLiters?.replace('.', ',') ?: "") }
    var price by rememberSaveable { mutableStateOf(existing?.unitPrice?.replace('.', ',') ?: existing?.let { Money.perLiter(it) } ?: "") }
    var sources by rememberSaveable { mutableStateOf(if (existing?.fuelLiters != null) listOf("VOLUME", "TOTAL") else emptyList<String>()) }
    var odometer by rememberSaveable { mutableStateOf(existing?.odometer?.replace('.', ',') ?: "") }
    var fuelType by rememberSaveable { mutableStateOf(existing?.fuelType ?: defaults.fuel?.name.orEmpty()) }
    var selectedFuelId by rememberSaveable { mutableStateOf(existing?.fuelId ?: defaults.fuel?.id.orEmpty()) }
    var driverId by rememberSaveable { mutableStateOf(existing?.driverId ?: if (kind == EntryKind.FUEL) defaults.driverId.orEmpty() else ledger.preferences.defaultDriverId.orEmpty()) }
    var fuelEdited by rememberSaveable { mutableStateOf(false) }
    var driverEdited by rememberSaveable { mutableStateOf(false) }
    var merchantEdited by rememberSaveable { mutableStateOf(false) }
    var positionEdited by rememberSaveable { mutableStateOf(existing?.latitude != null) }
    var defaultsVehicle by rememberSaveable { mutableStateOf(initialVehicle) }
    val reasonId = existing?.reasonId.orEmpty()
    var description by rememberSaveable { mutableStateOf(existing?.description.orEmpty()) }
    var merchantId by rememberSaveable { mutableStateOf(existing?.merchantId ?: defaultMerchant?.id) }
    var itemDrafts by rememberSaveable { mutableStateOf(existing?.serviceItems?.map { listOf(it.id, it.serviceTypeId.orEmpty(), it.name, Money.input(it.amountCents), it.sourceId.orEmpty()) } ?: emptyList<List<String>>()) }
    val itemTotal = runCatching { itemDrafts.fold(0L) { a, item -> Math.addExact(a, Money.parseNonNegative(item[3])) } }.getOrNull()
    var fullTank by rememberSaveable { mutableStateOf(existing?.fullTank ?: false) }
    var missed by rememberSaveable { mutableStateOf(existing?.missedPrevious ?: false) }
    var error by rememberSaveable { mutableStateOf("") }
    var delete by remember { mutableStateOf(false) }
    var advanced by rememberSaveable { mutableStateOf(false) }
    val position = rememberPositionCapture { lat, lon -> latitude = lat; longitude = lon; positionEdited = true }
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
    val categories = ledger.categories.filter { it.space == space && it.group == group && (!it.archived || it.id == existing?.categoryId) }
    val vehicles = ledger.vehicles.filter { !it.archived || it.id == existing?.vehicleId }
    LaunchedEffect(kind, categories) {
        if (existing == null && kind == EntryKind.FUEL) categoryId = categories.firstOrNull { it.name == "Combustível" }?.id ?: categories.firstOrNull()?.id ?: ""
        else if (categories.none { it.id == categoryId }) categoryId = categories.firstOrNull { kind != EntryKind.SERVICE || it.name == "Manutenção" }?.id ?: categories.firstOrNull()?.id ?: ""
    }
    LaunchedEffect(vehicles) { if (vehicles.none { it.id == vehicleId }) vehicleId = vehicles.firstOrNull()?.id ?: "" }
    LaunchedEffect(vehicleId, ledger.vehicles, ledger.fuels, ledger.drivers) {
        if (kind == EntryKind.FUEL && (existing == null || vehicleId != defaultsVehicle)) {
            val next = EntryContext.defaults(ledger, vehicleId)
            if (!fuelEdited || EntryContext.compatibleFuels(ledger, vehicleId).none { it.id == selectedFuelId }) { selectedFuelId = next.fuel?.id.orEmpty(); fuelType = next.fuel?.name.orEmpty() }
            if (!driverEdited) driverId = next.driverId.orEmpty()
            if (!merchantEdited) { merchantId = next.merchant?.id; merchant = next.merchant?.name.orEmpty(); place = next.merchant?.address.orEmpty(); if (!positionEdited) { latitude = next.merchant?.latitude; longitude = next.merchant?.longitude } }
            defaultsVehicle = vehicleId
        }
    }
    var submitted by remember { mutableStateOf(false) }
    LaunchedEffect(saving, saveMessage) { if (!saving) { if (submitted) error = saveMessage ?: "Não foi possível salvar. Tente novamente."; submitted = false } }
    val bringers = remember { listOf("top", "items", "fuel", "amount", "odometer", "options").associateWith { BringIntoViewRequester() } }
    val fieldFocus = remember { listOf("amount", "odometer", "PRICE", "VOLUME", "TOTAL").associateWith { FocusRequester() } }
    val draft = listOf(description, categoryId, timeKnown.toString(), latitude.toString(), longitude.toString(), amount, merchant, note, place, time.toString(), liters, price, odometer, driverId, paymentId, vehicleId, fullTank.toString(), missed.toString(), reasonId, itemDrafts.toString())
    val initialDraft = rememberSaveable { ArrayList(draft) }
    var discard by rememberSaveable { mutableStateOf(false) }
    fun close() { if (!saving && !submitted) { if (draft != initialDraft || hasAttachmentChanges) discard = true else onClose() } }
    fun save() {
        if (!canSave || saving || submitted) return
        try {
            require(categoryId.isNotEmpty()) { "Cadastre uma categoria nos ajustes." }
            require(space != Space.CAR || vehicleId.isNotEmpty()) { "Cadastre um veículo em Configurações → Veículos." }
            val historicFuel = existing != null && vehicleId == existing.vehicleId && fuelType == existing.fuelType && !fuelEdited
            require(kind != EntryKind.FUEL || historicFuel || EntryContext.compatibleFuels(ledger, vehicleId).any { it.id == selectedFuelId && it.unit == FuelUnit.LITER }) { "Configure e selecione um combustível líquido compatível em Configurações → Veículos." }

            val zone = ZoneId.of(existing?.zoneId ?: ZoneId.systemDefault().id)
            val candidate = Expense(id = existing?.id ?: draftExpenseId ?: newId(), space = space, categoryId = categoryId, amountCents = if (kind == EntryKind.SERVICE && itemDrafts.isNotEmpty()) itemTotal ?: error("Preencha os valores dos procedimentos.") else Money.parse(amount), occurredAt = ZonedDateTime.ofLocal(time, zone, existing?.let { OffsetDateTime.parse(it.occurredAt).offset }).toOffsetDateTime().toString(), zoneId = zone.id, paymentId = paymentId,
                vehicleId = vehicleId.takeIf { space == Space.CAR }, merchantId = merchantId, driverId = driverId.takeIf { space == Space.CAR && it.isNotBlank() }, reasonId = reasonId.takeIf(String::isNotBlank), discountCents = existing?.discountCents ?: 0,
                fuelId = if (kind != EntryKind.FUEL) null else if (historicFuel) existing?.fuelId else selectedFuelId, distanceUnit = vehicles.find { it.id == vehicleId }?.distanceUnit ?: DistanceUnit.KM,
                serviceItems = if (kind == EntryKind.SERVICE) itemDrafts.map { ServiceItem(id = it[0], serviceTypeId = it[1].takeIf(String::isNotBlank), name = it[2], amountCents = Money.parseNonNegative(it[3]), sourceId = it[4].takeIf(String::isNotBlank)) } else emptyList(),
                description = description.trim(), externalSource = existing?.externalSource, timeKnown = timeKnown, note = note.trim(), place = place.trim(), latitude = latitude, longitude = longitude,
                fuelUnit = existing?.fuelUnit ?: FuelUnit.LITER, fuelLiters = liters.replace(',', '.').takeIf { kind == EntryKind.FUEL }, odometer = odometer.replace(',', '.').takeIf { space == Space.CAR && it.isNotBlank() }, fuelType = if (kind == EntryKind.FUEL) fuelType else "", fullTank = kind == EntryKind.FUEL && fullTank == true,
                unitPrice = price.replace(',', '.').takeIf { kind == EntryKind.FUEL && it.isNotBlank() }, missedPrevious = kind == EntryKind.FUEL && missed, entryKind = kind, importKey = existing?.importKey, createdAt = existing?.createdAt ?: now())
            Backups.validate((if (candidate.paymentId == EntryPayments.missingId) EntryPayments.ensureMissing(ledger) else ledger).copy(expenses = ledger.expenses.filterNot { it.id == candidate.id } + candidate))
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
    FullPage(if (existing == null) kind.title() else if (canSave) "Editar ${kind.title().lowercase()}" else kind.title(), ::close, actions = {
        if (existing != null && onAttachments != null) IconButton(onClick = onAttachments, enabled = !saving) {
            Icon(Icons.Rounded.AttachFile, "Anexos do lançamento")
        }
        if (existing != null && canDelete) IconButton(enabled = !saving && !submitted, onClick = { delete = true }) { Icon(Icons.Rounded.DeleteOutline, "Excluir lançamento") }
        if (canSave) IconButton(enabled = !saving && !submitted, onClick = ::save) { Icon(Icons.Rounded.Check, "Salvar") }
    }) { padding ->
        Column(Modifier.padding(padding)) {
            if (!canSave) Text("Salvamento indisponível pelas permissões deste aparelho.",
                Modifier.padding(horizontal = 20.dp), style = MaterialTheme.typography.bodySmall)
            position.error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 20.dp)) }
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
                    val catalog = EntryContext.compatibleFuels(ledger, vehicleId)
                    CompactPicker("Combustível", fuelType.ifBlank { "Selecionar combustível" }, Icons.Rounded.LocalGasStation, catalog.map { it.id to "${it.name} · ${it.unit.symbol}" }, { id -> val fuel = catalog.first { it.id == id }; selectedFuelId = id; fuelType = fuel.name; fuelEdited = true }, Modifier.fillMaxWidth())
                    if (catalog.isEmpty()) TextButton(onClick = { onManage("vehicles") }) { Text("Configurar combustíveis do veículo") }
                    if (catalog.find { it.id == selectedFuelId }?.unit?.let { it != FuelUnit.LITER } == true) Text("Lançamentos nesta unidade ainda não são suportados.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    Box(Modifier.bringIntoViewRequester(bringers.getValue("fuel"))) { FuelInputRow(price, liters, amount, ::changeFuel, fieldFocus) }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Text("Tanque cheio", Modifier.weight(1f))
                        Switch(checked = fullTank, onCheckedChange = { fullTank = it }, modifier = Modifier.semantics { contentDescription = "Tanque cheio" })
                    }
                } else {
                    if (kind != EntryKind.OTHER || categories.size > 1) Choice(if (kind == EntryKind.SERVICE) "Tipo de serviço / despesa" else "Categoria", categoryId, categories.filter { kind != EntryKind.SERVICE || it.name != "Combustível" || it.id == existing?.categoryId }.map { it.id to it.name }, { categoryId = it })
                    if (kind == EntryKind.OTHER) OutlinedTextField(description, { description = it.take(120) }, placeholder = { Text("Qual despesa?") }, modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Qual despesa?" }, singleLine = true)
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
                    ValuePaymentRow(ledger, amount, { amount = it.take(16) }, paymentId, { paymentId = it }, if (kind == EntryKind.SERVICE && itemDrafts.isNotEmpty()) itemTotal?.let(Money::format) ?: "Preencha os procedimentos" else null, Modifier.focusRequester(fieldFocus.getValue("amount")).bringIntoViewRequester(bringers.getValue("amount")))
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                OutlinedButton(onClick = { stationPicker = true }, modifier = Modifier.weight(1f).heightIn(min = 52.dp)) {
                    Icon(Icons.Rounded.LocationOn, null); Spacer(Modifier.width(8.dp)); Text(merchant.ifBlank { if (kind == EntryKind.FUEL) "Posto (opcional)" else "Estabelecimento (opcional)" }, Modifier.weight(1f)); Icon(Icons.Rounded.ChevronRight, if (kind == EntryKind.FUEL) "Selecionar posto" else "Selecionar estabelecimento")
                }
                PositionButton(position, latitude != null) { latitude = null; longitude = null; positionEdited = true }
                if (merchant.isNotBlank()) IconButton(onClick = { merchantEdited = true; merchant = ""; merchantId = null; place = ""; if (!positionEdited) { latitude = null; longitude = null } }) { Icon(Icons.Rounded.Close, "Limpar local") }
                }
                if (space == Space.CAR) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val drivers = ledger.drivers.filter { !it.archived || it.id == existing?.driverId }
                        CompactPicker("Motorista", compactDriverName(drivers, driverId), Icons.Rounded.PersonOutline, listOf("" to "Nenhum") + drivers.map { it.id to it.name }, { driverId = it; driverEdited = true }, Modifier.weight(1f), onManage = { onManage("drivers") })
                        if (kind == EntryKind.FUEL) PaymentPicker(ledger, paymentId, { paymentId = it }, Modifier.weight(1f))
                    }
                }
                if (!advanced) TextButton(onClick = { advanced = true }, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Rounded.ExpandMore, null)
                    Text(" Mais opções")
                }
                AnimatedVisibility(visible = advanced, enter = fadeIn(tween(150))) {
                    Column(
                        Modifier.fillMaxWidth().bringIntoViewRequester(bringers.getValue("options")),
                        verticalArrangement = Arrangement.spacedBy(if (kind == EntryKind.FUEL) 10.dp else 12.dp)
                    ) {
                        if (kind != EntryKind.OTHER) existing?.externalSource?.let { source -> Text("Importado do Drivvo${if (source.volumeDerived) " · volume derivado" else ""}" + source.originalDriver?.let { " · motorista de origem: $it" }.orEmpty() + source.originalPayment?.let { " · pagamento de origem: $it" }.orEmpty(), style = MaterialTheme.typography.bodySmall) }
                        if (space == Space.CAR && kind != EntryKind.FUEL) OutlinedTextField(odometer, { odometer = it.take(16) }, label = { Text("Hodômetro (${vehicles.find { it.id == vehicleId }?.distanceUnit?.symbol ?: "km"}, opcional)") }, modifier = Modifier.fillMaxWidth().focusRequester(fieldFocus.getValue("odometer")).bringIntoViewRequester(bringers.getValue("odometer")), singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                        if (kind == EntryKind.FUEL) Toggle("Não registrei o abastecimento anterior", missed, { missed = it }, "Reinicia o cálculo para não distorcer a média.")
                        OutlinedTextField(note, { note = it.take(2000) }, label = { Text("Observações (opcional)") }, modifier = Modifier.fillMaxWidth(), minLines = if (kind == EntryKind.OTHER) 1 else 2, maxLines = 5)
                        attachmentOptions()
                        if (canSave && canCreateRelated && kind != EntryKind.OTHER) TextButton(onClick = { paymentDialog = true }) { Text("Cadastrar pagamento") }
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
        }
    }
    if (discard) AlertDialog(onDismissRequest = { discard = false }, title = { Text("Descartar alterações?") }, confirmButton = { TextButton(onClick = onClose) { Text("Descartar") } }, dismissButton = { TextButton(onClick = { discard = false }) { Text("Continuar editando") } })
    if (delete && existing != null && canDelete) AlertDialog(onDismissRequest = { delete = false }, title = { Text("Excluir lançamento?") }, text = { Text("Ele será removido do histórico e dos relatórios.") }, confirmButton = { TextButton(onClick = { onDelete(existing.id) }) { Text("Excluir") } }, dismissButton = { TextButton(onClick = { delete = false }) { Text("Cancelar") } })
    if (stationPicker) MerchantPicker(ledger, kind == EntryKind.FUEL, saving, { stationPicker = false }, { selected -> merchantEdited = true; merchantId = selected.id; merchant = selected.name; place = selected.address; if (!positionEdited) { latitude = selected.latitude; longitude = selected.longitude }; stationPicker = false }, { candidate, selected -> onMerchant(candidate.copy(sectors = candidate.sectors + kind), selected) }, saveMessage = saveMessage, sector = kind, canCreate = canSave && canCreateRelated)
    if (paymentDialog && canSave && canCreateRelated) PaymentEditor(null, { paymentDialog = false }) { paymentId = it.id; onPayment(it); paymentDialog = false }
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
