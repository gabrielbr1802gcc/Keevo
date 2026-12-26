package app.keevo.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.keevo.core.*
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.Locale

private val dayFormat = DateTimeFormatter.ofPattern("dd 'de' MMMM, yyyy", Locale.forLanguageTag("pt-BR"))
private fun period(filters: Filters): String = if (filters.from.isEmpty() && filters.until.isEmpty()) "Todo o período" else "${filters.from.ifEmpty { "Início" }} → ${filters.until.ifEmpty { "Sem limite final" }}"
@Composable private fun ScopeChips(space: Space?, onSpace: (Space?) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(Space.HOME to "Despesas", Space.CAR to "Carro", null to "Ambos").forEach { (value, name) -> FilterChip(selected = space == value, onClick = { onSpace(value) }, label = { Text(name) }) }
    }
}
@Composable fun SummaryCard(ledger: Ledger, expenses: List<Expense>) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("TOTAL SELECIONADO", style = MaterialTheme.typography.labelMedium)
            Text(if (ledger.preferences.hideAmounts) "R$ ••••" else Money.format(Money.sum(expenses)), style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
            Text("${expenses.size} ${if (expenses.size == 1) "lançamento" else "lançamentos"} · ${ledger.filters.space?.label() ?: "Despesas + Carro"}", style = MaterialTheme.typography.bodyMedium)
            Text(period(ledger.filters), style = MaterialTheme.typography.bodySmall)
        }
    }
}
@Composable fun HistoryScreen(ledger: Ledger, onEdit: (String) -> Unit, onAdd: (() -> Unit)?, onFilter: () -> Unit, onSpace: (Space?) -> Unit, onManageVehicles: () -> Unit = {}, query: String = "") {
    if (ledger.filters.space == Space.CAR) { AutomotiveHistory(ledger, onEdit, onAdd, onFilter, onManageVehicles, query); return }
    val filtered = remember(ledger, query) { HistorySearch.select(ledger, query) }
    val expenses = filtered.sortedWith(if (ledger.preferences.newestFirst) compareByDescending { OffsetDateTime.parse(it.occurredAt).toInstant() } else compareBy { OffsetDateTime.parse(it.occurredAt).toInstant() })
    val grouped = expenses.groupBy { OffsetDateTime.parse(it.occurredAt).atZoneSameInstant(ZoneId.systemDefault()).toLocalDate() }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 110.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Heading(if (ledger.filters.space == Space.CAR) "Seu carro, em dia." else "Seu dia, em contas.", "Tudo registrado. Tudo no seu controle.") }
        item { SummaryCard(ledger, filtered) }
        if (ledger.filters.space == Space.CAR) item { FuelOverview(ledger) }
        item { Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { Text("Histórico", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f), fontWeight = FontWeight.Bold); TextButton(onClick = onFilter) { Icon(Icons.Rounded.FilterList, null, Modifier.size(18.dp)); Text(" Filtros") } } }
        if (expenses.isEmpty()) item { EmptyState("Nenhum lançamento por aqui", if (onAdd == null) "Ajuste os filtros ou sincronize o histórico." else "Adicione um gasto ou ajuste os filtros para começar.", onAdd) }
        grouped.forEach { (date, rows) ->
            item(key = "day-$date") { Text(date.format(dayFormat), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 10.dp)) }
            items(rows, key = { it.id }) { expense ->
                val category = ledger.categories.find { it.id == expense.categoryId }
                val payment = ledger.payments.find { it.id == expense.paymentId }
                Card(onClick = { onEdit(expense.id) }, modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
                            Icon(if (expense.space == Space.HOME) Icons.Rounded.Home else Icons.Rounded.DirectionsCar, null, Modifier.padding(12.dp).size(22.dp), tint = if (expense.space == Space.HOME) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary)
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(expense.description.takeIf { kindOf(ledger, expense) == EntryKind.OTHER && it.isNotBlank() } ?: category?.name ?: "Categoria", fontWeight = FontWeight.SemiBold)
                            if (ledger.preferences.showMerchant) Text(ledger.merchants.find { it.id == expense.merchantId }?.name ?: "Sem estabelecimento", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (ledger.preferences.showPayment) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) { PaymentDot(payment); Text(payment?.label ?: "", style = MaterialTheme.typography.labelSmall) }
                            if (ledger.preferences.showTime && expense.timeKnown) Text(OffsetDateTime.parse(expense.occurredAt).atZoneSameInstant(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("HH:mm")), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text(if (ledger.preferences.hideAmounts) "••••" else Money.format(expense.amountCents), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
                    }
                }
            }
        }
    }
}

@Composable fun ReportsScreen(ledger: Ledger, onFilter: () -> Unit, update: ((Ledger) -> Ledger) -> Unit) {
    var reportFilters by rememberSaveable(stateSaver = ReportFiltersSaver) { mutableStateOf(ledger.filters.copy(from = "", until = "", vehicleIds = if (ledger.filters.vehicleIds == setOfNotNull(ledger.preferences.selectedVehicleId)) emptySet() else ledger.filters.vehicleIds)) }
    fun setFilters(value: Filters) { reportFilters = value }
    var grouping by rememberSaveable { mutableStateOf(if (ledger.filters.space == Space.CAR) "automotive" else "category") }
    var metric by rememberSaveable { mutableStateOf("amount") }
    var presetDialog by remember { mutableStateOf(false) }
    var presetName by remember { mutableStateOf("") }
    var range by rememberSaveable { mutableStateOf(ReportRange.MONTH) }
    var month by rememberSaveable { mutableStateOf(YearMonth.now().toString()) }
    var customDates by rememberSaveable { mutableStateOf(false) }
    var customFrom by rememberSaveable { mutableStateOf("") }
    var customUntil by rememberSaveable { mutableStateOf("") }
    var analyticsOpen by rememberSaveable { mutableStateOf(false) }
    var detailsOpen by remember { mutableStateOf(false) }
    val selection = ReportPeriod(range, YearMonth.parse(month))
    val activeFilters = if (customDates) reportFilters.copy(from = customFrom, until = customUntil) else selection.filters(reportFilters)
    val reportLedger = ledger.copy(filters = activeFilters)
    val selected = remember(ledger, activeFilters) { Reports.select(ledger, activeFilters) }
    val rows = remember(ledger, activeFilters, grouping, metric) { if (grouping == "procedures") AutomotiveMetrics.procedureTotals(selected) else Reports.group(ledger, selected, grouping, metric == "frequency") }
    val max = rows.maxOfOrNull { it.second } ?: 1L
    val rowTotal = remember(rows) { rows.fold(0L) { total, row -> Math.addExact(total, row.second) } }
    val distribution = remember(ledger.categories, selected) { SpendingReports.groups(ledger, selected) }
    val columns = remember(selected, range, month) { if (range == ReportRange.YEAR) SpendingReports.year(selected, selection.month.year) else SpendingReports.years(selected) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(20.dp, 8.dp, 20.dp, 110.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item { Text("Relatórios", style = MaterialTheme.typography.titleLarge) }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(Space.CAR to "Carro", Space.HOME to "Despesas", null to "Juntos").forEach { (space, label) ->
                    FilterChip(selected = reportFilters.space == space, onClick = { setFilters(reportFilters.copy(space = space, categoryIds = emptySet(), vehicleIds = emptySet())) }, label = { Text(label) }, modifier = Modifier.weight(1f))
                }
            }
        }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(ReportRange.MONTH to "Mês", ReportRange.YEAR to "Ano", ReportRange.TOTAL to "Total").forEach { (value, label) ->
                    FilterChip(selected = !customDates && range == value, onClick = { range = value; customDates = false }, label = { Text(label) }, modifier = Modifier.weight(1f))
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (!customDates && range != ReportRange.TOTAL) IconButton(onClick = { month = selection.move(-1).month.toString() }) { Icon(Icons.Rounded.ChevronLeft, if (range == ReportRange.MONTH) "Mês anterior" else "Ano anterior") }
                Text(if (customDates) period(activeFilters) else when(range) { ReportRange.MONTH -> selection.month.format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.forLanguageTag("pt-BR"))); ReportRange.YEAR -> selection.month.year.toString(); ReportRange.TOTAL -> "Todo o histórico" }, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                if (!customDates && range != ReportRange.TOTAL) IconButton(onClick = { month = selection.move(1).month.toString() }) { Icon(Icons.Rounded.ChevronRight, if (range == ReportRange.MONTH) "Próximo mês" else "Próximo ano") }
                TextButton(onClick = { detailsOpen = true }) { Text("Filtros") }
            }
        }
        item { SummaryCard(reportLedger, selected) }
        if (reportFilters.space == Space.CAR) item { val summary = AutomotiveMetrics.calculate(ledger, selected); Text(listOfNotNull(summary.distance?.let { "$it ${summary.distanceUnit?.symbol} observados" }, summary.economy?.let { "$it ${summary.distanceUnit?.symbol}/L em intervalos completos" }, summary.costPerDistance?.takeUnless { ledger.preferences.hideAmounts }?.let { "R$ $it/${summary.distanceUnit?.symbol}" }).joinToString(" · "), style = MaterialTheme.typography.bodySmall) }
        item { DistributionChart(ledger, distribution, ledger.preferences.hideAmounts) }
        if (range != ReportRange.MONTH && !customDates && columns.isNotEmpty()) item { ExpenseColumns(ledger, columns, ledger.preferences.hideAmounts, if (range == ReportRange.YEAR) "Despesas por mês" else "Despesas por ano") }
        item { TextButton(onClick = { analyticsOpen = !analyticsOpen }) { Text(if (analyticsOpen) "Recolher análise detalhada" else "Análise detalhada e relatórios salvos") } }
        if (analyticsOpen) item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val groups = listOf("category" to "Categoria", "merchant" to "Estabelecimento", "month" to "Mês", "payment" to "Pagamento", "procedures" to "Procedimentos") + if (reportFilters.space != Space.HOME || grouping == "automotive") listOf("automotive" to "Abastecimento e serviços") else emptyList()
                CompactPicker("Agrupar por", groups.first { it.first == grouping }.second, Icons.Rounded.BarChart, groups, { grouping = it; if (it == "procedures") metric = "amount" }, Modifier.weight(1f))
                if (grouping != "procedures") CompactPicker("Comparar", if (metric == "amount") "Valor gasto" else "Quantidade de compras", Icons.Rounded.CompareArrows, listOf("amount" to "Valor gasto", "frequency" to "Quantidade de compras"), { metric = it }, Modifier.weight(1f))
            }
        }
        if (analyticsOpen) item { Text(if (grouping == "automotive") "Despesas automotivas" else if (grouping == "month") "Evolução no período" else "Distribuição dos lançamentos", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold) }
        if (analyticsOpen && rows.isEmpty()) item { EmptyState("Ainda sem dados", "Seus relatórios aparecem depois dos primeiros lançamentos.") }
        if (analyticsOpen) items(rows) { (name, value) ->
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(name, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    Text(if (metric == "frequency" && grouping != "procedures") "$value ${if (value == 1L) "compra" else "compras"}" else if (ledger.preferences.hideAmounts) "••••" else Money.format(value) + " · " + ReportCharts.share(value, rowTotal).replace('.', ',') + "%", fontWeight = FontWeight.SemiBold)
                }
                RoundedChartBar(if (max == 0L) 0f else value.toFloat() / max.toFloat(), if (metric == "frequency") MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary)
            }
        }
        if (analyticsOpen) item { Text("${period(activeFilters)} · Horário local do dispositivo. Exclusões não entram no cálculo. Estornos e conversão de moedas ainda não estão disponíveis.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        if (analyticsOpen) item { OutlinedButton(onClick = { presetName = ""; presetDialog = true }, modifier = Modifier.fillMaxWidth()) { Text("Salvar configuração do relatório") } }
        if (analyticsOpen && ledger.presets.isNotEmpty()) item { Heading("Relatórios salvos") }
        if (analyticsOpen) items(ledger.presets, key = { "preset-${it.id}" }) { preset ->
            Card { Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { grouping = preset.grouping; metric = preset.metric
                    val from = preset.filters.from.takeIf(String::isNotBlank)?.let(LocalDate::parse)
                    val until = preset.filters.until.takeIf(String::isNotBlank)?.let(LocalDate::parse)
                    customDates = true; customFrom = preset.filters.from; customUntil = preset.filters.until
                    if (from == null && until == null) { range = ReportRange.TOTAL; customDates = false }
                    else if (from != null && until != null) {
                        val first = YearMonth.from(from)
                        if (from == first.atDay(1) && until == first.atEndOfMonth()) { range = ReportRange.MONTH; month = first.toString(); customDates = false }
                        else if (from == LocalDate.of(from.year, 1, 1) && until == LocalDate.of(from.year, 12, 31)) { range = ReportRange.YEAR; month = first.toString(); customDates = false }
                    }
                    setFilters(preset.filters) }, modifier = Modifier.weight(1f)) { Text(preset.name) }
                IconButton(onClick = { update { it.copy(presets = it.presets.filterNot { p -> p.id == preset.id }) } }) { Icon(Icons.Rounded.DeleteOutline, "Excluir relatório salvo") }
            } }
        }
    }
    if (detailsOpen) FilterEditor(reportLedger, { detailsOpen = false }, showDates = false, customPeriod = true) { chosen ->
        if (chosen.from != activeFilters.from || chosen.until != activeFilters.until) { customDates = true; customFrom = chosen.from; customUntil = chosen.until }
        setFilters(chosen)
        detailsOpen = false
    }
    if (presetDialog) AlertDialog(onDismissRequest = { presetDialog = false }, title = { Text("Salvar relatório") }, text = { TextEntry(presetName, { presetName = it.take(120) }, "Nome") }, confirmButton = { TextButton(enabled = presetName.isNotBlank(), onClick = { update { it.copy(presets = it.presets + ReportPreset(name = presetName.trim(), filters = activeFilters, grouping = grouping, metric = metric)) }; presetDialog = false }) { Text("Salvar") } }, dismissButton = { TextButton(onClick = { presetDialog = false }) { Text("Cancelar") } })
}

@Composable fun FilterEditor(ledger: Ledger, onClose: () -> Unit, showDates: Boolean = true, customPeriod: Boolean = false, onApply: (Filters) -> Unit) {
    var filters by remember { mutableStateOf(ledger.filters) }
    var error by remember { mutableStateOf("") }
    FullPage("Filtros", onClose, actions = { TextButton(onClick = { filters = Filters(space = ledger.preferences.defaultSpace) }) { Text("Limpar") } }) { padding ->
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            ScopeChips(filters.space) { filters = filters.copy(space = it, categoryIds = emptySet(), vehicleIds = emptySet()) }
            if (customPeriod && !showDates) FoldSection("Período personalizado") {
                TextEntry(filters.from, { filters = filters.copy(from = it) }, "De", supporting = "AAAA-MM-DD")
                TextEntry(filters.until, { filters = filters.copy(until = it) }, "Até", supporting = "AAAA-MM-DD")
            }
            if (showDates) Text("Datas inclusivas · formato AAAA-MM-DD. Deixe vazio para não limitar.", style = MaterialTheme.typography.bodySmall)
            if (showDates) TextEntry(filters.from, { filters = filters.copy(from = it) }, "De")
            if (showDates) TextEntry(filters.until, { filters = filters.copy(until = it) }, "Até")
            Text("Sem opções marcadas = incluir todas.", color = MaterialTheme.colorScheme.primary)
            MultiFilter("Categorias", ledger.categories.filter { filters.space == null || it.space == filters.space }.map { it.id to "${it.group} · ${it.name}${if (it.archived) " (arquivada)" else ""}" }, filters.categoryIds) { filters = filters.copy(categoryIds = it) }
            MultiFilter("Pagamentos", ledger.payments.map { it.id to it.label }, filters.paymentIds) { filters = filters.copy(paymentIds = it) }
            MultiFilter("Estabelecimentos", listOf("none" to "Sem estabelecimento") + ledger.merchants.map { it.id to it.name }, filters.merchantIds) { filters = filters.copy(merchantIds = it) }
            if (filters.space != Space.HOME) MultiFilter("Veículos", listOf("none" to "Sem veículo (Despesas)") + ledger.vehicles.map { it.id to it.name }, filters.vehicleIds) { filters = filters.copy(vehicleIds = it) }
            if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
            Button(onClick = { try { Reports.select(ledger, filters); onApply(filters) } catch (_: Exception) { error = "Confira as datas e a ordem do período (AAAA-MM-DD)." } }, modifier = Modifier.fillMaxWidth()) { Text("Aplicar filtros") }
        }
    }
}
@Composable private fun MultiFilter(title: String, options: List<Pair<String, String>>, selected: Set<String>, onChange: (Set<String>) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    OutlinedCard(Modifier.fillMaxWidth()) {
        TextButton(onClick = { expanded = !expanded }, modifier = Modifier.fillMaxWidth()) { Text("$title · ${if (selected.isEmpty()) "todos" else "${selected.size} selecionados"}", Modifier.weight(1f)); Icon(if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null) }
        if (expanded) options.forEach { (id, name) -> Row(Modifier.fillMaxWidth().clickable { onChange(if (id in selected) selected - id else selected + id) }.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) { Checkbox(id in selected, { onChange(if (it) selected + id else selected - id) }); Text(name, Modifier.weight(1f)) } }
    }
}

@Composable private fun RoundedChartBar(fraction: Float, color: Color) {
    val progress by animateFloatAsState(fraction.coerceIn(0f, 1f), label = "chart-bar")
    Box(Modifier.fillMaxWidth().height(10.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant)) {
        Box(Modifier.fillMaxWidth(progress.coerceIn(0f, 1f)).fillMaxHeight().clip(CircleShape).background(Brush.horizontalGradient(listOf(color.copy(alpha = .6f), color))))
    }
}
@Composable private fun FuelOverview(ledger: Ledger) {
    val vehicles = ledger.vehicles.filter { !it.archived && (ledger.filters.vehicleIds.isEmpty() || it.id in ledger.filters.vehicleIds) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        vehicles.forEach { vehicle ->
            val segments = FuelStats.segments(ledger, vehicle.id)
            val average = FuelStats.average(segments)
            OutlinedCard(Modifier.fillMaxWidth()) { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(vehicle.name, style = MaterialTheme.typography.titleSmall)
                Text(average?.let { "${it.toPlainString().replace('.', ',')} km/L · ${segments.size} intervalos completos" } ?: "A média aparece com dois tanques completos e hodômetro.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.secondary)
                val days = segments.sumOf { it.days }
                if (days > 0) Text("${segments.fold(java.math.BigDecimal.ZERO) { a, v -> a + v.distance }.divide(java.math.BigDecimal(days), 1, java.math.RoundingMode.HALF_UP).toPlainString().replace('.', ',')} km/dia nos intervalos registrados", style = MaterialTheme.typography.bodySmall)
                Text("Histórico completo do veículo · não representa uma previsão de autonomia.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } }
        }
    }
}
