package app.keevo.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import app.keevo.core.*
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class RoomNormalizationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val name = "normalization-test.db"
    private val opened = mutableListOf<KeevoDatabase>()
    @Before fun setup() { context.deleteDatabase(name); context.noBackupFilesDir.resolve("before-restore.json").delete() }
    @After fun teardown() { opened.forEach { it.close() }; context.deleteDatabase(name); context.noBackupFilesDir.resolve("before-restore.json").delete() }
    private fun database(migration: NormalizationMigration = NormalizationMigration()): KeevoDatabase =
        KeevoDatabase.builder(context, name).addMigrations(migration).build().also(opened::add)
    private fun store(db: KeevoDatabase = database(), fault: (StorageCheckpoint) -> Unit = {}): LedgerStore = LedgerStore(context, db, fault)
    private fun legacy(text: String) = StorageFixtures.oldDatabase(context, name, text)
    private fun raw(block: (SQLiteDatabase) -> Unit) = SQLiteDatabase.openDatabase(context.getDatabasePath(name).path, null, SQLiteDatabase.OPEN_READWRITE).use(block)
    private fun checkFailurePreservesV1(text: String) = raw { db ->
        assertEquals(1, db.version)
        db.rawQuery("SELECT json FROM ledger WHERE id = 1", null).use { assertTrue(it.moveToFirst()); assertEquals(text, it.getString(0)) }
        db.rawQuery("SELECT name FROM sqlite_master WHERE name IN ('expenses', 'legacy_ledger', 'storage_slots')", null).use { assertEquals(0, it.count) }
    }
    private suspend fun logicalMigration(version: Int) {
        val text = StorageFixtures.logical(version)
        val expected = Backups.decode(text)
        legacy(text)
        val db = database(); val data = store(db)
        val actual = data.load()
        assertEquals(expected, actual)
        assertEquals(text, db.ledger().legacy()!!.json)
        assertEquals(4, db.openHelper.readableDatabase.version)
        assertFinancialEquivalence(expected, actual)
        assertEquals(expected, Backups.decode(Backups.encode(actual)))
        db.close()
        assertEquals(actual, store().load())
    }
    @Test fun `physical migration preserves logical backup one`() = runBlocking { logicalMigration(1) }
    @Test fun `physical migration preserves logical backup two`() = runBlocking { logicalMigration(2) }
    @Test fun `physical migration preserves logical backup three`() = runBlocking { logicalMigration(3) }
    @Test fun `physical migration preserves logical backup four including all metadata`() = runBlocking { logicalMigration(4) }
    private fun assertFinancialEquivalence(before: Ledger, after: Ledger) {
        assertEquals(Money.sum(before.expenses), Money.sum(after.expenses))
        for (space in listOf(Space.CAR, Space.HOME, null)) {
            val filter = Filters(space = space)
            val a = Reports.select(before, filter, ZoneId.of("UTC")); val b = Reports.select(after, filter, ZoneId.of("UTC"))
            assertEquals(a, b)
            for (group in listOf("category", "merchant", "month", "payment", "automotive")) assertEquals(Reports.group(before, a, group, false), Reports.group(after, b, group, false))
            assertEquals(SpendingReports.groups(before, a), SpendingReports.groups(after, b))
            assertEquals(AutomotiveMetrics.procedureTotals(a), AutomotiveMetrics.procedureTotals(b))
        }
        before.vehicles.forEach { vehicle ->
            assertEquals(FuelStats.segments(before, vehicle.id), FuelStats.segments(after, vehicle.id))
            assertEquals(FuelStats.average(FuelStats.segments(before, vehicle.id)), FuelStats.average(FuelStats.segments(after, vehicle.id)))
        }
    }
    @Test fun `every migration checkpoint rolls back schema document and version then retries`() = runBlocking {
        val text = Backups.encode(StorageFixtures.ledger())
        for (point in MigrationCheckpoint.entries) {
            legacy(text)
            val broken = database(NormalizationMigration { if (it == point) error("Falha sintética de migração") })
            assertTrue(runCatching { store(broken).load() }.isFailure)
            broken.close()
            checkFailurePreservesV1(text)
            val retry = database()
            assertEquals(Backups.decode(text), store(retry).load())
            retry.close()
        }
    }
    @Test fun `corrupt legacy JSON never becomes empty or seeded database`() = runBlocking {
        for (text in listOf("corrupt", "{\"format\":\"keevo-backup\"}")) {
            legacy(text)
            val db = database()
            assertTrue(runCatching { store(db).load() }.isFailure)
            db.close(); checkFailurePreservesV1(text)
        }
    }
    @Test fun `invalid legacy references abort without rewriting original`() = runBlocking {
        val original = StorageFixtures.logical(4)
        val invalid = org.json.JSONObject(original)
        invalid.getJSONObject("data").getJSONArray("expenses").getJSONObject(0).put("categoryId", "missing-category")
        val bytes = invalid.toString(); legacy(bytes)
        val db = database(); assertTrue(runCatching { store(db).load() }.isFailure); db.close()
        checkFailurePreservesV1(bytes)
    }
    @Test fun `unused physical version one database initializes exactly once`() = runBlocking {
        StorageFixtures.oldDatabase(context, name, null)
        val db = database(); val first = store(db).load()
        assertTrue(first.categories.isNotEmpty()); assertTrue(first.expenses.isEmpty())
        assertEquals(first, store(db).load()); assertNull(db.ledger().legacy())
    }
    @Test fun `fresh and migrated schemas have same tables indices and foreign keys`() = runBlocking {
        val text = StorageFixtures.logical(4); legacy(text)
        val migrated = database(); store(migrated).load()
        fun schema(db: KeevoDatabase): List<String> = db.openHelper.readableDatabase.query("SELECT type, name, sql FROM sqlite_master WHERE name NOT LIKE 'sqlite_%' AND name != 'room_master_table' ORDER BY type, name").use { c -> buildList { while(c.moveToNext()) add(c.getString(0) + c.getString(1) + c.getString(2).replace("IF NOT EXISTS ", "").replace("\"legacy_ledger\"", "`legacy_ledger`")) } }
        val oldSchema = schema(migrated); migrated.close(); context.deleteDatabase(name)
        val fresh = database(); store(fresh).load()
        assertEquals(oldSchema, schema(fresh))
    }
    @Test fun `foreign keys reject orphan writes and deleting referenced catalogs without cascades`() = runBlocking {
        val initialDb = database(); val expected = StorageFixtures.ledger()
        store(initialDb).restore(expected); initialDb.close()
        for (sql in listOf("DELETE FROM vehicles WHERE slotId = 0 AND id = 'vehicle-A'", "DELETE FROM payments WHERE slotId = 0 AND id = 'cash'", "UPDATE expenses SET merchantId = 'missing' WHERE slotId = 0", "UPDATE expenses SET categoryId = 'HOME-Alimentação-Mercado' WHERE slotId = 0 AND id = 'fuel-1'")) {
            val db = database()
            assertTrue(runCatching { db.withTransaction { db.openHelper.writableDatabase.execSQL(sql) } }.isFailure)
            // A rejected deferred COMMIT can leave the native connection in a transaction;
            // closing it exercises rollback/reopening instead of reusing that connection.
            db.close()
            val reopened = database()
            assertEquals(expected, store(reopened).load())
            Schema2Sql.checkReferences(reopened.openHelper.readableDatabase)
            reopened.close()
        }
    }
    @Test fun `restore faults preserve both active and existing recovery including reopening`() = runBlocking {
        val db = database(); val normal = store(db)
        val initial = normal.load(); val previous = StorageFixtures.ledger()
        normal.restore(previous)
        assertEquals(initial, normal.recovery())
        for (point in StorageCheckpoint.entries) {
            val failing = store(db) { if (it == point) error("Falha sintética de restauração") }
            assertTrue(runCatching { failing.restore(initial) }.isFailure)
            assertEquals(previous, normal.load()); assertEquals(initial, normal.recovery())
        }
        db.close()
        val reopened = store(); assertEquals(previous, reopened.load()); assertEquals(initial, reopened.recovery())
        val backup = Backups.encode(previous)
        reopened.restore(Backups.decode(backup)); assertEquals(previous, reopened.load()); assertEquals(previous, reopened.recovery())
    }
    @Test fun `SQL failure during expense update rolls back without changing recovery`() = runBlocking {
        val db = database(); val data = store(db); val expected = StorageFixtures.ledger()
        data.restore(expected); val recovery = data.recovery()
        db.openHelper.writableDatabase.execSQL("CREATE TRIGGER synthetic_failure BEFORE UPDATE OF amountCents ON expenses WHEN NEW.slotId = 0 BEGIN SELECT RAISE(ABORT, 'synthetic failure'); END")
        assertTrue(runCatching { data.update { it.copy(expenses = it.expenses.mapIndexed { i, row -> if (i == 2) row.copy(amountCents = row.amountCents + 1) else row }) } }.isFailure)
        assertEquals(expected, data.load()); assertEquals(recovery, data.recovery())
    }
    @Test fun `preferences changes do not rewrite financial rows`() = runBlocking {
        val db = database(); val data = store(db); val original = StorageFixtures.ledger(); data.restore(original)
        db.openHelper.writableDatabase.execSQL("CREATE TRIGGER forbid_financial_rewrite BEFORE UPDATE ON expenses BEGIN SELECT RAISE(ABORT, 'unexpected rewrite'); END")
        db.openHelper.writableDatabase.execSQL("CREATE TRIGGER forbid_financial_delete BEFORE DELETE ON expenses BEGIN SELECT RAISE(ABORT, 'unexpected delete'); END")
        val next = data.update { it.copy(preferences = it.preferences.copy(theme = "dark")) }
        assertEquals(original.expenses, next.expenses); assertEquals("dark", data.load().preferences.theme)
    }
    @Test fun `two store instances serialize read modify write through SQLite transactions`() = runBlocking {
        val a = database(); val one = store(a); one.load()
        val b = database(); val two = store(b)
        coroutineScope {
            (0 until 12).map { index -> async(Dispatchers.IO) {
                (if (index % 2 == 0) one else two).update { ledger ->
                    ledger.copy(expenses = ledger.expenses + Expense(id = "concurrent-$index", space = Space.HOME, categoryId = ledger.categories.first().id, amountCents = 101, paymentId = "cash"))
                }
            } }.awaitAll()
        }
        assertEquals(12, one.load().expenses.size); assertEquals(1212L, Money.sum(two.load().expenses))
    }
    @Test fun `legacy recovery file remains readable and SQL recovery takes precedence`() = runBlocking {
        val legacy = StorageFixtures.ledger(); val file = context.noBackupFilesDir.resolve("before-restore.json")
        file.parentFile?.mkdirs(); val bytes = Backups.encode(legacy); file.writeText(bytes)
        val data = store(); val initial = data.load()
        assertEquals(legacy, data.recovery())
        data.restore(legacy)
        assertEquals(initial, data.recovery()); assertEquals(bytes, file.readText())
    }
    @Test fun `CSV and JSON import identities remain idempotent after relational roundtrip`() = runBlocking {
        val data = store(); data.restore(StorageFixtures.ledger())
        val doc = DrivvoCsv.read("Abastecimentos\nData;Valor total;Litros\n01/06/2024;100;20")
        val options = CsvOptions(vehicleId = "vehicle-A", paymentId = "cash")
        val first = DrivvoCsv.preview(data.load(), doc, options)
        assertEquals(1, first.added)
        data.update { first.ledger }
        val second = DrivvoCsv.preview(data.load(), doc, options)
        assertEquals(0, second.added); assertEquals(1, second.duplicates)
        assertEquals(StorageFixtures.ledger().expenses.first { it.externalSource != null }.externalSource, data.load().expenses.first { it.externalSource != null }.externalSource)
        val json = DrivvoJson.read("""{"id_servico":90,"id_unico":"synthetic-json-90","id_veiculo":90,"data":"2024-07-01","tipos_servico":[{"id_servico_tipo_servico":90,"id_tipo_servico":90,"nome":"Serviço JSON sintético","valor":12.34}]}""")
        val jsonOptions = DrivvoJsonOptions(vehicleMappings = mapOf("90" to "vehicle-A"), scope = "synthetic-roundtrip", zoneId = "UTC")
        val jsonFirst = DrivvoJson.preview(data.load(), json, jsonOptions)
        assertEquals(jsonFirst.issues.toString(), 1, jsonFirst.added)
        data.update { jsonFirst.ledger }
        val jsonAgain = DrivvoJson.preview(data.load(), json, jsonOptions)
        assertEquals(0, jsonAgain.added); assertEquals(1, jsonAgain.duplicates)
    }
    @Test fun `relational live and recovery states do not depend on JSON export limit`() = runBlocking {
        val db = database(); val data = store(db); val initial = data.load()
        val note = "界".repeat(2000)
        val large = initial.copy(expenses = (0 until 3500).map { index ->
            Expense(id = "large-$index", space = Space.HOME, categoryId = initial.categories.first().id, amountCents = 1, paymentId = "cash", note = note)
        })
        assertTrue("External backup must retain its size guard", runCatching { Backups.encode(large) }.isFailure)
        data.restore(large)
        assertEquals(3500L, Money.sum(data.load().expenses))
        data.restore(initial)
        assertEquals(3500, data.recovery().expenses.size)
        assertEquals(3500L, Money.sum(data.recovery().expenses))
        db.close()
        val reopened = store()
        assertEquals(initial, reopened.load()); assertEquals(3500, reopened.recovery().expenses.size)
    }

    @Test fun `SQLite rejects fractional negative oversized and incompatible monetary values`() = runBlocking {
        val db = database(); val data = store(db); val original = StorageFixtures.ledger(); data.restore(original)
        for (sql in listOf(
            "UPDATE expenses SET amountCents = 1.25 WHERE slotId = 0 AND id = 'home-1'",
            "UPDATE expenses SET amountCents = -1 WHERE slotId = 0 AND id = 'home-1'",
            "UPDATE expenses SET amountCents = 1000000000000 WHERE slotId = 0 AND id = 'home-1'",
            "UPDATE expenses SET currency = 'USD' WHERE slotId = 0 AND id = 'home-1'",
            "UPDATE expenses SET discountCents = -1 WHERE slotId = 0 AND id = 'home-1'",
            "UPDATE service_items SET amountCents = 1.25 WHERE slotId = 0",
            "UPDATE vehicles SET acquisitionCents = -1 WHERE slotId = 0 AND id = 'vehicle-A'")) {
            assertTrue(runCatching { db.withTransaction { db.openHelper.writableDatabase.execSQL(sql) } }.isFailure)
            assertEquals(original, data.load())
        }
    }

    @Test fun `valid catalog replacement and source identity swaps remain atomic`() = runBlocking {
        val db = database(); val data = store(db); val original = StorageFixtures.ledger()
        data.restore(original)
        val oldId = original.categories.first { it.name == "Combustível" }.id
        val next = data.update { ledger ->
            val replacement = ledger.categories.single { it.id == oldId }.copy(id = "replacement-category")
            ledger.copy(categories = ledger.categories.filterNot { it.id == oldId } + replacement,
                expenses = ledger.expenses.map { if (it.categoryId == oldId) it.copy(categoryId = replacement.id) else it },
                filters = ledger.filters.copy(categoryIds = ledger.filters.categoryIds - oldId + replacement.id))
        }
        assertEquals(original.expenses.map { it.amountCents }, next.expenses.map { it.amountCents })
        assertEquals(next, data.load())
        val source = next.expenses.first { it.externalSource != null }.externalSource!!
        val withTwo = data.update { ledger -> ledger.copy(expenses = ledger.expenses.map { if (it.id == "fuel-1") it.copy(externalSource = source.copy(recordId = "second-source", fingerprint = "b".repeat(64))) else it }) }
        val sources = withTwo.expenses.filter { it.externalSource != null }.map { it.externalSource!! }
        val swapped = data.update { ledger -> var index = 0; ledger.copy(expenses = ledger.expenses.map { if (it.externalSource != null) it.copy(externalSource = sources.reversed()[index++]) else it }) }
        assertEquals(swapped, data.load()); assertEquals(Money.sum(original.expenses), Money.sum(swapped.expenses))
    }

    @Test fun `first failed restore leaves no partial recovery slot`() = runBlocking {
        val db = database(); val normal = store(db); val initial = normal.load()
        val failing = store(db) { if (it == StorageCheckpoint.RECOVERY_COPIED) error("Falha sintética") }
        assertTrue(runCatching { failing.restore(StorageFixtures.ledger()) }.isFailure)
        assertEquals(initial, normal.load()); assertFalse(db.ledger().hasSlot(RECOVERY_SLOT))
        assertTrue(runCatching { normal.recovery() }.isFailure)
        db.close()
        assertEquals(initial, store().load())
    }

    @Test fun `legacy document larger than a cursor window migrates in Unicode safe chunks`() = runBlocking {
        val initial = initialLedger()
        val large = initial.copy(expenses = (0 until 1000).map { index ->
            Expense(id = "legacy-large-$index", space = Space.HOME, categoryId = initial.categories.first().id, amountCents = 101, paymentId = "cash", note = "á界🙂".repeat(300))
        })
        val text = Backups.encode(large)
        assertTrue(text.toByteArray().size > 2 * 1024 * 1024)
        legacy(text)
        val db = database(); val actual = store(db).load()
        assertEquals(large, actual); assertEquals(101000L, Money.sum(actual.expenses))
        db.openHelper.readableDatabase.query("SELECT length(CAST(json AS BLOB)) FROM legacy_ledger WHERE id = 1").use { c -> assertTrue(c.moveToFirst()); assertEquals(text.toByteArray().size.toLong(), c.getLong(0)) }
    }

    @Test fun `SQLite allocation failure preserves data and permits retry after capacity is restored`() = runBlocking {
        val db = database(); val data = store(db); val initial = data.load()
        val limited = store(db) { point ->
            if (point == StorageCheckpoint.RECOVERY_COPIED) {
                // Apply the connection-local limit on the transaction's SQLite connection.
                val sql = db.openHelper.writableDatabase
                val pages = sql.query("PRAGMA page_count").use { c -> check(c.moveToFirst()); c.getLong(0) }
                sql.query("PRAGMA max_page_count = $pages").use { c -> check(c.moveToFirst()); check(c.getLong(0) == pages) }
            }
        }
        val larger = initial.copy(expenses = (0 until 200).map { index ->
            Expense(id = "capacity-$index", space = Space.HOME, categoryId = initial.categories.first().id, amountCents = 101, paymentId = "cash", note = "Z".repeat(2000))
        })
        val failure = runCatching { limited.restore(larger) }.exceptionOrNull()
        assertTrue("Expected SQLITE_FULL, got $failure", generateSequence(failure) { it.cause }.any { it is android.database.sqlite.SQLiteFullException })
        db.close()
        val reopenedDb = database(); val recovered = store(reopenedDb)
        assertEquals(initial, recovered.load()); assertFalse(reopenedDb.ledger().hasSlot(RECOVERY_SLOT))
        recovered.restore(larger)
        assertEquals(20200L, Money.sum(recovered.load().expenses)); assertEquals(initial, recovered.recovery())
    }

    @Test fun `all supported JSON versions restore with the preceding state available for recovery`() = runBlocking {
        val db = database()
        val data = store(db)
        var preceding = data.load()
        for (version in 1..4) {
            val expected = Backups.decode(StorageFixtures.logical(version))
            assertEquals(expected, data.restore(expected))
            assertEquals(expected, data.load())
            assertEquals(preceding, data.recovery())
            preceding = expected
        }
        db.close()
        assertEquals(preceding, store().load())
    }

}
