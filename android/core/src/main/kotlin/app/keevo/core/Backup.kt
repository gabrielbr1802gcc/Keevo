package app.keevo.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.*
import java.math.BigDecimal
import java.time.*

@Serializable data class Backup(val format: String = "keevo-backup", val schemaVersion: Int = 2, val appVersion: String = "0.2.0", val exportedAt: String = now(), val data: Ledger)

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
        require(envelope.schemaVersion in 1..2) { "Versão de backup não suportada. Atualize o Keevo." }
        if (envelope.schemaVersion == 2) require("reminders" in data) { "Backup incompleto: faltam os lembretes." }
        timestamp(envelope.exportedAt)
        val migrated = if (envelope.schemaVersion == 1 && envelope.data.categories.none { it.space == Space.HOME && it.group == "Outras" })
            envelope.data.copy(categories = envelope.data.categories + Category(id = "HOME-Outras-Outras despesas", space = Space.HOME, group = "Outras", name = "Outras despesas", updatedAt = envelope.exportedAt)) else envelope.data
        validate(migrated)
        return migrated
    }
    private fun timestamp(value: String) { require(runCatching { OffsetDateTime.parse(value) }.isSuccess) { "Data/hora inválida no backup." } }
    private fun name(value: String) { require(value.isNotBlank() && value.length <= 120) { "Nome inválido (até 120 caracteres)." } }
    private fun ids(values: List<String>) { require(values.size <= 100_000 && values.all { it.isNotBlank() && it.length <= 200 } && values.toSet().size == values.size) { "Identificadores inválidos ou duplicados." } }
    fun validate(ledger: Ledger) {
        ids(ledger.categories.map { it.id }); ids(ledger.payments.map { it.id }); ids(ledger.vehicles.map { it.id }); ids(ledger.merchants.map { it.id }); ids(ledger.expenses.map { it.id }); ids(ledger.presets.map { it.id }); ids(ledger.reminders.map { it.id })
        require(ledger.categories.isNotEmpty() && ledger.payments.isNotEmpty()) { "O backup precisa de categorias e pagamentos." }
        ledger.categories.forEach { name(it.name); name(it.group); timestamp(it.updatedAt); require((it.space == Space.HOME && it.group in listOf("Contas da casa", "Alimentação", "Outras")) || (it.space == Space.CAR && it.group == "Carro")) { "Grupo de categoria inválido." } }
        ledger.payments.forEach { p -> name(p.name); timestamp(p.updatedAt); require(p.color in 0xFF000000L..0xFFFFFFFFL) { "Cor inválida." }; require(if (p.type == PaymentType.CARD) p.lastFour.matches(Regex("[0-9]{4}")) else p.lastFour.isEmpty()) { "Cartão deve conter somente os 4 últimos dígitos." } }
        ledger.vehicles.forEach { name(it.name); timestamp(it.updatedAt) }
        ledger.merchants.forEach { name(it.name); timestamp(it.updatedAt) }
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
            require(e.note.length <= 2000 && e.place.length <= 500) { "Descrição ou local muito longo." }
            require((e.latitude == null) == (e.longitude == null)) { "Coordenadas incompletas." }
            require(e.latitude == null || (e.latitude.isFinite() && e.latitude in -90.0..90.0 && e.longitude!!.isFinite() && e.longitude in -180.0..180.0)) { "Coordenadas inválidas." }
            listOf(e.fuelLiters, e.odometer).forEach { value -> if (value != null) require(value.length <= 16 && value.matches(Regex("[0-9]+(\\.[0-9]{1,3})?")) && BigDecimal(value) >= BigDecimal.ZERO) { "Volume ou hodômetro inválido." } }
            require(e.fuelLiters == null || (e.space == Space.CAR && BigDecimal(e.fuelLiters) > BigDecimal.ZERO)) { "Litros devem ser positivos e vinculados a um carro." }
            require(e.unitPrice == null || (e.unitPrice.length <= 16 && runCatching { BigDecimal(e.unitPrice) > BigDecimal.ZERO && BigDecimal(e.unitPrice).scale() in 0..3 }.getOrDefault(false))) { "Preço por litro inválido." }
            require(e.importKey == null || e.importKey.matches(Regex("[a-f0-9]{64}"))) { "Identificador de importação inválido." }
            require(e.entryKind == null || if (e.space == Space.CAR) e.entryKind in listOf(EntryKind.FUEL, EntryKind.SERVICE) else e.entryKind in listOf(EntryKind.HOME, EntryKind.FOOD, EntryKind.OTHER)) { "Tipo de lançamento incompatível." }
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
        require(p.selectedVehicleId == null || p.selectedVehicleId in vehicles) { "Veículo selecionado inválido." }
        require(p.theme in listOf("dark", "light", "system") && p.startScreen in listOf("history", "reports")) { "Preferências inválidas." }
        fun filters(f: Filters) {
            Reports.select(ledger, f)
            require(f.categoryIds.all { it in categories } && f.paymentIds.all { it in payments } && f.merchantIds.all { it == "none" || it in merchants } && f.vehicleIds.all { it == "none" || it in vehicles }) { "Filtro com referência inexistente." }
        }
        filters(ledger.filters)
        ledger.presets.forEach { name(it.name); filters(it.filters); require(it.grouping in listOf("category", "merchant", "month", "payment") && it.metric in listOf("amount", "frequency")) { "Relatório salvo inválido." } }
        Money.sum(ledger.expenses)
    }
}
