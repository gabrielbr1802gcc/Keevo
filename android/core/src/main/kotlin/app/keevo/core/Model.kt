package app.keevo.core

import kotlinx.serialization.Serializable
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.NumberFormat
import java.time.*
import java.util.Locale
import java.util.UUID

fun newId(): String = UUID.randomUUID().toString()
fun now(): String = OffsetDateTime.now().toString()
const val MAX_CENTS = 999_999_999_999L

@Serializable enum class Space { HOME, CAR }
@Serializable enum class PaymentType { CASH, PIX, CARD, UNKNOWN }
@Serializable data class Category(val id: String = newId(), val space: Space, val group: String, val name: String, val archived: Boolean = false, val updatedAt: String = now())
@Serializable data class PaymentMethod(val id: String = newId(), val type: PaymentType, val name: String, val color: Long = 0xFFB8B2FF, val lastFour: String = "", val archived: Boolean = false, val updatedAt: String = now()) {
    val label: String get() = if (EntryPayments.isMissing(this)) "Não informado" else if (type == PaymentType.CARD) "$name • $lastFour" else name
}
@Serializable data class Vehicle(val id: String = newId(), val name: String, val archived: Boolean = false, val updatedAt: String = now(),
    val type: VehicleType = VehicleType.UNSPECIFIED, val brand: String = "", val model: String = "", val manufactureYear: Int? = null, val modelYear: Int? = null,
    val propulsion: Propulsion = Propulsion.UNSPECIFIED, val fuelIds: Set<String> = emptySet(), val tankCapacity: String? = null, val additionalTanks: List<String> = emptyList(),
    val distanceUnit: DistanceUnit = DistanceUnit.KM, val initialOdometer: String? = null, val plate: String = "", val vin: String = "", val renavam: String = "",
    val acquisitionCents: Long? = null, val saleCents: Long? = null, val acquisitionDate: String? = null, val saleDate: String? = null, val note: String = "", val speedLimit: Int? = null)
@Serializable data class Merchant(val id: String = newId(), val name: String, val updatedAt: String = now(), val kind: MerchantKind = MerchantKind.GENERAL,
    val address: String = "", val latitude: Double? = null, val longitude: Double? = null, val origin: String = "manual", val sourceId: String? = null, val archived: Boolean = false, val sectors: Set<EntryKind> = emptySet())
@Serializable data class Expense(
    val id: String = newId(), val space: Space, val categoryId: String,
    val amountCents: Long, val currency: String = "BRL", val occurredAt: String = now(),
    val zoneId: String = ZoneId.systemDefault().id, val paymentId: String,
    val merchantId: String? = null, val vehicleId: String? = null,
    val note: String = "", val place: String = "", val latitude: Double? = null,
    val longitude: Double? = null, val fuelLiters: String? = null,
    val odometer: String? = null, val fuelType: String = "", val fullTank: Boolean = false,
    val createdAt: String = now(), val updatedAt: String = now(),
    val entryKind: EntryKind? = null, val unitPrice: String? = null,
    val missedPrevious: Boolean = false,
    val importKey: String? = null, val driverId: String? = null, val fuelId: String? = null, val fuelUnit: FuelUnit = FuelUnit.LITER,
    val distanceUnit: DistanceUnit = DistanceUnit.KM, val serviceItems: List<ServiceItem> = emptyList(), val discountCents: Long = 0, val reasonId: String? = null,
    val externalSource: ExternalSource? = null, val timeKnown: Boolean = true, val description: String = ""
)
@Serializable data class Preferences(
    val theme: String = "dark", val startScreen: String = "history", val defaultSpace: Space = Space.HOME,
    val hideAmounts: Boolean = false, val showMerchant: Boolean = true, val showPayment: Boolean = true,
    val showTime: Boolean = true, val newestFirst: Boolean = true,
    val selectedVehicleId: String? = null, val notificationsEnabled: Boolean = false, val defaultDriverId: String? = null,
    val showDriver: Boolean = false, val reminderLeadDays: Int = 0, val reminderLeadDistance: String = "0"
)
@Serializable data class Filters(
    val space: Space? = Space.HOME, val from: String = "", val until: String = "",
    val categoryIds: Set<String> = emptySet(), val paymentIds: Set<String> = emptySet(),
    val merchantIds: Set<String> = emptySet(), val vehicleIds: Set<String> = emptySet()
)
@Serializable data class ReportPreset(val id: String = newId(), val name: String, val filters: Filters, val grouping: String = "category", val metric: String = "amount")
@Serializable data class Ledger(
    val categories: List<Category> = emptyList(), val payments: List<PaymentMethod> = emptyList(),
    val vehicles: List<Vehicle> = emptyList(), val merchants: List<Merchant> = emptyList(),
    val expenses: List<Expense> = emptyList(), val preferences: Preferences = Preferences(),
    val filters: Filters = Filters(), val presets: List<ReportPreset> = emptyList(),
    val reminders: List<Reminder> = emptyList(), val drivers: List<Driver> = emptyList(), val fuels: List<Fuel> = defaultFuels(),
    val serviceTypes: List<ServiceType> = defaultServices(), val reasons: List<Reason> = emptyList(), val vehicleMappings: List<VehicleMapping> = emptyList()
)

fun initialLedger(): Ledger {
    val categories = listOf(
        Triple(Space.HOME, "Contas da casa", listOf("Energia", "Água", "Aluguel", "Internet", "Gás", "Manutenção", "Outros")),
        Triple(Space.HOME, "Alimentação", listOf("Mercado", "Feira", "Refeições", "Delivery")),
        Triple(Space.HOME, "Outras", listOf("Outras despesas")),
        Triple(Space.CAR, "Carro", listOf("Combustível", "Manutenção", "Seguro", "Impostos", "Estacionamento", "Outros"))
    ).flatMap { (space, group, names) -> names.map { Category(id = "${space.name}-$group-$it", space = space, group = group, name = it) } }
    return Ledger(categories = categories, payments = listOf(
        PaymentMethod(id = "cash", type = PaymentType.CASH, name = "Dinheiro", color = 0xFF6ED7B5),
        PaymentMethod(id = "pix", type = PaymentType.PIX, name = "Pix", color = 0xFF87CEEB)
    ))
}

object Money {
    fun parse(text: String): Long {
        val input = text.trim()
        require(input.matches(Regex("[0-9]+([,.][0-9]{1,2})?"))) { "Informe o valor sem separador de milhar, com até 2 casas decimais." }
        val value = BigDecimal(input.replace(',', '.')).movePointRight(2).longValueExact()
        require(value in 1..MAX_CENTS) { "Informe um valor positivo dentro do limite." }
        return value
    }
    fun parseNonNegative(text: String): Long = if (text.trim().matches(Regex("0+([,.]0{1,2})?"))) 0L else parse(text)
    fun input(cents: Long): String = BigDecimal.valueOf(cents, 2).toPlainString().replace('.', ',')
    fun format(cents: Long): String = NumberFormat.getCurrencyInstance(Locale.forLanguageTag("pt-BR")).format(BigDecimal.valueOf(cents, 2))
    fun sum(expenses: List<Expense>): Long = expenses.fold(0L) { total, e -> Math.addExact(total, e.amountCents) }
    fun perLiter(expense: Expense): String? = expense.fuelLiters?.let {
        BigDecimal.valueOf(expense.amountCents, 2).divide(BigDecimal(it), 3, RoundingMode.HALF_UP).toPlainString().replace('.', ',')
    }
}

object Reports {
    fun select(ledger: Ledger, requestedFilters: Filters, zone: ZoneId = ZoneId.systemDefault()): List<Expense> {
        val filters = Automotive.effectiveFilters(ledger, requestedFilters)
        val start = filters.from.takeIf { it.isNotEmpty() }?.let { LocalDate.parse(it).atStartOfDay(zone).toInstant() }
        val end = filters.until.takeIf { it.isNotEmpty() }?.let { LocalDate.parse(it).plusDays(1).atStartOfDay(zone).toInstant() }
        require(start == null || end == null || start < end) { "O início deve ser anterior ao fim do período." }
        return ledger.expenses.filter { e ->
            val time = OffsetDateTime.parse(e.occurredAt).toInstant()
            (filters.space == null || e.space == filters.space) &&
                (start == null || time >= start) && (end == null || time < end) &&
                (filters.categoryIds.isEmpty() || e.categoryId in filters.categoryIds) &&
                (filters.paymentIds.isEmpty() || e.paymentId in filters.paymentIds) &&
                (filters.merchantIds.isEmpty() || (e.merchantId ?: "none") in filters.merchantIds) &&
                (filters.vehicleIds.isEmpty() || (e.vehicleId ?: "none") in filters.vehicleIds)
        }
    }
    fun group(ledger: Ledger, expenses: List<Expense>, grouping: String, frequency: Boolean, zone: ZoneId = ZoneId.systemDefault()): List<Pair<String, Long>> {
        val groups = expenses.groupBy { e -> when (grouping) {
            "merchant" -> e.merchantId ?: "none"
            "month" -> OffsetDateTime.parse(e.occurredAt).atZoneSameInstant(zone).toLocalDate().toString().take(7)
            "payment" -> e.paymentId
            "automotive" -> if (kindOf(ledger, e) == EntryKind.FUEL) "fuel" else if (e.space == Space.CAR) "service" else "home"
            else -> e.categoryId
        } }
        val rows = groups.map { (id, values) ->
            val name = when (grouping) {
                "merchant" -> ledger.merchants.find { it.id == id }?.name ?: "Sem estabelecimento"
                "month" -> id
                "automotive" -> when (id) { "fuel" -> "Abastecimento"; "service" -> "Serviços e manutenção"; else -> "Despesas" }
                "payment" -> ledger.payments.find { it.id == id }?.label ?: "Sem pagamento"
                else -> ledger.categories.find { it.id == id }?.let { "${it.group} · ${it.name}" } ?: "Sem categoria"
            }
            name to if (frequency) values.size.toLong() else Money.sum(values)
        }
        return if (grouping == "month") rows.sortedBy { it.first } else rows.sortedByDescending { it.second }
    }
}
