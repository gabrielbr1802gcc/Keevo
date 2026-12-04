package app.keevo.core

import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test
import java.math.BigDecimal
import java.time.LocalDate

class VehicleToolsTest {
    private fun ledger(): Ledger = initialLedger().copy(vehicles = listOf(Vehicle(id = "car", name = "Carro fictício")))
    private fun fill(km: String?, liters: String, full: Boolean, day: Int, missed: Boolean = false): Expense = Expense(space = Space.CAR, categoryId = ledger().categories.first { it.space == Space.CAR }.id, amountCents = 10000, paymentId = "cash", vehicleId = "car", fuelLiters = liters, odometer = km, fullTank = full, occurredAt = "2026-11-${day.toString().padStart(2, '0')}T12:00:00-03:00", missedPrevious = missed)
    @Test fun `any pair calculates third field with decimal rounding`() {
        assertEquals("199,96", FuelMath.complete("5,999", "33,333", "", FuelField.TOTAL).total)
        assertEquals("40,000", FuelMath.complete("5", "", "200", FuelField.VOLUME).volume)
        assertEquals("5,000", FuelMath.complete("", "40", "200", FuelField.PRICE).price)
        assertTrue(runCatching { FuelMath.complete("0", "", "200", FuelField.VOLUME) }.isFailure)
    }
    @Test fun `partial fillings count between two full tanks but initial volume does not`() {
        val data = ledger().copy(expenses = listOf(fill("1000", "50", true, 1), fill("1200", "20", false, 5), fill("1500", "30", true, 11)))
        val segments = FuelStats.segments(data, "car")
        assertEquals(1, segments.size); assertEquals(BigDecimal("10.00"), FuelStats.average(segments)); assertEquals(10L, segments.single().days)
    }
    @Test fun `missing fill or odometer and backward readings break the average`() {
        val start = fill("1000", "50", true, 1)
        for (middle in listOf(fill("1200", "20", false, 5, true), fill(null, "20", false, 5), fill("900", "20", false, 5))) {
            assertTrue(FuelStats.segments(ledger().copy(expenses = listOf(start, middle, fill("1500", "30", true, 11))), "car").isEmpty())
        }
    }
    @Test fun `single full tank and partials cannot produce an average`() {
        assertNull(FuelStats.average(FuelStats.segments(ledger().copy(expenses = listOf(fill("1000", "50", true, 1), fill("1200", "20", false, 5))), "car")))
    }
    @Test fun `reminders use date OR recorded distance and do not invent odometer`() {
        val data = ledger().copy(expenses = listOf(fill("1500", "50", true, 1)))
        val reminder = Reminder(title = "Exemplo", vehicleId = "car", dueDate = "2099-01-01", dueOdometer = "1500")
        assertTrue(Reminders.isDue(data, reminder)); assertFalse(Reminders.isDue(ledger(), reminder))
        assertTrue(Reminders.isDue(ledger(), reminder.copy(dueDate = "2020-01-01")))
        assertFalse(Reminders.isDue(data, reminder.copy(completed = true)))
    }
    @Test fun `tire reminder is monthly without flags on fuel logs and not recreated when disabled`() {
        val data = ledger().withTireReminder("car")
        assertEquals(30, data.reminders.single().repeatDays)
        assertEquals(LocalDate.now().plusDays(30).toString(), data.reminders.single().dueDate)
        assertEquals(data, data.withTireReminder("car"))
        val disabled = data.copy(reminders = data.reminders.map { it.copy(completed = true) })
        assertEquals(disabled, disabled.withTireReminder("car"))
    }
    @Test fun `version one backup migrates without losing values or references`() {
        val data = ledger().copy(categories = ledger().categories.filter { it.group != "Outras" }, expenses = listOf(fill("1000", "50", true, 1)))
        val root = Json.parseToJsonElement(Backups.encode(data)).jsonObject.toMutableMap()
        root["schemaVersion"] = JsonPrimitive(1); root["appVersion"] = JsonPrimitive("0.1.0")
        val oldData = root.getValue("data").jsonObject.toMutableMap(); oldData.remove("reminders")
        oldData["expenses"] = JsonArray(oldData.getValue("expenses").jsonArray.map { obj -> JsonObject(obj.jsonObject.filterKeys { it !in setOf("entryKind", "unitPrice", "missedPrevious", "importKey") }) })
        root["data"] = JsonObject(oldData)
        val migrated = Backups.decode(JsonObject(root).toString())
        assertEquals(data.expenses, migrated.expenses); assertTrue(migrated.categories.any { it.group == "Outras" }); assertTrue(migrated.reminders.isEmpty())
    }
}
