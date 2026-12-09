package app.keevo.core

import java.time.*
import org.junit.Test
import org.junit.Assert.*

class EntryContextTest {
    private fun base(): Ledger = initialLedger().copy(
        vehicles = listOf(Vehicle(id = "a", name = "Flex fictício", fuelIds = setOf("gasoline", "ethanol")), Vehicle(id = "b", name = "Diesel fictício", fuelIds = setOf("diesel")), Vehicle(id = "empty", name = "Antigo")),
        drivers = listOf(Driver(id = "d", name = "Pessoa exemplo")),
        merchants = listOf(Merchant(id = "old", name = "Posto antigo", kind = MerchantKind.STATION), Merchant(id = "recent", name = "Posto recente", kind = MerchantKind.GENERAL), Merchant(id = "shop", name = "Mercado exemplo")))
    private fun row(ledger: Ledger, id: String, vehicle: String, fuel: String, date: String, merchant: String? = null) = Expense(id = id, space = Space.CAR, categoryId = ledger.categories.first { it.name == "Combustível" }.id, amountCents = 10000, paymentId = "cash", vehicleId = vehicle, fuelId = fuel, fuelType = ledger.fuels.first { it.id == fuel }.name, fuelLiters = "20", entryKind = EntryKind.FUEL, occurredAt = date, driverId = "d", merchantId = merchant)
    @Test fun `compatible fuels are strictly configured and archived fuels excluded`() {
        val ledger = base()
        assertEquals(listOf("gasoline", "ethanol"), EntryContext.compatibleFuels(ledger, "a").map { it.id })
        assertEquals(listOf("diesel"), EntryContext.compatibleFuels(ledger, "b").map { it.id })
        assertTrue(EntryContext.compatibleFuels(ledger, "empty").isEmpty())
        assertFalse(EntryContext.compatibleFuels(ledger.copy(fuels = ledger.fuels.map { if (it.id == "ethanol") it.copy(archived = true) else it }), "a").any { it.id == "ethanol" })
    }
    @Test fun `defaults use event chronology and same vehicle not list order`() {
        val base = base()
        val ledger = base.copy(expenses = listOf(row(base, "latest-a", "a", "ethanol", "2025-03-01T12:00:00Z", "recent"), row(base, "older-a", "a", "gasoline", "2025-02-01T12:00:00Z", "old"), row(base, "latest-b", "b", "diesel", "2025-04-01T12:00:00Z", "old")))
        val defaults = EntryContext.defaults(ledger, "a")
        assertEquals("ethanol", defaults.fuel!!.id); assertEquals("recent", defaults.merchant!!.id); assertEquals("d", defaults.driverId)
        assertEquals("diesel", EntryContext.defaults(ledger, "b").fuel!!.id)
        assertNull(EntryContext.defaults(ledger, "empty").fuel)
        val changed = ledger.copy(vehicles = ledger.vehicles.map { if (it.id == "a") it.copy(fuelIds = setOf("gasoline")) else it })
        assertEquals("gasoline", EntryContext.defaults(changed, "a").fuel!!.id)
        assertEquals("ethanol", changed.expenses.first().fuelId)
    }
    @Test fun `missing payment uses existing marker and survives backup with discount`() {
        val base = EntryPayments.ensureMissing(base())
        val entry = row(base, "legacy", "a", "ethanol", "2025-03-01T12:00:00Z").copy(paymentId = EntryPayments.missingId, discountCents = 500)
        val ledger = base.copy(expenses = listOf(entry))
        val restored = Backups.decode(Backups.encode(ledger))
        assertEquals(ledger, restored); assertEquals(500L, restored.expenses.single().discountCents)
        assertEquals("Não informado", restored.payments.first { it.id == entry.paymentId }.label)
        assertTrue(EntryPayments.isMissing(PaymentMethod(id = "unknown-import", type = PaymentType.UNKNOWN, name = "Não informado (Drivvo)")))
        assertFalse(EntryPayments.isMissing(PaymentMethod(id = "external-card", type = PaymentType.UNKNOWN, name = "Cartão de origem")))
        assertEquals(base, EntryPayments.ensureMissing(base))
    }
    @Test fun `merchants order by latest use and recognize legacy station without merging branches`() {
        val base = base(); val ledger = base.copy(expenses = listOf(row(base, "one", "a", "ethanol", "2025-01-01T12:00:00Z", "old"), row(base, "two", "b", "diesel", "2025-02-01T12:00:00Z", "recent")))
        assertEquals(listOf("recent", "old"), EntryContext.merchants(ledger, true).map { it.id })
        assertEquals(listOf("recent"), EntryContext.merchants(ledger, true, "RECENTE").map { it.id })
        val equivalent = Merchant(name = "  Posto antigo  ", kind = MerchantKind.STATION)
        val (same, saved) = EntryContext.upsertMerchant(ledger, equivalent)
        assertEquals("old", saved.id); assertEquals(ledger.merchants.size, same.merchants.size)
        val (different, branch) = EntryContext.upsertMerchant(ledger, equivalent.copy(id = "branch", address = "Outra rua fictícia"))
        assertEquals("branch", branch.id); assertEquals(ledger.merchants.size + 1, different.merchants.size)
    }
}
