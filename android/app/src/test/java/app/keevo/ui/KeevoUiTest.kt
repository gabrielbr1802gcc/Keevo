package app.keevo.ui

import androidx.compose.material3.Surface
import androidx.compose.foundation.layout.width
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.activity.ComponentActivity
import androidx.compose.ui.graphics.asAndroidBitmap
import android.graphics.Bitmap
import app.keevo.core.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "w411dp-h891dp-420dpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class KeevoUiTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    @Test fun `history shows synthetic expense and opens edit`() {
        val base = initialLedger()
        val ledger = base.copy(merchants = listOf(Merchant(id = "market", name = "Mercado Exemplo")), expenses = listOf(
            Expense(space = Space.HOME, categoryId = base.categories.first { it.name == "Mercado" }.id, amountCents = 12345, paymentId = "pix", merchantId = "market")
        ))
        var clicked: String? = null
        compose.setContent { KeevoTheme("dark") { Surface { HistoryScreen(ledger, { clicked = it }, {}, {}, {}) } } }
        compose.onNodeWithText("Mercado Exemplo").assertIsDisplayed().performClick()
        assertEquals(ledger.expenses.first().id, clicked)
        capture("history")
    }
    @Test fun `editor saves expense without location permission`() {
        var saved: Expense? = null
        compose.setContent { KeevoTheme("dark") { Surface { ExpenseEditor(initialLedger(), null, {}, { e, _ -> saved = e }, {}) } } }
        compose.onNodeWithText("Valor (R$)").performTextInput("45,90")
        compose.onNodeWithContentDescription("Salvar").performClick()
        compose.runOnIdle { assertEquals(4590L, saved?.amountCents); assertNull(saved?.latitude); assertNull(saved?.longitude) }
    }
    @Test fun `report switches metric and keeps total consistent`() {
        val base = initialLedger()
        val ledger = base.copy(expenses = listOf(Expense(space = Space.HOME, categoryId = base.categories.first().id, amountCents = 8000, paymentId = "cash")))
        compose.setContent { KeevoTheme("dark") { Surface { ReportsScreen(ledger, {}, {}) } } }
        compose.onNodeWithText("Entenda seus gastos").assertIsDisplayed()
        compose.onNodeWithText("Valor gasto").performScrollTo().performClick()
        compose.onNodeWithText("Quantidade de compras").performClick()
        compose.onNodeWithText("1 compra").performScrollTo().assertIsDisplayed()
        capture("reports")
    }
    @Test fun `refueling form derives total and keeps optional details collapsed`() {
        val ledger = initialLedger().copy(vehicles = listOf(Vehicle(id = "car", name = "Carro fictício")))
        var saved: Expense? = null
        compose.setContent { KeevoTheme("dark") { Surface { ExpenseEditor(ledger, null, {}, { e, _ -> saved = e }, {}, initialKind = EntryKind.FUEL) } } }
        compose.onNodeWithText("R$/L").performTextInput("5,99")
        compose.onNodeWithText("Litros").performTextInput("20")
        compose.onNodeWithText("Total R$").assertTextContains("119,80")
        compose.onNodeWithText("Observações (opcional)").assertDoesNotExist()
        compose.onNodeWithContentDescription("Tanque cheio").performScrollTo().performClick()
        capture("refueling")
        compose.onNodeWithContentDescription("Salvar").performClick()
        compose.runOnIdle { assertEquals(11980L, saved?.amountCents); assertEquals("20", saved?.fuelLiters); assertEquals(EntryKind.FUEL, saved?.entryKind); assertTrue(saved?.fullTank == true) }
    }
    @Config(sdk = [28], qualifiers = "w320dp-h720dp-420dpi")
    @Test fun `large font uses fallback fuel layout and still saves`() {
        val ledger = initialLedger().copy(vehicles = listOf(Vehicle(id = "car", name = "Carro fictício")))
        var saved: Expense? = null
        compose.setContent {
            androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(2.625f, 1.6f)) {
                KeevoTheme("dark") { Surface { ExpenseEditor(ledger, null, {}, { e, _ -> saved = e }, {}, initialKind = EntryKind.FUEL) } }
            }
        }
        compose.onNodeWithText("R$/L").performScrollTo().performTextInput("5")
        compose.onNodeWithText("Total R$").performScrollTo().performTextInput("100")
        compose.onNodeWithText("Litros").assertTextContains("20,000")
        compose.onNodeWithContentDescription("Tanque cheio").performScrollTo().assertIsOff()
        capture("refueling-large")
        compose.onNodeWithContentDescription("Salvar").performClick()
        compose.runOnIdle { assertEquals(10000L, saved?.amountCents) }
    }
    @Test fun `CSV preview requires units and explicit confirmation before import`() {
        val ledger = initialLedger().copy(vehicles = listOf(Vehicle(id = "car", name = "Carro fictício")))
        val document = DrivvoCsv.read("Abastecimentos\nData;Valor total;Litros\n01/11/2026;100;20")
        var imported: CsvOptions? = null
        compose.setContent { KeevoTheme("dark") { Surface { DrivvoImportScreen(ledger, document, false, {}, { imported = it }, {}) } } }
        compose.waitUntil(10000) { compose.onAllNodesWithText("Importar 1 lançamentos").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Importar 1 lançamentos").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithText("O arquivo usa reais, km e litros").performScrollTo()
        compose.onAllNodes(isToggleable())[0].performClick()
        compose.onNodeWithText("Importar 1 lançamentos").performScrollTo().performClick()
        compose.runOnIdle { assertNull(imported) }
        compose.onNodeWithText("Confirmar importação?").assertIsDisplayed()
        compose.onNodeWithText("Importar", useUnmergedTree = true).performClick()
        compose.runOnIdle { assertEquals("car", imported?.vehicleId) }
    }
    @Test fun `monthly tire reminder can be edited without refueling flags`() {
        val ledger = initialLedger().copy(vehicles = listOf(Vehicle(id = "car", name = "Carro fictício"))).withTireReminder("car")
        var saved: Reminder? = null
        compose.setContent { KeevoTheme("dark") { Surface { ReminderEditor(ledger, {}, { saved = it }, existing = ledger.reminders.single()) } } }
        compose.onNodeWithText("Repetir a cada (dias, opcional)").performScrollTo().performTextClearance()
        compose.onNodeWithText("Repetir a cada (dias, opcional)").performTextInput("45")
        compose.onNodeWithContentDescription("Salvar").performClick()
        compose.runOnIdle { assertEquals("tires-car", saved?.id); assertEquals(45, saved?.repeatDays) }
    }
    @Test fun `empty automotive form routes to centralized settings and has no inline creation`() {
        var destination: String? = null
        compose.setContent { KeevoTheme("dark") { Surface { ExpenseEditor(initialLedger(), null, {}, { _, _ -> }, {}, onManage = { destination = it }, initialKind = EntryKind.FUEL) } } }
        compose.onNodeWithText("Novo veículo").assertDoesNotExist()
        compose.onNodeWithText("Configurações → Veículos", substring = true).performClick()
        compose.runOnIdle { assertEquals("vehicles", destination) }
    }
    @Test fun `CSV importer only selects existing vehicles or routes to settings`() {
        var routed = false
        val document = DrivvoCsv.read("Abastecimentos\nData;Valor total;Litros\n01/11/2026;100;20")
        compose.setContent { KeevoTheme("dark") { Surface { DrivvoImportScreen(initialLedger(), document, false, {}, {}, { routed = true }) } } }
        compose.onNodeWithText("Novo veículo").assertDoesNotExist()
        compose.onNodeWithText("Configurações → Veículos", substring = true).performClick()
        compose.runOnIdle { assertTrue(routed) }
    }
    @Test fun `maintenance form saves two internal procedures as one expense`() {
        val ledger = initialLedger().copy(vehicles = listOf(Vehicle(id = "car", name = "Carro fictício")))
        var saved: Expense? = null
        compose.setContent { KeevoTheme("dark") { Surface { ExpenseEditor(ledger, null, {}, { e, _ -> saved = e }, {}, initialKind = EntryKind.SERVICE) } } }
        compose.onNodeWithText("Adicionar procedimento").performScrollTo().performClick()
        compose.onAllNodesWithText("Valor do procedimento (R$)")[0].performScrollTo().performTextInput("10")
        compose.onNodeWithText("Adicionar procedimento").performScrollTo().performClick()
        compose.onAllNodesWithText("Valor do procedimento (R$)")[1].performScrollTo().performTextInput("25")
        compose.onNodeWithContentDescription("Salvar").performClick()
        compose.runOnIdle { assertEquals(3500L, saved?.amountCents); assertEquals(2, saved?.serviceItems?.size) }
    }
    @Test fun `narrow light vehicle header handles long labels and selects existing vehicle`() {
        val ledger = initialLedger().copy(vehicles = listOf(Vehicle(id = "a", name = "Veículo com identificação longa de teste", model = "Modelo", modelYear = 2020), Vehicle(id = "b", name = "Segundo veículo")), preferences = Preferences(selectedVehicleId = "a"))
        var managed = false
        compose.setContent { KeevoTheme("light") { Surface(modifier = androidx.compose.ui.Modifier.width(280.dp)) { VehicleHeader(ledger, { managed = true }) } } }
        compose.onNodeWithContentDescription("Abrir veículos").performClick()
        compose.onNodeWithText("Segundo veículo").assertDoesNotExist()
        compose.runOnIdle { assertTrue(managed) }
    }
    @Test fun `fuel switch restores partial and full entries and saves only once`() {
        val ledger = initialLedger().copy(vehicles = listOf(Vehicle(id = "car", name = "Veículo teste")))
        val entry = Expense(space = Space.CAR, categoryId = ledger.categories.first { it.name == "Combustível" }.id, amountCents = 10000, paymentId = "cash", vehicleId = "car", fuelLiters = "20", unitPrice = "5", fullTank = true, entryKind = EntryKind.FUEL)
        var count = 0
        var saved: Expense? = null
        compose.setContent { KeevoTheme("light") { ExpenseEditor(ledger, entry, {}, { e, _ -> saved = e; count++ }, {}) } }
        compose.onNodeWithContentDescription("Tanque cheio").assertIsOn().performClick().assertIsOff()
        capture("refueling-light")
        compose.onNodeWithContentDescription("Salvar").performClick()
        compose.onNodeWithContentDescription("Salvar").assertIsNotEnabled()
        compose.runOnIdle { assertEquals(1, count); assertFalse(saved!!.fullTank); assertEquals(entry.id, saved!!.id) }
    }
    @Test fun `invalid header save retains draft and fixed form has no type tabs`() {
        var saved = false
        compose.setContent { KeevoTheme("dark") { ExpenseEditor(initialLedger(), null, {}, { _, _ -> saved = true }, {}, initialKind = EntryKind.FOOD) } }
        compose.onNodeWithText("Abastecimento").assertDoesNotExist()
        compose.onNodeWithText("Valor (R$)").performTextInput("invalid")
        compose.onNodeWithContentDescription("Salvar").performClick()
        compose.onNodeWithText("Valor (R$)").assertTextContains("invalid")
        compose.onNodeWithContentDescription("Salvar").assertIsEnabled()
        compose.runOnIdle { assertFalse(saved) }
    }
    @Test fun `closing modified form asks before discarding`() {
        var closed = false
        compose.setContent { KeevoTheme("dark") { ExpenseEditor(initialLedger(), null, { closed = true }, { _, _ -> }, {}) } }
        compose.onNodeWithText("Valor (R$)").performTextInput("12")
        compose.onNodeWithContentDescription("Voltar").performClick()
        compose.onNodeWithText("Descartar alterações?").assertIsDisplayed()
        compose.onNodeWithText("Continuar editando").performClick()
        compose.onNodeWithText("Valor (R$)").assertTextContains("12")
        compose.runOnIdle { assertFalse(closed) }
    }
    @Test fun `driver and payment share row with full names only in menu`() {
        val ledger = initialLedger().copy(vehicles = listOf(Vehicle(id = "car", name = "Veículo teste")), drivers = listOf(Driver(id = "d", name = "Lia Exemplo")), preferences = Preferences(defaultDriverId = "d"))
        compose.setContent { KeevoTheme("dark") { ExpenseEditor(ledger, null, {}, { _, _ -> }, {}, initialKind = EntryKind.FUEL) } }
        val driver = compose.onNodeWithContentDescription("Motorista: Lia").fetchSemanticsNode().boundsInRoot
        val payment = compose.onNodeWithContentDescription("Pagamento: Dinheiro").fetchSemanticsNode().boundsInRoot
        assertEquals(driver.top, payment.top, 1f)
        compose.onNodeWithContentDescription("Motorista: Lia").performClick()
        compose.onNodeWithText("Lia Exemplo").assertIsDisplayed().performClick()
        assertEquals("Lia Exemplo", compactDriverName(ledger.drivers + Driver(id = "d2", name = "Lia Teste"), "d"))
    }
    @Test fun `partial record stays partial and known station preserves branch`() {
        val base = initialLedger().copy(vehicles = listOf(Vehicle(id = "car", name = "Veículo teste")), merchants = listOf(Merchant(id = "branch", name = "Posto de exemplo", kind = MerchantKind.STATION, address = "Rua fictícia")))
        val entry = Expense(space = Space.CAR, categoryId = base.categories.first { it.name == "Combustível" }.id, amountCents = 10000, paymentId = "cash", vehicleId = "car", fuelLiters = "20", unitPrice = "5", fullTank = false, entryKind = EntryKind.FUEL)
        var saved: Expense? = null
        compose.setContent { KeevoTheme("dark") { ExpenseEditor(base, entry, {}, { e, _ -> saved = e }, {}) } }
        compose.onNodeWithContentDescription("Tanque cheio").assertIsOff()
        compose.onNodeWithContentDescription("Selecionar posto").performScrollTo().performClick()
        compose.onNodeWithText("Posto de exemplo").performClick()
        compose.onNodeWithContentDescription("Salvar").performClick()
        compose.runOnIdle { assertFalse(saved!!.fullTank); assertEquals("branch", saved!!.merchantId); assertEquals("Rua fictícia", saved!!.place) }
    }
    private fun capture(name: String) {
        val target = File("build/keevo-screenshots/$name.png")
        target.parentFile?.mkdirs()
        compose.runOnIdle {
            val global = org.robolectric.util.ReflectionHelpers.callStaticMethod<Any>(Class.forName("android.view.WindowManagerGlobal"), "getInstance")
            val windows = org.robolectric.util.ReflectionHelpers.getField<List<android.view.View>>(global, "mViews")
            val view = windows.lastOrNull { it.visibility == android.view.View.VISIBLE && it.width > 0 } ?: compose.activity.window.decorView
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(android.graphics.Canvas(bitmap))
            target.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
}
