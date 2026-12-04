package app.keevo.core

import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class DrivvoJsonTest {
    private fun ledger() = initialLedger().copy(vehicles = listOf(Vehicle(id = "a", name = "Carro A"), Vehicle(id = "b", name = "Carro B")))
    private val fuel = """{"id_abastecimento":1,"id_unico":"synthetic-f1","id_veiculo":10,"data":"2026-10-01 10:30:00","data_acao":"2026-12-01T12:00:00Z","odometro":1000,"combustivel":"Gasoline","valor_total":99.98,"preco":4.999,"volume":null,"desconto":0,"tanque_cheio":true,"esqueceu_anterior":false,"observacao":"Registro sintético","forma_pagamento":{"nome":"Pix"},"posto_combustivel":{"id_posto_combustivel":20,"nome":"Posto fictício","endereco":"Endereço de exemplo","latitude":null,"longitude":null}}"""
    private val service = """{"id_servico":2,"id_unico":"synthetic-s2","id_veiculo":10,"data":"2026-10-02","odometro":1100,"local":null,"motorista":null,"tipos_servico":[{"id_servico_tipo_servico":30,"id_tipo_servico":40,"id_unico":"synthetic-item","nome":"Troca fictícia A","valor":20},{"id_servico_tipo_servico":31,"id_tipo_servico":41,"nome":"Troca fictícia B","valor":30}]}"""
    private fun options() = DrivvoJsonOptions(mapOf("10" to "a"), zoneId = "America/Sao_Paulo", deriveMissingVolume = true)
    private fun alter(source: String, key: String, value: JsonElement): String = JsonObject(Json.parseToJsonElement(source).jsonObject.toMutableMap().apply { put(key, value) }).toString()
    @Test fun `detects payload content and joins separate fuel and service files`() {
        val doc = DrivvoJson.read("{\"data\":[$fuel]}").plus(DrivvoJson.read("[$service]"))
        val result = DrivvoJson.preview(ledger(), doc, options())
        assertTrue(result.issues.toString(), result.issues.isEmpty()); assertEquals(2, result.added); assertEquals(14998L, result.totalCents)
        assertEquals(2, result.procedures); assertEquals(1, result.merchants); assertEquals(1, result.derivedVolumes)
        val e = result.ledger.expenses.first(); assertEquals("20.000", e.fuelLiters); assertEquals("gasoline", e.fuelId); assertTrue(e.occurredAt.startsWith("2026-10-01T10:30")); assertTrue(e.externalSource!!.volumeDerived)
        assertFalse(result.ledger.expenses.last().timeKnown); assertEquals(2, result.ledger.expenses.last().serviceItems.size)
    }
    @Test fun `subcent external totals retain provenance and derive from monetary cents`() {
        val input = alter(alter(fuel, "valor_total", JsonPrimitive("1.23456")), "preco", JsonPrimitive("0.8"))
        val result = DrivvoJson.preview(ledger(), DrivvoJson.read(input), options())
        assertTrue(result.issues.isEmpty())
        val row = result.ledger.expenses.single()
        assertEquals(123L, row.amountCents)
        assertEquals("1.538", row.fuelLiters)
        assertEquals("1.23456", row.externalSource!!.suppliedTotal)
        assertTrue(result.warnings.any { it.contains("frações de centavo") })
    }
    @Test fun `absent volume needs consent and safe values`() {
        val doc = DrivvoJson.read(fuel)
        assertEquals(0, DrivvoJson.preview(ledger(), doc, options().copy(deriveMissingVolume = false)).added)
        for (bad in listOf(alter(fuel, "preco", JsonPrimitive(0)), alter(fuel, "desconto", JsonPrimitive(1)), alter(fuel, "valor_total", JsonPrimitive(0)))) {
            val result = DrivvoJson.preview(ledger(), DrivvoJson.read(bad), options()); assertEquals(0, result.added); assertEquals(1, result.issues.size)
        }
    }
    @Test fun `reimport is idempotent even after local edits and source changes become conflicts`() {
        val doc = DrivvoJson.read(fuel)
        val once = DrivvoJson.preview(ledger(), doc, options()).ledger
        val edited = once.copy(expenses = once.expenses.map { it.copy(note = "Edição local") })
        val twice = DrivvoJson.preview(edited, doc, options()); assertEquals(1, twice.duplicates); assertEquals(0, twice.added); assertEquals(edited.expenses, twice.ledger.expenses)
        val changed = DrivvoJson.preview(edited, DrivvoJson.read(alter(fuel, "observacao", JsonPrimitive("Alterado na origem"))), options())
        assertEquals(1, changed.conflicts); assertEquals(edited.expenses, changed.ledger.expenses)
    }
    @Test fun `stable origin keeps distinct legitimate records with identical amounts and dates`() {
        val other = alter(alter(fuel, "id_abastecimento", JsonPrimitive(9)), "id_unico", JsonPrimitive("synthetic-f9"))
        val result = DrivvoJson.preview(ledger(), DrivvoJson.read("[$fuel,$other]"), options())
        assertEquals(2, result.added); assertEquals(2, result.ledger.expenses.map { it.externalSource!!.key }.distinct().size)
    }
    @Test fun `two external vehicles need mappings and explicit confirmation to share destination`() {
        val other = alter(alter(fuel, "id_veiculo", JsonPrimitive(11)), "id_abastecimento", JsonPrimitive(3))
        val doc = DrivvoJson.read("[$fuel,$other]")
        assertTrue(runCatching { DrivvoJson.preview(ledger(), doc, options().copy(vehicleMappings = mapOf("10" to "a", "11" to "a"))) }.isFailure)
        val result = DrivvoJson.preview(ledger(), doc, options().copy(vehicleMappings = mapOf("10" to "a", "11" to "b")))
        assertEquals(2, result.added); assertEquals(setOf("a", "b"), result.ledger.expenses.map { it.vehicleId }.toSet())
        assertEquals(2, result.ledger.vehicleMappings.size)
    }
    @Test fun `potential CSV duplicates are candidates and require explicit inclusion`() {
        val sourceLedger = DrivvoJson.preview(ledger(), DrivvoJson.read(fuel), options()).ledger
        val parsed = sourceLedger.expenses.single()
        val csv = parsed.copy(id = "csv", externalSource = null, importKey = "a".repeat(64))
        val base = sourceLedger.copy(expenses = listOf(csv))
        val result = DrivvoJson.preview(base, DrivvoJson.read(fuel), options())
        assertEquals(1, result.possibleCsvDuplicates); assertEquals(0, result.added)
        assertEquals(1, DrivvoJson.preview(base, DrivvoJson.read(fuel), options().copy(includePossibleCsvDuplicates = true)).added)
    }
    @Test fun `same name imported branches remain separate by source identity`() {
        val second = alter(alter(alter(fuel, "id_abastecimento", JsonPrimitive(2)), "id_unico", JsonPrimitive("synthetic-f2")), "posto_combustivel", Json.parseToJsonElement("""{"id_posto_combustivel":21,"nome":"Posto fictício","endereco":"Outra filial"}"""))
        val result = DrivvoJson.preview(ledger(), DrivvoJson.read("[$fuel,$second]"), options())
        assertEquals(2, result.merchants); assertEquals(2, result.ledger.expenses.map { it.merchantId }.distinct().size)
    }
    @Test fun `unsupported extras and malformed service totals are explicit issues`() {
        for ((key, value) in listOf("valor_total_dois" to JsonPrimitive(10), "recarga_eletrica" to JsonPrimitive(true), "parcelas" to JsonPrimitive(3), "media_separada" to JsonPrimitive(true), "arquivos" to JsonArray(listOf(JsonPrimitive("synthetic attachment"))))) {
            val result = DrivvoJson.preview(ledger(), DrivvoJson.read(alter(fuel, key, value)), options()); assertEquals(1, result.issues.size); assertEquals(0, result.added)
        }
        val zeroExtra = DrivvoJson.preview(ledger(), DrivvoJson.read(alter(fuel, "valor_total_dois", JsonPrimitive("0.00"))), options()); assertEquals(1, zeroExtra.added)
        assertEquals(1, DrivvoJson.preview(ledger(), DrivvoJson.read(alter(service, "valor_total", JsonPrimitive(90))), options()).issues.size)
    }
    @Test fun `unknown fields generate warning and do not overwrite native backup`() {
        val result = DrivvoJson.preview(ledger(), DrivvoJson.read(alter(fuel, "custom_metadata", JsonPrimitive("synthetic"))), options())
        assertEquals(1, result.added); assertTrue(result.warnings.isNotEmpty())
        assertTrue(runCatching { DrivvoJson.read(Backups.encode(ledger())) }.isFailure)
        assertTrue(runCatching { DrivvoJson.read("{}") }.isFailure)
        assertTrue(runCatching { DrivvoJson.read("{bad}") }.isFailure)
    }
    @Test fun `new models round trip without duplicating finance`() {
        val imported = DrivvoJson.preview(ledger(), DrivvoJson.read("[$fuel,$service]"), options()).ledger
        val restored = Backups.decode(Backups.encode(imported))
        assertEquals(imported, restored); assertEquals(14998L, Money.sum(restored.expenses)); assertEquals(5000L, AutomotiveMetrics.procedureTotals(restored.expenses.filter { it.entryKind == EntryKind.SERVICE }).sumOf { it.second })
    }
}
