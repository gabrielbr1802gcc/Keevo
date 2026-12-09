package app.keevo.core

import java.time.YearMonth
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class ReportChartsTest {
    @Test fun `chart months categories and car split use same filtered financial events`() {
        val base = initialLedger().copy(vehicles = listOf(Vehicle(id = "car", name = "Veículo teste")))
        val fuel = base.categories.first { it.name == "Combustível" }.id
        val one = Expense(space = Space.CAR, vehicleId = "car", categoryId = fuel, amountCents = 10000, paymentId = "cash", occurredAt = "2024-01-10T12:00:00Z", entryKind = EntryKind.FUEL)
        val two = one.copy(id = "service", amountCents = 20000, categoryId = base.categories.first { it.name == "Manutenção" && it.space == Space.CAR }.id, occurredAt = "2024-02-10T12:00:00Z", entryKind = EntryKind.SERVICE, serviceItems = listOf(ServiceItem(name = "Procedimento", amountCents = 20000)))
        val ledger = base.copy(expenses = listOf(one, two), filters = Filters(space = Space.CAR), preferences = base.preferences.copy(selectedVehicleId = "car"))
        for ((range, total) in listOf(ReportRange.MONTH to 10000L, ReportRange.YEAR to 30000L, ReportRange.TOTAL to 30000L)) {
            val selected = Reports.select(ledger, ReportPeriod(range, YearMonth.of(2024, 1)).filters(ledger.filters), ZoneId.of("UTC"))
            assertEquals(total, ReportCharts.months(selected, ZoneId.of("UTC")).sumOf { it.cents })
            assertEquals(total, Reports.group(ledger, selected, "automotive", false).sumOf { it.second })
            assertEquals(total, AutomotiveMetrics.procedureTotals(selected).sumOf { it.second })
        }
        assertEquals("33.3", ReportCharts.share(10000, 30000)); assertEquals("0", ReportCharts.share(0, 0))
    }
}
