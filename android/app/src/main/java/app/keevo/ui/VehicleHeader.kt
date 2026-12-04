package app.keevo.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.keevo.core.*

fun Vehicle.icon() = when(type) { VehicleType.MOTORCYCLE -> Icons.Rounded.TwoWheeler; VehicleType.TRUCK -> Icons.Rounded.LocalShipping; VehicleType.UTILITY -> Icons.Rounded.AirportShuttle; else -> Icons.Rounded.DirectionsCar }
@Composable fun VehicleHeader(ledger: Ledger, onSelect: (String) -> Unit, onManage: () -> Unit, modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    val vehicle = ledger.vehicles.find { it.id == ledger.preferences.selectedVehicleId && !it.archived } ?: ledger.vehicles.firstOrNull { !it.archived }
    Box(modifier) {
        Surface(onClick = { if (vehicle == null) onManage() else open = true }, shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.surfaceVariant) {
            Row(Modifier.padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                Icon(vehicle?.icon() ?: Icons.Rounded.DirectionsCar, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.secondary)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(vehicle?.name ?: "Selecione um veículo", style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val km = vehicle?.let { Reminders.latestOdometer(ledger, it.id)?.toPlainString() ?: it.initialOdometer }
                    val detail = vehicle?.let { v -> listOfNotNull(listOf(v.model, v.modelYear?.toString().orEmpty()).filter(String::isNotBlank).joinToString(" ").takeIf(String::isNotBlank), km?.let { "$it ${v.distanceUnit.symbol}" }).joinToString(" · ") }.orEmpty()
                    Text(detail.ifBlank { if (vehicle == null) "Configurações → Veículos" else "Selecionar veículo" }, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Icon(Icons.Rounded.ExpandMore, "Selecionar veículo", Modifier.size(16.dp))
            }
        }
        DropdownMenu(open, { open = false }) {
            ledger.vehicles.filter { !it.archived }.forEach { v -> DropdownMenuItem(text = { Text(v.name) }, leadingIcon = { Icon(if (v.id == vehicle?.id) Icons.Rounded.CheckCircle else v.icon(), null) }, onClick = { open = false; onSelect(v.id) }) }
            HorizontalDivider(); DropdownMenuItem(text = { Text("Configurações → Veículos") }, onClick = { open = false; onManage() })
        }
    }
}
