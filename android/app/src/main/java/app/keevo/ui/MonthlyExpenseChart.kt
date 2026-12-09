package app.keevo.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.keevo.core.*
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable fun MonthlyExpenseChart(months: List<MonthlyExpense>, hidden: Boolean) {
    val width = (80f * LocalDensity.current.fontScale.coerceAtLeast(1f)).dp
    val max = months.maxOfOrNull { it.cents } ?: 1L
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Despesas por mês", style = MaterialTheme.typography.titleMedium)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(months, key = { it.month.toString() }) { point ->
                val label = point.month.format(DateTimeFormatter.ofPattern("MMM/yy", Locale.forLanguageTag("pt-BR")))
                Column(Modifier.width(width).semantics { contentDescription = "$label: ${if (hidden) "valor oculto" else Money.format(point.cents)}" }, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(if (hidden) "••••" else Money.format(point.cents), style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Box(Modifier.height(108.dp).fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
                        Box(Modifier.width(28.dp).height((108f * point.cents.toFloat() / max.coerceAtLeast(1).toFloat()).dp).background(Brush.verticalGradient(listOf(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.secondary)), RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp)))
                    }
                    Text(label, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}
