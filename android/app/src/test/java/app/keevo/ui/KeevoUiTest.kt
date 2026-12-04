package app.keevo.ui

import androidx.compose.material3.Surface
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
    private fun capture(name: String) {
        val target = File("build/keevo-screenshots/$name.png")
        target.parentFile?.mkdirs()
        compose.runOnIdle {
            val view = compose.activity.window.decorView
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(android.graphics.Canvas(bitmap))
            target.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
}
