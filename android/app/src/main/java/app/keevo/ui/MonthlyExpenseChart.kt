package app.keevo.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.keevo.core.*
import kotlin.math.atan2

private fun groupColor(id: String): Color {
    val colors = listOf(0xFFB8B2FF, 0xFF6ED7B5, 0xFF87CEEB, 0xFFFFBD80, 0xFFFF8FA3, 0xFFCFB99E, 0xFF9FC58B, 0xFFE0B3F4)
    val slot = when (id) { "car" -> 0; "home" -> 1; "other" -> 4; else -> 2 + (id.hashCode().toLong().let { if (it < 0) -it else it } % 6).toInt() }
    return Color(colors[slot])
}

@Composable fun DistributionChart(ledger: Ledger, groups: List<SpendingGroup>, hidden: Boolean) {
    var chosen by rememberSaveable { mutableStateOf<String?>(null) }
    val total = remember(groups) { groups.fold(0L) { sum, g -> Math.addExact(sum, g.cents) } }
    val enlarged = LocalDensity.current.fontScale > 1.3f
    val selected = groups.find { it.id == chosen }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Distribuição dos gastos", style = MaterialTheme.typography.titleMedium)
        if (groups.isEmpty()) Text("Nenhum gasto neste período", style = MaterialTheme.typography.bodyMedium)
        else {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Canvas(Modifier.size(180.dp).semantics { contentDescription = "Distribuição dos gastos; selecione um grupo na legenda" }.pointerInput(groups) {
                    detectTapGestures { point ->
                        val dx = point.x - size.width / 2f; val dy = point.y - size.height / 2f
                        val radius = kotlin.math.sqrt(dx * dx + dy * dy)
                        if (radius in size.width * .29f..size.width * .5f) {
                            val angle = ((Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())) + 450) % 360).toFloat()
                            var end = 0f
                            chosen = groups.firstOrNull { end += it.cents.toDouble().div(total).times(360).toFloat(); angle <= end }?.id
                        }
                    }
                }) {
                    val stroke = 30.dp.toPx(); val inset = stroke / 2
                    var start = -90f
                    groups.forEach { group ->
                        val sweep = (group.cents.toDouble() / total * 360).toFloat()
                        drawArc(groupColor(group.id), start, sweep, false, topLeft = Offset(inset, inset), size = Size(size.width - stroke, size.height - stroke), style = Stroke(if (chosen == group.id) stroke + 4.dp.toPx() else stroke))
                        start += sweep
                    }
                }
                Text(if (hidden) "••••" else Money.format(total), modifier = Modifier.width(108.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center, style = MaterialTheme.typography.titleSmall)
            }
            groups.forEach { group ->
                TextButton(onClick = { chosen = if (chosen == group.id) null else group.id }, modifier = Modifier.fillMaxWidth()) {
                    Box(Modifier.size(12.dp).background(groupColor(group.id), androidx.compose.foundation.shape.CircleShape))
                    Spacer(Modifier.width(8.dp))
                    if (enlarged) Column(Modifier.weight(1f)) {
                        Text(group.label)
                        Text(if (hidden) "••••" else "${Money.format(group.cents)} · ${ReportCharts.share(group.cents, total).replace('.', ',')}%")
                    } else {
                        Text(group.label, Modifier.weight(1f))
                        Text(if (hidden) "••••" else "${Money.format(group.cents)} · ${ReportCharts.share(group.cents, total).replace('.', ',')}%")
                    }
                }
            }
            if (selected != null) SpendingDetails(ledger, selected.label, selected.expenses, hidden)
        }
    }
}

@Composable fun SpendingDetails(ledger: Ledger, title: String, expenses: List<Expense>, hidden: Boolean) {
    var count by rememberSaveable(title) { mutableIntStateOf(25) }
    var expanded by rememberSaveable(title) { mutableStateOf(false) }
    val details = remember(ledger.categories, expenses) { SpendingReports.details(ledger, expenses) }
    val total = remember(expenses) { Money.sum(expenses) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        HorizontalDivider()
        Text(title, style = MaterialTheme.typography.titleSmall)
        details.forEach { group ->
            Row(Modifier.fillMaxWidth()) {
                Text(group.label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                Text(if (hidden) "••••" else "${Money.format(group.cents)} · ${ReportCharts.share(group.cents, total).replace('.', ',')}%", style = MaterialTheme.typography.bodyMedium)
            }
        }
        TextButton(onClick = { expanded = !expanded }) { Text(if (expanded) "Recolher lançamentos" else "Ver ${expenses.size} lançamentos") }
        if (expanded) expenses.sortedByDescending { java.time.OffsetDateTime.parse(it.occurredAt).toInstant() }.take(count).forEach { expense ->
            Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                Text(expense.description.ifBlank { ledger.categories.find { it.id == expense.categoryId }?.name ?: "Despesa" }, style = MaterialTheme.typography.bodyMedium)
                Text(expense.occurredAt.take(10) + " · " + if (hidden) "••••" else Money.format(expense.amountCents), style = MaterialTheme.typography.bodySmall)
            }
        }
        if (expanded && count < expenses.size) TextButton(onClick = { count += 25 }) { Text("Ver mais lançamentos") }
    }
}

/** Twelve columns always fit the viewport. Detail selectors remain accessible at large font sizes. */
@Composable fun ExpenseColumns(ledger: Ledger, columns: List<ExpenseColumn>, hidden: Boolean, title: String) {
    var selectedKey by rememberSaveable { mutableStateOf<String?>(null) }
    var page by rememberSaveable { mutableIntStateOf(0) }
    val enlarged = LocalDensity.current.fontScale > 1.3f
    val pageSize = if (columns.all { it.key.length == 4 }) 6 else 12
    val pageCount = (columns.size + pageSize - 1) / pageSize
    val currentPage = page.coerceIn(0, (pageCount - 1).coerceAtLeast(0))
    val visible = columns.drop(currentPage * pageSize).take(pageSize)
    val max = columns.maxOfOrNull { it.cents }?.coerceAtLeast(1) ?: 1
    val stacks = remember(ledger.categories, visible) { visible.map { SpendingReports.groups(ledger, it.expenses) } }
    val selected = columns.find { it.key == selectedKey }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Text(if (hidden) "Valores ocultos" else "Escala até ${Money.format(max)}", style = MaterialTheme.typography.labelSmall)
        Canvas(Modifier.fillMaxWidth().height(148.dp).semantics { contentDescription = "$title; selecione um período nos botões abaixo" }.pointerInput(visible) {
            detectTapGestures { p -> if (visible.isNotEmpty()) selectedKey = visible[(p.x / size.width * visible.size).toInt().coerceIn(0, visible.lastIndex)].key }
        }) {
            if (visible.isNotEmpty()) {
                val slot = size.width / visible.size
                repeat(4) { index -> val y = size.height * index / 3f; drawLine(Color.Gray.copy(alpha = .25f), Offset(0f, y), Offset(size.width, y)) }
                visible.forEachIndexed { index, column ->
                    var bottom = size.height
                    stacks[index].forEach { group ->
                        val height = (size.height * group.cents.toDouble() / max).toFloat()
                        drawRect(groupColor(group.id), Offset(index * slot + slot * .18f, bottom - height), Size(slot * .64f, height))
                        bottom -= height
                    }
                    if (column.key == selectedKey) drawRect(Color.Gray, Offset(index * slot + slot * .1f, 0f), Size(slot * .8f, size.height), style = Stroke(2.dp.toPx()))
                }
            }
        }
        Row(Modifier.fillMaxWidth()) {
            visible.forEach { column -> Text(if (pageSize == 6 || !enlarged) column.label else column.label.take(1), Modifier.weight(1f).clearAndSetSemantics {}, textAlign = androidx.compose.ui.text.style.TextAlign.Center, style = MaterialTheme.typography.labelSmall) }
        }
        // Fixed grid replaces a horizontally scrolling list, including at increased font scales.
        visible.chunked(6).forEach { row ->
            Row(Modifier.fillMaxWidth()) {
                row.forEach { column -> TextButton(onClick = { selectedKey = if (selectedKey == column.key) null else column.key }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(0.dp)) {
                    Text(column.label, style = MaterialTheme.typography.labelSmall, modifier = Modifier.semantics { contentDescription = "${column.label}: ${if (hidden) "valor oculto" else Money.format(column.cents)}" })
                } }
            }
        }
        if (pageCount > 1) Row {
            TextButton(enabled = currentPage > 0, onClick = { page = currentPage - 1 }) { Text("Anteriores") }
            Text("${currentPage + 1}/$pageCount", Modifier.padding(12.dp))
            TextButton(enabled = currentPage + 1 < pageCount, onClick = { page = currentPage + 1 }) { Text("Próximos") }
        }
        if (selected != null) {
            Text("${selected.key} · ${if (hidden) "••••" else Money.format(selected.cents)}", style = MaterialTheme.typography.titleSmall)
            if (selected.expenses.isEmpty()) Text("Sem lançamentos") else SpendingDetails(ledger, "Detalhes de ${selected.label}", selected.expenses, hidden)
        }
    }
}
