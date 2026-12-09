package app.keevo.core

import java.time.LocalDate
import java.time.YearMonth

enum class ReportRange { MONTH, YEAR, TOTAL }
data class ReportPeriod(val range: ReportRange = ReportRange.MONTH, val month: YearMonth = YearMonth.now()) {
    fun filters(base: Filters): Filters = when (range) {
        ReportRange.MONTH -> base.copy(from = month.atDay(1).toString(), until = month.atEndOfMonth().toString())
        ReportRange.YEAR -> base.copy(from = LocalDate.of(month.year, 1, 1).toString(), until = LocalDate.of(month.year, 12, 31).toString())
        ReportRange.TOTAL -> base.copy(from = "", until = "")
    }
    fun move(delta: Long): ReportPeriod = when (range) {
        ReportRange.MONTH -> copy(month = month.plusMonths(delta))
        ReportRange.YEAR -> copy(month = month.plusYears(delta))
        ReportRange.TOTAL -> this
    }
}
