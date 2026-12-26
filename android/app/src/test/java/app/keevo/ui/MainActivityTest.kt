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
@Config(sdk = [28], qualifiers = "w411dp-h891dp-420dpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MainActivityTest {
    val compose = createAndroidComposeRule<MainActivity>()
    private val cleanData = object : org.junit.rules.ExternalResource() {
        override fun before() { androidx.test.core.app.ApplicationProvider.getApplicationContext<android.app.Application>().deleteDatabase("keevo.db") }
    }
    @get:Rule val rules: org.junit.rules.TestRule = org.junit.rules.RuleChain.outerRule(cleanData).around(compose)

    @Test fun `backup choices show the scope and privacy warning for each format`() {
        compose.waitUntil(10_000) { compose.onAllNodesWithContentDescription("Ajustes").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription("Ajustes").performClick()
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Dados e privacidade"))
        compose.onNodeWithText("Dados e privacidade").performClick()

        compose.onNodeWithText("Restaurar backup completo").assertIsEnabled()
        compose.onNodeWithText("Exportar backup completo").performClick()
        compose.onNodeWithText("O ZIP inclui o histórico e os anexos. O arquivo não é criptografado.", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Cancelar").performClick()

        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Restaurar JSON financeiro"))
        compose.onNodeWithText("Restaurar JSON financeiro").assertIsEnabled()
        compose.onNodeWithText("Exportar JSON financeiro").performClick()
        compose.onNodeWithText("O JSON inclui seu histórico financeiro, sem os anexos. O arquivo não é criptografado.", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Cancelar").performClick()
    }

    @Test fun `opens persisted context and saves household purchase offline`() {
        compose.waitUntil(10_000) { compose.onAllNodesWithContentDescription("Adicionar lançamento").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription("Alterar entre Carro e Despesas").performClick()
        compose.onAllNodesWithText("Despesas").onLast().performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Seu dia, em contas.").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription("Adicionar lançamento").performClick()
        compose.onNodeWithText("Casa", useUnmergedTree = true).performClick()
        compose.onNodeWithText("Valor (R$)").performTextInput("18,50")
        compose.onNodeWithContentDescription("Selecionar estabelecimento").performScrollTo().performClick()
        compose.onNodeWithText("Novo estabelecimento").performClick()
        compose.onNodeWithText("Nome").performTextInput("Loja de teste")
        compose.onNodeWithText("Salvar estabelecimento").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Loja de teste").fetchSemanticsNodes().isNotEmpty() && compose.onAllNodesWithText("Salvar estabelecimento").fetchSemanticsNodes().isEmpty() }
        compose.onNodeWithContentDescription("Salvar").assertIsEnabled().performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithContentDescription("Salvar").fetchSemanticsNodes().isEmpty() }
        compose.onAllNodesWithText("Loja de teste").onFirst().assertIsDisplayed()
        compose.runOnIdle {
            val view = compose.activity.window.decorView
            val bitmap = android.graphics.Bitmap.createBitmap(view.width, view.height, android.graphics.Bitmap.Config.ARGB_8888)
            view.draw(android.graphics.Canvas(bitmap))
            val file = java.io.File("build/keevo-screenshots/app-history.png")
            file.parentFile?.mkdirs()
            file.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        }
        compose.onNodeWithContentDescription("Pesquisar histórico").performClick()
        compose.onNodeWithText("Pesquisar histórico").performTextInput("inexistente")
        compose.onNodeWithText("Loja de teste").assertDoesNotExist()
        compose.onNodeWithContentDescription("Limpar e fechar pesquisa").performClick()
        compose.onNodeWithText("Loja de teste").assertIsDisplayed()
        compose.onNodeWithText("Ajustes").performClick()
        compose.onNodeWithText("Configurações").assertIsDisplayed()
        compose.onNodeWithContentDescription("Alterar entre Carro e Despesas").assertDoesNotExist()
        compose.onNodeWithContentDescription("Pesquisar histórico").assertDoesNotExist()
        compose.runOnIdle {
            val view = compose.activity.window.decorView
            val bitmap = android.graphics.Bitmap.createBitmap(view.width, view.height, android.graphics.Bitmap.Config.ARGB_8888)
            view.draw(android.graphics.Canvas(bitmap))
            val file = java.io.File("build/keevo-screenshots/settings.png"); file.parentFile?.mkdirs()
            file.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        }
        compose.onNodeWithText("Preferências gerais").performClick()
        compose.onNodeWithContentDescription("Voltar").performClick()
        compose.onNodeWithText("Configurações").assertIsDisplayed()
        compose.onNodeWithText("Motivos").assertDoesNotExist()
        compose.onNodeWithText("Postos").performClick()
        compose.onNodeWithText("Loja de teste").assertDoesNotExist()
        compose.onNodeWithContentDescription("Voltar").performClick()
        compose.onNodeWithText("Locais e estabelecimentos").performClick()
        compose.onNodeWithText("Mais utilizados").assertIsDisplayed()
        compose.onNodeWithText("Contas da casa").assertIsDisplayed()
        compose.onAllNodesWithText("Loja de teste").onFirst().assertIsDisplayed()
    }
}
