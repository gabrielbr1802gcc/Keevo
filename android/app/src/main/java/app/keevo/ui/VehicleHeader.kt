package app.keevo.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.keevo.core.*

fun Vehicle.icon() = when(type) { VehicleType.MOTORCYCLE -> Icons.Rounded.TwoWheeler; VehicleType.TRUCK -> Icons.Rounded.LocalShipping; VehicleType.UTILITY -> Icons.Rounded.AirportShuttle; else -> Icons.Rounded.DirectionsCar }
@Composable fun VehicleHeader(ledger: Ledger, onManage: () -> Unit, modifier: Modifier = Modifier) {
    val vehicle = ledger.vehicles.find { it.id == ledger.preferences.selectedVehicleId && !it.archived } ?: ledger.vehicles.firstOrNull { !it.archived }
    // Generic local symbols avoid network requests and redistributing manufacturer trademarks.
    Surface(onClick = onManage, modifier = modifier.semantics { contentDescription = "Abrir veículos" }, color = MaterialTheme.colorScheme.background, shape = MaterialTheme.shapes.small) {
        Row(Modifier.heightIn(min = 48.dp).padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(vehicle?.icon() ?: Icons.Rounded.DirectionsCar, null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.secondary)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(vehicle?.brand?.takeIf(String::isNotBlank) ?: vehicle?.name ?: "Veículos", style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val km = vehicle?.let { Reminders.latestOdometer(ledger, it.id) }?.let { java.text.NumberFormat.getNumberInstance(java.util.Locale.forLanguageTag("pt-BR")).format(it) }
                val detail = vehicle?.let { v -> listOfNotNull(listOfNotNull(v.type.takeUnless { it == VehicleType.UNSPECIFIED }?.label(), (v.modelYear ?: v.manufactureYear)?.toString()).joinToString(" ").takeIf(String::isNotBlank), km?.let { "$it ${v.distanceUnit.symbol}" }).joinToString(" · ") }.orEmpty()
                if (detail.isNotBlank() || vehicle == null) Text(detail.ifBlank { "Cadastrar veículo" }, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
