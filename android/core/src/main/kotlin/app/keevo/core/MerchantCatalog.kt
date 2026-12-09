package app.keevo.core

import java.time.OffsetDateTime

fun EntryKind.sectorLabel(): String = when (this) {
    EntryKind.FUEL -> "Postos"
    EntryKind.FOOD -> "Alimentação"
    EntryKind.SERVICE -> "Serviços e manutenção"
    EntryKind.HOME -> "Contas da casa"
    EntryKind.OTHER -> "Outras despesas"
}
data class MerchantSection(val key: String, val title: String, val merchants: List<Merchant>)
object MerchantCatalog {
    /** Evidence is explicit classification or recorded use, never the merchant's name. */
    fun associations(ledger: Ledger): Map<String, Set<EntryKind>> {
        val result = ledger.merchants.associate { merchant ->
            merchant.id to (merchant.sectors + when (merchant.kind) {
                MerchantKind.STATION -> setOf(EntryKind.FUEL)
                MerchantKind.WORKSHOP -> setOf(EntryKind.SERVICE)
                else -> emptySet()
            }).toMutableSet()
        }
        ledger.expenses.forEach { row -> result[row.merchantId]?.add(kindOf(ledger, row)) }
        return result.mapValues { it.value.toSet() }
    }
    fun select(ledger: Ledger, sector: EntryKind, query: String = ""): List<Merchant> {
        val associations = associations(ledger)
        val recent = ledger.expenses.filter { kindOf(ledger, it) == sector && it.merchantId != null }
            .groupBy { it.merchantId!! }.mapValues { (_, rows) -> rows.maxOf { OffsetDateTime.parse(it.occurredAt).toInstant() } }
        return ledger.merchants.filter { !it.archived && sector in associations[it.id].orEmpty() && normalized(it.name).contains(normalized(query)) }
            .sortedWith(compareByDescending<Merchant> { recent[it.id] }.thenBy { normalized(it.name) }.thenBy { it.id })
    }
    fun isStation(merchant: Merchant, associations: Map<String, Set<EntryKind>>): Boolean = EntryKind.FUEL in associations[merchant.id].orEmpty()
    fun sections(ledger: Ledger): List<MerchantSection> {
        val associations = associations(ledger)
        val others = ledger.merchants.filterNot { isStation(it, associations) }.sortedBy { normalized(it.name) }
        val counts = ledger.expenses.mapNotNull { it.merchantId }.groupingBy { it }.eachCount()
        val frequent = others.filter { !it.archived && (counts[it.id] ?: 0) > 0 }.sortedWith(compareByDescending<Merchant> { counts[it.id] ?: 0 }.thenBy { normalized(it.name) }).take(3)
        return buildList {
            if (frequent.isNotEmpty()) add(MerchantSection("frequent", "Mais utilizados", frequent))
            listOf(EntryKind.FOOD, EntryKind.SERVICE, EntryKind.HOME, EntryKind.OTHER).forEach { sector ->
                val rows = others.filter { sector in associations[it.id].orEmpty() }
                if (rows.isNotEmpty()) add(MerchantSection(sector.name, sector.sectorLabel(), rows))
            }
            val unknown = others.filter { associations[it.id].isNullOrEmpty() }
            if (unknown.isNotEmpty()) add(MerchantSection("unclassified", "Sem classificação", unknown))
        }
    }
}
