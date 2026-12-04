package app.keevo.core

import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test
import java.math.BigDecimal

class AutomotiveEvolutionTest {
    private fun ledger() = initialLedger().copy(vehicles = listOf(Vehicle(id = "a", name = "Veículo A"), Vehicle(id = "b", name = "Veículo B")))
    private fun expense(vehicle: String, value: Long = 10000, date: String = "2026-10-01T10:00:00-03:00") = Expense(space = Space.CAR, categoryId = ledger().categories.first { it.space == Space.CAR }.id, amountCents = value, paymentId = "cash", vehicleId = vehicle, occurredAt = date)
    @Test fun `active vehicle is persisted in backup and isolates default selection`() {
        val base = ledger().copy(expenses = listOf(expense("a"), expense("b", 30000)), filters = Filters(space = Space.CAR))
        val selected = Automotive.selectVehicle(base, "b")
        assertEquals(1, Reports.select(selected, Filters(space = Space.CAR)).size)
        assertEquals(30000L, Money.sum(Reports.select(selected, Filters(space = Space.CAR))))
        assertEquals("b", Backups.decode(Backups.encode(selected)).preferences.selectedVehicleId)
        assertEquals(2, Reports.select(selected, Filters(space = Space.CAR, vehicleIds = setOf("a", "b"))).size)
    }
    @Test fun `archiving vehicle keeps historic events and chooses another active vehicle`() {
        val initial = Automotive.selectVehicle(ledger().copy(expenses = listOf(expense("a"))), "a")
        val archived = Automotive.archiveVehicle(initial, "a", true)
        assertEquals("b", archived.preferences.selectedVehicleId); assertEquals(initial.expenses, archived.expenses)
        Backups.validate(archived)
        assertEquals(1, Reports.select(archived, Filters(space = Space.CAR, vehicleIds = setOf("a"))).size)
        assertTrue(runCatching { Automotive.selectVehicle(archived, "a") }.isFailure)
    }
    @Test fun `detailed vehicle and archived driver keep historical references`() {
        val driver = Driver(id = "d", name = "Condutor exemplo", archived = true)
        val fuel = Fuel(id = "custom", name = "Líquido fictício")
        val vehicle = Vehicle(id = "a", name = "Apelido", brand = "Marca de teste", model = "Modelo de teste", manufactureYear = 2020, modelYear = 2021, propulsion = Propulsion.FLEX, fuelIds = setOf(fuel.id), tankCapacity = "50", additionalTanks = listOf("20"), plate = "EXEMPLO", initialOdometer = "1000", acquisitionCents = 100000, acquisitionDate = "2020-01-01")
        val base = ledger().copy(vehicles = listOf(vehicle), fuels = defaultFuels() + fuel, drivers = listOf(driver), expenses = listOf(expense("a").copy(driverId = driver.id)))
        assertEquals(base, Backups.decode(Backups.encode(base)))
    }
    @Test fun `schema two simple vehicle migrates with unknown attributes without inventing brand`() {
        val base = ledger().copy(expenses = listOf(expense("a")), preferences = Preferences(selectedVehicleId = "a"), filters = Filters(space = Space.CAR, vehicleIds = setOf("a")), reminders = listOf(Reminder(title = "Exemplo", vehicleId = "a", dueDate = "2030-01-01")))
        val root = Json.parseToJsonElement(Backups.encode(base)).jsonObject.toMutableMap(); root["schemaVersion"] = JsonPrimitive(2)
        val data = root.getValue("data").jsonObject.toMutableMap(); listOf("drivers", "fuels", "serviceTypes", "reasons", "vehicleMappings").forEach { data.remove(it) }
        data["vehicles"] = JsonArray(listOf(JsonObject(mapOf("id" to JsonPrimitive("a"), "name" to JsonPrimitive("Apelido sem metadados"), "archived" to JsonPrimitive(false), "updatedAt" to JsonPrimitive("2026-01-01T00:00:00Z")))))
        data["expenses"] = JsonArray(data.getValue("expenses").jsonArray)
        root["data"] = JsonObject(data)
        val migrated = Backups.decode(JsonObject(root).toString())
        assertEquals(VehicleType.UNSPECIFIED, migrated.vehicles.single().type); assertEquals("", migrated.vehicles.single().brand); assertNull(migrated.vehicles.single().modelYear)
        assertEquals(base.expenses, migrated.expenses); assertEquals(base.filters, migrated.filters); assertEquals(base.reminders, migrated.reminders)
    }
    @Test fun `maintenance items represent a single financial event and distribute exactly`() {
        val items = listOf(ServiceItem(name = "Procedimento A", amountCents = 1000), ServiceItem(name = "Procedimento B", amountCents = 2500))
        val event = expense("a", 3500).copy(entryKind = EntryKind.SERVICE, serviceItems = items)
        val base = ledger().copy(expenses = listOf(event))
        Backups.validate(base)
        assertEquals(3500L, Money.sum(base.expenses)); assertEquals(3500L, AutomotiveMetrics.procedureTotals(base.expenses).sumOf { it.second })
        assertTrue(runCatching { Backups.validate(base.copy(expenses = listOf(event.copy(amountCents = 4000)))) }.isFailure)
    }
    @Test fun `fuel and distance units are never mixed into an average`() {
        val start = expense("a", date = "2026-10-01T10:00:00Z").copy(fuelType = "Gasolina", fuelLiters = "30", odometer = "1000", fullTank = true)
        val end = start.copy(id = newId(), occurredAt = "2026-10-10T10:00:00Z", odometer = "1300", fuelType = "Etanol")
        assertNull(FuelStats.average(FuelStats.segments(ledger().copy(expenses = listOf(start, end)), "a")))
        assertNull(FuelStats.average(FuelStats.segments(ledger().copy(expenses = listOf(start, end.copy(fuelType = "Gasoline", distanceUnit = DistanceUnit.MI))), "a")))
    }
    @Test fun `monthly metrics do not complete intervals through excluded transactions`() {
        val start = expense("a", date = "2026-10-01T10:00:00Z").copy(fuelType = "Gasolina", fuelLiters = "30", odometer = "1000", fullTank = true)
        val partial = start.copy(id = newId(), occurredAt = "2026-10-04T10:00:00Z", odometer = "1100", fullTank = false, fuelLiters = "10")
        val end = start.copy(id = newId(), occurredAt = "2026-10-10T10:00:00Z", odometer = "1300", fuelLiters = "20")
        val base = ledger().copy(expenses = listOf(start, partial, end))
        assertEquals(BigDecimal("10.00"), AutomotiveMetrics.calculate(base, base.expenses).economy)
        assertNull(AutomotiveMetrics.calculate(base, listOf(start, end)).economy)
        assertNull(AutomotiveMetrics.calculate(base, listOf(start)).distance)
        assertNull(AutomotiveMetrics.calculate(base, listOf(start, expense("b"))).costPerDistance)
    }
    @Test fun `same name establishments with different branches do not merge`() {
        val one = Merchant(name = "Rede fictícia", address = "Filial A")
        val two = Merchant(name = "Rede fictícia", address = "Filial B")
        val base = ledger().copy(merchants = listOf(one, two))
        assertEquals(one.id, Automotive.findMerchant(base, one.name, "Filial A")?.id)
        assertNull(Automotive.findMerchant(base, one.name, "Filial C"))
    }
    @Test fun `selecting vehicle while in expenses does not hide household expenses`() {
        val base = ledger().copy(filters = Filters(space = Space.HOME))
        val selected = Automotive.selectVehicle(base, "b")
        assertEquals(base.filters, selected.filters)
        assertEquals("b", selected.preferences.selectedVehicleId)
    }
    @Test fun `reminder lead time does not change actual due status or project mileage`() {
        val base = ledger().copy(preferences = Preferences(reminderLeadDays = 7, reminderLeadDistance = "50"), expenses = listOf(expense("a").copy(odometer = "1000")))
        val reminder = Reminder(title = "Exemplo", vehicleId = "a", dueDate = java.time.LocalDate.now().plusDays(5).toString())
        assertTrue(Reminders.isNear(base, reminder)); assertFalse(Reminders.isDue(base, reminder))
        val distance = reminder.copy(dueDate = null, dueOdometer = "1040")
        assertTrue(Reminders.isNear(base, distance)); assertFalse(Reminders.isDue(base, distance))
        assertFalse(Reminders.isNear(base.copy(expenses = emptyList()), distance))
    }
}
