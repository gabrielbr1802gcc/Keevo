package app.keevo.core

import java.text.Normalizer
import java.util.Locale

/** Search narrows the normal filtered selection; it never changes stored filters or totals elsewhere. */
object HistorySearch {
    private fun normalize(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"), "").lowercase(Locale.ROOT)
    fun select(ledger: Ledger, query: String): List<Expense> {
        val selected = Reports.select(ledger, ledger.filters)
        val words = normalize(query).trim().split(Regex("\\s+")).filter(String::isNotEmpty)
        if (words.isEmpty()) return selected
        val categories = ledger.categories.associateBy { it.id }
        val merchants = ledger.merchants.associateBy { it.id }
        val payments = ledger.payments.associateBy { it.id }
        val drivers = ledger.drivers.associateBy { it.id }
        val vehicles = ledger.vehicles.associateBy { it.id }
        val fuels = ledger.fuels.associateBy { it.id }
        val kinds = mapOf(EntryKind.HOME to "Casa Despesas", EntryKind.FUEL to "Abastecimento Combustível", EntryKind.SERVICE to "Serviços Manutenção", EntryKind.FOOD to "Alimentação", EntryKind.OTHER to "Outras despesas")
        return selected.filter { row ->
            val vehicle = vehicles[row.vehicleId]
            val category = categories[row.categoryId]
            val text = normalize(listOfNotNull(kinds[kindOf(ledger, row)], category?.name, category?.group, merchants[row.merchantId]?.name,
                row.description, row.fuelType, fuels[row.fuelId]?.name, row.serviceItems.joinToString(" ") { it.name }, row.note,
                drivers[row.driverId]?.name, row.externalSource?.originalDriver, payments[row.paymentId]?.label,
                row.externalSource?.originalPayment, vehicle?.name, vehicle?.brand, vehicle?.model, vehicle?.plate).joinToString(" "))
            words.all(text::contains)
        }
    }
}
