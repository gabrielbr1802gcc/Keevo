package app.keevo.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import app.keevo.core.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "w411dp-h891dp-420dpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class Post032UxTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    @Test fun `other expense is direct keeps description reason and independent note`() {
        val base = initialLedger().copy(reasons = listOf(Reason(id = "legacy", name = "Histórico")))
        val existing = Expense(space = Space.HOME, categoryId = base.categories.first { it.group == "Outras" }.id, entryKind = EntryKind.OTHER, amountCents = 1200, paymentId = "cash", description = "Material exemplo", note = "Nota histórica separada", reasonId = "legacy")
        var saved: Expense? = null
        compose.setContent { KeevoTheme("dark") { ExpenseEditor(base, existing, {}, { e, _ -> saved = e }, {}) } }
        compose.onNodeWithContentDescription("Qual despesa?").assertTextContains("Material exemplo").performTextReplacement("Presente exemplo")
        compose.onNodeWithText("Mais opções", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Motivo (opcional)").assertDoesNotExist()
        compose.onNodeWithText("Local / endereço (opcional)").assertDoesNotExist()
        compose.onNodeWithText("Valor (R$)").performTextReplacement("15,50")
        compose.onNodeWithContentDescription("Pagamento: Dinheiro").performClick()
        compose.onNodeWithText("Pix").performClick()
        val value = compose.onNodeWithText("Valor (R$)").fetchSemanticsNode().boundsInRoot
        val payment = compose.onNodeWithContentDescription("Pagamento: Pix").fetchSemanticsNode().boundsInRoot
        assertTrue(payment.left >= value.right)
        compose.onNodeWithContentDescription("Salvar").performClick()
        compose.runOnIdle {
            assertEquals("Presente exemplo", saved?.description); assertEquals("legacy", saved?.reasonId)
            assertEquals("Nota histórica separada", saved?.note); assertEquals(1550L, saved?.amountCents); assertEquals("pix", saved?.paymentId)
            assertEquals(saved, Backups.decode(Backups.encode(base.copy(expenses = listOf(saved!!)))).expenses.single())
        }
        capture("other-direct")
    }
    @Config(sdk = [28], qualifiers = "w320dp-h720dp-420dpi")
    @Test fun `large font stacks amount and payment without duplicate selectors`() {
        compose.setContent { CompositionLocalProvider(LocalDensity provides Density(2.625f, 1.6f)) { KeevoTheme("light") { ExpenseEditor(initialLedger(), null, {}, { _, _ -> }, {}, initialKind = EntryKind.OTHER) } } }
        val value = compose.onNodeWithText("Valor (R$)").fetchSemanticsNode().boundsInRoot
        val payment = compose.onNodeWithContentDescription("Pagamento: Não informado").fetchSemanticsNode().boundsInRoot
        assertTrue(payment.top >= value.bottom)
        compose.onAllNodesWithContentDescription("Pagamento: Não informado").assertCountEquals(1)
        capture("other-large")
    }
    @Test fun `contextual food selector excludes stations and workshops`() {
        val ledger = initialLedger().copy(merchants = listOf(Merchant(id = "gas", name = "Posto sintético", kind = MerchantKind.STATION), Merchant(id = "shop", name = "Oficina sintética", kind = MerchantKind.WORKSHOP), Merchant(id = "food", name = "Mercado sintético", sectors = setOf(EntryKind.FOOD))))
        compose.setContent { KeevoTheme("dark") { MerchantPicker(ledger, false, false, {}, {}, { _, _ -> }, sector = EntryKind.FOOD) } }
        compose.onNodeWithText("Mercado sintético").assertIsDisplayed()
        compose.onNodeWithText("Posto sintético").assertDoesNotExist()
        compose.onNodeWithText("Oficina sintética").assertDoesNotExist()
        capture("food-picker")
    }
    @Test fun `captured position belongs to expense not permanent merchant`() = positionCase(PositionResult.Captured(2.0, 3.0), null)
    @Test fun `permission denial leaves saving available`() = positionCase(PositionResult.Denied, "Localização não autorizada. Você pode salvar sem ela.")
    @Test fun `unavailable position leaves saving available`() = positionCase(PositionResult.Unavailable, "Localização indisponível. Você pode salvar sem ela.")
    private fun positionCase(result: PositionResult, message: String?) {
        val merchant = Merchant(id = "place", name = "Local exemplo", address = "Endereço sintético", latitude = 0.0, longitude = 1.0, sectors = setOf(EntryKind.OTHER))
        val base = initialLedger().copy(merchants = listOf(merchant))
        val existing = Expense(space = Space.HOME, categoryId = base.categories.first { it.group == "Outras" }.id, entryKind = EntryKind.OTHER, amountCents = 1200, paymentId = "cash", merchantId = merchant.id, place = merchant.address)
        var saved: Expense? = null
        var permanentWrites = 0
        compose.setContent { CompositionLocalProvider(LocalPositionAccess provides PositionAccess { result }) { KeevoTheme("dark") { ExpenseEditor(base, existing, {}, { e, _ -> saved = e }, {}, onMerchant = { _, _ -> permanentWrites++ }) } } }
        compose.onNodeWithContentDescription("Usar localização atual").performClick()
        if (message != null) compose.onNodeWithText(message).assertIsDisplayed()
        else compose.onNodeWithContentDescription("Gerenciar localização").assertIsDisplayed()
        compose.onNodeWithContentDescription("Salvar").assertIsEnabled().performClick()
        compose.runOnIdle {
            assertNotNull(saved); assertEquals(merchant.id, saved?.merchantId); assertEquals(merchant.address, saved?.place)
            assertEquals(if (result is PositionResult.Captured) 2.0 else null, saved?.latitude)
            assertEquals(merchant, base.merchants.single()); assertEquals(0, permanentWrites)
        }
    }
    @Test fun `charts hide monetary labels and reuse yearly monthly totals`() {
        val base = initialLedger()
        val one = Expense(space = Space.HOME, categoryId = base.categories.first().id, amountCents = 1100, paymentId = "cash", occurredAt = "2024-01-10T12:00:00Z")
        val ledger = base.copy(expenses = listOf(one, one.copy(id = "two", occurredAt = "2024-02-10T12:00:00Z", amountCents = 2300)), preferences = base.preferences.copy(hideAmounts = true))
        compose.setContent { KeevoTheme("dark") { Surface { ReportsScreen(ledger, {}, {}) } } }
        compose.onNodeWithText("Total", substring = false).performClick()
        compose.onNodeWithText("Despesas por mês").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText(Money.format(1100L)).assertDoesNotExist()
        compose.onNodeWithText(Money.format(2300L)).assertDoesNotExist()
        capture("charts-hidden")
    }
    @Test fun `other expense description is visible in history`() {
        val base = initialLedger()
        val row = Expense(space = Space.HOME, categoryId = base.categories.first { it.group == "Outras" }.id, entryKind = EntryKind.OTHER, amountCents = 2500, paymentId = "cash", description = "Acessório de exemplo")
        compose.setContent { KeevoTheme("dark") { Surface { HistoryScreen(base.copy(expenses = listOf(row)), {}, {}, {}, {}) } } }
        compose.onNodeWithText("Acessório de exemplo").performScrollTo().assertIsDisplayed()
    }
    @Test fun `merchant registration captures its own optional point explicitly`() {
        var saved: Merchant? = null
        compose.setContent { CompositionLocalProvider(LocalPositionAccess provides PositionAccess { PositionResult.Captured(2.0, 3.0) }) { KeevoTheme("light") { Surface { MerchantEditor(null, MerchantKind.GENERAL, {}, embedded = true, initialSectors = setOf(EntryKind.OTHER)) { saved = it } } } } }
        compose.onNodeWithText("Nome").performTextInput("Local de exemplo")
        compose.onNodeWithText("Endereço (opcional)").performTextInput("Endereço sintético")
        compose.onNodeWithContentDescription("Usar localização atual").performClick()
        compose.onNodeWithContentDescription("Gerenciar localização").assertIsDisplayed()
        compose.onNodeWithText("Salvar estabelecimento").performClick()
        compose.runOnIdle {
            assertEquals("Endereço sintético", saved?.address); assertEquals(2.0, saved?.latitude!!, 0.0)
            assertEquals(setOf(EntryKind.OTHER), saved?.sectors)
            val ledger = EntryContext.upsertMerchant(initialLedger(), saved!!).first
            assertTrue(ledger.expenses.isEmpty()); assertEquals(saved, Backups.decode(Backups.encode(ledger)).merchants.single())
        }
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
