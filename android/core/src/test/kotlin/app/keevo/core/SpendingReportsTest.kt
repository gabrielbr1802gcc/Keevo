package app.keevo.core

import java.time.YearMonth
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class SpendingReportsTest {
    private val base = initialLedger().copy(vehicles = listOf(Vehicle(id = "a", name = "A"), Vehicle(id = "b", name = "B")), preferences = Preferences(selectedVehicleId = "a"))
    private fun row(name: String, amount: Long, car: String? = null, date: String = "2024-01-12T12:00:00Z") = Expense(space = if (car == null) Space.HOME else Space.CAR, vehicleId = car, categoryId = base.categories.first { it.name == name }.id, amountCents = amount, paymentId = "cash", occurredAt = date)
    @Test fun `joint distribution preserves cents and maintenance items count once`() {
        val rows = listOf(row("Combustível", 1001, "a"), row("Manutenção", 2002, "a").copy(serviceItems = listOf(ServiceItem(name = "Item A", amountCents = 1001), ServiceItem(name = "Item B", amountCents = 1001))), row("Mercado", 3003), row("Refeições", 4004), row("Energia", 5005), row("Outras despesas", 6006))
        val ledger = base.copy(expenses = rows)
        val groups = SpendingReports.groups(ledger, rows)
        assertEquals(Money.sum(rows), groups.sumOf { it.cents })
        assertEquals(rows.size, groups.flatMap { it.expenses }.map { it.id }.toSet().size)
        assertEquals(3003L, groups.single { it.id == "car" }.cents)
        assertEquals(setOf("Carro", "Casa", "Mercado", "Refeições", "Outros"), groups.map { it.label }.toSet())
        assertEquals(3003L, SpendingReports.details(ledger, rows.take(2)).sumOf { it.cents })
    }
    @Test fun `contexts periods and active vehicle do not mutate history filters`() {
        val ledger = base.copy(expenses = listOf(row("Combustível", 111, "a"), row("Combustível", 222, "b"), row("Mercado", 333)), filters = Filters(space = Space.HOME, from = "2020-01-01"))
        val period = ReportPeriod(ReportRange.MONTH, YearMonth.of(2024, 1))
        for ((context, total) in listOf(Space.CAR to 111L, Space.HOME to 333L, null to 666L)) {
            val selected = Reports.select(ledger, period.filters(Filters(space = context)), ZoneId.of("UTC"))
            assertEquals(total, SpendingReports.groups(ledger, selected).sumOf { it.cents })
        }
        assertEquals(Filters(space = Space.HOME, from = "2020-01-01"), ledger.filters)
    }
    @Test fun `year always has twelve months including empty ones and total compares years`() {
        val rows = listOf(row("Energia", 101), row("Energia", 202, date = "2024-12-31T12:00:00Z"), row("Energia", 303, date = "2023-05-01T12:00:00Z"))
        val year = SpendingReports.year(rows, 2024, ZoneId.of("UTC"))
        assertEquals(12, year.size); assertEquals(101L, year.first().cents); assertEquals(202L, year.last().cents)
        assertEquals(303L, year.sumOf { it.cents }); assertEquals(0L, year[5].cents)
        assertEquals(listOf(303L, 303L), SpendingReports.years(rows, ZoneId.of("UTC")).map { it.cents })
        assertEquals(12, SpendingReports.year(emptyList(), 2024).size)
        assertTrue(SpendingReports.groups(base, emptyList()).isEmpty())
    }
    @Test fun `archived and custom food categories keep their actual classification`() {
        val custom = Category(id = "custom-food", space = Space.HOME, group = "Alimentação", name = "Feira semanal", archived = true)
        val ledger = base.copy(categories = base.categories + custom)
        val row = row("Energia", 10).copy(categoryId = custom.id, merchantId = null)
        assertEquals("Feira semanal", SpendingReports.groups(ledger, listOf(row)).single().label)
        assertEquals("100", ReportCharts.share(10, 10))
        assertEquals("33.3", ReportCharts.share(1, 3))
    }
}
