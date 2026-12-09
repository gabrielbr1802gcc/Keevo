package app.keevo.core

import org.junit.Assert.*
import org.junit.Test
import java.time.ZoneId

class LedgerTest {
    private fun expense(id: String = newId(), value: Long = 12345, date: String = "2026-12-04T10:00:00-03:00", merchant: String? = null) = Expense(id = id, space = Space.HOME, categoryId = initialLedger().categories.first().id, amountCents = value, occurredAt = date, paymentId = "pix", merchantId = merchant)
    private inline fun rejects(block: () -> Unit) { assertTrue("Esperava rejeição da entrada inválida", runCatching(block).isFailure) }
    @Test fun `money parses exact cents`() { assertEquals(10L, Money.parse("0,10")); assertEquals(12345L, Money.parse("123.45")); assertEquals("123,45", Money.input(12345)) }
    @Test fun `ambiguous amounts are rejected`() { listOf("1.000,00", "1,234", "0", "-1", "NaN", "Infinity", "1e3", "").forEach { rejects { Money.parse(it) } } }
    @Test fun `money additions stay exact`() { assertEquals(30L, Money.sum(listOf(expense(value = 10), expense(value = 20)))) }
    @Test fun `sum refuses integer overflow`() { rejects { Money.sum(listOf(expense(value = Long.MAX_VALUE), expense(value = 1))) } }
    @Test fun `complete backup preserves all relationships and preferences`() {
        val base = initialLedger()
        val merchant = Merchant(name = "Mercado fictício")
        val vehicle = Vehicle(name = "Carro de teste")
        val card = PaymentMethod(type = PaymentType.CARD, name = "Cartão de teste", lastFour = "1234")
        val home = expense(merchant = merchant.id).copy(paymentId = card.id, latitude = -1.0, longitude = -2.0, note = "Exemplo fictício")
        val car = Expense(space = Space.CAR, categoryId = base.categories.first { it.space == Space.CAR }.id, amountCents = 20000, paymentId = "cash", vehicleId = vehicle.id, fuelLiters = "40.123", odometer = "1000.5", fullTank = true)
        val source = base.copy(merchants = listOf(merchant), vehicles = listOf(vehicle), payments = base.payments + card, expenses = listOf(home, car), preferences = Preferences(theme = "light", hideAmounts = true), presets = listOf(ReportPreset(name = "Meus locais", filters = Filters(space = null), grouping = "merchant")))
        assertEquals(source, Backups.decode(Backups.encode(source)))
    }
    @Test fun `future backup and malformed file rejected`() {
        val json = Backups.encode(initialLedger())
        rejects { Backups.decode(json.replace("\"schemaVersion\": 4", "\"schemaVersion\": 999")) }
        rejects { Backups.decode("{bad json}") }
        rejects { Backups.decode(json.replace("keevo-backup", "other")) }
    }
    @Test fun `duplicate expense ids rejected`() { val e = expense(); rejects { Backups.validate(initialLedger().copy(expenses = listOf(e, e))) } }
    @Test fun `orphan references rejected`() { rejects { Backups.validate(initialLedger().copy(expenses = listOf(expense().copy(paymentId = "unknown")))) }; rejects { Backups.validate(initialLedger().copy(expenses = listOf(expense(merchant = "unknown")))) } }
    @Test fun `home cannot use vehicle or car category`() {
        val base = initialLedger()
        rejects { Backups.validate(base.copy(expenses = listOf(expense().copy(categoryId = base.categories.first { it.space == Space.CAR }.id)))) }
        rejects { Backups.validate(base.copy(expenses = listOf(expense().copy(vehicleId = "unknown")))) }
    }
    @Test fun `invalid coordinates and partial positions rejected`() {
        listOf(expense().copy(latitude = 91.0, longitude = 0.0), expense().copy(latitude = 0.0), expense().copy(latitude = 0.0, longitude = Double.NaN)).forEach { e -> rejects { Backups.validate(initialLedger().copy(expenses = listOf(e))) } }
    }
    @Test fun `card accepts only four digits`() {
        listOf("", "123", "12345", "1234567890123456", "abcd").forEach { digits -> rejects { Backups.validate(initialLedger().copy(payments = listOf(PaymentMethod(type = PaymentType.CARD, name = "Teste", lastFour = digits)))) } }
    }
    @Test fun `card payment does not create second expense`() {
        val card = PaymentMethod(type = PaymentType.CARD, name = "Teste", lastFour = "4321")
        val ledger = initialLedger().copy(payments = listOf(card), expenses = listOf(expense().copy(paymentId = card.id)))
        assertEquals(12345L, Money.sum(Reports.select(ledger, Filters())))
    }
    @Test fun `period includes last day and excludes following midnight`() {
        val ledger = initialLedger().copy(expenses = listOf(expense(date = "2026-11-30T23:59:59-03:00"), expense(date = "2026-12-01T00:00:00-03:00"), expense(date = "2026-12-31T23:59:59-03:00"), expense(date = "2027-01-01T00:00:00-03:00")))
        val selected = Reports.select(ledger, Filters(from = "2026-12-01", until = "2026-12-31"), ZoneId.of("America/Sao_Paulo"))
        assertEquals(2, selected.size)
    }
    @Test fun `occurrence time rather than creation time drives reports`() {
        val e = expense(date = "2026-11-01T10:00:00-03:00").copy(createdAt = "2026-12-04T12:00:00-03:00")
        val ledger = initialLedger().copy(expenses = listOf(e))
        assertTrue(Reports.select(ledger, Filters(from = "2026-12-01"), ZoneId.of("America/Sao_Paulo")).isEmpty())
    }
    @Test fun `home and car stay isolated until combined explicitly`() {
        val base = initialLedger()
        val car = expense().copy(space = Space.CAR, categoryId = base.categories.first { it.space == Space.CAR }.id, amountCents = 500)
        val ledger = base.copy(expenses = listOf(expense(value = 100), car))
        assertEquals(100L, Money.sum(Reports.select(ledger, Filters())))
        assertEquals(600L, Money.sum(Reports.select(ledger, Filters(space = null))))
    }
    @Test fun `frequency and amount answer different questions`() {
        val a = Merchant(id = "a", name = "Loja A"); val b = Merchant(id = "b", name = "Loja B")
        val ledger = initialLedger().copy(merchants = listOf(a, b), expenses = listOf(expense(value = 100, merchant = "a"), expense(value = 100, merchant = "a"), expense(value = 1000, merchant = "b")))
        assertEquals("Loja B", Reports.group(ledger, ledger.expenses, "merchant", false).first().first)
        assertEquals("Loja A", Reports.group(ledger, ledger.expenses, "merchant", true).first().first)
    }
    @Test fun `missing merchant remains counted and filterable`() {
        val ledger = initialLedger().copy(expenses = listOf(expense(value = 100)))
        val selected = Reports.select(ledger, Filters(merchantIds = setOf("none")))
        assertEquals(100L, Reports.group(ledger, selected, "merchant", false).sumOf { it.second })
        assertEquals("Sem estabelecimento", Reports.group(ledger, selected, "merchant", false).first().first)
    }
    @Test fun `category payment and merchant filters intersect`() {
        val ledger = initialLedger().copy(merchants = listOf(Merchant(id = "a", name = "Loja")), expenses = listOf(expense(value = 100, merchant = "a"), expense(value = 200, merchant = "a").copy(paymentId = "cash"), expense(value = 300)))
        val result = Reports.select(ledger, Filters(paymentIds = setOf("pix"), merchantIds = setOf("a")))
        assertEquals(100L, Money.sum(result))
    }
    @Test fun `empty selection produces zero and deletion removes value`() {
        val ledger = initialLedger().copy(expenses = listOf(expense()))
        assertEquals(0L, Money.sum(Reports.select(ledger, Filters(paymentIds = setOf("cash")))))
        assertEquals(0L, Money.sum(ledger.copy(expenses = emptyList()).expenses))
    }
    @Test fun `archived references preserve historic totals`() {
        val base = initialLedger()
        val ledger = base.copy(categories = base.categories.map { it.copy(archived = true) }, payments = base.payments.map { it.copy(archived = true) }, expenses = listOf(expense()))
        Backups.validate(ledger)
        assertEquals(12345L, Money.sum(Reports.select(ledger, Filters())))
    }
    @Test fun `invalid periods and unknown presets rejected`() { rejects { Reports.select(initialLedger(), Filters(from = "2027-01-01", until = "2026-01-01")) }; rejects { Backups.validate(initialLedger().copy(presets = listOf(ReportPreset(name = "Ruim", filters = Filters(paymentIds = setOf("missing")))))) } }
    @Test fun `unit price uses exact decimal rounding`() { assertEquals("5,000", Money.perLiter(expense(value = 20000).copy(fuelLiters = "40"))) }
}
