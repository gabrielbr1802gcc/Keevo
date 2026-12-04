package app.keevo.ui

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import app.keevo.MainActivity
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "w320dp-h720dp-420dpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ActiveVehicleActivityTest {
    val compose = createAndroidComposeRule<MainActivity>()
    private val cleanData = object : org.junit.rules.ExternalResource() {
        override fun before() { androidx.test.core.app.ApplicationProvider.getApplicationContext<android.app.Application>().deleteDatabase("keevo.db") }
    }
    @get:Rule val rules: org.junit.rules.TestRule = org.junit.rules.RuleChain.outerRule(cleanData).around(compose)
    @Test fun `active vehicle survives restart and scopes history`() {
        compose.waitUntil(10000) { compose.onAllNodesWithText("Seu dia, em contas.").fetchSemanticsNodes().isNotEmpty() }
        lateinit var vm: app.keevo.KeevoViewModel
        compose.runOnIdle { vm = androidx.lifecycle.ViewModelProvider(compose.activity)[app.keevo.KeevoViewModel::class.java] }
        compose.runOnIdle { vm.update { original ->
            val a = app.keevo.core.Vehicle(id = "a", name = "Primeiro carro")
            val b = app.keevo.core.Vehicle(id = "b", name = "Segundo carro")
            val category = original.categories.first { it.space == app.keevo.core.Space.CAR }.id
            val one = app.keevo.core.Expense(space = app.keevo.core.Space.CAR, categoryId = category, amountCents = 1000, paymentId = "cash", vehicleId = "a", note = "A")
            val two = one.copy(id = "expense-b", vehicleId = "b", amountCents = 2000)
            app.keevo.core.Automotive.selectVehicle(original.copy(vehicles = listOf(a, b), expenses = listOf(one, two), filters = app.keevo.core.Filters(space = app.keevo.core.Space.CAR)), "a")
        } }
        compose.waitUntil(10000) { compose.onAllNodesWithContentDescription("Abrir veículos").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription("Abrir veículos").performClick()
        compose.onNodeWithText("Veículos").assertIsDisplayed()
        compose.onNodeWithContentDescription("Ativar veículo Segundo carro").performClick()
        compose.waitUntil(10000) { compose.onAllNodesWithText("Segundo carro · ativo").fetchSemanticsNodes().isNotEmpty() && vm.ledger.value?.preferences?.selectedVehicleId == "b" }
        compose.onNodeWithContentDescription("Voltar").performClick()
        compose.waitUntil(10000) { compose.onAllNodesWithText("Segundo carro").fetchSemanticsNodes().isNotEmpty() && vm.ledger.value?.preferences?.selectedVehicleId == "b" }
        compose.activityRule.scenario.recreate()
        compose.waitUntil(10000) { compose.onAllNodesWithText("Segundo carro").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Segundo carro").assertIsDisplayed()
        val headerBounds = compose.onNodeWithText("Segundo carro").fetchSemanticsNode().boundsInRoot
        val contextBounds = compose.onNodeWithText("Carro", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        org.junit.Assert.assertTrue("Cabeçalho não deve sobrepor contexto", headerBounds.right <= contextBounds.left)
        compose.mainClock.advanceTimeBy(250)
        compose.runOnIdle {
            val view = compose.activity.window.decorView
            val bitmap = android.graphics.Bitmap.createBitmap(view.width, view.height, android.graphics.Bitmap.Config.ARGB_8888)
            view.draw(android.graphics.Canvas(bitmap))
            val file = java.io.File("build/keevo-screenshots/automotive-narrow.png"); file.parentFile?.mkdirs()
            file.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
}
