package app.keevo

import android.app.Application
import android.net.Uri
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import app.keevo.core.*
import app.keevo.core.attachment.Attachment
import app.keevo.core.attachment.KeevoArchive
import app.keevo.core.attachment.PreparedArchive
import app.keevo.attachment.*
import app.keevo.data.KeevoDatabase
import app.keevo.core.sync.AggregateKey
import app.keevo.core.sync.syncJson
import app.keevo.data.LedgerStore
import app.keevo.data.LedgerRecovery
import app.keevo.sync.ConflictChoice
import app.keevo.sync.ConflictPreview
import app.keevo.sync.PrivateSync
import app.keevo.sync.SyncSession
import app.keevo.sync.SyncWorkSchedule
import app.keevo.sync.ServerTrust
import app.keevo.sync.ImportedCa
import app.keevo.sync.PortableProfile
import app.keevo.reminders.ReminderScheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.Closeable
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString

internal sealed interface RestorePreview : Closeable {
    val ledger: Ledger
    val attachmentCount: Int?
    override fun close() = Unit

    data class Financial(override val ledger: Ledger) : RestorePreview {
        override val attachmentCount: Int? = null
    }
    data class Complete(val archive: PreparedArchive) : RestorePreview {
        override val ledger get() = archive.ledger
        override val attachmentCount get() = archive.attachments.size
        override fun close() = archive.close()
    }
    data class Recovery(val snapshot: LedgerRecovery) : RestorePreview {
        override val ledger get() = snapshot.ledger
        override val attachmentCount = snapshot.attachments?.let { rows ->
            val expenseIds = snapshot.ledger.expenses.mapTo(HashSet()) { it.id }
            rows.count { !it.deleted && it.expenseId in expenseIds }
        }
    }
}

class KeevoViewModel(application: Application, private val savedState: SavedStateHandle) : AndroidViewModel(application) {
    private val store = LedgerStore.create(application)
    private val _ledger = MutableStateFlow<Ledger?>(null)
    val ledger = _ledger.asStateFlow()
    private val _message = MutableStateFlow<String?>(null)
    val message = _message.asStateFlow()
    private val _pending = MutableStateFlow<RestorePreview?>(null)
    internal val pending = _pending.asStateFlow()
    private val _drivvoJson = MutableStateFlow<DrivvoJsonDocument?>(null)
    val drivvoJson = _drivvoJson.asStateFlow()
    private val _csv = MutableStateFlow<CsvDocument?>(null)
    val csv = _csv.asStateFlow()
    private val _busy = MutableStateFlow(false)
    val busy = _busy.asStateFlow()
    private val _loadError = MutableStateFlow(false)
    val loadError = _loadError.asStateFlow()
    private val operations = Mutex()
    private val _sync = MutableStateFlow<SyncSession?>(null)
    internal val sync = _sync.asStateFlow()
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    internal val syncDiagnostic = PrivateSync.updates.flatMapLatest { store.observeSyncDiagnostic() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    internal val syncRunning = PrivateSync.isRunning
    private val syncUiPreferences = application.getSharedPreferences("sync_ui", Application.MODE_PRIVATE)
    private val _showSyncDiagnostic = MutableStateFlow(syncUiPreferences.getBoolean("show_diagnostic", false))
    internal val showSyncDiagnostic = _showSyncDiagnostic.asStateFlow()
    internal val attachmentChanges = AttachmentSync.updates
    internal val attachmentStatus = AttachmentSync.status
    private val draftFiles = DraftAttachmentFiles(application)
    private val draftStateKey = "expense-draft-attachments"
    private val _draftAttachments = MutableStateFlow(
        savedState.get<String>(draftStateKey)?.let { syncJson.decodeFromString<List<Attachment>>(it) }.orEmpty()
    )
    internal val draftAttachments = _draftAttachments.asStateFlow()
    private val _draftAttachmentError = MutableStateFlow<String?>(null)
    internal val draftAttachmentError = _draftAttachmentError.asStateFlow()

    internal fun reportDraftAttachmentError(message: String) { _draftAttachmentError.value = message }
    private val _wifiAttachments = MutableStateFlow(wifiAttachments(application))
    internal val wifiAttachmentDownloads = _wifiAttachments.asStateFlow()

    internal fun setWifiAttachmentDownloads(enabled: Boolean) {
        setWifiAttachments(getApplication(), enabled)
        _wifiAttachments.value = enabled
        if (enabled) viewModelScope.launch { AttachmentSync.schedule(getApplication()) }
    }

    private suspend fun <T> withAttachments(block: suspend (LocalAttachments) -> T): T = withContext(Dispatchers.IO) {
        val context = getApplication<Application>()
        val db = KeevoDatabase.builder(context).build()
        try { block(LocalAttachments(context, db)) } finally { db.close() }
    }

    internal suspend fun attachmentsFor(id: String): List<VisibleAttachment> = withAttachments { it.list(id) }
    private fun storeDraftAttachments(rows: List<Attachment>) {
        savedState[draftStateKey] = syncJson.encodeToString(rows)
        _draftAttachments.value = rows
    }
    internal fun stageExpenseAttachment(draftId: String, uri: Uri, cameraFile: File?) = operation {
        _draftAttachmentError.value = null
        val attachment = try {
            withContext(Dispatchers.IO) { draftFiles.add(draftId, uri, if (cameraFile != null) "Foto.jpg" else null) }
        } catch (failure: Exception) {
            if (failure is kotlinx.coroutines.CancellationException) throw failure
            reportDraftAttachmentError("Não foi possível adicionar o anexo. Use um PDF ou uma imagem compatível de até 20 MB e confira o espaço disponível.")
            return@operation
        } finally { cameraFile?.delete() }
        storeDraftAttachments(_draftAttachments.value + attachment)
    }
    internal fun removeExpenseAttachment(attachment: Attachment) = operation {
        val remaining = _draftAttachments.value.filterNot { it.id == attachment.id }
        withContext(Dispatchers.IO) { draftFiles.remove(attachment, remaining) }
        storeDraftAttachments(remaining)
    }
    internal fun openDraftAttachment(attachment: Attachment, open: (File) -> Unit) = operation(showBusy = false) {
        try { open(withContext(Dispatchers.IO) { draftFiles.original(attachment) }) }
        catch (failure: Exception) {
            if (failure is kotlinx.coroutines.CancellationException) throw failure
            reportDraftAttachmentError("Não foi possível abrir o anexo. Se o arquivo temporário não estiver disponível, adicione-o novamente.")
        }
    }
    internal fun discardExpenseDraft(draftId: String) {
        _draftAttachmentError.value = null
        storeDraftAttachments(_draftAttachments.value.filterNot { it.expenseId == draftId })
        viewModelScope.launch(Dispatchers.IO) { draftFiles.clear(draftId) }
    }
    internal fun addAttachment(expenseId: String, uri: Uri, cameraFile: File? = null) = operation {
        try { withAttachments { it.add(expenseId, uri, if (cameraFile != null) "Foto.jpg" else null) } }
        finally { cameraFile?.delete() }
        AttachmentSync.changed()
        AttachmentSync.schedule(getApplication())
    }
    internal fun removeAttachment(id: String) = operation {
        withAttachments { it.remove(id) }
        AttachmentSync.changed()
        AttachmentSync.schedule(getApplication())
    }
    // Viewing is read-only. Keep the form header and actions stable while checking the digest.
    internal fun requestAttachment(row: AttachmentRow, offline: Boolean, open: (File?) -> Unit = {}) {
        viewModelScope.launch {
            try {
                val file = withAttachments { it.request(row, offline) }
                if (!offline) open(file)
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (_: Exception) {
                open(null)
                Downloads.show(row.sha256, Transfer(TransferState.FAILED))
                if (row.revision == null) notify("Original local indisponível. Confira o backup.")
            }
        }
    }

    internal suspend fun attachmentUsage() = withAttachments { it.storage.usage() }
    internal fun releaseAttachments(selected: List<ReleaseCandidate>) = operation {
        try {
            val freed = withAttachments { it.storage.release(selected) }
            notify("Espaço liberado · " + android.text.format.Formatter.formatShortFileSize(getApplication(), freed))
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (_: Exception) { notify("Verificação interrompida. Cópias sem confirmação foram preservadas.") }
        finally { AttachmentSync.changed() }
    }
    internal fun retryAttachments() = operation { AttachmentSync.schedule(getApplication()) }
    private val _serverTrust = MutableStateFlow<ServerTrust?>(null)
    internal val serverTrust = _serverTrust.asStateFlow()
    init {
        load()
        viewModelScope.launch {
            PrivateSync.updates.collect { generation ->
                operation(showBusy = false) {
                    _sync.value = withContext(Dispatchers.IO) { PrivateSync.status(getApplication()) }
                    _serverTrust.value = withContext(Dispatchers.IO) {
                        runCatching { PrivateSync.readTrust(getApplication(), _sync.value != null) }
                            .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrNull()
                    }
                    if (generation > 0 && _ledger.value != null) {
                        val current = store.load()
                        if (current != _ledger.value) { _ledger.value = current; schedule(current) }
                    }
                }
            }
        }
    }
    private val _keepViews = MutableStateFlow(AttachmentPolicy(application).keepViews)
    internal val keepViews = _keepViews.asStateFlow()
    internal fun keepViewedOffline(enabled: Boolean) {
        AttachmentPolicy(getApplication()).keepViews = enabled
        _keepViews.value = enabled
    }

    internal fun exportProfile(uri: Uri, configured: ServerTrust) = operation {
        profileIO {
            val bytes = PortableProfile.from(configured, _wifiAttachments.value, _keepViews.value).bytes()
            checkNotNull(getApplication<Application>().contentResolver.openOutputStream(uri, "wt")).use { it.write(bytes) }
        }
        notify("Perfil exportado sem credenciais.")
    }

    internal fun previewProfile(uri: Uri, preview: (PortableProfile) -> Unit) = operation {
        preview(profileIO {
            checkNotNull(getApplication<Application>().contentResolver.openInputStream(uri)).use(PortableProfile::read)
        })
    }

    internal fun importProfile(profile: PortableProfile, done: (ServerTrust) -> Unit) = operation {
        val trust = profileIO {
            profile.trust().also { PrivateSync.saveDraft(getApplication(), it) }
        }
        setWifiAttachmentDownloads(profile.wifiDownloads)
        keepViewedOffline(profile.keepOffline)
        _serverTrust.value = trust
        done(trust)
    }

    private suspend fun <T> profileIO(block: suspend () -> T): T = withContext(Dispatchers.IO) {
        try { block() }
        catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (_: Exception) { error("Não foi possível processar o perfil. Confira o arquivo, a CA e o pareamento.") }
    }

    internal fun importSyncCa(uri: Uri, receive: (ImportedCa) -> Unit) = operation {
        val certificate = withContext(Dispatchers.IO) {
            try { checkNotNull(getApplication<Application>().contentResolver.openInputStream(uri)).use(ImportedCa::import) }
            catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                throw IllegalArgumentException("Use um único certificado CA X.509 válido em PEM ou DER, de até 64 KiB.")
            }
        }
        receive(certificate)
    }
    internal fun saveSyncDraft(trust: ServerTrust) = operation {
        withContext(Dispatchers.IO) { PrivateSync.saveDraft(getApplication(), trust) }
        _serverTrust.value = trust.canonical()
    }
    internal fun testSyncTrust(trust: ServerTrust, checked: (ServerTrust) -> Unit) = operation {
        try {
            withContext(Dispatchers.IO) { PrivateSync.testTrust(getApplication(), trust) }
            checked(trust.canonical())
            notify("Identidade TLS do servidor validada.")
        } catch (failure: Exception) {
            if (failure is kotlinx.coroutines.CancellationException) throw failure
            notify("Não foi possível validar a conexão HTTPS. Confira a rede, o endereço e o certificado.")
        }
    }
    internal fun applySyncTrust(trust: ServerTrust) = operation {
        try { withContext(Dispatchers.IO) { PrivateSync.applyTrust(getApplication(), trust) } }
        catch (failure: Exception) {
            if (failure is kotlinx.coroutines.CancellationException) throw failure
            notify("Não foi possível aplicar a confiança. Confira o certificado e teste novamente.")
        }
    }
    internal fun pairSync(trust: ServerTrust, invitation: String, name: String, publish: Boolean) = operation {
        try { withContext(Dispatchers.IO) { PrivateSync.pair(getApplication(), trust, invitation, name, publish) } }
        catch (failure: Exception) {
            if (failure is kotlinx.coroutines.CancellationException) throw failure
            notify("Não foi possível parear. Confira o endereço HTTPS, o certificado e se o convite está válido.")
        }
    }
    internal fun detachSync() = operation { withContext(Dispatchers.IO) { PrivateSync.detach(getApplication()) } }
    internal fun acceptSyncServer() = operation { withContext(Dispatchers.IO) { PrivateSync.acceptServer(getApplication()) } }
    internal fun compareSyncConflicts(show: (ConflictPreview) -> Unit) = operation {
        val preview = withContext(Dispatchers.IO) { PrivateSync.previewConflicts(getApplication()) }
        if (preview == null) notify("Nenhuma comparação disponível. Atualize a sincronização ou confira a recuperação integral.")
        else show(preview)
    }
    internal fun resolveSyncConflicts(preview: ConflictPreview, choices: Map<AggregateKey, ConflictChoice>, done: () -> Unit) = operation {
        withContext(Dispatchers.IO) { PrivateSync.resolveConflicts(getApplication(), preview, choices) }
        done()
        notify("Escolhas salvas. As outras alterações pendentes foram preservadas.")
    }
    internal fun setShowSyncDiagnostic(show: Boolean) {
        syncUiPreferences.edit { putBoolean("show_diagnostic", show) }
        _showSyncDiagnostic.value = show
    }

    internal fun syncNow() = operation(showBusy = false) {
        if (syncRunning.value) return@operation
        if (_sync.value?.blocked == "tls") withContext(Dispatchers.IO) { PrivateSync.retryTls(getApplication()) }
        else withContext(Dispatchers.IO) { SyncWorkSchedule.request(getApplication(), delay = 0) }
    }
    fun clearMessage() { _message.value = null }
    fun notify(text: String) { _message.value = text }
    private fun operation(showBusy: Boolean = true, action: suspend () -> Unit) {
        viewModelScope.launch {
            operations.withLock {
                if (showBusy) _busy.value = true
                try { action() } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; _message.value = e.message?.take(220) ?: "Não foi possível concluir a operação." }
                finally { if (showBusy) _busy.value = false }
            }
        }
    }
    fun load() = operation { try { val loaded = store.load(); _ledger.value = if (loaded.preferences.selectedVehicleId == null && loaded.vehicles.any { !it.archived }) store.update { it.copy(preferences = it.preferences.copy(selectedVehicleId = it.vehicles.first { v -> !v.archived }.id)) } else loaded; _loadError.value = false } catch (_: Exception) { _loadError.value = true; notify("Não foi possível abrir os dados. Eles foram preservados. Tente novamente ou restaure um backup.") } }
    private fun schedule(ledger: Ledger) {
        runCatching { ReminderScheduler.refresh(getApplication(), ledger.preferences.notificationsEnabled) }
            .onFailure { if (ledger.preferences.notificationsEnabled) notify("Dados salvos. Não foi possível programar os avisos neste momento.") }
    }
    fun update(success: String? = null, transform: (Ledger) -> Ledger) = operation { _ledger.value = store.update(transform); schedule(_ledger.value!!); success?.let(::notify) }
    internal fun saveExpense(expense: Expense, merchantName: String, draftId: String, removedAttachments: Set<String>,
                             onSaved: () -> Unit) = operation {
        val additions = _draftAttachments.value.filter { it.expenseId == draftId }
        _ledger.value = store.updateExpense(expense.id, additions, removedAttachments) { current ->
            val ledger = if (expense.paymentId == EntryPayments.missingId) EntryPayments.ensureMissing(current) else current
            val normalized = merchantName.trim().replace(Regex("\\s+"), " ")
            val merchant = if (normalized.isEmpty()) null else expense.merchantId?.let { id -> ledger.merchants.find { it.id == id } }
                ?: Automotive.findMerchant(ledger, normalized, expense.place, expense.latitude, expense.longitude)
                ?: Merchant(name = normalized, address = expense.place, latitude = expense.latitude, longitude = expense.longitude, kind = if (expense.entryKind == EntryKind.FUEL) MerchantKind.STATION else MerchantKind.GENERAL)
            val saved = expense.copy(merchantId = merchant?.id, updatedAt = now())
            val associated = merchant?.copy(sectors = merchant.sectors + kindOf(ledger, saved))
            val changed = ledger.copy(merchants = if (associated != null) ledger.merchants.filterNot { it.id == associated.id } + associated else ledger.merchants,
                expenses = ledger.expenses.filterNot { it.id == saved.id } + saved,
                filters = if (ledger.filters.space != saved.space) Filters(space = saved.space, vehicleIds = saved.vehicleId?.let { setOf(it) } ?: emptySet()) else ledger.filters.copy(vehicleIds = if (saved.space == Space.CAR) setOfNotNull(saved.vehicleId) else emptySet()),
                preferences = ledger.preferences.copy(defaultSpace = saved.space, selectedVehicleId = saved.vehicleId?.takeIf { id -> ledger.vehicles.any { it.id == id && !it.archived } } ?: ledger.preferences.selectedVehicleId))
            saved.vehicleId?.let { changed.withTireReminder(it) } ?: changed
        }
        discardExpenseDraft(draftId)
        if (additions.isNotEmpty() || removedAttachments.isNotEmpty()) {
            AttachmentSync.changed()
            AttachmentSync.schedule(getApplication())
        }
        schedule(_ledger.value!!)
        notify("Lançamento salvo.")
        onSaved()
    }
    fun saveReminder(reminder: Reminder, onSaved: () -> Unit = {}) = operation {
        _ledger.value = store.update { it.copy(reminders = it.reminders.filterNot { r -> r.id == reminder.id } + reminder) }
        schedule(_ledger.value!!)
        notify("Lembrete salvo.")
        onSaved()
    }
    fun deleteExpense(id: String, onDeleted: () -> Unit = {}) = operation {
        _ledger.value = store.update { it.copy(expenses = it.expenses.filterNot { e -> e.id == id }) }
        notify("Lançamento excluído.")
        onDeleted()
    }
    fun readBackup(uri: Uri) = operation {
        val data = Backups.decode(readBytes(uri).decodeToString(throwOnInvalidSequence = true))
        changeRestorePreview(RestorePreview.Financial(data))
    }
    internal fun readArchive(uri: Uri) = operation {
        var staged: PreparedArchive? = null
        try {
            withContext(Dispatchers.IO) {
                val context = getApplication<KeevoApplication>()
                val job = currentCoroutineContext()
                val input = context.contentResolver.openInputStream(uri) ?: error("Não foi possível abrir o backup completo.")
                input.use { staged = KeevoArchive.prepare(it, context.archiveStaging) { job.ensureActive() } }
            }
            changeRestorePreview(RestorePreview.Complete(checkNotNull(staged)))
            staged = null
        } finally { staged?.close() }
    }
    private fun changeRestorePreview(next: RestorePreview?) {
        val old = _pending.value
        _pending.value = next
        old?.close()
    }
    fun cancelRestore() = operation { changeRestorePreview(null) }
    fun confirmRestore() = operation {
        val candidate = _pending.value ?: return@operation
        _ledger.value = when (candidate) {
            is RestorePreview.Financial -> store.restore(candidate.ledger)
            is RestorePreview.Complete -> store.restoreArchive(candidate.archive)
            is RestorePreview.Recovery -> store.restoreRecovery(candidate.snapshot)
        }
        schedule(candidate.ledger)
        AttachmentSync.changed()
        changeRestorePreview(null)
        notify("Backup restaurado. Preferências aplicadas ao reabrir o app.")
    }
    fun previewRecovery() = operation { changeRestorePreview(RestorePreview.Recovery(store.recoverySnapshot())) }
    internal fun exportArchive(uri: Uri) = operation {
        withContext(Dispatchers.IO) {
            val context = getApplication<KeevoApplication>()
            val job = currentCoroutineContext()
            val local = File.createTempFile("keevo-archive-", ".zip", context.archiveStaging)
            try {
                local.outputStream().use { store.exportArchive(it) }
                val destination = context.contentResolver.openOutputStream(uri, "wt") ?: error("Não foi possível salvar o backup completo.")
                destination.use { output ->
                    local.inputStream().use { input ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            job.ensureActive()
                            val count = input.read(buffer)
                            if (count < 0) break
                            output.write(buffer, 0, count)
                        }
                    }
                }
            } finally { local.delete() }
        }
        notify("Backup completo salvo com os anexos.")
    }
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
                require((result.issues.isEmpty() && (result.possibleJsonDuplicates == 0 || options.includePossibleJsonDuplicates)) || options.skipInvalid) { "Há linhas com problemas. Revise a prévia ou escolha importar apenas as válidas." }
                count = result.added
                result.ledger.withTireReminder(options.vehicleId)
            }
            _csv.value = null
            schedule(_ledger.value!!)
            notify("Importação concluída: $count lançamentos adicionados.")
        }
    }
    fun saveMerchant(candidate: Merchant, onSaved: (Merchant) -> Unit) = operation {
        var saved = candidate
        _ledger.value = store.update { ledger ->
            val (changed, merchant) = EntryContext.upsertMerchant(ledger, candidate)
            saved = merchant
            changed
        }
        onSaved(saved)
    }
    fun selectVehicle(id: String) = update { Automotive.selectVehicle(it, id) }
    fun saveVehicle(vehicle: Vehicle) = update("Veículo salvo.") { ledger ->
        val changed = ledger.copy(vehicles = ledger.vehicles.filterNot { it.id == vehicle.id } + vehicle)
        if (changed.preferences.selectedVehicleId == null && !vehicle.archived) Automotive.selectVehicle(changed, vehicle.id) else changed
    }
    fun readDrivvoJson(uris: List<Uri>) = operation {
        var combined: DrivvoJsonDocument? = null
        for (uri in uris) {
            val bytes = readBytes(uri)
            val document = withContext(Dispatchers.Default) { DrivvoJson.read(bytes.toString(Charsets.UTF_8)) }
            combined = combined?.plus(document) ?: document
        }
        _drivvoJson.value = combined
    }
    fun cancelDrivvoJson() { _drivvoJson.value = null }
    fun importDrivvoJson(options: DrivvoJsonOptions) {
        val document = _drivvoJson.value ?: return
        operation {
            var added = 0
            _ledger.value = store.update { latest ->
                val result = DrivvoJson.preview(latest, document, options)
                require(options.skipInvalid || (result.issues.isEmpty() && result.conflicts == 0 && (result.possibleCsvDuplicates == 0 || options.includePossibleCsvDuplicates))) { "Revise os problemas e conflitos ou escolha explicitamente importar apenas os registros válidos." }
                added = result.added
                result.ledger
            }
            _drivvoJson.value = null; schedule(_ledger.value!!); notify("JSON importado: $added registros adicionados.")
        }
    }
    override fun onCleared() { changeRestorePreview(null); store.close(); super.onCleared() }
}
