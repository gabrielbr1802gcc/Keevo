package app.keevo.core

import java.time.Instant
import java.time.OffsetDateTime

/** Existing import marker also represents an intentionally empty payment in manual entries. */
object EntryPayments {
    const val missingId = "unknown-import"
    fun isMissing(payment: PaymentMethod?): Boolean = payment == null || payment.id == missingId ||
        (payment.type == PaymentType.UNKNOWN && normalized(payment.name) in setOf("naoinformado", "naoinformadodrivvo", "naoinformadonocsv"))
    fun ensureMissing(ledger: Ledger): Ledger = if (ledger.payments.any { it.id == missingId }) ledger else ledger.copy(
        payments = ledger.payments + PaymentMethod(id = missingId, type = PaymentType.UNKNOWN, name = "Não informado", color = 0xFF9893A6))
}

data class RefuelingDefaults(val fuel: Fuel?, val driverId: String?, val merchant: Merchant?)
object EntryContext {
    fun compatibleFuels(ledger: Ledger, vehicleId: String): List<Fuel> {
        val ids = ledger.vehicles.find { it.id == vehicleId }?.fuelIds.orEmpty()
        return ledger.fuels.filter { it.id in ids && !it.archived }
    }
    fun defaults(ledger: Ledger, vehicleId: String, at: Instant = Instant.now()): RefuelingDefaults {
        val last = ledger.expenses.filter { it.vehicleId == vehicleId && kindOf(ledger, it) == EntryKind.FUEL && OffsetDateTime.parse(it.occurredAt).toInstant() <= at }
            .maxByOrNull { OffsetDateTime.parse(it.occurredAt).toInstant() }
        val fuels = compatibleFuels(ledger, vehicleId)
        val fuel = fuels.find { it.id == last?.fuelId || (last?.fuelId == null && (fuelAlias(last?.fuelType.orEmpty()) == it.id || normalized(it.name) == normalized(last?.fuelType.orEmpty()))) } ?: fuels.firstOrNull()
        val driver = last?.driverId?.takeIf { id -> ledger.drivers.any { it.id == id && !it.archived } }
            ?: ledger.preferences.defaultDriverId?.takeIf { id -> ledger.drivers.any { it.id == id && !it.archived } }
        return RefuelingDefaults(fuel, driver, ledger.merchants.find { it.id == last?.merchantId && !it.archived })
    }
    fun merchants(ledger: Ledger, stationsOnly: Boolean, query: String = ""): List<Merchant> {
        val uses = ledger.expenses.filter { !stationsOnly || kindOf(ledger, it) == EntryKind.FUEL }
        val recent = uses.filter { it.merchantId != null }.groupBy { it.merchantId!! }.mapValues { (_, rows) -> rows.maxOf { OffsetDateTime.parse(it.occurredAt).toInstant() } }
        val search = normalized(query)
        return ledger.merchants.filter { !it.archived && (!stationsOnly || it.kind == MerchantKind.STATION || it.id in recent) && normalized(it.name).contains(search) }
            .sortedWith(compareByDescending<Merchant> { recent[it.id] }.thenBy { normalized(it.name) }.thenBy { it.id })
    }
    fun upsertMerchant(ledger: Ledger, candidate: Merchant): Pair<Ledger, Merchant> {
        val same = ledger.merchants.find { it.id == candidate.id }
            ?: Automotive.findMerchant(ledger, candidate.name, candidate.address, candidate.latitude, candidate.longitude)
        val saved = if (same != null && same.id != candidate.id) same.copy(archived = false) else candidate
        return ledger.copy(merchants = ledger.merchants.filterNot { it.id == saved.id } + saved) to saved
    }
}
