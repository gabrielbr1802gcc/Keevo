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
import app.keevo.attachment.*
import app.keevo.KeevoViewModel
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
        compose.onNodeWithText("Relatórios").assertIsDisplayed()
        compose.onNodeWithText("Análise detalhada e relatórios salvos").performScrollTo().performClick()
        compose.onNodeWithText("Valor gasto").performScrollTo().performClick()
        compose.onNodeWithText("Quantidade de compras").performClick()
        compose.onNodeWithText("1 compra").performScrollTo().assertIsDisplayed()
        capture("reports")
    }
    @Test fun `refueling form derives total and keeps optional details collapsed`() {
        val ledger = initialLedger().copy(vehicles = listOf(Vehicle(id = "car", name = "Carro fictício", fuelIds = setOf("gasoline", "ethanol"))))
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
        val ledger = initialLedger().copy(vehicles = listOf(Vehicle(id = "car", name = "Carro fictício", fuelIds = setOf("gasoline", "ethanol"))))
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
        val ledger = initialLedger().copy(vehicles = listOf(Vehicle(id = "car", name = "Carro fictício", fuelIds = setOf("gasoline", "ethanol"))))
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
        val ledger = initialLedger().copy(vehicles = listOf(Vehicle(id = "car", name = "Carro fictício", fuelIds = setOf("gasoline", "ethanol")))).withTireReminder("car")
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
        val ledger = initialLedger().copy(vehicles = listOf(Vehicle(id = "car", name = "Carro fictício", fuelIds = setOf("gasoline", "ethanol"))))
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
        val ledger = initialLedger().copy(vehicles = listOf(Vehicle(id = "car", name = "Veículo teste", fuelIds = setOf("gasoline", "ethanol"))))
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
        val ledger = initialLedger().copy(vehicles = listOf(Vehicle(id = "car", name = "Veículo teste", fuelIds = setOf("gasoline", "ethanol"))), drivers = listOf(Driver(id = "d", name = "Lia Exemplo")), preferences = Preferences(defaultDriverId = "d"))
        compose.setContent { KeevoTheme("dark") { ExpenseEditor(ledger, null, {}, { _, _ -> }, {}, initialKind = EntryKind.FUEL) } }
        val driver = compose.onNodeWithContentDescription("Motorista: Lia").fetchSemanticsNode().boundsInRoot
        val payment = compose.onNodeWithContentDescription("Pagamento: Não informado").fetchSemanticsNode().boundsInRoot
        assertEquals(driver.top, payment.top, 1f)
        compose.onNodeWithContentDescription("Motorista: Lia").performClick()
        compose.onNodeWithText("Lia Exemplo").assertIsDisplayed().performClick()
        assertEquals("Lia Exemplo", compactDriverName(ledger.drivers + Driver(id = "d2", name = "Lia Teste"), "d"))
    }
    @Test fun `partial record stays partial and known station preserves branch`() {
        val base = initialLedger().copy(vehicles = listOf(Vehicle(id = "car", name = "Veículo teste", fuelIds = setOf("gasoline", "ethanol"))), merchants = listOf(Merchant(id = "branch", name = "Posto de exemplo", kind = MerchantKind.STATION, address = "Rua fictícia")))
        val entry = Expense(space = Space.CAR, categoryId = base.categories.first { it.name == "Combustível" }.id, amountCents = 10000, paymentId = "cash", vehicleId = "car", fuelLiters = "20", unitPrice = "5", fullTank = false, entryKind = EntryKind.FUEL)
        var saved: Expense? = null
        compose.setContent { KeevoTheme("dark") { ExpenseEditor(base, entry, {}, { e, _ -> saved = e }, {}) } }
        compose.onNodeWithContentDescription("Tanque cheio").assertIsOff()
        compose.onNodeWithContentDescription("Selecionar posto").performScrollTo().performClick()
        compose.onNodeWithText("Posto de exemplo").performClick()
        compose.onNodeWithContentDescription("Salvar").performClick()
        compose.runOnIdle { assertFalse(saved!!.fullTank); assertEquals("branch", saved!!.merchantId); assertEquals("Rua fictícia", saved!!.place) }
    }
    @Test fun `vehicle defaults are editable without overwriting manual driver on switch`() {
        val base = initialLedger()
        val category = base.categories.first { it.name == "Combustível" }.id
        val first = Expense(space = Space.CAR, categoryId = category, vehicleId = "a", paymentId = "cash", amountCents = 1000, fuelId = "ethanol", fuelType = "Etanol", fuelLiters = "2", driverId = "ana", merchantId = "m1", occurredAt = "2025-01-01T12:00:00Z", entryKind = EntryKind.FUEL)
        val ledger = base.copy(vehicles = listOf(Vehicle(id = "a", name = "Carro A", fuelIds = setOf("gasoline", "ethanol")), Vehicle(id = "b", name = "Carro B", fuelIds = setOf("diesel"))),
            drivers = listOf(Driver(id = "ana", name = "Ana Teste"), Driver(id = "bia", name = "Bia Teste"), Driver(id = "cris", name = "Cris Teste")),
            merchants = listOf(Merchant(id = "m1", name = "Posto A", kind = MerchantKind.STATION), Merchant(id = "m2", name = "Posto B", kind = MerchantKind.STATION), Merchant(id = "m3", name = "Posto manual", kind = MerchantKind.STATION)),
            expenses = listOf(first, first.copy(id = "second", vehicleId = "b", fuelId = "diesel", fuelType = "Diesel", merchantId = "m2", driverId = "bia")), preferences = base.preferences.copy(selectedVehicleId = "a"))
        compose.setContent { KeevoTheme("dark") { ExpenseEditor(ledger, null, {}, { _, _ -> }, {}, initialKind = EntryKind.FUEL) } }
        compose.onNodeWithContentDescription("Combustível: Etanol").assertIsDisplayed()
        compose.onNodeWithText("Posto A").assertIsDisplayed()
        compose.onNodeWithContentDescription("Motorista: Ana").performClick()
        compose.onNodeWithText("Cris Teste").performClick()
        compose.onNodeWithText("Carro A", substring = true).performClick()
        compose.onNodeWithText("Carro B").performClick()
        compose.onNodeWithContentDescription("Motorista: Cris").assertIsDisplayed()
        compose.onNodeWithText("Posto B").assertIsDisplayed()
        compose.onNodeWithContentDescription("Combustível: Diesel").performClick()
        compose.onNodeWithText("Gasolina · L").assertDoesNotExist()
        compose.onNodeWithText("Diesel · L").performClick()
        compose.onNodeWithContentDescription("Selecionar posto").performClick()
        compose.onNodeWithText("Posto manual").performClick()
        compose.onNodeWithText("Carro B", substring = true).performClick()
        compose.onNodeWithText("Carro A").performClick()
        compose.onNodeWithText("Posto manual").assertIsDisplayed()
        compose.onNodeWithContentDescription("Motorista: Cris").assertIsDisplayed()
    }
    @Test fun `missing payment is not in menu selected payment can be cleared and saved`() {
        val ledger = EntryPayments.ensureMissing(initialLedger())
        var saved: Expense? = null
        compose.setContent { KeevoTheme("dark") { ExpenseEditor(ledger, null, {}, { e, _ -> saved = e }, {}) } }
        compose.onNodeWithText("Valor (R$)").performTextInput("10")
        compose.onNodeWithText("Mais opções", substring = true).performScrollTo().performClick()
        compose.onNodeWithContentDescription("Pagamento: Não informado").performScrollTo().performClick()
        compose.onAllNodesWithText("Não informado").assertCountEquals(1)
        compose.onNodeWithText("Pix").performClick()
        compose.onNodeWithContentDescription("Limpar pagamento").performClick()
        compose.onNodeWithContentDescription("Salvar").performClick()
        compose.runOnIdle { assertEquals(EntryPayments.missingId, saved?.paymentId) }
    }
    @Test fun `historical incompatible fuel and discount stay unchanged on editing`() {
        val base = initialLedger().copy(vehicles = listOf(Vehicle(id = "car", name = "Carro", fuelIds = setOf("gasoline"))))
        val row = Expense(space = Space.CAR, categoryId = base.categories.first { it.name == "Combustível" }.id, vehicleId = "car", paymentId = "cash", amountCents = 10000, fuelId = "ethanol", fuelType = "Etanol", fuelLiters = "20", unitPrice = "5", discountCents = 700, entryKind = EntryKind.FUEL)
        var saved: Expense? = null
        compose.setContent { KeevoTheme("dark") { ExpenseEditor(base, row, {}, { e, _ -> saved = e }, {}) } }
        compose.onNodeWithContentDescription("Combustível: Etanol").assertIsDisplayed()
        compose.onNodeWithText("Mais opções", substring = true).performScrollTo().performClick()
        compose.onNodeWithText("Desconto já incluído no total (R$, opcional)").assertDoesNotExist()
        compose.onNodeWithContentDescription("Salvar").performClick()
        compose.runOnIdle { assertEquals(700L, saved?.discountCents); assertEquals("ethanol", saved?.fuelId) }
    }
    @Test fun `extra fields stay expanded across activity state restoration and historical discount is kept`() {
        val base = initialLedger()
        val row = Expense(space = Space.HOME, categoryId = base.categories.first().id, paymentId = "cash",
            amountCents = 1800, discountCents = 300, entryKind = EntryKind.HOME)
        var saved: Expense? = null
        val restoration = androidx.compose.ui.test.junit4.StateRestorationTester(compose)
        restoration.setContent {
            KeevoTheme("dark") {
                ExpenseEditor(base, row, {}, { expense, _ -> saved = expense }, {},
                    attachmentOptions = { androidx.compose.material3.Text("Adicionar anexo") })
            }
        }
        compose.onNodeWithText("Adicionar anexo").assertDoesNotExist()
        compose.onNodeWithText("Mais opções", substring = true).performScrollTo().performClick()
        compose.onNodeWithText("Observações (opcional)").performScrollTo().performTextInput("Rascunho sintético")
        restoration.emulateSavedInstanceStateRestore()
        compose.onNodeWithText("Mais opções", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Menos opções", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Desconto", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Adicionar anexo").performScrollTo().assertIsDisplayed()
        compose.onAllNodesWithContentDescription("Salvar").assertCountEquals(1)
        compose.onNodeWithContentDescription("Salvar").performClick()
        compose.runOnIdle {
            assertEquals("Rascunho sintético", saved?.note)
            assertEquals(300L, saved?.discountCents)
            assertEquals(1800L, saved?.amountCents)
        }
    }
    @Test fun `report month year total use distinct amounts and preserve scope`() {
        val base = initialLedger(); val month = java.time.YearMonth.now()
        val values = listOf(month.atDay(1) to 1000L, month.minusMonths(1).atDay(1) to 2000L, month.minusYears(1).atDay(1) to 4000L)
        val ledger = base.copy(expenses = values.mapIndexed { i, (date, amount) -> Expense(id = "period-$i", space = Space.HOME, categoryId = base.categories.first().id, amountCents = amount, paymentId = "cash", occurredAt = date.atStartOfDay(java.time.ZoneId.systemDefault()).toOffsetDateTime().toString()) })
        compose.setContent { KeevoTheme("dark") { Surface { ReportsScreen(ledger, {}, {}) } } }
        compose.onAllNodesWithText(Money.format(1000L)).onFirst().assertIsDisplayed()
        compose.onNodeWithText("Ano").performClick()
        val yearSum = values.filter { it.first.year == month.year }.sumOf { it.second }
        compose.onAllNodesWithText(Money.format(yearSum)).onFirst().assertIsDisplayed()
        compose.onNodeWithText("Total", substring = false).performClick()
        compose.onAllNodesWithText(Money.format(7000L)).onFirst().assertIsDisplayed()
        capture("reports-periods")
        compose.onNodeWithText("Filtros").performClick()
        compose.onNodeWithText("Período personalizado", substring = true).performClick()
        compose.onNodeWithText("De").performTextReplacement(month.atDay(1).toString())
        compose.onNodeWithText("Até").performTextReplacement(month.atEndOfMonth().toString())
        compose.onNodeWithText("Aplicar filtros").performScrollTo().performClick()
        compose.onAllNodesWithText(Money.format(1000L)).onFirst().assertIsDisplayed()
    }
    @Test fun `merchant selector searches and returns new station with preserved identity`() {
        var selected: Merchant? = null
        val state = androidx.compose.runtime.mutableStateOf(initialLedger().copy(merchants = listOf(Merchant(id = "known", name = "Posto cadastrado", kind = MerchantKind.STATION))))
        compose.setContent { KeevoTheme("light") { MerchantPicker(state.value, true, false, {}, { selected = it }, { candidate, onSaved -> val (changed, saved) = EntryContext.upsertMerchant(state.value, candidate); state.value = changed; onSaved(saved) }) } }
        compose.onNodeWithContentDescription("Pesquisar postos").performTextInput("inexistente")
        compose.onNodeWithText("Nenhum resultado").assertIsDisplayed()
        compose.onNodeWithContentDescription("Pesquisar postos").performTextClearance()
        compose.onNodeWithText("Posto cadastrado").assertIsDisplayed()
        capture("merchant-picker")
        compose.onNodeWithText("Novo posto").performClick()
        compose.onNodeWithText("Nome").performTextInput("Posto cadastrado")
        compose.onNodeWithText("Salvar estabelecimento").performClick()
        compose.runOnIdle { assertEquals("known", selected?.id); assertEquals(1, state.value.merchants.size) }
    }
    @Test fun `historical missing payment is displayed rather than inferred`() {
        val base = EntryPayments.ensureMissing(initialLedger())
        val ledger = base.copy(expenses = listOf(Expense(space = Space.HOME, categoryId = base.categories.first().id, amountCents = 1500, paymentId = EntryPayments.missingId)))
        compose.setContent { KeevoTheme("dark") { HistoryScreen(ledger, {}, {}, {}, {}) } }
        compose.onNodeWithText("Não informado").assertIsDisplayed()
        compose.onNodeWithText("Dinheiro").assertDoesNotExist()
    }
    @Test fun `attachment card keeps preview pin and unlink actions distinct`() {
        val row = AttachmentRow(newId(), "fixture", "a".repeat(64), "Documento.pdf", "application/pdf", 4020,
            "2026-01-01T00:00:00Z", "fixture", 1)
        val item = androidx.compose.runtime.mutableStateOf(VisibleAttachment(row, false))
        var unlinked = false
        compose.setContent {
            val vm: KeevoViewModel = androidx.lifecycle.viewmodel.compose.viewModel()
            KeevoTheme("dark") {
                Surface(androidx.compose.ui.Modifier.width(310.dp)) {
                    AttachmentCard(vm, item.value, false, AttachmentStatus.IDLE, true, true) { unlinked = true }
                }
            }
        }
        compose.onNodeWithText("Disponível no servidor").assertIsDisplayed()
        compose.onNodeWithText("Visualizar").assertIsEnabled()
        compose.onNodeWithContentDescription("Baixar para uso offline").assertIsDisplayed()
        Downloads.show(row.sha256, Transfer(TransferState.WAITING))
        compose.onNodeWithText("Aguardando conexão para baixar").assertIsDisplayed()
        Downloads.show(row.sha256, Transfer(TransferState.DOWNLOADING, 42))
        compose.onNodeWithText("Baixando · 42%").assertIsDisplayed()
        capture("attachment-progress")
        Downloads.show(row.sha256, Transfer(TransferState.FAILED))
        compose.onNodeWithContentDescription("Tentar baixar novamente").assertIsDisplayed()
        Downloads.show(row.sha256, null)
        item.value = VisibleAttachment(row, true, true)
        compose.onNodeWithText("Cache temporário").assertIsDisplayed()
        item.value = VisibleAttachment(row, true)
        compose.onNodeWithContentDescription("Liberar cópia offline").assertIsDisplayed()
        assertFalse(unlinked)
        compose.onNodeWithContentDescription("Excluir vínculo do anexo").performClick()
        compose.runOnIdle { assertTrue(unlinked) }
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
