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
