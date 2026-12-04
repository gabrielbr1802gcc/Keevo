package app.keevo.core

import kotlinx.serialization.Serializable
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.*

@Serializable enum class EntryKind { HOME, FUEL, SERVICE, FOOD, OTHER }
fun kindOf(ledger: Ledger, expense: Expense): EntryKind = expense.entryKind ?: when {
    expense.space == Space.CAR -> if (expense.fuelLiters != null) EntryKind.FUEL else EntryKind.SERVICE
    ledger.categories.find { it.id == expense.categoryId }?.group == "Alimentação" -> EntryKind.FOOD
    ledger.categories.find { it.id == expense.categoryId }?.group == "Outras" -> EntryKind.OTHER
    else -> EntryKind.HOME
}
@Serializable data class Reminder(
    val id: String = newId(), val title: String, val space: Space = Space.CAR,
    val vehicleId: String? = null, val dueDate: String? = null,
    val dueOdometer: String? = null, val distanceUnit: DistanceUnit = DistanceUnit.KM, val repeatDays: Int? = null, val completed: Boolean = false, val createdAt: String = now()
)
object Reminders {
    fun odometerBefore(ledger: Ledger, vehicleId: String, time: LocalDateTime, excludingId: String? = null, zone: ZoneId = ZoneId.systemDefault()): BigDecimal? {
        val vehicle = ledger.vehicles.find { it.id == vehicleId } ?: return null
        val cutoff = time.atZone(zone).toInstant()
        val rows = ledger.expenses.filter { it.vehicleId == vehicleId && it.id != excludingId && it.odometer != null && it.distanceUnit == vehicle.distanceUnit }
        return rows.filter { OffsetDateTime.parse(it.occurredAt).toInstant() < cutoff }
            .maxByOrNull { OffsetDateTime.parse(it.occurredAt).toInstant() }?.odometer?.toBigDecimal()
            ?: vehicle.initialOdometer?.takeIf { vehicle.acquisitionDate?.let { date -> LocalDate.parse(date) <= time.toLocalDate() } ?: rows.none { OffsetDateTime.parse(it.occurredAt).toInstant() >= cutoff } }?.toBigDecimal()
    }

    fun latestOdometer(ledger: Ledger, vehicleId: String, instant: Instant = Instant.now()): BigDecimal? = ledger.expenses
        .filter { it.vehicleId == vehicleId && it.odometer != null && it.distanceUnit == (ledger.vehicles.find { v -> v.id == vehicleId }?.distanceUnit ?: DistanceUnit.KM) && OffsetDateTime.parse(it.occurredAt).toInstant() <= instant }
        .maxByOrNull { OffsetDateTime.parse(it.occurredAt).toInstant() }?.odometer?.toBigDecimal() ?: ledger.vehicles.find { it.id == vehicleId }?.initialOdometer?.toBigDecimal()
    fun isDue(ledger: Ledger, reminder: Reminder, today: LocalDate = LocalDate.now()): Boolean = !reminder.completed && (
        (reminder.dueDate?.let { LocalDate.parse(it) <= today } ?: false) ||
            (reminder.dueOdometer?.let { target -> reminder.vehicleId?.takeIf { id -> ledger.vehicles.find { it.id == id }?.distanceUnit == reminder.distanceUnit }?.let { latestOdometer(ledger, it)?.let { km -> km >= BigDecimal(target) } } } ?: false))
    fun isNear(ledger: Ledger, reminder: Reminder, today: LocalDate = LocalDate.now()): Boolean = !reminder.completed && (
        (reminder.dueDate?.let { LocalDate.parse(it) <= today.plusDays(ledger.preferences.reminderLeadDays.toLong()) } ?: false) ||
            (reminder.dueOdometer?.let { target -> reminder.vehicleId?.takeIf { id -> ledger.vehicles.find { it.id == id }?.distanceUnit == reminder.distanceUnit }?.let { id -> latestOdometer(ledger, id)?.let { it >= BigDecimal(target) - BigDecimal(ledger.preferences.reminderLeadDistance) } } } ?: false))

}

enum class FuelField { PRICE, VOLUME, TOTAL }
data class FuelValues(val price: String, val volume: String, val total: String)
object FuelMath {
    fun decimal(text: String): BigDecimal {
        require(text.matches(Regex("[0-9]+([.,][0-9]{1,3})?")) && text.length <= 16) { "Use um número positivo com até 3 casas decimais." }
        return BigDecimal(text.replace(',', '.')).also { require(it > BigDecimal.ZERO) { "O número deve ser positivo." } }
    }
    fun complete(price: String, volume: String, total: String, target: FuelField): FuelValues {
        fun display(value: BigDecimal, scale: Int) = value.setScale(scale, RoundingMode.HALF_UP).toPlainString().replace('.', ',')
        return when (target) {
            FuelField.TOTAL -> FuelValues(price, volume, display(decimal(price).multiply(decimal(volume)), 2))
            FuelField.VOLUME -> FuelValues(price, display(BigDecimal.valueOf(Money.parse(total), 2).divide(decimal(price), 3, RoundingMode.HALF_UP), 3), total)
            FuelField.PRICE -> FuelValues(display(BigDecimal.valueOf(Money.parse(total), 2).divide(decimal(volume), 3, RoundingMode.HALF_UP), 3), volume, total)
        }
    }
}
data class FuelSegment(val distance: BigDecimal, val liters: BigDecimal, val days: Long,
    val startId: String = "", val endId: String = "", val expenseIds: Set<String> = emptySet(), val fuelKey: String = "", val distanceUnit: DistanceUnit = DistanceUnit.KM) {
    val kmPerLiter: BigDecimal get() = distance.divide(liters, 2, RoundingMode.HALF_UP)
}
object FuelStats {
    fun segments(ledger: Ledger, vehicleId: String): List<FuelSegment> {
        val rows = ledger.expenses.filter { it.vehicleId == vehicleId && it.fuelLiters != null }.sortedBy { OffsetDateTime.parse(it.occurredAt).toInstant() }
        val result = mutableListOf<FuelSegment>()
        var anchor: Expense? = null; var volume = BigDecimal.ZERO; var previousKm: BigDecimal? = null
        var previousKey: String? = null; var previousUnit: DistanceUnit? = null
        var ids = mutableSetOf<String>()
        for (row in rows) {
            val km = row.odometer?.toBigDecimal()
            val fuelKey = row.fuelId ?: fuelAlias(row.fuelType)
            val supported = row.fuelUnit == FuelUnit.LITER && ledger.fuels.find { it.id == fuelKey }?.unit.let { it == null || it == FuelUnit.LITER }
            val incompatible = (previousKey != null && fuelKey != previousKey) || (previousUnit != null && row.distanceUnit != previousUnit)
            if (row.missedPrevious || km == null || !supported || incompatible || (previousKm != null && km <= previousKm)) { anchor = null; volume = BigDecimal.ZERO; ids.clear() }
            if (anchor != null) { volume += BigDecimal(row.fuelLiters!!); ids += row.id }
            if (row.fullTank && km != null && supported) {
                anchor?.let { start ->
                    val distance = km - BigDecimal(start.odometer!!)
                    val days = Duration.between(OffsetDateTime.parse(start.occurredAt).toInstant(), OffsetDateTime.parse(row.occurredAt).toInstant()).toDays()
                    if (distance > BigDecimal.ZERO && volume > BigDecimal.ZERO && days >= 0) result += FuelSegment(distance, volume, days, start.id, row.id, ids.toSet(), fuelKey, row.distanceUnit)
                }
                anchor = row; volume = BigDecimal.ZERO; ids = mutableSetOf(row.id)
            }
            previousKm = km; previousKey = fuelKey; previousUnit = row.distanceUnit
        }
        return result
    }
    fun average(segments: List<FuelSegment>): BigDecimal? = if (segments.isEmpty() || segments.map { it.fuelKey to it.distanceUnit }.distinct().size != 1) null
        else segments.fold(BigDecimal.ZERO) { a, v -> a + v.distance }.divide(segments.fold(BigDecimal.ZERO) { a, v -> a + v.liters }, 2, RoundingMode.HALF_UP)
}
data class AutomotiveSummary(val totalCents: Long, val distance: BigDecimal?, val economy: BigDecimal?, val costPerDistance: BigDecimal?, val distanceUnit: DistanceUnit?, val intervals: List<FuelSegment>)
object AutomotiveMetrics {
    fun calculate(ledger: Ledger, selected: List<Expense>): AutomotiveSummary {
        val total = Money.sum(selected)
        val car = selected.filter { it.space == Space.CAR }
        val vehicles = car.mapNotNull { it.vehicleId }.distinct()
        val units = car.map { it.distanceUnit }.distinct()
        if (vehicles.size != 1 || units.size != 1) return AutomotiveSummary(total, null, null, null, null, emptyList())
        val ids = selected.map { it.id }.toSet()
        val segments = FuelStats.segments(ledger, vehicles.single()).filter { it.expenseIds.all { id -> id in ids } }
        val readings = car.filter { it.odometer != null }.sortedBy { OffsetDateTime.parse(it.occurredAt).toInstant() }
        val differences = readings.zipWithNext().map { (a, b) -> b.odometer!!.toBigDecimal() - a.odometer!!.toBigDecimal() }
        val distance = differences.takeIf { it.isNotEmpty() && it.all { d -> d > BigDecimal.ZERO } }?.fold(BigDecimal.ZERO, BigDecimal::add)
        // Cost/km only when every selected financial event has a reading within the same observed window.
        val cost = distance?.takeIf { car.size == readings.size }?.let { BigDecimal.valueOf(total, 2).divide(it, 3, RoundingMode.HALF_UP) }
        return AutomotiveSummary(total, distance, FuelStats.average(segments), cost, units.single(), segments)
    }
    fun procedureTotals(selected: List<Expense>): List<Pair<String, Long>> {
        val values = mutableMapOf<String, Long>()
        selected.forEach { e -> if (e.serviceItems.isEmpty()) values["Serviço simples / outros"] = Math.addExact(values["Serviço simples / outros"] ?: 0, e.amountCents)
            else e.serviceItems.forEach { item -> values[item.name] = Math.addExact(values[item.name] ?: 0, item.amountCents) } }
        return values.toList().sortedByDescending { it.second }
    }
}

fun Ledger.withTireReminder(vehicleId: String): Ledger = if (reminders.any { it.id == "tires-$vehicleId" }) this else copy(reminders = reminders + Reminder(id = "tires-$vehicleId", title = "Conferir a calibragem dos pneus", vehicleId = vehicleId, dueDate = LocalDate.now().plusDays(30).toString(), repeatDays = 30))
