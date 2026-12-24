package app.keevo.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import app.keevo.core.*
import org.json.JSONObject
import java.io.File

/** Entirely synthetic; old physical databases are created from the checked-in Room schema. */
internal object StorageFixtures {
    const val time = "2024-01-01T12:00:00-03:00"
    fun ledger(): Ledger {
        val seed = initialLedger()
        val a = Vehicle(id = "vehicle-A", name = "Veículo sintético A", type = VehicleType.CAR, brand = "Fabricante teste", model = "Modelo teste", manufactureYear = 2020, modelYear = 2021, propulsion = Propulsion.FLEX,
            fuelIds = linkedSetOf("gasoline", "ethanol"), tankCapacity = "50.500", additionalTanks = listOf("12.500", "4"), initialOdometer = "99900.125", plate = "TESTE", vin = "VIN-SINTETICO", renavam = "DOCUMENTO-SINTETICO", acquisitionCents = 10000000, saleCents = 9000000, acquisitionDate = "2023-01-01", saleDate = "2025-01-01", note = "Nota sintética", speedLimit = 100, updatedAt = time)
        val b = Vehicle(id = "vehicle-B", name = "Veículo arquivado", archived = true, distanceUnit = DistanceUnit.MI, updatedAt = time)
        val driver = Driver(id = "driver-A", name = "Motorista teste", note = "Nota do motorista", updatedAt = time)
        val archived = driver.copy(id = "driver-B", name = "Outro motorista", archived = true)
        val merchant = Merchant(id = "merchant-A", name = "Local sintético", address = "Endereço inventado", latitude = -0.0, longitude = 3.5, kind = MerchantKind.STATION, origin = "drivvo", sourceId = "synthetic-source-place", updatedAt = time, sectors = linkedSetOf(EntryKind.FUEL, EntryKind.FOOD, EntryKind.SERVICE))
        val second = Merchant(id = "merchant-B", name = "Outro local", archived = true, updatedAt = time)
        val reason = Reason(id = "reason-legacy", name = "Motivo legado", archived = true)
        val fuelCategory = seed.categories.first { it.name == "Combustível" }.id
        val serviceCategory = seed.categories.first { it.space == Space.CAR && it.name == "Manutenção" }.id
        val marketCategory = seed.categories.first { it.name == "Mercado" }.id
        val otherCategory = seed.categories.first { it.group == "Outras" }.id
        fun fuel(id: String, date: String, cents: Long, liters: String, km: String, full: Boolean) = Expense(id = id, space = Space.CAR, categoryId = fuelCategory, amountCents = cents, occurredAt = date, zoneId = "America/Sao_Paulo", paymentId = "cash", vehicleId = a.id, merchantId = merchant.id, driverId = driver.id, fuelId = "gasoline", fuelType = "Gasolina", fuelLiters = liters, unitPrice = "5.000", odometer = km, fullTank = full, entryKind = EntryKind.FUEL, createdAt = time, updatedAt = time)
        val first = fuel("fuel-1", time, 10000, "20.000", "100000", true)
        val partial = fuel("fuel-2", "2024-01-02T12:00:00-03:00", 5000, "10.000", "100100.000", false).copy(discountCents = 75, timeKnown = false,
            externalSource = ExternalSource(kind = "fuel", recordId = "source-fuel-2", vehicleId = "external-A", scope = "synthetic", fingerprint = "a".repeat(64), originalUniqueId = "unique-synthetic", originalDate = "02/01/2024", suppliedTotal = "50.0001", suppliedPrice = "5.000", volumeDerived = true, importedAt = time, sourceModifiedAt = "2024-01-03T10:00:00Z", originalPayment = "Pagamento externo sintético", originalDriver = "Motorista externo sintético", originalRecordId = "original-2"))
        val last = fuel("fuel-3", "2024-01-10T12:00:00-03:00", 15000, "30.000", "100600", true)
        val service = Expense(id = "service-1", space = Space.CAR, vehicleId = a.id, categoryId = serviceCategory, amountCents = 12345, paymentId = "cash", merchantId = second.id, driverId = archived.id, odometer = "100650.123", note = "Serviço sintético", reasonId = reason.id, entryKind = EntryKind.SERVICE, serviceItems = listOf(ServiceItem(id = "shared-item", serviceTypeId = seed.serviceTypes[0].id, name = "Procedimento A", amountCents = 10100, sourceId = "source-item-A"), ServiceItem(id = "item-B", name = "Procedimento B", amountCents = 2245)), occurredAt = "2024-02-01T13:14:15Z", zoneId = "UTC", createdAt = time, updatedAt = time)
        val service2 = service.copy(id = "service-2", vehicleId = b.id, distanceUnit = DistanceUnit.MI, amountCents = 9999, importKey = "c".repeat(64), serviceItems = listOf(ServiceItem(id = "shared-item", name = "Procedimento C", amountCents = 9999)))
        val home = Expense(id = "home-1", space = Space.HOME, categoryId = marketCategory, amountCents = 101, paymentId = "unknown-import", merchantId = merchant.id, description = "Descrição sintética", place = "Local do lançamento", latitude = 1.0, longitude = -0.0, note = "Observação separada", occurredAt = time, zoneId = "America/Sao_Paulo", entryKind = EntryKind.FOOD, createdAt = time, updatedAt = time)
        return seed.copy(categories = seed.categories.map { if (it.id == marketCategory) it.copy(archived = true) else it },
            serviceTypes = seed.serviceTypes.mapIndexed { index, value -> if (index == 0) value.copy(archived = true) else value },
            fuels = seed.fuels.map { if (it.id == "ethanol") it.copy(archived = true) else it }, vehicles = listOf(b, a), drivers = listOf(archived, driver), merchants = listOf(second, merchant), reasons = listOf(reason), payments = seed.payments + PaymentMethod(id = "unknown-import", type = PaymentType.UNKNOWN, name = "Não informado (Drivvo)", updatedAt = time) + PaymentMethod(id = "card-test", name = "Cartão teste", type = PaymentType.CARD, lastFour = "1234", color = 0xFF123457, archived = true, updatedAt = time),
            expenses = listOf(service2, first, home, partial, service, last, home.copy(id = "other-1", categoryId = otherCategory, entryKind = EntryKind.OTHER, amountCents = 202, merchantId = null, paymentId = "card-test", reasonId = reason.id)),
            preferences = Preferences(theme = "light", startScreen = "reports", defaultSpace = Space.CAR, hideAmounts = true, showMerchant = false, showPayment = false, showTime = false, newestFirst = false, selectedVehicleId = a.id, defaultDriverId = driver.id, showDriver = true, reminderLeadDays = 2, reminderLeadDistance = "50.000"),
            filters = Filters(space = null, from = "2024-01-01", until = "2024-12-31", categoryIds = linkedSetOf(marketCategory, fuelCategory), merchantIds = linkedSetOf(merchant.id, "none"), vehicleIds = linkedSetOf(a.id, "none"), paymentIds = linkedSetOf("cash", "unknown-import")),
            presets = listOf(ReportPreset(id = "preset-A", name = "Procedimentos", filters = Filters(space = Space.CAR, vehicleIds = setOf(a.id)), grouping = "procedures"), ReportPreset(id = "preset-B", name = "Histórico conjunto", filters = Filters(space = null), grouping = "month", metric = "frequency")),
            reminders = listOf(Reminder(id = "reminder-A", title = "Lembrete sintético", vehicleId = a.id, dueDate = "2024-03-01", dueOdometer = "101000.000", repeatDays = 30, completed = true, createdAt = time), Reminder(id = "reminder-B", title = "Lembrete doméstico", space = Space.HOME, dueDate = "2025-01-01", createdAt = time)),
            vehicleMappings = listOf(VehicleMapping(externalVehicleId = "external-A", vehicleId = a.id, scope = "synthetic")))
            .also(Backups::validate)
    }
    fun oldDatabase(context: Context, name: String, text: String?) {
        context.deleteDatabase(name)
        val path = context.getDatabasePath(name).also { it.parentFile?.mkdirs() }
        val schema = JSONObject(File("schemas/app.keevo.data.KeevoDatabase/1.json").readText()).getJSONObject("database")
        SQLiteDatabase.openOrCreateDatabase(path, null).use { db ->
            db.beginTransaction()
            try {
                val entities = schema.getJSONArray("entities")
                for (i in 0 until entities.length()) {
                    val entity = entities.getJSONObject(i)
                    db.execSQL(entity.getString("createSql").replace("\u0024{TABLE_NAME}", entity.getString("tableName")))
                }
                val setup = schema.getJSONArray("setupQueries")
                for (i in 0 until setup.length()) db.execSQL(setup.getString(i))
                if (text != null) db.execSQL("INSERT INTO ledger(id, json) VALUES(1, ?)", arrayOf(text))
                db.version = 1
                db.setTransactionSuccessful()
            } finally { db.endTransaction() }
        }
    }
    fun logical(version: Int): String {
        if (version == 1) return javaClass.classLoader!!.getResourceAsStream("keevo-v1.json")!!.bufferedReader().use { it.readText() }
        val base = if (version == 2) {
            val seed = initialLedger()
            seed.copy(vehicles = listOf(Vehicle(id = "old-car", name = "Veículo antigo")), expenses = listOf(Expense(id = "old-expense", space = Space.CAR, categoryId = seed.categories.first { it.name == "Combustível" }.id, amountCents = 15000, paymentId = "cash", vehicleId = "old-car", fuelLiters = "30.000", odometer = "1234", fullTank = true, entryKind = EntryKind.FUEL)), reminders = listOf(Reminder(id = "old-reminder", title = "Revisar", vehicleId = "old-car", dueDate = "2025-01-01")))
        } else ledger()
        val root = JSONObject(Backups.encode(base)).put("schemaVersion", version)
        val data = root.getJSONObject("data")
        if (version < 3) {
            listOf("drivers", "fuels", "serviceTypes", "reasons", "vehicleMappings").forEach(data::remove)
            val vehicles = data.getJSONArray("vehicles")
            for (i in 0 until vehicles.length()) {
                val v = vehicles.getJSONObject(i)
                v.keys().asSequence().toList().filter { it !in setOf("id", "name", "archived", "updatedAt") }.forEach(v::remove)
            }
            val preferences = data.getJSONObject("preferences")
            listOf("defaultDriverId", "showDriver", "reminderLeadDays", "reminderLeadDistance").forEach(preferences::remove)
        }
        val expenses = data.getJSONArray("expenses")
        for (i in 0 until expenses.length()) {
            val e = expenses.getJSONObject(i)
            if (version < 3) listOf("driverId", "fuelId", "fuelUnit", "distanceUnit", "serviceItems", "discountCents", "reasonId", "externalSource", "timeKnown").forEach(e::remove)
            if (version < 4) e.remove("description")
        }
        if (version < 4) {
            val merchants = data.getJSONArray("merchants")
            for (i in 0 until merchants.length()) merchants.getJSONObject(i).remove("sectors")
        }
        return root.toString()
    }
}
