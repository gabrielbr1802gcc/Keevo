package app.keevo.ui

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
class SettingsNavigationTest {
    private val compose = createAndroidComposeRule<MainActivity>()
    private val clean = object : org.junit.rules.ExternalResource() {
        override fun before() { androidx.test.core.app.ApplicationProvider.getApplicationContext<android.app.Application>().deleteDatabase("keevo.db") }
    }
    @get:Rule val rules: org.junit.rules.TestRule = org.junit.rules.RuleChain.outerRule(clean).around(compose)
    @Test fun `settings replaces main chrome and returns to previous report state`() {
        compose.waitUntil(10000) { compose.onAllNodesWithContentDescription("Relatórios").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription("Relatórios").performClick()
        compose.onNodeWithText("Ano", substring = false).performClick()
        compose.onNodeWithContentDescription("Ajustes").performClick()
        compose.onNodeWithText("Configurações").assertIsDisplayed()
        compose.onNodeWithContentDescription("Adicionar lançamento").assertDoesNotExist()
        compose.onNodeWithContentDescription("Relatórios").assertDoesNotExist()
        compose.runOnIdle {
            val view = compose.activity.window.decorView
            val bitmap = android.graphics.Bitmap.createBitmap(view.width, view.height, android.graphics.Bitmap.Config.ARGB_8888)
            view.draw(android.graphics.Canvas(bitmap))
            val file = java.io.File("build/keevo-screenshots/033-settings-narrow.png"); file.parentFile?.mkdirs()
            file.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        }
        compose.onNodeWithText("Preferências gerais").performClick()
        compose.onNodeWithText("Tema", substring = false).assertIsDisplayed()
        compose.onNodeWithContentDescription("Voltar").performClick()
        compose.onNodeWithText("Configurações").assertIsDisplayed()
        compose.onNodeWithContentDescription("Voltar").performClick()
        compose.onNodeWithText("Ano", substring = false).assertIsSelected()
        compose.onNodeWithContentDescription("Adicionar lançamento").assertIsDisplayed()
    }
}
