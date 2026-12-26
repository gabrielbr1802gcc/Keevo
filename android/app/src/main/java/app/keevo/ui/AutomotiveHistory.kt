package app.keevo.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.keevo.core.*
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable fun AutomotiveHistory(ledger: Ledger, onEdit: (String) -> Unit, onAdd: (() -> Unit)?, onFilter: () -> Unit, onManage: () -> Unit, query: String = "") {
    val effective = Automotive.effectiveFilters(ledger)
    val selected = remember(ledger, query) { HistorySearch.select(ledger, query).sortedByDescending { OffsetDateTime.parse(it.occurredAt).toInstant() }.let { if (ledger.preferences.newestFirst) it else it.reversed() } }
    val selectedIds = selected.map { it.id }.toSet()
    val grouped = selected.groupBy { YearMonth.from(OffsetDateTime.parse(it.occurredAt).atZoneSameInstant(ZoneId.systemDefault())) }
    val ids = effective.vehicleIds
    val reminders = ledger.reminders.filter { !it.completed && it.space == Space.CAR && it.vehicleId in ids }.sortedBy { it.dueDate ?: "9999" }.take(2)
    val intervals = ids.flatMap { FuelStats.segments(ledger, it) }.associateBy { it.endId }
    val monthFormat = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.forLanguageTag("pt-BR"))
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(0.dp)) {
        if (ledger.vehicles.none { !it.archived } && selected.isEmpty()) item {
            Column(Modifier.padding(vertical = 24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) { Heading("Seu primeiro veículo", "Cadastre em Configurações para começar."); Button(onClick = onManage) { Text("Configurações → Veículos") } }
        } else {
            item { Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { Text("Histórico", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f)); TextButton(onClick = onFilter) { Text("Filtros") } } }
            if (reminders.isNotEmpty()) item { Column(Modifier.fillMaxWidth().padding(bottom = 8.dp)) { reminders.forEach { reminder -> Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) { Icon(Icons.Rounded.NotificationsNone, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.secondary); Text(reminder.title, Modifier.weight(1f), style = MaterialTheme.typography.labelMedium); Text(reminder.dueDate?.let { LocalDate.parse(it).format(DateTimeFormatter.ofPattern("dd/MM")) } ?: "${reminder.dueOdometer} ${ledger.vehicles.find { it.id == reminder.vehicleId }?.distanceUnit?.symbol ?: "km"}", style = MaterialTheme.typography.labelSmall) } } } }
            if (selected.isEmpty()) item { EmptyState("Nenhum lançamento", if (onAdd == null) "Ajuste os filtros ou sincronize o histórico." else "Adicione um registro ou ajuste os filtros.", onAdd) }
            grouped.forEach { (month, rows) ->
                val summary = AutomotiveMetrics.calculate(ledger, rows)
                val previousRows = selected.filter { YearMonth.from(OffsetDateTime.parse(it.occurredAt).atZoneSameInstant(ZoneId.systemDefault())) == month.minusMonths(1) }
                item(key = "month-$month") {
                    Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = MaterialTheme.shapes.small, modifier = Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 6.dp)) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(month.format(monthFormat).replaceFirstChar(Char::titlecase), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                            Text(listOfNotNull(if (ledger.preferences.hideAmounts) "••••" else Money.format(summary.totalCents), summary.distance?.let { "$it ${summary.distanceUnit?.symbol}" }, summary.economy?.let { "$it ${summary.distanceUnit?.symbol}/L" }).joinToString(" · "), style = MaterialTheme.typography.bodyMedium)
                            summary.costPerDistance?.takeUnless { ledger.preferences.hideAmounts }?.let { Text("R$ $it/${summary.distanceUnit?.symbol} · distância observada", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                            if (previousRows.isNotEmpty() && !ledger.preferences.hideAmounts && (ledger.filters.from.isBlank() || LocalDate.parse(ledger.filters.from) <= month.minusMonths(1).atDay(1)) && (ledger.filters.until.isBlank() || LocalDate.parse(ledger.filters.until) >= month.atEndOfMonth())) { val delta = summary.totalCents - Money.sum(previousRows); Text("${if (delta > 0) "+" else ""}${Money.format(delta)} em gastos vs. mês anterior selecionado", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        }
                    }
                }
                itemsIndexed(rows, key = { _, row -> row.id }) { index, expense ->
                    val kind = kindOf(ledger, expense); val fuel = kind == EntryKind.FUEL
                    val title = if (fuel) expense.fuelType.ifBlank { "Abastecimento" } else expense.serviceItems.firstOrNull()?.name ?: ledger.categories.find { it.id == expense.categoryId }?.name ?: "Serviço"
                    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                        Box(Modifier.width(28.dp).fillMaxHeight(), contentAlignment = Alignment.Center) {
                            Box(Modifier.width(2.dp).fillMaxHeight().background(MaterialTheme.colorScheme.outline.copy(alpha = .5f)))
                            Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceVariant) { Icon(if (fuel) Icons.Rounded.LocalGasStation else Icons.Rounded.Build, null, Modifier.padding(5.dp).size(16.dp), tint = if (fuel) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary) }
                        }
                        Column(Modifier.weight(1f).clickable { onEdit(expense.id) }.padding(start = 10.dp, top = 10.dp, bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(title + if (expense.serviceItems.size > 1) " +${expense.serviceItems.size - 1}" else "", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                Text(if (ledger.preferences.hideAmounts) "••••" else Money.format(expense.amountCents), style = MaterialTheme.typography.titleSmall)
                            }
                            val associated = intervals[expense.id]?.takeIf { segment -> segment.expenseIds.all { id -> id in selectedIds } }
                            Text(listOfNotNull(expense.odometer?.let { "$it ${expense.distanceUnit.symbol}" }, expense.fuelLiters?.let { "$it ${expense.fuelUnit.symbol}" }, expense.unitPrice?.takeUnless { ledger.preferences.hideAmounts }?.let { "R$ $it/${expense.fuelUnit.symbol}" }, associated?.let { "${it.kmPerLiter} ${it.distanceUnit.symbol}/L" }).joinToString(" · "), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Row {
                                if (ledger.preferences.showMerchant) Text(ledger.merchants.find { it.id == expense.merchantId }?.name.orEmpty(), Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) else Spacer(Modifier.weight(1f))
                                Text(OffsetDateTime.parse(expense.occurredAt).atZoneSameInstant(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern(if (ledger.preferences.showTime && expense.timeKnown) "dd/MM HH:mm" else "dd/MM")), style = MaterialTheme.typography.labelSmall)
                            }
                            if (ledger.preferences.showDriver) ledger.drivers.find { it.id == expense.driverId }?.let { Text(it.name, style = MaterialTheme.typography.labelSmall) }
                            if (ledger.preferences.showPayment) { val payment = ledger.payments.find { it.id == expense.paymentId }; Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) { PaymentDot(payment); Text(payment?.label.orEmpty(), style = MaterialTheme.typography.labelSmall) } }
                            if (index != rows.lastIndex) HorizontalDivider(Modifier.padding(top = 6.dp), color = MaterialTheme.colorScheme.outline.copy(alpha = .2f))
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(28.dp)) }
        }
    }
}
