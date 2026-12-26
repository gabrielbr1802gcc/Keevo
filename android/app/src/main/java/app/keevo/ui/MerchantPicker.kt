package app.keevo.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import app.keevo.core.*

@Composable fun MerchantPicker(ledger: Ledger, stationsOnly: Boolean, busy: Boolean, onClose: () -> Unit, onSelect: (Merchant) -> Unit, onCreate: (Merchant, (Merchant) -> Unit) -> Unit, saveMessage: String? = null, sector: EntryKind = if (stationsOnly) EntryKind.FUEL else EntryKind.OTHER, canCreate: Boolean = true) {
    var query by rememberSaveable { mutableStateOf("") }
    var creating by rememberSaveable { mutableStateOf(false) }
    var dirtyCreate by rememberSaveable { mutableStateOf(false) }
    var discard by remember { mutableStateOf(false) }
    fun close() { if (!busy) { if (creating && dirtyCreate) discard = true else if (creating) creating = false else onClose() } }
    val all = remember(ledger, sector) { MerchantCatalog.select(ledger, sector) }
    val rows = remember(all, query) { all.filter { normalized(it.name).contains(normalized(query)) } }
    FullPage(if (creating && canCreate) { if (stationsOnly) "Novo posto" else "Novo estabelecimento" } else if (stationsOnly) "Selecionar posto" else "Selecionar estabelecimento", ::close) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().padding(horizontal = 16.dp)) {
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (creating && canCreate) {
                MerchantEditor(null, if (stationsOnly) MerchantKind.STATION else if (sector == EntryKind.SERVICE) MerchantKind.WORKSHOP else MerchantKind.GENERAL, ::close, saving = busy, saveMessage = saveMessage, embedded = true, initialSectors = setOf(sector), onDirtyChanged = { dirtyCreate = it }) { candidate -> onCreate(candidate.copy(sectors = candidate.sectors + sector)) { saved -> creating = false; onSelect(saved) } }
            } else {
                OutlinedTextField(query, { query = it.take(120) }, placeholder = { Text("Pesquisar por nome") }, leadingIcon = { Icon(Icons.Rounded.Search, null) }, modifier = Modifier.fillMaxWidth().semantics { contentDescription = if (stationsOnly) "Pesquisar postos" else "Pesquisar estabelecimentos" }, singleLine = true)
                TextButton(enabled = !busy && canCreate, onClick = { creating = true }) { Icon(Icons.Rounded.Add, null); Text(if (stationsOnly) "Novo posto" else "Novo estabelecimento") }
                LazyColumn(Modifier.weight(1f)) {
                    if (rows.isEmpty()) { item { Text("Nenhum resultado", Modifier.padding(vertical = 24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) } }
                    items(rows, key = { it.id }) { merchant ->
                        ListItem(headlineContent = { Text(merchant.name) }, supportingContent = merchant.address.takeIf(String::isNotBlank)?.let { { Text(it) } }, leadingContent = { Icon(if (stationsOnly) Icons.Rounded.LocalGasStation else Icons.Rounded.Storefront, null) }, modifier = Modifier.clickable(enabled = !busy) { onSelect(merchant) })
                    }
                }
            }
        }
    }
    if (discard) AlertDialog(onDismissRequest = { discard = false }, title = { Text("Descartar alterações?") }, confirmButton = { TextButton(onClick = { discard = false; dirtyCreate = false; creating = false }) { Text("Descartar") } }, dismissButton = { TextButton(onClick = { discard = false }) { Text("Continuar editando") } })
}
