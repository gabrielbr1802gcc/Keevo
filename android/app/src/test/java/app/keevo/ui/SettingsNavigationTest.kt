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
class SettingsNavigationTest {
    private val compose = createAndroidComposeRule<MainActivity>()
    private val clean = object : org.junit.rules.ExternalResource() {
        override fun before() {
            val application = ApplicationProvider.getApplicationContext<Application>()
            application.deleteDatabase("keevo.db")
            application.deleteSharedPreferences("sync_ui")
            application.deleteSharedPreferences("attachment_settings")
        }
    }
    @get:Rule val rules: org.junit.rules.TestRule = org.junit.rules.RuleChain.outerRule(clean).around(compose)

    @Test fun `sync diagnosis is opt in and remembered when returning to settings`() {
        val diagnosis = hasText("Diagnóstico da sincronização")
        val menu = compose.onNodeWithContentDescription("Opções de sincronização")
        val toggle = compose.onNodeWithText("Exibir diagnóstico")
        val list = compose.onNode(hasScrollToIndexAction())
        fun openSync() {
            list.performScrollToNode(hasText("Sincronização privada"))
            compose.onNodeWithText("Sincronização privada").performClick()
        }

        compose.waitUntil(10000) { compose.onAllNodesWithContentDescription("Ajustes").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription("Ajustes").performClick()
        menu.assertDoesNotExist()
        openSync()
        compose.onNodeWithText("Endereço HTTPS").assertIsDisplayed()
        val attachmentDownloads = hasText("Baixar anexos automaticamente no Wi-Fi")
        list.performScrollToNode(attachmentDownloads)
        compose.onNode(attachmentDownloads).assertIsDisplayed()
        menu.performClick()
        toggle.assertIsOff().performClick()
        list.performScrollToNode(diagnosis)
        compose.onNode(diagnosis).assertIsDisplayed()
        compose.onNodeWithContentDescription("Voltar").performClick()
        openSync()
        compose.onNodeWithText("Endereço HTTPS").assertIsDisplayed()
        compose.activityRule.scenario.recreate()
        compose.waitUntil(10000) { compose.onAllNodesWithContentDescription("Opções de sincronização").fetchSemanticsNodes().isNotEmpty() }
        menu.performClick()
        toggle.assertIsOn().performClick()
        compose.onNode(diagnosis).assertDoesNotExist()
        menu.performClick()
        toggle.assertIsOff()
    }

    @Test fun `attachment preferences remain local and profile import is available before pairing`() {
        compose.waitUntil(10000) { compose.onAllNodesWithContentDescription("Ajustes").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription("Ajustes").performClick()
        val list = compose.onNode(hasScrollToIndexAction())
        list.performScrollToNode(hasText("Anexos"))
        compose.onNodeWithText("Anexos").performClick()
        compose.onNodeWithText("Manter arquivos visualizados offline").assertIsDisplayed()
        val keep = compose.onAllNodes(isToggleable())[1]
        keep.assertIsOff().performClick()
        keep.assertIsOn()
        compose.waitUntil(10000) {
            compose.onAllNodesWithText("Limpar cache temporário", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("Limpar cache temporário", substring = true).assertIsNotEnabled()
        compose.onNodeWithContentDescription("Voltar").performClick()
        list.performScrollToNode(hasText("Sincronização privada"))
        compose.onNodeWithText("Sincronização privada").performClick()
        list.performScrollToNode(hasText("Importar perfil de conexão"))
        compose.onNodeWithText("Importar perfil de conexão").assertIsEnabled()
        compose.onNodeWithText("Exportar perfil de conexão").assertDoesNotExist()
    }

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
