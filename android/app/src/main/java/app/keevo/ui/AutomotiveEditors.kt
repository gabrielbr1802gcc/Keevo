package app.keevo.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.keevo.core.*

fun VehicleType.label() = when (this) { VehicleType.UNSPECIFIED -> "Não informado"; VehicleType.CAR -> "Carro"; VehicleType.MOTORCYCLE -> "Motocicleta"; VehicleType.TRUCK -> "Caminhão"; VehicleType.UTILITY -> "Utilitário"; VehicleType.OTHER -> "Outro" }
fun Propulsion.label() = when (this) { Propulsion.UNSPECIFIED -> "Não informado"; Propulsion.COMBUSTION -> "Combustão"; Propulsion.FLEX -> "Flex"; Propulsion.HYBRID -> "Híbrido (cadastro)"; Propulsion.ELECTRIC -> "Elétrico (cadastro)" }
@Composable fun FoldSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    var open by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { TextButton(onClick = { open = !open }, modifier = Modifier.fillMaxWidth()) { Text("${if (open) "−" else "+"} $title") }; if (open) content() }
}
@Composable fun DecimalEntry(value: String, onChange: (String) -> Unit, label: String) {
    OutlinedTextField(value, { onChange(it.take(16)) }, label = { Text(label) }, modifier = Modifier.fillMaxWidth(), singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
}
@Composable fun VehicleEditor(ledger: Ledger, existing: Vehicle?, onClose: () -> Unit, onSave: (Vehicle) -> Unit) {
    var name by remember { mutableStateOf(existing?.name.orEmpty()) }; var type by remember { mutableStateOf(existing?.type ?: VehicleType.CAR) }
    var brand by remember { mutableStateOf(existing?.brand.orEmpty()) }; var model by remember { mutableStateOf(existing?.model.orEmpty()) }
    var year by remember { mutableStateOf(existing?.manufactureYear?.toString().orEmpty()) }; var modelYear by remember { mutableStateOf(existing?.modelYear?.toString().orEmpty()) }
    var propulsion by remember { mutableStateOf(existing?.propulsion ?: Propulsion.UNSPECIFIED) }; var fuels by remember { mutableStateOf(existing?.fuelIds ?: emptySet()) }
    var capacity by remember { mutableStateOf(existing?.tankCapacity.orEmpty()) }; var tanks by remember { mutableStateOf(existing?.additionalTanks?.joinToString("; ").orEmpty()) }
    var unit by remember { mutableStateOf(existing?.distanceUnit ?: DistanceUnit.KM) }; var initial by remember { mutableStateOf(existing?.initialOdometer.orEmpty()) }
    var plate by remember { mutableStateOf(existing?.plate.orEmpty()) }; var vin by remember { mutableStateOf(existing?.vin.orEmpty()) }; var renavam by remember { mutableStateOf(existing?.renavam.orEmpty()) }
    var acquisition by remember { mutableStateOf(existing?.acquisitionCents?.let(Money::input).orEmpty()) }; var sale by remember { mutableStateOf(existing?.saleCents?.let(Money::input).orEmpty()) }
    var bought by remember { mutableStateOf(existing?.acquisitionDate.orEmpty()) }; var sold by remember { mutableStateOf(existing?.saleDate.orEmpty()) }
    var note by remember { mutableStateOf(existing?.note.orEmpty()) }; var speed by remember { mutableStateOf(existing?.speedLimit?.toString().orEmpty()) }; var error by remember { mutableStateOf("") }
    FullPage(if (existing == null) "Novo veículo" else "Editar veículo", onClose) { padding ->
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState()).imePadding().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            TextEntry(name, { name = it.take(120) }, "Nome ou apelido")
            Choice("Tipo", type, VehicleType.entries.map { it to it.label() }, { type = it })
            FoldSection("Marca, modelo e ano") {
                TextEntry(brand, { brand = it.take(120) }, "Marca (opcional)"); TextEntry(model, { model = it.take(120) }, "Modelo (opcional)")
                TextEntry(year, { year = it.filter(Char::isDigit).take(4) }, "Ano de fabricação"); TextEntry(modelYear, { modelYear = it.filter(Char::isDigit).take(4) }, "Ano do modelo")
            }
            FoldSection("Combustível e características") {
                Choice("Propulsão", propulsion, Propulsion.entries.map { it to it.label() }, { propulsion = it })
                Text("Combustíveis compatíveis", style = MaterialTheme.typography.titleSmall)
                ledger.fuels.filter { !it.archived || it.id in fuels }.forEach { fuel -> Row { Checkbox(fuel.id in fuels, { fuels = if (it) fuels + fuel.id else fuels - fuel.id }); Text(fuel.name + " · " + fuel.unit.symbol, Modifier.padding(top = 12.dp)) } }
                DecimalEntry(capacity, { capacity = it }, "Capacidade do tanque (L, opcional)")
                TextEntry(tanks, { tanks = it }, "Tanques adicionais (L, separados por ;)")
                if (existing != null && ledger.expenses.any { it.vehicleId == existing.id }) Text("Unidade de distância: ${unit.symbol}. Preservada por haver histórico.", style = MaterialTheme.typography.bodySmall)
                else Choice("Unidade de distância", unit, DistanceUnit.entries.map { it to it.symbol }, { unit = it })
                DecimalEntry(initial, { initial = it }, "Hodômetro inicial (${unit.symbol})")
                Text("Recargas elétricas e horímetro ainda não têm fluxo de lançamento. O cadastro de propulsão não habilita cálculos incompletos.", style = MaterialTheme.typography.bodySmall)
            }
            FoldSection("Documentação opcional") { TextEntry(plate, { plate = it.take(20) }, "Placa"); TextEntry(vin, { vin = it.take(40) }, "Chassi / VIN"); TextEntry(renavam, { renavam = it.take(30) }, "Renavam") }
            FoldSection("Aquisição e venda") { DecimalEntry(acquisition, { acquisition = it }, "Valor de aquisição (R$)"); TextEntry(bought, { bought = it }, "Aquisição (AAAA-MM-DD)"); DecimalEntry(sale, { sale = it }, "Valor de venda (R$)"); TextEntry(sold, { sold = it }, "Venda (AAAA-MM-DD)") }
            FoldSection("Informações adicionais") { TextEntry(note, { note = it.take(2000) }, "Observação"); TextEntry(speed, { speed = it.filter(Char::isDigit).take(3) }, "Limite de velocidade (${unit.symbol}/h)") }
            if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
            Button(onClick = {
                try {
                    val vehicle = (existing ?: Vehicle(name = name.trim())).copy(name = name.trim(), type = type, brand = brand.trim(), model = model.trim(), manufactureYear = year.takeIf(String::isNotBlank)?.toInt(), modelYear = modelYear.takeIf(String::isNotBlank)?.toInt(), propulsion = propulsion, fuelIds = fuels,
                        tankCapacity = capacity.takeIf(String::isNotBlank)?.replace(',', '.'), additionalTanks = tanks.split(';').map(String::trim).filter(String::isNotEmpty).map { it.replace(',', '.') }, distanceUnit = unit, initialOdometer = initial.takeIf(String::isNotBlank)?.replace(',', '.'),
                        plate = plate.trim(), vin = vin.trim(), renavam = renavam.trim(), acquisitionCents = acquisition.takeIf(String::isNotBlank)?.let(Money::parse), saleCents = sale.takeIf(String::isNotBlank)?.let(Money::parse), acquisitionDate = bought.takeIf(String::isNotBlank), saleDate = sold.takeIf(String::isNotBlank), note = note, speedLimit = speed.takeIf(String::isNotBlank)?.toInt(), updatedAt = now())
                    Backups.validate(ledger.copy(vehicles = ledger.vehicles.filterNot { it.id == vehicle.id } + vehicle)); onSave(vehicle)
                } catch (e: Exception) { error = e.message ?: "Confira os dados do veículo." }
            }, modifier = Modifier.fillMaxWidth()) { Text("Salvar veículo") }
        }
    }
}
@Composable fun DriverEditor(existing: Driver?, onClose: () -> Unit, onSave: (Driver) -> Unit) {
    var name by remember { mutableStateOf(existing?.name.orEmpty()) }; var note by remember { mutableStateOf(existing?.note.orEmpty()) }
    AlertDialog(onDismissRequest = onClose, title = { Text("Motorista") }, text = { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { TextEntry(name, { name = it.take(120) }, "Nome ou apelido"); TextEntry(note, { note = it.take(2000) }, "Observação (opcional)") } }, confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = { onSave((existing ?: Driver(name = name.trim())).copy(name = name.trim(), note = note, updatedAt = now())) }) { Text("Salvar motorista") } }, dismissButton = { TextButton(onClick = onClose) { Text("Cancelar") } })
}
@Composable fun FuelEditor(existing: Fuel?, onClose: () -> Unit, onSave: (Fuel) -> Unit) {
    var name by remember { mutableStateOf(existing?.name.orEmpty()) }; var category by remember { mutableStateOf(existing?.category ?: FuelCategory.LIQUID) }; var unit by remember { mutableStateOf(existing?.unit ?: FuelUnit.LITER) }
    AlertDialog(onDismissRequest = onClose, title = { Text("Combustível") }, text = { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        TextEntry(name, { name = it.take(120) }, "Nome"); Choice("Categoria", category, FuelCategory.entries.map { it to when(it) { FuelCategory.LIQUID -> "Líquido"; FuelCategory.GAS -> "Gasoso"; FuelCategory.ELECTRIC -> "Eletricidade"; FuelCategory.OTHER -> "Outro" } }, { category = it })
        if (existing == null) Choice("Unidade", unit, FuelUnit.entries.map { it to it.symbol }, { unit = it }) else Text("Unidade: ${unit.symbol} (preservada para manter o histórico)")
        if (unit != FuelUnit.LITER) Text("Catálogo preparado. Lançamentos e consumo nesta unidade ainda não estão disponíveis.", style = MaterialTheme.typography.bodySmall)
    } }, confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = { onSave((existing ?: Fuel(name = name.trim())).copy(name = name.trim(), category = category, unit = unit, updatedAt = now())) }) { Text("Salvar combustível") } }, dismissButton = { TextButton(onClick = onClose) { Text("Cancelar") } })
}
@Composable fun MerchantEditor(existing: Merchant?, defaultKind: MerchantKind, onClose: () -> Unit, saving: Boolean = false, saveMessage: String? = null, embedded: Boolean = false, initialSectors: Set<EntryKind> = existing?.sectors.orEmpty(), onDirtyChanged: (Boolean) -> Unit = {}, onSave: (Merchant) -> Unit) {
    var name by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(existing?.name.orEmpty()) }
    var address by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(existing?.address.orEmpty()) }
    var kind by remember { mutableStateOf(existing?.kind ?: defaultKind) }
    var lat by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(existing?.latitude?.toString().orEmpty()) }
    var lon by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(existing?.longitude?.toString().orEmpty()) }
    var sectors by remember { mutableStateOf(initialSectors) }
    val position = rememberPositionCapture { latitude, longitude -> lat = latitude.toString(); lon = longitude.toString() }
    var error by remember { mutableStateOf("") }
    var submitted by remember { mutableStateOf(false) }
    LaunchedEffect(name, address, kind, lat, lon, sectors) { onDirtyChanged(name != existing?.name.orEmpty() || address != existing?.address.orEmpty() || lat != existing?.latitude?.toString().orEmpty() || lon != existing?.longitude?.toString().orEmpty() || kind != (existing?.kind ?: defaultKind) || sectors != initialSectors) }
    LaunchedEffect(saving) { if (!saving) { if (submitted) error = saveMessage ?: "Não foi possível salvar. Tente novamente."; submitted = false } }
    val submit: () -> Unit = {
        if (!saving && !submitted && name.isNotBlank()) {
            try {
                val latitude = lat.takeIf(String::isNotBlank)?.replace(',', '.')?.toDouble()
                val longitude = lon.takeIf(String::isNotBlank)?.replace(',', '.')?.toDouble()
                require((latitude == null) == (longitude == null) && (latitude == null || (latitude.isFinite() && latitude in -90.0..90.0 && longitude!!.isFinite() && longitude in -180.0..180.0))) { "Coordenadas inválidas." }
                submitted = true
                onSave((existing ?: Merchant(name = name.trim())).copy(name = name.trim(), address = address.trim(), kind = kind, latitude = latitude, longitude = longitude, sectors = sectors, updatedAt = now()))
            } catch (e: Exception) { submitted = false; error = e.message ?: "Confira os dados." }
        }
    }
    val fields: @Composable () -> Unit = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            TextEntry(name, { name = it.take(120) }, "Nome")
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { TextEntry(address, { address = it.take(500) }, "Endereço (opcional)") }
                PositionButton(position, lat.isNotBlank() && lon.isNotBlank()) { lat = ""; lon = "" }
            }
            position.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            if (!embedded) FoldSection("Setores") {
                EntryKind.entries.forEach { sector -> Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) { Checkbox(sector in sectors, { checked -> sectors = if (checked) sectors + sector else sectors - sector }); Text(sector.sectorLabel()) } }
            }
            if (!embedded) Choice("Tipo", kind, listOf(MerchantKind.GENERAL to "Local / estabelecimento", MerchantKind.STATION to "Posto", MerchantKind.WORKSHOP to "Oficina"), { kind = it })
            Text(if (lat.isNotBlank() && lon.isNotBlank()) "Localização salva" else "Localização opcional", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
            if (embedded) Button(enabled = name.isNotBlank() && !saving && !submitted, onClick = submit) { Text("Salvar estabelecimento") }
        }
    }
    if (embedded) fields() else AlertDialog(onDismissRequest = { if (!saving && !submitted) onClose() }, title = { Text("Estabelecimento") }, text = fields,
        confirmButton = { TextButton(enabled = name.isNotBlank() && !saving && !submitted, onClick = submit) { Text("Salvar estabelecimento") } },
        dismissButton = { TextButton(enabled = !saving && !submitted, onClick = onClose) { Text("Cancelar") } })
}
