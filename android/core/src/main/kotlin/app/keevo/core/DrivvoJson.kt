package app.keevo.core

import kotlinx.serialization.json.*
import java.math.BigDecimal
import java.math.RoundingMode
import java.security.MessageDigest
import java.time.*
import java.time.format.DateTimeFormatter

/** External input stays separate from the Keevo backup format and never replaces Ledger. */
data class DrivvoDriverRef(val id: String, val name: String)
data class DrivvoJsonDocument(internal val records: List<JsonObject>) {
    val recordCount: Int get() = records.size
    val drivers: List<DrivvoDriverRef> get() = records.mapNotNull { record ->
        val driver = record["motorista"] as? JsonObject
        val id = (driver?.get("id_motorista") as? JsonPrimitive)?.contentOrNull
        val name = (driver?.get("nome") as? JsonPrimitive)?.contentOrNull
        if (id != null && name != null) DrivvoDriverRef(id, name) else null
    }.distinctBy { it.id }
    val vehicleIds: List<String> get() = records.mapNotNull { it["id_veiculo"]?.jsonPrimitive?.contentOrNull }.distinct()
    fun plus(other: DrivvoJsonDocument) = DrivvoJsonDocument(records + other.records)
}
data class DrivvoJsonOptions(val vehicleMappings: Map<String, String>, val scope: String = "local", val zoneId: String = ZoneId.systemDefault().id,
    val deriveMissingVolume: Boolean = false, val skipInvalid: Boolean = false, val allowSharedDestination: Boolean = false,
    val includePossibleCsvDuplicates: Boolean = false, val driverMappings: Map<String, String> = emptyMap())
data class DrivvoJsonPreview(val ledger: Ledger, val found: Int, val added: Int, val duplicates: Int, val conflicts: Int, val possibleCsvDuplicates: Int,
    val issues: List<String>, val warnings: List<String>, val merchants: Int, val procedures: Int, val derivedVolumes: Int, val totalCents: Long)

object DrivvoJson {
    private val json = Json { isLenient = false }
    private fun JsonObject.text(key: String): String? = (get(key) as? JsonPrimitive)?.contentOrNull?.takeUnless { it.isBlank() }
    private fun JsonObject.decimal(key: String): BigDecimal? = text(key)?.let { value ->
        require(value.length <= 40) { "Número acima do limite." }
        (value.replace(',', '.').toBigDecimalOrNull() ?: throw IllegalArgumentException("Campo numérico inválido: $key.")).stripTrailingZeros()
    }
    private fun JsonObject.flag(key: String): Boolean = when (text(key)?.lowercase()) { null, "0", "false", "nao", "não", "" -> false; "1", "true", "sim" -> true; else -> throw IllegalArgumentException("Marcação inválida: $key.") }
    fun read(text: String): DrivvoJsonDocument {
        require(text.toByteArray().size <= Backups.MAX_BYTES) { "O JSON excede 20 MB." }
        val root = try { json.parseToJsonElement(text.removePrefix("\uFEFF")) } catch (_: Exception) { throw IllegalArgumentException("JSON externo inválido.") }
        require((root as? JsonObject)?.get("format")?.jsonPrimitive?.contentOrNull != "keevo-backup") { "Este é um backup Keevo. Use Restaurar backup JSON." }
        val result = mutableListOf<JsonObject>(); var nodes = 0
        fun walk(value: JsonElement, depth: Int) {
            require(depth <= 24 && ++nodes <= 500000) { "Estrutura JSON muito extensa." }
            when (value) {
                is JsonArray -> value.forEach { walk(it, depth + 1) }
                is JsonObject -> if ("id_abastecimento" in value || "id_servico" in value) result.add(value) else value.values.forEach { walk(it, depth + 1) }
                else -> Unit
            }
        }
        walk(root, 0)
        require(result.isNotEmpty() && result.size <= 100000) { "Não encontrei id_abastecimento ou id_servico neste JSON." }
        return DrivvoJsonDocument(result)
    }
    private fun canonical(value: JsonElement): String = when (value) { is JsonObject -> value.toSortedMap().entries.joinToString("", "{", "}") { "${it.key}:${canonical(it.value)};" }; is JsonArray -> value.joinToString(",", "[", "]") { canonical(it) }; else -> value.toString() }
    fun hash(text: String): String = MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }
    private fun cents(value: BigDecimal): Long = value.setScale(2, RoundingMode.HALF_UP).movePointRight(2).longValueExact().also { require(it in 0..MAX_CENTS) { "Valor fora do limite." } }
    private fun date(value: String, zone: ZoneId): Pair<OffsetDateTime, Boolean> {
        runCatching { OffsetDateTime.parse(value) }.getOrNull()?.let { return it to true }
        for (formatter in listOf(DateTimeFormatter.ISO_LOCAL_DATE_TIME, DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss"), DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss.SSS"))) {
            runCatching { LocalDateTime.parse(value, formatter).atZone(zone).toOffsetDateTime() }.getOrNull()?.let { return it to true }
        }
        runCatching { LocalDate.parse(value).atStartOfDay(zone).toOffsetDateTime() }.getOrNull()?.let { return it to false }
        throw IllegalArgumentException("Data do evento inválida ou formato não suportado.")
    }
    fun preview(original: Ledger, document: DrivvoJsonDocument, options: DrivvoJsonOptions): DrivvoJsonPreview {
        require(options.scope.isNotBlank() && options.scope.length <= 120) { "Informe um escopo de origem válido." }
        val assigned = document.vehicleIds.mapNotNull { options.vehicleMappings[it]?.takeIf(String::isNotBlank) }
        require(options.allowSharedDestination || assigned.distinct().size == assigned.size) { "Dois veículos de origem foram associados ao mesmo destino. Confirme essa escolha explicitamente." }
        val zone = ZoneId.of(options.zoneId)
        var ledger = original
        var added = 0; var duplicates = 0; var conflicts = 0; var possible = 0; var procedures = 0; var derived = 0; var total = 0L
        val origins = original.expenses.mapNotNull { e -> e.externalSource?.key?.let { it to e } }.toMap().toMutableMap()
        val issues = mutableListOf<String>(); val warnings = mutableSetOf<String>(); val originalMerchants = original.merchants.size
        val knownKeys = setOf("id_abastecimento", "id_servico", "id_unico", "id_veiculo", "data", "data_acao", "odometro", "combustivel", "id_combustivel", "id_tipo_combustivel", "valor_total", "preco", "volume", "desconto", "tanque_cheio", "esqueceu_anterior", "observacao", "forma_pagamento", "motorista", "posto_combustivel", "local", "tipos_servico", "id_usuario_acao", "id_tipo_motivo")
        document.records.forEachIndexed { index, record ->
            try {
                require(!("id_abastecimento" in record && "id_servico" in record)) { "Tipo de registro ambíguo." }
                val fuelRecord = "id_abastecimento" in record
                val externalVehicle = record.text("id_veiculo") ?: error("Veículo de origem ausente.")
                val target = options.vehicleMappings[externalVehicle] ?: error("Associe o veículo de origem a um veículo Keevo.")
                val vehicle = ledger.vehicles.find { it.id == target && !it.archived } ?: error("Veículo de destino inexistente ou arquivado.")
                require(vehicle.distanceUnit == DistanceUnit.KM) { "Importação Drivvo atual requer destino em quilômetros; não converte unidades." }
                val recordId = record.text(if (fuelRecord) "id_abastecimento" else "id_servico") ?: error("Identificador externo ausente.")
                val source = ExternalSource(kind = if (fuelRecord) "fuel" else "service", recordId = record.text("id_unico") ?: recordId, originalRecordId = recordId, vehicleId = externalVehicle, scope = options.scope,
                    fingerprint = hash(canonical(record)), originalUniqueId = record.text("id_unico"), originalDate = record.text("data"), sourceModifiedAt = record.text("data_acao"))
                val existing = origins[source.key]
                if (existing != null) {
                    if (existing.externalSource!!.fingerprint == source.fingerprint) duplicates++ else conflicts++
                    return@forEachIndexed
                }
                val extra = record.keys - knownKeys
                if (extra.isNotEmpty()) warnings += "Campos de origem não utilizados: ${extra.sorted().joinToString(", ")}. Não alteram os cálculos."
                require(!record.flag("media_separada")) { "Média separada de consumo ainda não suportada neste registro." }
                require((record["arquivos"] as? JsonArray)?.isEmpty() != false) { "Anexos não suportados neste registro; os arquivos não serão baixados." }
                val unsupported = record.any { (key, value) ->
                    val relevant = key.contains("_dois") || key.contains("_tres") || key.contains("recarga") || key.contains("eletric") || key.contains("sem_custo") || key.contains("gratuit") || key.contains("parcela")
                    val primitive = (value as? JsonPrimitive)?.contentOrNull
                    val inactive = value == JsonNull || value.toString() in listOf("[]", "{}") || primitive.isNullOrBlank() || primitive == "false" || primitive.toBigDecimalOrNull()?.compareTo(BigDecimal.ZERO) == 0
                    relevant && !inactive && !(key in setOf("parcelas", "numero_parcelas", "quantidade_parcelas", "qtd_parcelas") && primitive?.toBigDecimalOrNull()?.let { it <= BigDecimal.ONE } == true)
                }
                require(!unsupported) { "Combustível secundário/terciário, recarga, gratuidade ou parcelamento não suportado neste registro." }
                val at = date(record.text("data") ?: error("Data do evento ausente."), zone)
                val odometer = record.decimal("odometro")?.also { require(it >= BigDecimal.ZERO && it.scale() <= 3) { "Hodômetro inválido." } }?.toPlainString()
                val note = record.text("observacao").orEmpty(); require(note.length <= 2000) { "Observação acima do limite." }
                val discount = record.decimal("desconto") ?: BigDecimal.ZERO; require(discount >= BigDecimal.ZERO) { "Desconto inválido." }
                val items = if (!fuelRecord) (record["tipos_servico"] as? JsonArray)?.map { element ->
                    val item = element as? JsonObject ?: error("Procedimento inválido.")
                    ServiceItem(id = "drivvo-item-${hash(source.key + ":" + (item.text("id_servico_tipo_servico") ?: item.text("id_unico") ?: error("Procedimento sem identidade.")))}",
                        name = item.text("nome") ?: error("Procedimento sem nome."), amountCents = cents(item.decimal("valor") ?: error("Procedimento sem valor.")), sourceId = item.text("id_tipo_servico"))
                }.orEmpty() else emptyList()
                require(fuelRecord || items.isNotEmpty()) { "Serviço sem procedimentos." }
                val itemTotal = items.fold(0L) { a, item -> Math.addExact(a, item.amountCents) }
                val suppliedTotal = record.decimal("valor_total")
                val amount = if (fuelRecord) cents(suppliedTotal ?: error("Abastecimento sem valor total.")) else suppliedTotal?.let(::cents) ?: itemTotal
                if (suppliedTotal != null && suppliedTotal.compareTo(BigDecimal.valueOf(amount, 2)) != 0) warnings += "Totais de origem com frações de centavo foram arredondados para centavos (HALF_UP). Volumes derivados usam esse total; o valor original é preservado."
                require(amount > 0) { "Eventos sem custo não são suportados nesta etapa." }
                Automotive.validateItems(items, amount)
                require(fuelRecord || discount == BigDecimal.ZERO || suppliedTotal != null) { "Desconto do serviço sem total explícito exige revisão." }
                val price = if (fuelRecord) record.decimal("preco") else null
                val suppliedVolume = if (fuelRecord) record.decimal("volume") else null
                val fuelName = (record["combustivel"] as? JsonObject)?.text("nome") ?: record.text("combustivel").orEmpty()
                val matchedFuel = ledger.fuels.find { it.id == fuelAlias(fuelName) } ?: ledger.fuels.find { normalized(it.name) == normalized(fuelName) }
                require(!fuelRecord || matchedFuel?.unit == FuelUnit.LITER) { "Combustível desconhecido ou unidade ainda não suportada. Cadastre/associe um combustível líquido." }
                val volume = if (!fuelRecord) null else suppliedVolume ?: run {
                    require(options.deriveMissingVolume && discount == BigDecimal.ZERO && price != null && price > BigDecimal.ZERO) { "Volume ausente: derivação requer consentimento, preço positivo e registro simples sem desconto." }
                    BigDecimal.valueOf(amount, 2).divide(price, 3, RoundingMode.HALF_UP)
                }
                require(volume == null || (volume > BigDecimal.ZERO && volume.scale() <= 3)) { "Volume inválido ou precisão não suportada." }
                require(price == null || (price > BigDecimal.ZERO && price.scale() <= 3)) { "Preço inválido." }
                val candidateCsv = ledger.expenses.any { e -> e.externalSource == null && e.importKey != null && e.vehicleId == target && e.amountCents == amount && e.occurredAt.take(10) == at.first.toString().take(10) && e.odometer?.toBigDecimalOrNull() == odometer?.toBigDecimalOrNull() }
                if (candidateCsv) { possible++; if (!options.includePossibleCsvDuplicates) return@forEachIndexed }
                val location = record[if (fuelRecord) "posto_combustivel" else "local"] as? JsonObject
                val locationName = location?.text("nome")
                val address = location?.text("endereco").orEmpty()
                val lat = location?.decimal("latitude")?.toDouble(); val lon = location?.decimal("longitude")?.toDouble()
                require((lat == null) == (lon == null) && (lat == null || (lat.isFinite() && lat in -90.0..90.0 && lon!!.isFinite() && lon in -180.0..180.0))) { "Coordenadas do local inválidas." }
                val locationId = location?.text(if (fuelRecord) "id_posto_combustivel" else "id_local")?.let { "${options.scope}:${if (fuelRecord) "station" else "place"}:$it" }
                val merchant = locationName?.let { name -> Automotive.findMerchant(ledger, name, address, lat, lon, locationId) ?: Merchant(name = name, kind = if (fuelRecord) MerchantKind.STATION else MerchantKind.WORKSHOP, address = address, latitude = lat, longitude = lon, origin = "drivvo", sourceId = locationId) }
                val category = ledger.categories.find { it.space == Space.CAR && it.name == if (fuelRecord) "Combustível" else "Manutenção" } ?: error("Cadastre a categoria automotiva de destino.")
                val sourcePayment = (record["forma_pagamento"] as? JsonObject)?.text("nome") ?: record.text("forma_pagamento")
                val safePayment = sourcePayment?.replace(Regex("[0-9]{5,}"), "••••")
                val paymentType = when (normalized(sourcePayment.orEmpty())) { "pix" -> PaymentType.PIX; "cash", "dinheiro", "money" -> PaymentType.CASH; else -> PaymentType.UNKNOWN }
                val sourcePaymentId = (record["forma_pagamento"] as? JsonObject)?.text("id_forma_pagamento") ?: safePayment
                val paymentId = sourcePaymentId?.let { "drivvo-payment-${hash(options.scope + ":" + it)}" } ?: "unknown-import"
                val payment = ledger.payments.find { it.id == paymentId } ?: PaymentMethod(id = paymentId, type = paymentType, name = safePayment?.take(120)?.takeIf(String::isNotBlank) ?: "Não informado (Drivvo)")
                val driver = record["motorista"] as? JsonObject
                val driverId = driver?.text("id_motorista")?.let { options.driverMappings[it] }
                require(driverId == null || ledger.drivers.any { it.id == driverId && !it.archived }) { "Motorista de destino inexistente." }
                val importedSource = source.copy(suppliedVolume = suppliedVolume?.toPlainString(), suppliedPrice = price?.toPlainString(), suppliedTotal = suppliedTotal?.toPlainString(), volumeDerived = fuelRecord && suppliedVolume == null,
                    originalPayment = sourcePayment?.replace(Regex("[0-9]{5,}"), "••••"), originalDriver = driver?.text("nome") ?: record.text("motorista"))
                val serviceCatalog = ledger.serviceTypes.toMutableList()
                val mappedItems = items.map { item ->
                    val type = serviceCatalog.find { it.name.equals(item.name, true) } ?: ServiceType(id = "drivvo-service-${hash(options.scope + ":" + (item.sourceId ?: item.name))}", name = item.name).also { serviceCatalog += it }
                    item.copy(serviceTypeId = type.id)
                }
                val expense = Expense(id = "drivvo-json-${hash(source.key)}", space = Space.CAR, categoryId = category.id, amountCents = amount, occurredAt = at.first.toString(), zoneId = zone.id,
                    paymentId = payment.id, merchantId = merchant?.id, vehicleId = target, note = note, place = address, latitude = lat, longitude = lon,
                    fuelLiters = volume?.toPlainString(), odometer = odometer, fuelType = matchedFuel?.name ?: fuelName, fullTank = fuelRecord && record.flag("tanque_cheio"),
                    entryKind = if (fuelRecord) EntryKind.FUEL else EntryKind.SERVICE, unitPrice = price?.toPlainString(), missedPrevious = fuelRecord && record.flag("esqueceu_anterior"),
                    fuelId = if (fuelRecord) matchedFuel?.id else null, driverId = driverId, serviceItems = mappedItems, discountCents = cents(discount), externalSource = importedSource, timeKnown = at.second)
                val changed = ledger.copy(expenses = ledger.expenses + expense, serviceTypes = serviceCatalog,
                    merchants = if (merchant != null && ledger.merchants.none { it.id == merchant.id }) ledger.merchants + merchant else ledger.merchants,
                    payments = if (ledger.payments.none { it.id == payment.id }) ledger.payments + payment else ledger.payments)
                Backups.validate(changed.copy(expenses = listOf(expense)))
                origins[source.key] = expense
                ledger = changed; added++; procedures += items.size; if (importedSource.volumeDerived) derived++; total = Math.addExact(total, amount)
            } catch (e: Exception) { issues += "Registro ${index + 1}: ${e.message ?: "dados inválidos"}" }
        }
        val mappings = options.vehicleMappings.filter { (_, id) -> ledger.vehicles.any { it.id == id } }.map { (external, target) -> VehicleMapping(externalVehicleId = external, vehicleId = target, scope = options.scope) }
        ledger = ledger.copy(vehicleMappings = ledger.vehicleMappings.filterNot { old -> mappings.any { it.scope == old.scope && it.externalVehicleId == old.externalVehicleId } } + mappings)
        Backups.validate(ledger)
        return DrivvoJsonPreview(ledger, document.records.size, added, duplicates, conflicts, possible, issues, warnings.toList(), ledger.merchants.size - originalMerchants, procedures, derived, total)
    }
}
