package app.keevo.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.keevo.core.*
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class LedgerStoreTest {
    private lateinit var context: Context
    private lateinit var db: KeevoDatabase
    private lateinit var store: LedgerStore
    private val databaseName = "ledger-test.db"
    @Before fun setup() {
        context = ApplicationProvider.getApplicationContext()
        context.deleteDatabase(databaseName)
        context.noBackupFilesDir.resolve("before-restore.json").delete()
        open()
    }
    private fun open() { db = Room.databaseBuilder(context, KeevoDatabase::class.java, databaseName).build(); store = LedgerStore(context, db) }
    @After fun teardown() { db.close(); context.deleteDatabase(databaseName) }
    private fun expense(ledger: Ledger) = Expense(space = Space.HOME, categoryId = ledger.categories.first().id, amountCents = 12345, paymentId = "pix")
    @Test fun `save edit and delete survive reopening SQLite`() = runBlocking {
        val initial = store.load()
        assertEquals(initial, store.load())
        val e = expense(initial)
        store.update { it.copy(expenses = listOf(e)) }
        db.close(); open()
        assertEquals(listOf(e), store.load().expenses)
        store.update { it.copy(expenses = listOf(e.copy(amountCents = 20000))) }
        assertEquals(20000L, store.load().expenses.single().amountCents)
        store.update { it.copy(expenses = emptyList()) }
        db.close(); open()
        assertTrue(store.load().expenses.isEmpty())
    }
    @Test fun `invalid modification rolls back without changing data`() = runBlocking {
        val original = store.load()
        assertTrue(runCatching { store.update { it.copy(expenses = listOf(expense(it).copy(paymentId = "unknown"))) } }.isFailure)
        assertEquals(original, store.load())
    }
    @Test fun `restore preserves previous state for recovery`() = runBlocking {
        val initial = store.load()
        val saved = store.update { it.copy(expenses = listOf(expense(it)), preferences = it.preferences.copy(hideAmounts = true)) }
        val replacement = initial.copy(preferences = Preferences(theme = "light"))
        store.restore(Backups.decode(Backups.encode(replacement)))
        assertEquals(replacement, store.load())
        assertEquals(saved, store.recovery())
        db.close(); open()
        assertEquals(replacement, store.load())
    }
    @Test fun `invalid restore leaves database and recovery untouched`() = runBlocking {
        val original = store.load()
        assertTrue(runCatching { store.restore(original.copy(expenses = listOf(expense(original).copy(amountCents = -1)))) }.isFailure)
        assertEquals(original, store.load())
        assertFalse(context.noBackupFilesDir.resolve("before-restore.json").exists())
    }
    @Test fun `existing corrupt storage is never silently replaced with seed`() = runBlocking {
        db.ledger().write(LedgerRow(json = "corrupt"))
        assertTrue(runCatching { store.load() }.isFailure)
        assertEquals("corrupt", db.ledger().read()!!.json)
    }
    @Test fun `version one stored database is upgraded and survives another reopening`() = runBlocking {
        val old = javaClass.classLoader!!.getResourceAsStream("keevo-v1.json")!!.bufferedReader().use { it.readText() }
        db.ledger().write(LedgerRow(json = old))
        val migrated = store.load()
        assertEquals(15000L, migrated.expenses.single().amountCents)
        assertEquals("example-car", migrated.expenses.single().vehicleId)
        assertTrue(migrated.preferences.hideAmounts)
        assertTrue(migrated.categories.any { it.group == "Outras" })
        store.update { it.withTireReminder("example-car") }
        db.close(); open()
        val reloaded = store.load()
        assertEquals(migrated.expenses, reloaded.expenses)
        assertEquals(1, reloaded.reminders.size)
        assertTrue(db.ledger().read()!!.json.contains("\"schemaVersion\": 3"))
    }
    @Test fun `selected vehicle drivers catalogs and filters survive offline reopening`() = runBlocking {
        val original = store.load()
        val vehicle = Vehicle(id = "car-synthetic", name = "Carro sintético", model = "Modelo sintético", modelYear = 2020)
        val driver = Driver(id = "driver-synthetic", name = "Condutor sintético")
        val saved = store.update { Automotive.selectVehicle(it.copy(vehicles = listOf(vehicle), drivers = listOf(driver), filters = Filters(space = Space.CAR), preferences = it.preferences.copy(defaultDriverId = driver.id)), vehicle.id) }
        db.close(); open()
        assertEquals(saved, store.load())
        assertEquals("car-synthetic", store.load().preferences.selectedVehicleId)
    }
}
