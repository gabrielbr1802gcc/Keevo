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

@Composable fun DrivvoJsonImportScreen(ledger: Ledger, document: DrivvoJsonDocument, busy: Boolean, onClose: () -> Unit, onImport: (DrivvoJsonOptions) -> Unit, onManageVehicles: () -> Unit) {
    var scope by remember { mutableStateOf("local") }
    var mappings by remember { mutableStateOf(ledger.vehicleMappings.filter { it.scope == "local" }.associate { it.externalVehicleId to it.vehicleId }) }
    var drivers by remember { mutableStateOf(emptyMap<String, String>()) }
    var zone by remember { mutableStateOf(java.time.ZoneId.systemDefault().id) }
    var derive by remember { mutableStateOf(false) }; var skip by remember { mutableStateOf(false) }; var shared by remember { mutableStateOf(false) }; var includeCsv by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }; var preview by remember { mutableStateOf<DrivvoJsonPreview?>(null) }; var error by remember { mutableStateOf("") }; var loading by remember { mutableStateOf(false) }
    val options = DrivvoJsonOptions(mappings, scope, zoneId = zone, driverMappings = drivers, deriveMissingVolume = derive, skipInvalid = skip, allowSharedDestination = shared, includePossibleCsvDuplicates = includeCsv)
    LaunchedEffect(ledger, document, options) {
        loading = true; preview = null; error = ""
        try { preview = withContext(Dispatchers.Default) { DrivvoJson.preview(ledger, document, options) } } catch (e: Exception) { error = e.message ?: "Não foi possível preparar a prévia." } finally { loading = false }
    }
    FullPage("JSON do Drivvo", onClose) { padding ->
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Heading("Revisar importação", "${document.recordCount} registros · ${document.vehicleIds.size} veículos de origem")
            TextEntry(scope, { value -> scope = value.take(120); mappings = ledger.vehicleMappings.filter { it.scope == value }.associate { it.externalVehicleId to it.vehicleId } }, "Escopo de origem", supporting = "Use o mesmo rótulo nas próximas importações desta conta. Sem e-mail ou login.")
            document.vehicleIds.forEachIndexed { index, source -> Choice("Veículo de origem ${index + 1} · ID $source", mappings[source] ?: "", listOf("" to "Selecione um veículo existente") + ledger.vehicles.filter { !it.archived }.map { it.id to it.name }, { mappings = mappings + (source to it) }) }
            TextButton(onClick = onManageVehicles) { Text("Configurações → Veículos") }
            FoldSection("Motoristas de origem (opcional)") {
                document.drivers.forEach { driver ->
                    Choice(driver.name, drivers[driver.id] ?: "", listOf("" to "Preservar nome, sem associação") + ledger.drivers.filter { !it.archived }.map { it.id to it.name }, { target -> drivers = if (target.isBlank()) drivers - driver.id else drivers + (driver.id to target) })
                }
            }
            TextEntry(zone, { zone = it }, "Fuso das datas sem offset")
            Toggle("Confirmo destinos compartilhados", shared, { shared = it }, "Só ative se quiser unir dois veículos de origem no mesmo veículo Keevo.")
            Toggle("Derivar volumes ausentes", derive, { derive = it }, "Somente líquidos, preço positivo, um combustível e sem desconto. Total ÷ preço, com 3 casas decimais; a origem derivada fica registrada.")
            Text("Datas sem fuso usam ${options.zoneId}. Datas sem hora ficam identificadas como horário desconhecido. data_acao nunca substitui a data do evento.", style = MaterialTheme.typography.bodySmall)
            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
            preview?.let { result ->
                Text("${result.added} válidos para importar · ${result.duplicates} já importados · ${result.conflicts} conflitos · ${result.possibleCsvDuplicates} possíveis duplicados CSV", style = MaterialTheme.typography.titleSmall)
                Text(if (ledger.preferences.hideAmounts) "R$ ••••" else Money.format(result.totalCents), style = MaterialTheme.typography.headlineSmall)
                Text("${result.merchants} estabelecimentos novos · ${result.procedures} procedimentos · ${result.derivedVolumes} volumes derivados", style = MaterialTheme.typography.bodySmall)
                result.warnings.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
                result.issues.take(15).forEach { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                if (result.issues.size > 15) Text("Mais ${result.issues.size - 15} registros com problemas.")
                if (result.conflicts > 0) Text("Registros alterados na origem são mantidos fora desta importação. Seus registros existentes, inclusive edições locais, não serão substituídos.", style = MaterialTheme.typography.bodySmall)
                if (result.possibleCsvDuplicates > 0) Toggle("Importar também os candidatos a duplicidade CSV", includeCsv, { includeCsv = it }, "Não há identidade inequívoca entre CSV e JSON. Revise o histórico antes de confirmar.")
                if (result.issues.isNotEmpty() || result.conflicts > 0 || (result.possibleCsvDuplicates > 0 && !includeCsv)) Toggle("Importar apenas os válidos sem conflito", skip, { skip = it })
                Button(enabled = !busy && !loading && result.added > 0 && (skip || (result.issues.isEmpty() && result.conflicts == 0 && (result.possibleCsvDuplicates == 0 || includeCsv))), onClick = { confirm = true }, modifier = Modifier.fillMaxWidth()) { Text("Revisar e importar") }
            }
        }
    }
    if (confirm) AlertDialog(onDismissRequest = { confirm = false }, title = { Text("Confirmar importação JSON?") }, text = { Text("${preview?.added} eventos serão acrescentados. O banco atual não será substituído. Nenhum veículo ou motorista será criado por este fluxo.") }, confirmButton = { TextButton(onClick = { confirm = false; onImport(options) }) { Text("Importar") } }, dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancelar") } })
}
