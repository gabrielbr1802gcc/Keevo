package app.keevo.ui

import androidx.activity.ComponentActivity
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import app.keevo.core.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.YearMonth

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "w411dp-h891dp-420dpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class Ux033Test {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    @Test fun `visual color selection persists existing payment identity and selected ARGB`() {
        val original = PaymentMethod(id = "existing-payment", name = "Pagamento teste", type = PaymentType.PIX, color = 0xFF123456)
        var saved: PaymentMethod? = null
        compose.setContent { KeevoTheme("dark") { Surface(Modifier.fillMaxSize()) { PaymentEditor(original, {}) { saved = it } } } }
        compose.onNodeWithText("Cor hexadecimal").assertDoesNotExist()
        compose.onNodeWithText("Escolher cor").performClick()
        compose.onNodeWithContentDescription("Cor sugerida 2").performScrollTo().performClick()
        capture("033-color-picker")
        compose.onNodeWithText("Confirmar cor").performClick()
        compose.onNodeWithContentDescription("Salvar").performClick()
        compose.runOnIdle {
            assertEquals(original.id, saved?.id); assertEquals(0xFF6ED7B5L, saved?.color)
            val base = initialLedger().copy(payments = listOf(saved!!))
            assertEquals(saved, Backups.decode(Backups.encode(base)).payments.single())
        }
    }
    @Test fun `canceling color selection preserves original color exactly`() {
        val original = PaymentMethod(id = "existing", name = "Pix teste", type = PaymentType.PIX, color = 0xFF123457)
        var saved: PaymentMethod? = null
        compose.setContent { KeevoTheme("light") { Surface(Modifier.fillMaxSize()) { PaymentEditor(original, {}) { saved = it } } } }
        compose.onNodeWithText("Escolher cor").performClick()
        compose.onNodeWithContentDescription("Cor sugerida 1").performScrollTo().performClick()
        compose.onNodeWithText("Cancelar").performClick()
        compose.onNodeWithContentDescription("Salvar").performClick()
        compose.runOnIdle { assertEquals(original.color, saved?.color) }
    }
    @Test fun `merchant editing hides technical coordinates and preserves stored point and address`() {
        val original = Merchant(id = "place", name = "Local sintético", address = "Endereço de teste", latitude = 2.0, longitude = 3.0)
        var saved: Merchant? = null
        compose.setContent { KeevoTheme("light") { MerchantEditor(original, MerchantKind.GENERAL, {}, embedded = true) { saved = it } } }
        compose.onNodeWithText("Latitude").assertDoesNotExist(); compose.onNodeWithText("Longitude").assertDoesNotExist()
        compose.onNodeWithText("Localização salva").assertIsDisplayed()
        compose.onNodeWithText("Salvar estabelecimento").performClick()
        compose.runOnIdle { assertEquals(original.latitude, saved?.latitude); assertEquals(original.longitude, saved?.longitude); assertEquals(original.address, saved?.address) }
    }
    @Test fun `report contexts and year details do not write history filters`() {
        val month = YearMonth.now()
        val base = initialLedger().copy(vehicles = listOf(Vehicle(id = "car", name = "Carro sintético")), preferences = Preferences(selectedVehicleId = "car"))
        val home = Expense(space = Space.HOME, categoryId = base.categories.first().id, amountCents = 1200, paymentId = "cash", occurredAt = month.atDay(12).toString() + "T12:00:00Z")
        val car = home.copy(id = "car-expense", space = Space.CAR, vehicleId = "car", categoryId = base.categories.first { it.space == Space.CAR }.id, amountCents = 2300)
        val ledger = base.copy(expenses = listOf(home, car))
        var writes = 0
        compose.setContent { KeevoTheme("dark") { Surface { ReportsScreen(ledger, {}, { writes++ }) } } }
        compose.onNodeWithText("Juntos", substring = false).performClick()
        compose.onAllNodesWithText(Money.format(3500L)).onFirst().assertIsDisplayed()
        compose.onNodeWithText("Ano", substring = false).performClick()
        compose.onNodeWithText("Despesas por mês").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText(listOf("jan", "fev", "mar", "abr", "mai", "jun", "jul", "ago", "set", "out", "nov", "dez")[month.monthValue - 1], substring = false).performScrollTo().performClick()
        compose.onNodeWithText("Detalhes de " + listOf("jan", "fev", "mar", "abr", "mai", "jun", "jul", "ago", "set", "out", "nov", "dez")[month.monthValue - 1]).performScrollTo().assertIsDisplayed()
        compose.runOnIdle { assertEquals(0, writes); assertEquals(Filters(), ledger.filters) }
        capture("033-reports-dark")
    }
    @Test fun `charts fit narrow viewport with enlarged font and hide all monetary labels`() {
        val base = initialLedger()
        val row = Expense(space = Space.HOME, categoryId = base.categories.first().id, amountCents = 12345, paymentId = "cash", occurredAt = "2024-01-12T12:00:00Z")
        val ledger = base.copy(expenses = listOf(row), preferences = Preferences(hideAmounts = true))
        compose.setContent { CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1.7f)) { KeevoTheme("light") { Surface(Modifier.width(320.dp)) { ExpenseColumns(ledger, SpendingReports.year(ledger.expenses, 2024), true, "Despesas por mês") } } } }
        compose.onNodeWithText("jan", substring = false).assertIsDisplayed()
        compose.onNodeWithText("dez", substring = false).assertIsDisplayed()
        compose.onNodeWithText(Money.format(12345L)).assertDoesNotExist()
        compose.onNode(hasContentDescription(Money.format(12345L), substring = true)).assertDoesNotExist()
        capture("033-columns-light-large")
    }
    @Test fun `merchant can be saved when location permission is denied`() = merchantWithoutPoint(PositionResult.Denied)
    @Test fun `merchant can be saved when location is unavailable`() = merchantWithoutPoint(PositionResult.Unavailable)
    private fun merchantWithoutPoint(result: PositionResult) {
        var saved: Merchant? = null
        compose.setContent { CompositionLocalProvider(LocalPositionAccess provides PositionAccess { result }) { KeevoTheme("light") { Surface { MerchantEditor(null, MerchantKind.GENERAL, {}, embedded = true) { saved = it } } } } }
        compose.onNodeWithText("Nome").performTextInput("Estabelecimento sintético")
        compose.onNodeWithText("Endereço (opcional)").performTextInput("Endereço de teste")
        compose.onNodeWithContentDescription("Usar localização atual").performClick()
        compose.onNodeWithText("Salvar estabelecimento").assertIsEnabled().performClick()
        compose.runOnIdle { assertNotNull(saved); assertNull(saved?.latitude); assertNull(saved?.longitude); assertEquals("Endereço de teste", saved?.address) }
    }
    private fun capture(name: String) {
        compose.runOnIdle {
            val global = org.robolectric.util.ReflectionHelpers.callStaticMethod<Any>(Class.forName("android.view.WindowManagerGlobal"), "getInstance")
            val views = org.robolectric.util.ReflectionHelpers.getField<List<android.view.View>>(global, "mViews")
            val view = views.lastOrNull { it.visibility == android.view.View.VISIBLE && it.width > 0 } ?: compose.activity.window.decorView
            val bitmap = android.graphics.Bitmap.createBitmap(view.width, view.height, android.graphics.Bitmap.Config.ARGB_8888)
            view.draw(android.graphics.Canvas(bitmap))
            val file = java.io.File("build/keevo-screenshots/$name.png"); file.parentFile?.mkdirs()
            file.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
}
