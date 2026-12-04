package app.keevo.core

import java.time.*
import org.junit.Test
import org.junit.Assert.*

class HistorySearchTest {
    private fun sample(): Ledger {
        val base = initialLedger()
        val category = base.categories.first { it.space == Space.CAR && it.name == "Manutenção" }
        val expense = Expense(id = "one", space = Space.CAR, categoryId = category.id, amountCents = 1200, paymentId = "pix", vehicleId = "a", merchantId = "shop", driverId = "driver", note = "Revisão periódica", entryKind = EntryKind.SERVICE, serviceItems = listOf(ServiceItem(name = "Óleo", amountCents = 1200)), odometer = "100", occurredAt = "2025-01-10T12:00:00Z")
        return base.copy(vehicles = listOf(Vehicle(id = "a", name = "Veículo A", brand = "Marca Exemplo"), Vehicle(id = "b", name = "Veículo B")), drivers = listOf(Driver(id = "driver", name = "José Exemplo")), merchants = listOf(Merchant(id = "shop", name = "Oficina Árvore")), expenses = listOf(expense, expense.copy(id = "two", vehicleId = "b")), filters = Filters(space = Space.CAR), preferences = base.preferences.copy(selectedVehicleId = "a"))
    }
    @Test fun `search matches indexed fields without case or accents`() {
        val ledger = sample()
        for (query in listOf("OLEO", "revisao", "jose", "arvore", "pix", "marca exemplo", "servicos", "manutencao")) assertEquals(query, listOf("one"), HistorySearch.select(ledger, query).map { it.id })
        assertTrue(HistorySearch.select(ledger, "unknown").isEmpty())
        assertEquals(1, HistorySearch.select(ledger, "  ").size)
    }
    @Test fun `search intersects vehicle scope dates and payment filters`() {
        val ledger = sample()
        assertEquals(2, HistorySearch.select(ledger.copy(filters = ledger.filters.copy(vehicleIds = setOf("a", "b"))), "oleo").size)
        assertTrue(HistorySearch.select(ledger.copy(filters = Filters(space = Space.HOME)), "oleo").isEmpty())
        assertTrue(HistorySearch.select(ledger.copy(filters = ledger.filters.copy(from = "2026-01-01")), "oleo").isEmpty())
        assertTrue(HistorySearch.select(ledger.copy(filters = ledger.filters.copy(paymentIds = setOf("cash"))), "oleo").isEmpty())
    }
    @Test fun `odometer helper uses previous date and vehicle excludes edited row`() {
        val ledger = sample().let { l -> l.copy(expenses = l.expenses + l.expenses.first().copy(id = "later", odometer = "250", occurredAt = "2025-03-01T12:00:00Z")) }
        val zone = ZoneId.of("UTC")
        assertEquals("100", Reminders.odometerBefore(ledger, "a", LocalDateTime.parse("2025-02-01T12:00:00"), zone = zone)?.toPlainString())
        assertNull(Reminders.odometerBefore(ledger, "a", LocalDateTime.parse("2025-01-10T12:00:00"), "one", zone))
        assertNull(Reminders.odometerBefore(ledger, "missing", LocalDateTime.now(), zone = zone))
    }
}
