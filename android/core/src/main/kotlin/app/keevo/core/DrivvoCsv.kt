package app.keevo.core

import java.math.BigDecimal
import java.math.RoundingMode
import java.security.MessageDigest
import java.text.Normalizer
import java.time.*
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle

fun normalized(text: String): String = Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").replace(Regex("[^a-z0-9]"), "")
data class CsvRow(val line: Int, val cells: List<String>)
enum class CsvField(val label: String) {
    DATE("Data"), TIME("Hora"), TOTAL("Valor total"), PRICE("Preço por litro"), VOLUME("Litros"), ODOMETER("Hodômetro"),
    FUEL("Combustível"), FULL("Tanque completo"), MISSED("Abastecimento anterior não registrado"), MERCHANT("Posto / local"), NOTE("Observação"), CATEGORY("Categoria / serviço"), TYPE("Tipo de lançamento")
}
data class CsvTable(val title: String, val kind: EntryKind?, val headers: List<String>, val rows: List<CsvRow>, val mapping: Map<CsvField, Int>)
data class CsvDocument(val tables: List<CsvTable>, val ignoredRows: Int)
data class CsvOptions(val vehicleId: String, val paymentId: String, val dayFirst: Boolean = true, val decimalComma: Boolean = true, val skipInvalid: Boolean = false, val mappings: Map<Int, Map<CsvField, Int>> = emptyMap(), val zoneId: String = ZoneId.systemDefault().id, val includePossibleJsonDuplicates: Boolean = false)
data class CsvPreview(val ledger: Ledger, val added: Int, val duplicates: Int, val issues: List<String>, val ignored: Int, val addedTotal: Long, val possibleJsonDuplicates: Int = 0)

object DrivvoCsv {
    private val aliases = mapOf(
        CsvField.DATE to listOf("data", "date", "datetime", "datahora", "dataehora"),
        CsvField.TIME to listOf("hora", "horario", "time"),
        CsvField.TOTAL to listOf("valortotal", "total", "totalcost", "custo", "custototal", "valor", "amount", "cost"),
        CsvField.PRICE to listOf("precol", "precolitro", "precoporlitro", "pricel", "priceperliter", "unitprice", "priceperunit", "preco"),
        CsvField.VOLUME to listOf("litros", "volume", "volumel", "quantidade", "quantity", "liters", "litres"),
        CsvField.ODOMETER to listOf("odometro", "hodometro", "odometer", "quilometragem", "km", "mileage"),
        CsvField.FUEL to listOf("combustivel", "tipodecombustivel", "tipocombustivel", "fuel", "fueltype"),
        CsvField.FULL to listOf("tanquecheio", "tanquecompleto", "fulltank", "full", "complete"),
        CsvField.MISSED to listOf("missedpreviousrefueling", "missedpreviousrefuelling", "missed", "esqueceuanterior", "abastecimentoanteriornaoregistrado"),
        CsvField.MERCHANT to listOf("posto", "postodecombustivel", "gasstation", "station", "local", "place", "estabelecimento"),
        CsvField.NOTE to listOf("observacao", "observacoes", "notes", "note", "comentario", "comments", "observation", "description", "descricao"),
        CsvField.CATEGORY to listOf("categoria", "category", "service", "servico", "tipodeservico", "tipodespesa", "expensetype", "servicetype"),
        CsvField.TYPE to listOf("tipo", "type", "recordtype", "tipodelancamento")
    )
    private fun header(text: String): String = normalized(text.substringBefore('(').substringBefore('['))
    fun mapping(headers: List<String>): Map<CsvField, Int> = CsvField.entries.mapNotNull { field -> headers.indexOfFirst { header(it) in aliases.getValue(field) }.takeIf { it >= 0 }?.let { field to it } }.toMap()
    private fun section(text: String): EntryKind? = when (normalized(text)) {
        "abastecimento", "abastecimentos", "refueling", "refuelings", "refuelling", "refuellings", "fuel", "fuelups" -> EntryKind.FUEL
        "servico", "servicos", "service", "services", "maintenance", "manutencao" -> EntryKind.SERVICE
        "despesa", "despesas", "expense", "expenses", "costs" -> EntryKind.OTHER
        else -> null
    }
    fun read(text: String): CsvDocument {
        require(text.toByteArray().size <= Backups.MAX_BYTES) { "O CSV excede 20 MB." }
        val rows = parse(text.removePrefix("\uFEFF"))
        val tables = mutableListOf<CsvTable>()
        var currentTitle = "Lançamentos"
        var currentKind: EntryKind? = null
        var headers: List<String>? = null
        var currentRows = mutableListOf<CsvRow>()
        var ignored = 0
        fun flush() {
            headers?.let { tables += CsvTable(currentTitle, currentKind, it, currentRows.toList(), mapping(it)) }
            headers = null; currentRows = mutableListOf()
        }
        for (row in rows) {
            val values = row.cells.filter { it.isNotBlank() }
            if (values.isEmpty()) continue
            val kind = if (values.size == 1) section(values.first()) else null
            val excludedSection = values.size == 1 && normalized(values.first()) in listOf("receitas", "receita", "income", "incomes", "reminders", "lembretes", "readings", "leituras", "charging", "recargas")
            if (kind != null || excludedSection) { flush(); currentTitle = values.first(); currentKind = kind; if (excludedSection) currentTitle = "Não suportado"; continue }
            val map = mapping(row.cells)
            if (CsvField.DATE in map && (CsvField.TOTAL in map || CsvField.VOLUME in map || CsvField.PRICE in map)) {
                flush(); headers = row.cells; continue
            }
            if (headers != null) {
                if (currentTitle == "Não suportado") ignored++ else currentRows += row
            } else ignored++
        }
        flush()
        val supported = tables.filter { it.title != "Não suportado" && it.rows.isNotEmpty() }
        require(supported.isNotEmpty()) { "Não encontrei uma tabela de lançamentos. O CSV precisa de cabeçalhos de data e valor ou litros. Exporte o Histórico do Drivvo." }
        return CsvDocument(supported, ignored)
    }
    fun parse(text: String): List<CsvRow> {
        // Delimiters are counted only outside quoted cells; comma decimals normally use ';'.
        fun count(delimiter: Char): Int {
            var quoted = false; var score = 0
            for (c in text.take(16000)) { if (c == '"') quoted = !quoted else if (!quoted && c == delimiter) score++ }
            return score
        }
        val separator = listOf(';', ',', '\t').maxBy { count(it) }
        val rows = mutableListOf<CsvRow>(); val cells = mutableListOf<String>(); val cell = StringBuilder()
        var quoted = false; var closedQuote = false; var line = 1; var rowLine = 1; var index = 0
        fun field() { cells += cell.toString().trim(); cell.clear(); closedQuote = false; require(cells.size <= 256) { "CSV com colunas demais." } }
        fun row() { field(); rows += CsvRow(rowLine, cells.toList()); cells.clear(); require(rows.size <= 100000) { "CSV com linhas demais." } }
        while (index < text.length) {
            val c = text[index]
            if (quoted) {
                if (c == '"') { if (index + 1 < text.length && text[index + 1] == '"') { cell.append('"'); index++ } else { quoted = false; closedQuote = true } }
                else { cell.append(c); if (c == '\n') line++ }
            } else when {
                c == '"' -> { require(cell.isBlank() && !closedQuote) { "Aspas inválidas na linha $line." }; cell.clear(); quoted = true }
                c == separator -> field()
                c == '\n' || c == '\r' -> { row(); if (c == '\r' && index + 1 < text.length && text[index + 1] == '\n') index++; line++; rowLine = line }
                closedQuote -> require(c.isWhitespace()) { "Conteúdo após aspas na linha $line." }
                else -> cell.append(c)
            }
            require(cell.length <= 20000) { "Campo CSV muito longo na linha $line." }
            index++
        }
        require(!quoted) { "CSV com aspas não fechadas." }
        if (cell.isNotEmpty() || cells.isNotEmpty() || closedQuote) row()
        return rows
    }
    private fun number(text: String, comma: Boolean): BigDecimal {
        val trimmed = text.trim().replace("R$", "").replace("BRL", "").replace(" ", "").replace("\u00A0", "")
        val pattern = if (comma) "(?:[0-9]+|[0-9]{1,3}(?:\\.[0-9]{3})+)(?:,[0-9]{1,3})?" else "(?:[0-9]+|[0-9]{1,3}(?:,[0-9]{3})+)(?:\\.[0-9]{1,3})?"
        require(trimmed.matches(Regex(pattern)) && trimmed.length <= 20) { "Número inválido para o formato decimal escolhido." }
        return BigDecimal(if (comma) trimmed.replace(".", "").replace(',', '.') else trimmed.replace(",", ""))
    }
    private fun date(text: String, time: String, options: CsvOptions): OffsetDateTime {
        runCatching { OffsetDateTime.parse(text) }.getOrNull()?.let { return it }
        runCatching { LocalDateTime.parse(text).atZone(ZoneId.of(options.zoneId)).toOffsetDateTime() }.getOrNull()?.let { return it }
        val value = text.trim().replace('T', ' ')
        val datePart = value.substringBefore(' ')
        val clock = time.ifBlank { value.substringAfter(' ', "00:00") }.trim()
        val format = if (Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}").matches(datePart)) "uuuu-MM-dd" else if (options.dayFirst) "d/M/uuuu" else "M/d/uuuu"
        val day = try { LocalDate.parse(datePart.replace('-', if (format == "uuuu-MM-dd") '-' else '/'), DateTimeFormatter.ofPattern(format).withResolverStyle(ResolverStyle.STRICT)) } catch (_: Exception) { throw IllegalArgumentException("Data inválida para a ordem escolhida.") }
        val hour = try { LocalTime.parse(clock, if (clock.count { it == ':' } == 2) DateTimeFormatter.ofPattern("H:mm:ss") else DateTimeFormatter.ofPattern("H:mm")) } catch (_: Exception) { throw IllegalArgumentException("Hora inválida.") }
        return day.atTime(hour).atZone(ZoneId.of(options.zoneId)).toOffsetDateTime()
    }
    private fun yes(text: String): Boolean = when (normalized(text)) {
        "1", "true", "sim", "yes", "s", "y", "completo", "cheio", "full" -> true
        "", "0", "false", "nao", "no", "n", "parcial", "partial" -> false
        else -> throw IllegalArgumentException("Marcação de tanque ou abastecimento ausente não reconhecida.")
    }
    fun preview(ledger: Ledger, document: CsvDocument, options: CsvOptions): CsvPreview {
        require(ledger.vehicles.any { it.id == options.vehicleId && !it.archived }) { "Selecione um veículo ativo." }
        require(options.paymentId == "unknown-import" || ledger.payments.any { it.id == options.paymentId && !it.archived }) { "Selecione o pagamento para os registros importados." }
        require(ledger.vehicles.first { it.id == options.vehicleId }.distanceUnit == DistanceUnit.KM) { "O CSV atual requer um veículo configurado em quilômetros." }
        val categories = ledger.categories.toMutableList(); val merchants = ledger.merchants.toMutableList(); val expenses = ledger.expenses.toMutableList()
        val keys = ledger.expenses.mapNotNull { it.importKey }.toMutableSet()
        val occurrences = mutableMapOf<String, Int>()
        val issues = mutableListOf<String>(); var duplicate = 0; var possibleJsonDuplicates = 0; var added = 0; var total = 0L
        document.tables.forEachIndexed { tableIndex, table ->
            val map = options.mappings[tableIndex] ?: table.mapping
            val unitsUnsupported = table.headers.any { Regex("(?i)(\\bmi\\b|mile|gallon|galão|galao|\\bgal\\b|kwh|hour|hora-metro|horimetro)").containsMatchIn(it) }
            for (row in table.rows) {
                try {
                    require(!unitsUnsupported) { "Unidades não suportadas. Use exportação em km e litros." }
                    require(table.headers.indices.none { index -> Regex("(volume|litros|price|preco).*[23]").matches(normalized(table.headers[index])) && row.cells.getOrNull(index)?.trim().orEmpty() !in listOf("", "0", "0,00", "0.00", "0,000", "0.000") }) { "Múltiplos combustíveis no mesmo registro ainda não são suportados." }
                    fun cell(field: CsvField) = map[field]?.let { row.cells.getOrNull(it) }?.trim().orEmpty()
                    require(CsvField.DATE in map) { "Associe a coluna Data." }
                    val volume = cell(CsvField.VOLUME).takeIf { it.isNotBlank() }?.let { number(it, options.decimalComma) }
                    val kind = table.kind ?: section(cell(CsvField.TYPE)) ?: if (volume != null && volume > BigDecimal.ZERO) EntryKind.FUEL else EntryKind.SERVICE
                    val isFuel = kind == EntryKind.FUEL
                    if (cell(CsvField.TYPE).isNotBlank()) require(normalized(cell(CsvField.TYPE)) !in listOf("receita", "income", "lembrete", "reminder", "leitura", "reading", "recarga", "charging")) { "Tipo não suportado nesta versão." }
                    val price = cell(CsvField.PRICE).takeIf { it.isNotBlank() }?.let { number(it, options.decimalComma) }
                    val amount = cell(CsvField.TOTAL).takeIf { it.isNotBlank() }?.let { number(it, options.decimalComma) } ?: if (volume != null && price != null) volume * price else throw IllegalArgumentException("Associe Valor total ou Preço e Litros.")
                    require(amount > BigDecimal.ZERO) { "Registros sem custo ainda não são suportados." }
                    val cents = amount.setScale(2, RoundingMode.HALF_UP).movePointRight(2).longValueExact()
                    require(cents in 1..MAX_CENTS) { "Valor fora do limite." }
                    val liters = if (isFuel) volume ?: price?.takeIf { it > BigDecimal.ZERO }?.let { amount.divide(it, 3, RoundingMode.HALF_UP) } else null
                    require(!isFuel || (liters != null && liters > BigDecimal.ZERO)) { "Abastecimento precisa de litros ou preço por litro." }
                    val at = date(cell(CsvField.DATE), cell(CsvField.TIME), options)
                    val km = cell(CsvField.ODOMETER).takeIf { it.isNotBlank() }?.let { number(it, options.decimalComma).stripTrailingZeros().toPlainString() }
                    val name = if (isFuel) "Combustível" else cell(CsvField.CATEGORY).ifBlank { if (kind == EntryKind.SERVICE) "Manutenção" else "Outros" }
                    require(name.length <= 120) { "Nome de categoria acima do limite." }
                    val category = categories.find { it.space == Space.CAR && it.name.equals(name, true) } ?: Category(space = Space.CAR, group = "Carro", name = name)
                    val place = cell(CsvField.MERCHANT)
                    require(place.length <= 120) { "Nome de estabelecimento acima do limite." }
                    val merchant = place.takeIf { it.isNotBlank() }?.let { name -> merchants.find { it.name.equals(name, true) } ?: Merchant(name = name) }
                    val note = cell(CsvField.NOTE)
                    require(note.length <= 2000) { "Observação acima do limite." }
                    val full = isFuel && yes(cell(CsvField.FULL)); val missed = isFuel && yes(cell(CsvField.MISSED))
                    val fuel = cell(CsvField.FUEL)
                    require(normalized(fuel) !in listOf("gnv", "cng", "gasnatural", "electricity", "eletrico", "adblue", "arla32")) { "Este tipo de combustível/unidade ainda não é suportado." }
                    require(fuel.length <= 80) { "Nome de combustível acima do limite." }
                    val fingerprint = listOf(options.vehicleId, at.toInstant().toString(), cents.toString(), km.orEmpty(), liters?.stripTrailingZeros()?.toPlainString().orEmpty(), normalized(name), normalized(place), note, fuel, full.toString(), missed.toString()).joinToString("\u001F")
                    fun hash(value: String) = MessageDigest.getInstance("SHA-256").digest(value.toByteArray()).joinToString("") { "%02x".format(it) }
                    val baseKey = hash(fingerprint)
                    val occurrence = occurrences.getOrDefault(baseKey, 0) + 1
                    occurrences[baseKey] = occurrence
                    val key = if (occurrence == 1) baseKey else hash("$baseKey#$occurrence")
                    if (key in keys) { duplicate++; continue }
                    val possibleJson = ledger.expenses.any { e -> e.externalSource?.provider == "drivvo" && e.vehicleId == options.vehicleId && e.amountCents == cents && e.occurredAt.take(10) == at.toString().take(10) && e.odometer?.toBigDecimalOrNull() == km?.toBigDecimalOrNull() }
                    if (possibleJson) { possibleJsonDuplicates++; if (!options.includePossibleJsonDuplicates) continue }
                    keys.add(key)
                    if (categories.none { it.id == category.id }) categories += category
                    if (merchant != null && merchants.none { it.id == merchant.id }) merchants += merchant
                    expenses += Expense(id = "drivvo-$key", space = Space.CAR, categoryId = category.id, amountCents = cents, occurredAt = at.toString(), zoneId = options.zoneId, paymentId = options.paymentId, merchantId = merchant?.id, vehicleId = options.vehicleId,
                        note = note, fuelLiters = liters?.setScale(3, RoundingMode.HALF_UP)?.toPlainString(), odometer = km, fuelType = fuel, fullTank = full, missedPrevious = missed, entryKind = if (isFuel) EntryKind.FUEL else EntryKind.SERVICE,
                        unitPrice = price?.setScale(3, RoundingMode.HALF_UP)?.toPlainString(), importKey = key, timeKnown = cell(CsvField.TIME).isNotBlank() || Regex("[T ]+[0-9]{1,2}:").containsMatchIn(cell(CsvField.DATE)))
                    total = Math.addExact(total, cents); added++
                } catch (e: Exception) { issues += "Linha ${row.line}: ${e.message ?: "dados inválidos"}" }
            }
        }
        val payments = if (options.paymentId == "unknown-import" && ledger.payments.none { it.id == "unknown-import" }) ledger.payments + PaymentMethod(id = "unknown-import", type = PaymentType.UNKNOWN, name = "Não informado (Drivvo)", color = 0xFF9893A6) else ledger.payments
        val candidate = ledger.copy(categories = categories, merchants = merchants, expenses = expenses, payments = payments)
        Backups.validate(candidate)
        return CsvPreview(candidate, added, duplicate, issues, document.ignoredRows, total, possibleJsonDuplicates)
    }
}
