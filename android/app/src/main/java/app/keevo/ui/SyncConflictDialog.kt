package app.keevo.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.keevo.core.Ledger
import app.keevo.core.Money
import app.keevo.core.sync.AggregateKey
import app.keevo.sync.ConflictChoice
import app.keevo.sync.ConflictPreview
import kotlinx.serialization.json.*

@Composable internal fun SyncConflictDialog(
    preview: ConflictPreview, ledger: Ledger?, busy: Boolean, dismiss: () -> Unit,
    confirm: (Map<AggregateKey, ConflictChoice>) -> Unit
) {
    val choices = remember(preview) { mutableStateMapOf<AggregateKey, ConflictChoice>() }
    AlertDialog(onDismissRequest = { if (!busy) dismiss() }, title = { Text("Comparar lançamentos") }, text = {
        LazyColumn(Modifier.heightIn(max = 480.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            item { Text("Escolha uma versão por lançamento. Uma revisão posterior pode exigir nova comparação.") }
            items(preview.expenses, key = { it.key.id }) { conflict ->
                val local = conflict.local?.body
                val server = conflict.server?.body
                val fields = (local.orEmpty().keys + server.orEmpty().keys).filter { local?.get(it) != server?.get(it) && it != "id" }
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    HorizontalDivider()
                    val identity = local ?: server
                    val title = identity?.get("description")?.jsonPrimitive?.contentOrNull?.takeIf(String::isNotBlank)
                        ?: displayField("categoryId", identity?.get("categoryId"), ledger)
                    Text(title, style = MaterialTheme.typography.titleMedium)
                    identity?.get("occurredAt")?.jsonPrimitive?.contentOrNull?.let {
                        Text(it, style = MaterialTheme.typography.labelSmall)
                    }
                    Text("Revisão recebida ${conflict.revision}", style = MaterialTheme.typography.labelSmall)
                    for (field in fields) {
                        Text(fieldNames[field] ?: field, style = MaterialTheme.typography.labelLarge)
                        Text("Local · " + if (local == null) "Excluído" else displayField(field, local[field], ledger),
                            style = MaterialTheme.typography.bodySmall)
                        Text("Servidor · " + if (server == null) "Excluído" else displayField(field, server[field], ledger),
                            style = MaterialTheme.typography.bodySmall)
                    }
                    for ((choice, label) in listOf(
                        ConflictChoice.LOCAL to when {
                            local == null -> "Manter exclusão local"
                            server == null -> "Manter local como novo lançamento"
                            else -> "Manter versão local"
                        },
                        ConflictChoice.SERVER to if (server == null) "Aceitar exclusão do servidor" else "Manter versão do servidor"
                    )) {
                        val selected = choices[conflict.key] == choice
                        val enabled = !busy && (choice == ConflictChoice.SERVER || conflict.localAllowed)
                        Row(Modifier.fillMaxWidth().selectable(selected, enabled = enabled, role = Role.RadioButton,
                            onClick = { choices[conflict.key] = choice }).padding(vertical = 7.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            RadioButton(selected = selected, onClick = null, enabled = enabled)
                            Text(label)
                        }
                    }
                    if (!conflict.localAllowed) Text("A opção local exige permissão do operador.", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }, confirmButton = {
        TextButton(enabled = !busy && choices.size == preview.expenses.size, onClick = { confirm(choices.toMap()) }) { Text("Aplicar escolhas") }
    }, dismissButton = { TextButton(enabled = !busy, onClick = dismiss) { Text("Fechar") } })
}

private val fieldNames = mapOf(
    "space" to "Espaço", "categoryId" to "Categoria", "amountCents" to "Valor",
    "currency" to "Moeda", "occurredAt" to "Data", "zoneId" to "Fuso horário",
    "paymentId" to "Pagamento", "merchantId" to "Estabelecimento", "vehicleId" to "Veículo",
    "note" to "Observação", "place" to "Endereço", "latitude" to "Latitude", "longitude" to "Longitude",
    "fuelLiters" to "Volume", "odometer" to "Hodômetro", "fuelType" to "Combustível",
    "fullTank" to "Tanque cheio", "createdAt" to "Criação", "updatedAt" to "Última alteração",
    "entryKind" to "Tipo", "unitPrice" to "Preço unitário", "missedPrevious" to "Abastecimento anterior omitido",
    "importKey" to "Identidade de importação CSV", "driverId" to "Motorista", "fuelId" to "Combustível cadastrado",
    "fuelUnit" to "Unidade de combustível", "distanceUnit" to "Unidade de distância", "serviceItems" to "Procedimentos",
    "discountCents" to "Desconto", "reasonId" to "Motivo", "externalSource" to "Origem da importação",
    "timeKnown" to "Horário conhecido", "description" to "Descrição"
)

private fun displayField(field: String, value: JsonElement?, ledger: Ledger?): String {
    if (value == null || value == JsonNull) return "—"
    val hide = ledger?.preferences?.hideAmounts != false
    if (field in setOf("amountCents", "discountCents", "unitPrice") && hide) return "••••"
    if (field == "externalSource" && value is JsonObject) return value.entries.mapNotNull { (key, item) ->
        val raw = (item as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
        val label = when (key) {
            "provider" -> "Origem"
            "kind" -> "Tipo"
            "originalDate" -> "Data original"
            "suppliedTotal" -> "Total de origem"
            "suppliedPrice" -> "Preço de origem"
            "originalPayment" -> "Pagamento de origem"
            "originalDriver" -> "Motorista de origem"
            else -> key
        }
        "$label · ${if (hide && key in setOf("suppliedTotal", "suppliedPrice")) "••••" else raw}"
    }.joinToString("\n").ifBlank { "—" }
    if (field == "serviceItems" && value is JsonArray) return value.joinToString("\n") { item ->
        val name = item.jsonObject["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val amount = item.jsonObject["amountCents"]?.jsonPrimitive?.longOrNull
        if (hide || amount == null) name else "$name · ${Money.format(amount)}"
    }.ifBlank { "—" }
    if (value !is JsonPrimitive) return "Dados vinculados"
    val raw = value.content
    if (field in setOf("amountCents", "discountCents")) return value.longOrNull?.let(Money::format) ?: "—"
    return when (field) {
        "categoryId" -> ledger?.categories?.find { it.id == raw }?.name
        "paymentId" -> ledger?.payments?.find { it.id == raw }?.label
        "merchantId" -> ledger?.merchants?.find { it.id == raw }?.name
        "vehicleId" -> ledger?.vehicles?.find { it.id == raw }?.name
        "driverId" -> ledger?.drivers?.find { it.id == raw }?.name
        "fuelId" -> ledger?.fuels?.find { it.id == raw }?.name
        "reasonId" -> ledger?.reasons?.find { it.id == raw }?.name
        else -> if (!value.isString) value.booleanOrNull?.let { if (it) "Sim" else "Não" } else null
    } ?: raw.ifBlank { "—" }
}
