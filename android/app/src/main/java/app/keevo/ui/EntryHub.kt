package app.keevo.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.keevo.core.*

fun EntryKind.title(): String = when (this) { EntryKind.HOME -> "Casa"; EntryKind.FUEL -> "Abastecimento"; EntryKind.SERVICE -> "Serviços"; EntryKind.FOOD -> "Alimentação"; EntryKind.OTHER -> "Outras" }
fun EntryKind.icon() = when (this) { EntryKind.HOME -> Icons.Rounded.Home; EntryKind.FUEL -> Icons.Rounded.LocalGasStation; EntryKind.SERVICE -> Icons.Rounded.Build; EntryKind.FOOD -> Icons.Rounded.Restaurant; EntryKind.OTHER -> Icons.Rounded.MoreHoriz }

@Composable fun EntryHub(space: Space?, onClose: () -> Unit, onSelect: (EntryKind) -> Unit, onReminder: () -> Unit) {
    val order = if (space == Space.CAR) listOf(EntryKind.FUEL, EntryKind.SERVICE, EntryKind.HOME, EntryKind.FOOD, EntryKind.OTHER) else listOf(EntryKind.HOME, EntryKind.FOOD, EntryKind.FUEL, EntryKind.SERVICE, EntryKind.OTHER)
    val context = LocalContext.current
    val reduced = android.provider.Settings.Global.getFloat(context.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    var visible by remember { mutableStateOf(reduced) }
    LaunchedEffect(Unit) { visible = true }
    FullPage("Adicionar", onClose) { padding ->
        AnimatedVisibility(visible, enter = fadeIn(tween(if (reduced) 0 else 190)) + scaleIn(tween(if (reduced) 0 else 190), initialScale = .97f) + slideInVertically(tween(if (reduced) 0 else 190)) { it / 24 }) {
        LazyVerticalGrid(GridCells.Adaptive(145.dp), Modifier.padding(padding), contentPadding = PaddingValues(20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item(span = { GridItemSpan(maxLineSpan) }) { Heading("O que você quer registrar?", "Um caminho rápido para cada tipo de lançamento.") }
            items(order) { kind ->
                Card(onClick = { onSelect(kind) }, shape = RoundedCornerShape(24.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                    Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                        Icon(kind.icon(), null, Modifier.size(30.dp), tint = if (kind in listOf(EntryKind.FUEL, EntryKind.SERVICE)) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary)
                        Text(kind.title(), style = MaterialTheme.typography.titleMedium)
                        Text(when (kind) { EntryKind.HOME -> "Água, luz, aluguel"; EntryKind.FUEL -> "Preço, litros e total"; EntryKind.SERVICE -> "Manutenção e taxas"; EntryKind.FOOD -> "Mercado e refeições"; EntryKind.OTHER -> "Demais despesas" }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            item { Card(onClick = onReminder, shape = RoundedCornerShape(24.dp)) { Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) { Icon(Icons.Rounded.NotificationsNone, null, Modifier.size(30.dp), tint = MaterialTheme.colorScheme.primary); Text("Lembrete", style = MaterialTheme.typography.titleMedium); Text("Por data ou km", style = MaterialTheme.typography.bodySmall) } } }
        }
        }
    }
}
