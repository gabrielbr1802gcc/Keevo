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
        compose.onNodeWithText("Salvar lançamento").performScrollTo().performClick()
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
        compose.onNodeWithText("Sim, completo").performScrollTo().performClick()
        capture("refueling")
        compose.onNodeWithText("Salvar lançamento").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(11980L, saved?.amountCents); assertEquals("20", saved?.fuelLiters); assertEquals(EntryKind.FUEL, saved?.entryKind); assertTrue(saved?.fullTank == true) }
    }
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
        compose.onNodeWithText("Não, parcial").performScrollTo().performClick()
        compose.onNodeWithText("Salvar lançamento").performScrollTo().performClick()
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
        compose.onNodeWithText("Salvar lembrete").performScrollTo().performClick()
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
        compose.onNodeWithText("Salvar lançamento").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(3500L, saved?.amountCents); assertEquals(2, saved?.serviceItems?.size) }
    }
    @Test fun `narrow light vehicle header handles long labels and selects existing vehicle`() {
        val ledger = initialLedger().copy(vehicles = listOf(Vehicle(id = "a", name = "Veículo com identificação longa de teste", model = "Modelo", modelYear = 2020), Vehicle(id = "b", name = "Segundo veículo")), preferences = Preferences(selectedVehicleId = "a"))
        var selected: String? = null
        compose.setContent { KeevoTheme("light") { Surface(modifier = androidx.compose.ui.Modifier.width(280.dp)) { VehicleHeader(ledger, { selected = it }, {}) } } }
        compose.onNodeWithContentDescription("Selecionar veículo").performClick()
        compose.onNodeWithText("Segundo veículo").performClick()
        compose.runOnIdle { assertEquals("b", selected) }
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
