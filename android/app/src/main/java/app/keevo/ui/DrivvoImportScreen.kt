package app.keevo.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.keevo.core.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable fun DrivvoImportScreen(ledger: Ledger, document: CsvDocument, busy: Boolean, onClose: () -> Unit, onImport: (CsvOptions) -> Unit, onManageVehicles: () -> Unit = {}) {
    var vehicle by remember { mutableStateOf(ledger.preferences.selectedVehicleId ?: ledger.vehicles.firstOrNull { !it.archived }?.id ?: "") }
    var payment by remember { mutableStateOf("unknown-import") }
    var dayFirst by remember { mutableStateOf(true) }
    var comma by remember { mutableStateOf(true) }
    var confirmedUnits by remember { mutableStateOf(false) }
    var includeJson by remember { mutableStateOf(false) }
    var skip by remember { mutableStateOf(false) }
    var mappings by remember { mutableStateOf(document.tables.mapIndexed { i, table -> i to table.mapping }.toMap()) }
    var preview by remember { mutableStateOf<CsvPreview?>(null) }
    var error by remember { mutableStateOf("") }
    var mappingOpen by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    var previewing by remember { mutableStateOf(false) }
    val options = CsvOptions(vehicle, payment, dayFirst, comma, skip, mappings, includePossibleJsonDuplicates = includeJson)
    LaunchedEffect(ledger, options) {
        preview = null; error = ""; previewing = true
        try { preview = withContext(Dispatchers.Default) { DrivvoCsv.preview(ledger, document, options) } }
        catch (e: Exception) { error = e.message ?: "Não foi possível validar este CSV." }
        finally { previewing = false }
    }
    FullPage("Importar CSV do Drivvo", onClose) { padding ->
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Heading("Confira antes de trazer", "A importação acrescenta registros ao veículo escolhido. Seu histórico atual é preservado.")
            Choice("Veículo de destino", vehicle, ledger.vehicles.filter { !it.archived }.map { it.id to it.name }, { vehicle = it })
            TextButton(onClick = onManageVehicles) { Text("Configurações → Veículos") }
            Choice("Pagamento para os registros", payment, listOf("unknown-import" to "Não informado no CSV") + ledger.payments.filter { !it.archived }.map { it.id to it.label }, { payment = it })
            Text("O CSV não altera seus cartões. Escolha um pagamento apenas se ele servir para todos estes registros.", style = MaterialTheme.typography.bodySmall)
            Choice("Números do arquivo", comma, listOf(true to "1.234,56 (vírgula decimal)", false to "1,234.56 (ponto decimal)"), { comma = it })
            Text("Datas sem fuso usam o horário local deste celular; sem hora, são registradas às 00:00.", style = MaterialTheme.typography.bodySmall)
            Choice("Ordem das datas", dayFirst, listOf(true to "Dia / mês / ano", false to "Mês / dia / ano"), { dayFirst = it })
            Toggle("O arquivo usa reais, km e litros", confirmedUnits, { confirmedUnits = it }, "Milhas, galões, horas e outras moedas ainda não são convertidos.")
            OutlinedButton(onClick = { mappingOpen = !mappingOpen }, modifier = Modifier.fillMaxWidth()) { Text(if (mappingOpen) "Ocultar associação de colunas" else "Conferir / ajustar colunas") }
            if (mappingOpen) document.tables.forEachIndexed { index, table ->
                Heading(table.title, "${table.rows.size} registros")
                CsvField.entries.forEach { field -> Choice(field.label, mappings[index]?.get(field) ?: -1, listOf(-1 to "Não presente") + table.headers.mapIndexed { i, header -> i to header }, { column -> mappings = mappings + (index to (mappings[index].orEmpty().toMutableMap().apply { if (column < 0) remove(field) else put(field, column) })) }) }
            }
            if (previewing) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
            preview?.let { result ->
                Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("${result.added} novos lançamentos", style = MaterialTheme.typography.titleLarge)
                    Text(if (ledger.preferences.hideAmounts) "R$ ••••" else Money.format(result.addedTotal), style = MaterialTheme.typography.headlineSmall)
                    Text("${result.duplicates} duplicados · ${result.issues.size} linhas com problema")
                    if (result.ignored > 0) Text("${result.ignored} linhas fora das tabelas suportadas (incluindo títulos e metadados).", style = MaterialTheme.typography.bodySmall)
                } }
                result.issues.take(12).forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
                if (result.issues.size > 12) Text("E mais ${result.issues.size - 12} linhas com problemas.")
                if (result.possibleJsonDuplicates > 0) Toggle("Incluir possíveis duplicados JSON", includeJson, { includeJson = it }, "${result.possibleJsonDuplicates} candidatos. Não há identidade inequívoca entre os dois formatos.")
                if (result.issues.isNotEmpty() || (result.possibleJsonDuplicates > 0 && !includeJson)) Toggle("Importar somente as linhas válidas", skip, { skip = it }, "As linhas com problema ficam de fora. Guarde o CSV original para corrigi-las depois.")
                result.ledger.expenses.takeLast(result.added.coerceAtMost(4)).takeIf { result.added > 0 }?.forEach { expense -> Text("${expense.occurredAt.take(10)} · ${if (ledger.preferences.hideAmounts) "••••" else Money.format(expense.amountCents)} · ${expense.fuelLiters?.let { "$it L" } ?: "Serviço / despesa"}", style = MaterialTheme.typography.bodySmall) }
                Button(enabled = !busy && !previewing && confirmedUnits && result.added > 0 && ((result.issues.isEmpty() && (result.possibleJsonDuplicates == 0 || includeJson)) || skip), onClick = { confirm = true }, modifier = Modifier.fillMaxWidth()) { Text("Importar ${result.added} lançamentos") }
            }
            Text("Compatível com tabelas de abastecimentos, serviços e despesas em português ou inglês. Se o formato não for reconhecido, nenhum registro é salvo.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    if (confirm) AlertDialog(onDismissRequest = { confirm = false }, title = { Text("Confirmar importação?") }, text = { Text("Serão adicionados ${preview?.added} lançamentos. Nenhum registro atual será removido. Um CSV importado novamente não duplica seus registros importados.") }, confirmButton = { TextButton(onClick = { confirm = false; onImport(options) }) { Text("Importar") } }, dismissButton = { TextButton(onClick = { confirm = false }) { Text("Voltar à prévia") } })
}
