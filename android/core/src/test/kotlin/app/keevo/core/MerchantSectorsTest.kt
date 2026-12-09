package app.keevo.core

import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class MerchantSectorsTest {
    private fun sample(): Ledger {
        val base = initialLedger()
        return base.copy(vehicles = listOf(Vehicle(id = "car", name = "Veículo fictício")), merchants = listOf(
            Merchant(id = "station", name = "Posto exemplo", kind = MerchantKind.STATION),
            Merchant(id = "food", name = "Mercado exemplo", sectors = setOf(EntryKind.FOOD)),
            Merchant(id = "shop", name = "Oficina exemplo", kind = MerchantKind.WORKSHOP),
            Merchant(id = "ambiguous", name = "Local genérico"),
            Merchant(id = "shared", name = "Local compartilhado", sectors = setOf(EntryKind.HOME, EntryKind.OTHER))))
    }
    @Test fun `selectors restrict sectors and leave ambiguous records unclassified`() {
        val ledger = sample()
        assertEquals(listOf("station"), MerchantCatalog.select(ledger, EntryKind.FUEL).map { it.id })
        assertEquals(listOf("food"), MerchantCatalog.select(ledger, EntryKind.FOOD).map { it.id })
        assertEquals(listOf("shop"), MerchantCatalog.select(ledger, EntryKind.SERVICE).map { it.id })
        assertEquals(listOf("shared"), MerchantCatalog.select(ledger, EntryKind.HOME).map { it.id })
        assertEquals(listOf("shared"), MerchantCatalog.select(ledger, EntryKind.OTHER).map { it.id })
        assertTrue(MerchantCatalog.select(ledger, EntryKind.FOOD, "posto").isEmpty())
        assertEquals(listOf("ambiguous"), MerchantCatalog.sections(ledger).first { it.key == "unclassified" }.merchants.map { it.id })
        assertFalse(MerchantCatalog.sections(ledger).flatMap { it.merchants }.any { it.id == "station" })
    }
    @Test fun `historical evidence associates shared merchant without changing financial records`() {
        val base = sample()
        val row = Expense(space = Space.HOME, categoryId = base.categories.first { it.name == "Mercado" }.id, paymentId = "cash", amountCents = 2000, merchantId = "ambiguous")
        val other = row.copy(id = "other", categoryId = base.categories.first { it.group == "Outras" }.id)
        val ledger = base.copy(expenses = listOf(row, other))
        assertTrue(MerchantCatalog.select(ledger, EntryKind.FOOD).any { it.id == "ambiguous" })
        assertTrue(MerchantCatalog.select(ledger, EntryKind.OTHER).any { it.id == "ambiguous" })
        assertFalse(MerchantCatalog.select(ledger, EntryKind.SERVICE).any { it.id == "ambiguous" })
        assertEquals(listOf(row, other), ledger.expenses)
        assertTrue(MerchantCatalog.sections(ledger).first { it.key == "frequent" }.merchants.any { it.id == "ambiguous" })
        val (updated, saved) = EntryContext.upsertMerchant(ledger, Merchant(name = "Local compartilhado", sectors = setOf(EntryKind.FOOD)))
        assertEquals("shared", saved.id); assertEquals(ledger.merchants.size, updated.merchants.size)
        assertEquals(setOf(EntryKind.HOME, EntryKind.OTHER, EntryKind.FOOD), saved.sectors)
    }
    @Test fun `schema3 migration adds optional defaults without editing records and schema4 round trips`() {
        val base = sample()
        val ledger = base.copy(reasons = listOf(Reason(id = "old", name = "Motivo histórico")), expenses = listOf(Expense(space = Space.HOME, categoryId = base.categories.first { it.group == "Outras" }.id, amountCents = 4000, paymentId = "cash", description = "Material fictício", note = "Nota separada", reasonId = "old")))
        val encoded = Backups.encode(ledger)
        assertEquals(ledger, Backups.decode(encoded))
        val root = Json.parseToJsonElement(encoded).jsonObject.toMutableMap()
        root["schemaVersion"] = JsonPrimitive(3)
        val data = root.getValue("data").jsonObject.toMutableMap()
        data["merchants"] = JsonArray(data.getValue("merchants").jsonArray.map { JsonObject(it.jsonObject.filterKeys { k -> k != "sectors" }) })
        data["expenses"] = JsonArray(data.getValue("expenses").jsonArray.map { JsonObject(it.jsonObject.filterKeys { k -> k != "description" }) })
        root["data"] = JsonObject(data)
        val old = Backups.decode(JsonObject(root).toString())
        assertTrue(old.merchants.all { it.sectors.isEmpty() })
        assertEquals("", old.expenses.single().description)
        assertEquals("old", old.expenses.single().reasonId); assertEquals("Nota separada", old.expenses.single().note)
        assertEquals(ledger.expenses.single().id, old.expenses.single().id)
        assertEquals(ledger.expenses.single().amountCents, old.expenses.single().amountCents)
    }
    @Test fun `expense position cannot overwrite permanent merchant address or identity`() {
        val base = sample()
        val merchant = base.merchants.first().copy(address = "Endereço sintético", latitude = 0.0, longitude = 1.0)
        val expense = Expense(space = Space.CAR, categoryId = base.categories.first { it.name == "Combustível" }.id, vehicleId = "car", paymentId = "cash", amountCents = 10000, merchantId = merchant.id, latitude = 2.0, longitude = 3.0)
        val ledger = base.copy(merchants = listOf(merchant), expenses = listOf(expense))
        val restored = Backups.decode(Backups.encode(ledger))
        assertEquals(merchant, restored.merchants.single())
        assertEquals(2.0, restored.expenses.single().latitude!!, 0.0)
        assertEquals(0.0, restored.merchants.single().latitude!!, 0.0)
    }
}
