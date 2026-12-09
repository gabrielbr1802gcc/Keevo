package app.keevo.core

import java.time.YearMonth
import org.junit.Assert.*
import org.junit.Test

class ReportPeriodTest {
    @Test fun `month year and total retain non date filters and include date boundaries`() {
        val base = initialLedger()
        val ledger = base.copy(expenses = listOf("2023-12-31T23:59:59Z", "2024-02-01T00:00:00Z", "2024-02-29T23:59:59Z", "2024-12-31T23:59:59Z", "2025-01-01T00:00:00Z").mapIndexed { i, date -> Expense(id = "event-$i", space = Space.HOME, categoryId = base.categories.first().id, amountCents = 1000, paymentId = "cash", occurredAt = date) })
        val original = Filters(space = Space.HOME, paymentIds = setOf("cash"), from = "2020-01-01", until = "2020-02-01")
        val period = ReportPeriod(ReportRange.MONTH, YearMonth.of(2024, 2))
        assertEquals(2000L, Money.sum(Reports.select(ledger, period.filters(original), java.time.ZoneId.of("UTC"))))
        assertEquals(3000L, Money.sum(Reports.select(ledger, period.copy(range = ReportRange.YEAR).filters(original), java.time.ZoneId.of("UTC"))))
        val total = period.copy(range = ReportRange.TOTAL).filters(original)
        assertEquals(5000L, Money.sum(Reports.select(ledger, total, java.time.ZoneId.of("UTC"))))
        assertEquals(original.paymentIds, total.paymentIds); assertEquals(original.space, total.space)
        assertEquals("2024-01", period.move(-1).month.toString())
        assertEquals("2023-12", ReportPeriod(ReportRange.MONTH, YearMonth.of(2024, 1)).move(-1).month.toString())
        assertEquals(2025, period.copy(range = ReportRange.YEAR).move(1).month.year)
    }
}
