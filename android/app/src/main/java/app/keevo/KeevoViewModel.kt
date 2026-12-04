package app.keevo

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.keevo.core.*
import app.keevo.data.LedgerStore
import app.keevo.reminders.ReminderScheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.withContext

class KeevoViewModel(application: Application) : AndroidViewModel(application) {
    private val store = LedgerStore.create(application)
    private val _ledger = MutableStateFlow<Ledger?>(null)
    val ledger = _ledger.asStateFlow()
    private val _message = MutableStateFlow<String?>(null)
    val message = _message.asStateFlow()
    private val _pending = MutableStateFlow<Ledger?>(null)
    val pending = _pending.asStateFlow()
    private val _csv = MutableStateFlow<CsvDocument?>(null)
    val csv = _csv.asStateFlow()
    private val _busy = MutableStateFlow(false)
    val busy = _busy.asStateFlow()
    private val _loadError = MutableStateFlow(false)
    val loadError = _loadError.asStateFlow()
    private val operations = Mutex()
    init { load() }
    fun clearMessage() { _message.value = null }
    fun notify(text: String) { _message.value = text }
    private fun operation(action: suspend () -> Unit) {
        viewModelScope.launch {
            operations.withLock {
                _busy.value = true
                try { action() } catch (e: Exception) { _message.value = e.message?.take(220) ?: "Não foi possível concluir a operação." }
                finally { _busy.value = false }
            }
        }
    }
    fun load() = operation { try { _ledger.value = store.load(); _loadError.value = false } catch (_: Exception) { _loadError.value = true; notify("Não foi possível abrir os dados. Eles foram preservados. Tente novamente ou restaure um backup.") } }
    private fun schedule(ledger: Ledger) { ReminderScheduler.refresh(getApplication(), ledger.preferences.notificationsEnabled) }
    fun update(success: String? = null, transform: (Ledger) -> Ledger) = operation { _ledger.value = store.update(transform); schedule(_ledger.value!!); success?.let(::notify) }
    fun saveExpense(expense: Expense, merchantName: String, onSaved: () -> Unit = {}) = operation {
        _ledger.value = store.update { ledger ->
            val normalized = merchantName.trim().replace(Regex("\\s+"), " ")
            val merchant = if (normalized.isEmpty()) null else ledger.merchants.find { it.name.equals(normalized, ignoreCase = true) } ?: Merchant(name = normalized)
            val saved = expense.copy(merchantId = merchant?.id, updatedAt = now())
            val changed = ledger.copy(merchants = if (merchant != null && ledger.merchants.none { it.id == merchant.id }) ledger.merchants + merchant else ledger.merchants,
                expenses = ledger.expenses.filterNot { it.id == saved.id } + saved,
                preferences = ledger.preferences.copy(selectedVehicleId = saved.vehicleId ?: ledger.preferences.selectedVehicleId))
            saved.vehicleId?.let { changed.withTireReminder(it) } ?: changed
        }
        schedule(_ledger.value!!)
        notify("Lançamento salvo.")
        onSaved()
    }
    fun deleteExpense(id: String, onDeleted: () -> Unit = {}) = operation {
        _ledger.value = store.update { it.copy(expenses = it.expenses.filterNot { e -> e.id == id }) }
        notify("Lançamento excluído.")
        onDeleted()
    }
    fun readBackup(uri: Uri) = operation {
        _pending.value = withContext(Dispatchers.IO) {
            val bytes = getApplication<Application>().contentResolver.openInputStream(uri)?.use { input ->
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                var total = 0
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    require(total <= Backups.MAX_BYTES) { "O arquivo excede 20 MB." }
                    output.write(buffer, 0, count)
                }
                output.toByteArray() }
                ?: error("Não foi possível abrir o arquivo.")
            require(bytes.size <= Backups.MAX_BYTES) { "O arquivo excede 20 MB." }
            Backups.decode(bytes.toString(Charsets.UTF_8))
        }
    }
    fun cancelRestore() { _pending.value = null }
    fun confirmRestore() { val candidate = _pending.value ?: return; operation { _ledger.value = store.restore(candidate); schedule(candidate); _pending.value = null; notify("Backup restaurado. Preferências aplicadas ao reabrir o app.") } }
    fun previewRecovery() = operation { _pending.value = store.recovery() }
    fun export(uri: Uri) = operation {
        val value = _ledger.value ?: error("Os dados ainda não foram carregados.")
        withContext(Dispatchers.IO) {
            val text = Backups.encode(value)
            getApplication<Application>().contentResolver.openOutputStream(uri, "wt")?.use { it.write(text.toByteArray()) } ?: error("Não foi possível salvar o arquivo.")
        }
        notify("Backup JSON salvo no local escolhido.")
    }
    private suspend fun readBytes(uri: Uri): ByteArray = withContext(Dispatchers.IO) {
        getApplication<Application>().contentResolver.openInputStream(uri)?.use { input ->
            val output = ByteArrayOutputStream(); val buffer = ByteArray(8192)
            while (true) { val count = input.read(buffer); if (count < 0) break; require(output.size() + count <= Backups.MAX_BYTES) { "O arquivo excede 20 MB." }; output.write(buffer, 0, count) }
            output.toByteArray()
        } ?: error("Não foi possível abrir o arquivo.")
    }
    fun readDrivvo(uri: Uri) = operation {
        val bytes = readBytes(uri)
        _csv.value = withContext(Dispatchers.Default) {
            val text = runCatching { Charsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes)).toString() }.getOrElse { bytes.toString(charset("windows-1252")) }
            DrivvoCsv.read(text)
        }
    }
    fun cancelCsv() { _csv.value = null }
    fun importCsv(options: CsvOptions) {
        val document = _csv.value ?: return
        operation {
            var count = 0
            _ledger.value = store.update { current ->
                val result = DrivvoCsv.preview(current, document, options)
                require(result.issues.isEmpty() || options.skipInvalid) { "Há linhas com problemas. Revise a prévia ou escolha importar apenas as válidas." }
                count = result.added
                result.ledger.withTireReminder(options.vehicleId)
            }
            _csv.value = null
            schedule(_ledger.value!!)
            notify("Importação concluída: $count lançamentos adicionados.")
        }
    }
}
