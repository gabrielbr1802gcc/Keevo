package app.keevo.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.*
import java.math.BigDecimal
import java.time.*

@Serializable data class Backup(val format: String = "keevo-backup", val schemaVersion: Int = 4, val appVersion: String = "0.4.0-rc.3", val exportedAt: String = now(), val data: Ledger)

object Backups {
    const val MAX_BYTES = 20 * 1024 * 1024
    private val json = Json { prettyPrint = true; encodeDefaults = true; ignoreUnknownKeys = false; coerceInputValues = false }
    fun encode(ledger: Ledger): String { validate(ledger); return json.encodeToString(Backup(data = ledger)).also { require(it.toByteArray().size <= MAX_BYTES) { "O backup excede 20 MB." } } }
    fun decode(text: String): Ledger {
        require(text.toByteArray().size <= MAX_BYTES) { "O arquivo excede 20 MB." }
        val root = try { json.parseToJsonElement(text).jsonObject } catch (_: Exception) { throw IllegalArgumentException("JSON inválido.") }
        require(setOf("format", "schemaVersion", "appVersion", "exportedAt", "data").all { it in root }) { "Backup incompleto: faltam campos obrigatórios." }
        val data = runCatching { root.getValue("data").jsonObject }.getOrElse { throw IllegalArgumentException("Dados inválidos no backup.") }
        require(setOf("categories", "payments", "vehicles", "merchants", "expenses", "preferences", "filters", "presets").all { it in data }) { "Backup incompleto: faltam cadastros, lançamentos ou preferências." }
        val envelope = try { json.decodeFromString<Backup>(text) } catch (_: Exception) { throw IllegalArgumentException("JSON inválido ou estrutura incompatível com o Keevo.") }
        require(envelope.format == "keevo-backup") { "Este arquivo não é um backup do Keevo." }
        require(envelope.schemaVersion in 1..4) { "Versão de backup não suportada. Atualize o Keevo." }
        if (envelope.schemaVersion >= 2) require("reminders" in data) { "Backup incompleto: faltam os lembretes." }
        if (envelope.schemaVersion >= 3) require(setOf("drivers", "fuels", "serviceTypes", "reasons", "vehicleMappings").all { it in data }) { "Backup incompleto: faltam os cadastros automotivos." }
        timestamp(envelope.exportedAt)
        val migrated = if (envelope.schemaVersion == 1 && envelope.data.categories.none { it.space == Space.HOME && it.group == "Outras" })
            envelope.data.copy(categories = envelope.data.categories + Category(id = "HOME-Outras-Outras despesas", space = Space.HOME, group = "Outras", name = "Outras despesas", updatedAt = envelope.exportedAt)) else envelope.data
        // Schemas 1/2 did not persist this catalog. Stable defaults must not acquire
        // a different timestamp on each decode or during a physical migration.
        val stable = if ("fuels" !in data) migrated.copy(fuels = migrated.fuels.map { it.copy(updatedAt = envelope.exportedAt) }) else migrated
        validate(stable)
        return stable
    }
    private fun timestamp(value: String) { require(runCatching { OffsetDateTime.parse(value) }.isSuccess) { "Data/hora inválida no backup." } }
    private fun name(value: String) { require(value.isNotBlank() && value.length <= 120) { "Nome inválido (até 120 caracteres)." } }
    private fun ids(values: List<String>) { require(values.size <= 100_000 && values.all { it.isNotBlank() && it.length <= 200 } && values.toSet().size == values.size) { "Identificadores inválidos ou duplicados." } }
    fun validate(ledger: Ledger) {
        ids(ledger.categories.map { it.id }); ids(ledger.payments.map { it.id }); ids(ledger.vehicles.map { it.id }); ids(ledger.merchants.map { it.id }); ids(ledger.expenses.map { it.id }); ids(ledger.presets.map { it.id }); ids(ledger.reminders.map { it.id })
        require(ledger.categories.isNotEmpty() && ledger.payments.isNotEmpty()) { "O backup precisa de categorias e pagamentos." }
        ledger.categories.forEach { name(it.name); name(it.group); timestamp(it.updatedAt); require((it.space == Space.HOME && it.group in listOf("Contas da casa", "Alimentação", "Outras")) || (it.space == Space.CAR && it.group == "Carro")) { "Grupo de categoria inválido." } }
        ledger.payments.forEach { p -> name(p.name); timestamp(p.updatedAt); require(p.color in 0xFF000000L..0xFFFFFFFFL) { "Cor inválida." }; require(if (p.type == PaymentType.CARD) p.lastFour.matches(Regex("[0-9]{4}")) else p.lastFour.isEmpty()) { "Cartão deve conter somente os 4 últimos dígitos." } }
        ids(ledger.drivers.map { it.id }); ids(ledger.fuels.map { it.id }); ids(ledger.serviceTypes.map { it.id }); ids(ledger.reasons.map { it.id })
        val fuelIds = ledger.fuels.map { it.id }.toSet()
        ledger.fuels.forEach { name(it.name); timestamp(it.updatedAt) }
        ledger.drivers.forEach { name(it.name); timestamp(it.updatedAt); require(it.note.length <= 2000) { "Observação do motorista muito longa." } }
        ledger.serviceTypes.forEach { name(it.name) }; ledger.reasons.forEach { name(it.name) }
        fun decimal(value: String?) { if (value != null) require(value.length <= 16 && value.matches(Regex("[0-9]+(\\.[0-9]{1,3})?"))) { "Quantidade decimal inválida." } }
        ledger.vehicles.forEach { v ->
            name(v.name); timestamp(v.updatedAt)
            require(v.brand.length <= 120 && v.model.length <= 120 && v.note.length <= 2000 && v.plate.length <= 20 && v.vin.length <= 40 && v.renavam.length <= 30) { "Dados do veículo acima do limite." }
            require(listOf(v.manufactureYear, v.modelYear).all { it == null || it in 1886..2200 }) { "Ano inválido." }
            require(v.fuelIds.all { it in fuelIds }) { "Combustível do veículo inexistente." }
            decimal(v.initialOdometer); decimal(v.tankCapacity); v.additionalTanks.forEach { decimal(it) }
            require(v.additionalTanks.size <= 4 && listOfNotNull(v.tankCapacity).plus(v.additionalTanks).all { BigDecimal(it) > BigDecimal.ZERO }) { "Capacidade do tanque inválida." }
            require(listOf(v.acquisitionCents, v.saleCents).all { it == null || it in 0..MAX_CENTS }) { "Valor do veículo inválido." }
            listOfNotNull(v.acquisitionDate, v.saleDate).forEach { require(runCatching { LocalDate.parse(it) }.isSuccess) { "Data do veículo inválida." } }
            require(v.speedLimit == null || v.speedLimit in 1..500) { "Limite de velocidade inválido." }
        }
        ledger.merchants.forEach { m ->
            name(m.name); timestamp(m.updatedAt); require(m.address.length <= 500) { "Endereço muito longo." }
            require((m.latitude == null) == (m.longitude == null) && (m.latitude == null || (m.latitude.isFinite() && m.latitude in -90.0..90.0 && m.longitude!!.isFinite() && m.longitude in -180.0..180.0))) { "Coordenadas do estabelecimento inválidas." }
        }
        ledger.vehicleMappings.forEach { require(ledger.vehicles.any { v -> v.id == it.vehicleId } && it.externalVehicleId.isNotBlank() && it.externalVehicleId.length <= 200 && it.scope.length <= 120) { "Mapeamento de veículo inválido." } }
        require(ledger.vehicleMappings.map { "${it.provider}:${it.scope}:${it.externalVehicleId}" }.distinct().size == ledger.vehicleMappings.size) { "Mapeamentos duplicados." }
        val sources = ledger.expenses.mapNotNull { it.externalSource?.key }; require(sources.distinct().size == sources.size) { "Origem externa duplicada." }
        val categories = ledger.categories.associateBy { it.id }
        val payments = ledger.payments.map { it.id }.toSet()
        val vehicles = ledger.vehicles.map { it.id }.toSet()
        val merchants = ledger.merchants.map { it.id }.toSet()
        ledger.expenses.forEach { e ->
            require(e.amountCents in 1..MAX_CENTS && e.currency == "BRL") { "Valor ou moeda inválidos." }
            require(categories[e.categoryId]?.space == e.space && e.paymentId in payments) { "Categoria ou pagamento inexistente/incompatível." }
            require(e.merchantId == null || e.merchantId in merchants) { "Estabelecimento inexistente." }
            require(if (e.space == Space.CAR) e.vehicleId in vehicles else e.vehicleId == null) { "Veículo incompatível ou inexistente." }
            timestamp(e.occurredAt); timestamp(e.createdAt); timestamp(e.updatedAt)
            require(runCatching { ZoneId.of(e.zoneId) }.isSuccess) { "Fuso inválido." }
            require(e.note.length <= 2000 && e.place.length <= 500 && e.description.length <= 120) { "Descrição ou local muito longo." }
            require((e.latitude == null) == (e.longitude == null)) { "Coordenadas incompletas." }
            require(e.latitude == null || (e.latitude.isFinite() && e.latitude in -90.0..90.0 && e.longitude!!.isFinite() && e.longitude in -180.0..180.0)) { "Coordenadas inválidas." }
            listOf(e.fuelLiters, e.odometer).forEach { value -> if (value != null) require(value.length <= 16 && value.matches(Regex("[0-9]+(\\.[0-9]{1,3})?")) && BigDecimal(value) >= BigDecimal.ZERO) { "Volume ou hodômetro inválido." } }
            require(e.fuelLiters == null || (e.space == Space.CAR && BigDecimal(e.fuelLiters) > BigDecimal.ZERO)) { "Litros devem ser positivos e vinculados a um carro." }
            require(e.unitPrice == null || (e.unitPrice.length <= 16 && runCatching { BigDecimal(e.unitPrice) > BigDecimal.ZERO && BigDecimal(e.unitPrice).scale() in 0..3 }.getOrDefault(false))) { "Preço por litro inválido." }
            require(e.importKey == null || e.importKey.matches(Regex("[a-f0-9]{64}"))) { "Identificador de importação inválido." }
            require(e.entryKind == null || if (e.space == Space.CAR) e.entryKind in listOf(EntryKind.FUEL, EntryKind.SERVICE) else e.entryKind in listOf(EntryKind.HOME, EntryKind.FOOD, EntryKind.OTHER)) { "Tipo de lançamento incompatível." }
            require(e.driverId == null || ledger.drivers.any { it.id == e.driverId }) { "Motorista inexistente." }
            require(e.fuelId == null || e.fuelId in fuelIds) { "Combustível inexistente." }
            require(e.fuelId == null || ledger.fuels.first { it.id == e.fuelId }.unit == e.fuelUnit) { "Unidade de combustível incompatível." }
            require(e.reasonId == null || ledger.reasons.any { it.id == e.reasonId }) { "Motivo inexistente." }
            require(e.discountCents in 0..MAX_CENTS) { "Desconto inválido." }
            Automotive.validateItems(e.serviceItems, e.amountCents)
            require(e.serviceItems.all { item -> item.serviceTypeId == null || ledger.serviceTypes.any { it.id == item.serviceTypeId } }) { "Tipo de procedimento inexistente." }
            e.externalSource?.let { require(it.recordId.isNotBlank() && it.recordId.length <= 200 && it.vehicleId.length <= 200 && it.fingerprint.matches(Regex("[a-f0-9]{64}"))) { "Origem externa inválida." }; timestamp(it.importedAt) }
            require(e.fuelType.length <= 80) { "Combustível inválido." }
        }
        ledger.reminders.forEach { r ->
            name(r.title); timestamp(r.createdAt)
            require(r.repeatDays == null || (r.repeatDays in 1..3650 && r.dueDate != null)) { "Intervalo de lembrete inválido." }
            require(if (r.space == Space.CAR) r.vehicleId in vehicles else r.vehicleId == null) { "Veículo do lembrete inválido." }
            require(r.dueDate != null || r.dueOdometer != null) { "Informe data ou quilometragem para o lembrete." }
            r.dueDate?.let { require(runCatching { LocalDate.parse(it) }.isSuccess) { "Data do lembrete inválida." } }
            r.dueOdometer?.let { require(r.space == Space.CAR && it.length <= 16 && it.matches(Regex("[0-9]+(\\.[0-9]{1,3})?"))) { "Quilometragem do lembrete inválida." } }
        }
        val p = ledger.preferences
        require(p.defaultDriverId == null || ledger.drivers.any { it.id == p.defaultDriverId }) { "Motorista padrão inválido." }
        require(p.reminderLeadDays in 0..3650) { "Antecedência inválida." }; decimal(p.reminderLeadDistance)
        require(p.selectedVehicleId == null || p.selectedVehicleId in vehicles) { "Veículo selecionado inválido." }
        require(p.theme in listOf("dark", "light", "system") && p.startScreen in listOf("history", "reports")) { "Preferências inválidas." }
        fun filters(f: Filters) {
            Reports.select(ledger, f)
            require(f.categoryIds.all { it in categories } && f.paymentIds.all { it in payments } && f.merchantIds.all { it == "none" || it in merchants } && f.vehicleIds.all { it == "none" || it in vehicles }) { "Filtro com referência inexistente." }
        }
        filters(ledger.filters)
        ledger.presets.forEach { name(it.name); filters(it.filters); require(it.grouping in listOf("category", "merchant", "month", "payment", "procedures", "automotive") && it.metric in listOf("amount", "frequency")) { "Relatório salvo inválido." } }
        Money.sum(ledger.expenses)
    }
}
