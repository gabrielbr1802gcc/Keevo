package app.keevo.core

import org.junit.Assert.*
import org.junit.Test

class DrivvoCsvTest {
    private val car = Vehicle(id = "car", name = "Carro fictício")
    private fun ledger() = initialLedger().copy(vehicles = listOf(car))
    private fun options(comma: Boolean = true, dayFirst: Boolean = true) = CsvOptions("car", "unknown-import", dayFirst, comma, zoneId = "America/Sao_Paulo")
    private val pt = """
        Veículo;Carro fictício
        Abastecimentos
        Data;Hora;Hodômetro (km);Preço / L;Volume (L);Valor total;Tanque cheio;Combustível;Posto;Observações
        01/11/2026;12:30;1.000;5,999;20,000;119,98;Sim;Gasolina;Posto fictício;"Nota; com separador"
        Serviços
        Data;Hodômetro (km);Valor total;Tipo de serviço;Local;Observações
        03/11/2026;1.100;80,00;Troca de óleo;Oficina fictícia;Exemplo
    """.trimIndent()
    @Test fun `Portuguese multi section CSV preserves amounts fuel and services`() {
        val document = DrivvoCsv.read("\uFEFF$pt")
        val result = DrivvoCsv.preview(ledger(), document, options())
        assertTrue(result.issues.toString(), result.issues.isEmpty()); assertEquals(2, result.added); assertEquals(19998L, result.addedTotal)
        val fuel = result.ledger.expenses.first(); assertEquals("20.000", fuel.fuelLiters); assertEquals("1000", fuel.odometer); assertTrue(fuel.fullTank); assertEquals("Nota; com separador", fuel.note)
        assertEquals(PaymentType.UNKNOWN, result.ledger.payments.last().type)
        assertEquals("Troca de óleo", result.ledger.categories.find { it.id == result.ledger.expenses.last().categoryId }?.name)
    }
    @Test fun `repeat import and row reorder do not duplicate existing records`() {
        val document = DrivvoCsv.read(pt)
        val once = DrivvoCsv.preview(ledger(), document, options())
        val twice = DrivvoCsv.preview(once.ledger, document, options())
        assertEquals(0, twice.added); assertEquals(2, twice.duplicates); assertEquals(2, twice.ledger.expenses.size)
        val moved = document.copy(tables = document.tables.reversed())
        assertEquals(0, DrivvoCsv.preview(once.ledger, moved, options()).added)
    }
    @Test fun `English comma separated export handles decimal points and quoted newlines`() {
        val csv = "Refuelling\r\nDate,Odometer (km),Price / L,Volume,Total cost,Full tank,Fuel,Gas station,Notes\r\n11/01/2026,1000,5.50,20,110.00,Yes,Diesel,Example,\"Two\nlines and \"\"quotes\"\"\"\r\n"
        val result = DrivvoCsv.preview(ledger(), DrivvoCsv.read(csv), options(comma = false, dayFirst = false))
        assertTrue(result.issues.toString(), result.issues.isEmpty()); assertEquals(1, result.added)
        assertTrue(result.ledger.expenses.single().occurredAt.startsWith("2026-11-01")); assertEquals("Two\nlines and \"quotes\"", result.ledger.expenses.single().note)
    }
    @Test fun `missing total is calculated from unit price and volume`() {
        val csv = "Abastecimentos\nData;Preço / L;Litros\n01/11/2026;5,999;20,000"
        val result = DrivvoCsv.preview(ledger(), DrivvoCsv.read(csv), options())
        assertEquals(11998L, result.addedTotal); assertEquals(1, result.added)
    }
    @Test fun `bad dates zero costs missing volume and foreign units are reported before writing`() {
        val csv = "Abastecimentos\nData;Valor total;Litros\n31/02/2026;100,00;20\n01/11/2026;0;20\n02/11/2026;100;\n03/11/2026;100;20"
        val result = DrivvoCsv.preview(ledger(), DrivvoCsv.read(csv), options())
        assertEquals(3, result.issues.size); assertEquals(1, result.added); assertTrue(ledger().expenses.isEmpty())
        val miles = DrivvoCsv.preview(ledger(), DrivvoCsv.read("Refuelling\nDate;Odometer (mi);Volume;Total cost\n01/11/2026;100;20;100"), options())
        assertEquals(0, miles.added); assertEquals(1, miles.issues.size)
    }
    @Test fun `malformed quotes and unsupported file fail without fabricated records`() {
        assertTrue(runCatching { DrivvoCsv.read("Data;Valor\n\"unfinished;1") }.isFailure)
        assertTrue(runCatching { DrivvoCsv.read("nonsense") }.isFailure)
    }
    @Test fun `mapping override and destination vehicle are honored`() {
        val document = DrivvoCsv.read(pt)
        val first = document.tables.first()
        val edited = first.copy(headers = first.headers.map { if (it == "Valor total") "Meu valor" else it }, mapping = first.mapping - CsvField.TOTAL)
        val doc = document.copy(tables = listOf(edited))
        val result = DrivvoCsv.preview(ledger(), doc, options().copy(mappings = mapOf(0 to (edited.mapping + (CsvField.TOTAL to 5)))))
        assertEquals(1, result.added); assertEquals("car", result.ledger.expenses.single().vehicleId)
    }
    @Test fun `identical transactions within one export are preserved but repeated export is idempotent`() {
        val csv = "Serviços\nData;Valor total;Tipo de serviço\n01/11/2026;50;Estacionamento\n01/11/2026;50;Estacionamento"
        val document = DrivvoCsv.read(csv)
        val first = DrivvoCsv.preview(ledger(), document, options())
        assertEquals(2, first.added)
        assertEquals(10000L, first.addedTotal)
        val repeated = DrivvoCsv.preview(first.ledger, document, options())
        assertEquals(0, repeated.added); assertEquals(2, repeated.duplicates)
    }
    @Test fun `CSV flags a matching JSON import and requires explicit inclusion`() {
        val csv = "Abastecimentos\nData;Valor total;Litros;Hodômetro\n01/11/2026;100;20;1000"
        val first = DrivvoCsv.preview(ledger(), DrivvoCsv.read(csv), options()).ledger
        val imported = first.expenses.single().copy(id = "json-example", importKey = null, externalSource = ExternalSource(kind = "fuel", recordId = "synthetic", vehicleId = "synthetic", fingerprint = "a".repeat(64)))
        val base = first.copy(expenses = listOf(imported))
        val preview = DrivvoCsv.preview(base, DrivvoCsv.read(csv), options())
        assertEquals(1, preview.possibleJsonDuplicates); assertEquals(0, preview.added)
        assertEquals(1, DrivvoCsv.preview(base, DrivvoCsv.read(csv), options().copy(includePossibleJsonDuplicates = true)).added)
    }
}
