package app.keevo.core

import java.math.BigDecimal
import java.math.RoundingMode
import java.time.OffsetDateTime
import java.time.YearMonth
import java.time.ZoneId

data class MonthlyExpense(val month: YearMonth, val cents: Long, val count: Int)
object ReportCharts {
    fun months(selected: List<Expense>, zone: ZoneId = ZoneId.systemDefault()): List<MonthlyExpense> = selected.groupBy {
        YearMonth.from(OffsetDateTime.parse(it.occurredAt).atZoneSameInstant(zone))
    }.toSortedMap().map { (month, rows) -> MonthlyExpense(month, Money.sum(rows), rows.size) }
    fun share(value: Long, total: Long): String = if (total <= 0) "0" else BigDecimal.valueOf(value).multiply(BigDecimal(100)).divide(BigDecimal.valueOf(total), 1, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
}

/** Presentation grouping uses category identity, never merchant names or guessed origins. */
data class SpendingGroup(val id: String, val label: String, val cents: Long, val expenses: List<Expense>)
data class ExpenseColumn(val key: String, val label: String, val cents: Long, val expenses: List<Expense>)

object SpendingReports {
    fun groups(ledger: Ledger, selected: List<Expense>): List<SpendingGroup> {
        val categories = ledger.categories.associateBy { it.id }
        return selected.groupBy { e ->
            val category = categories[e.categoryId]
            when {
                e.space == Space.CAR -> "car"
                category?.group == "Contas da casa" -> "home"
                category?.group == "Alimentação" -> "food:${category.id}"
                category?.group == "Outras" -> "other"
                else -> "category:${e.categoryId}"
            }
        }.map { (id, rows) ->
            SpendingGroup(id, when (id) {
                "car" -> "Carro"; "home" -> "Casa"; "other" -> "Outros"
                else -> categories[rows.first().categoryId]?.name ?: "Sem categoria"
            }, Money.sum(rows), rows)
        }.sortedWith(compareByDescending<SpendingGroup> { it.cents }.thenBy { it.id })
    }
    fun details(ledger: Ledger, selected: List<Expense>): List<SpendingGroup> {
        val categories = ledger.categories.associateBy { it.id }
        return selected.groupBy { it.categoryId }.map { (id, rows) ->
            SpendingGroup(id, categories[id]?.name ?: "Sem categoria", Money.sum(rows), rows)
        }.sortedByDescending { it.cents }
    }
    fun year(selected: List<Expense>, year: Int, zone: ZoneId = ZoneId.systemDefault()): List<ExpenseColumn> {
        val byMonth = selected.groupBy { YearMonth.from(OffsetDateTime.parse(it.occurredAt).atZoneSameInstant(zone)) }
        return (1..12).map { month ->
            val date = YearMonth.of(year, month)
            val rows = byMonth[date].orEmpty()
            ExpenseColumn(date.toString(), listOf("jan", "fev", "mar", "abr", "mai", "jun", "jul", "ago", "set", "out", "nov", "dez")[month - 1], Money.sum(rows), rows)
        }
    }
    fun years(selected: List<Expense>, zone: ZoneId = ZoneId.systemDefault()): List<ExpenseColumn> = selected.groupBy {
        OffsetDateTime.parse(it.occurredAt).atZoneSameInstant(zone).year
    }.toSortedMap().map { (year, rows) -> ExpenseColumn(year.toString(), year.toString(), Money.sum(rows), rows) }
}
