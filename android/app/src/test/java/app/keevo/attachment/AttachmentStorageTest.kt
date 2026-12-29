package app.keevo.attachment

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.keevo.core.*
import app.keevo.core.attachment.*
import app.keevo.core.sync.PairResult
import app.keevo.data.KeevoDatabase
import app.keevo.data.LedgerStore
import app.keevo.sync.*
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class AttachmentStorageTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val name = "fixture-transfers.db"
    private val db = KeevoDatabase.builder(context, name).build()
    private val local = LocalAttachments(context, db)
    private val store = LedgerStore(context, db)
    private val files = attachmentFiles(context)
    private val policy = AttachmentPolicy(context)
    private val pair = PairResult(newId(), newId(), "synthetic")
    private val session = SyncSession(datasetId = pair.datasetId, deviceId = pair.deviceId, mode = ACTIVE)
    private val bytes = "%PDF-1.4\nSynthetic object".encodeToByteArray()
    private lateinit var row: AttachmentRow

    @Before fun setup() = runBlocking {
        store.update { it.copy(expenses = listOf(Expense(id = "expense-fixture", space = Space.HOME,
            categoryId = it.categories.first().id, amountCents = 52, paymentId = "cash"))) }
        db.sync().save(session)
        row = files.receive(MAX_ATTACHMENT_BYTES, bytes.inputStream()::read).use {
            AttachmentRow(UUID.randomUUID().toString(), "expense-fixture", it.sha256, "file.pdf", it.mime,
                it.size, "2026-01-01T00:00:00Z", session.datasetId, revision = 1)
        }
        db.attachments().save(row)
    }

    @After fun clean() {
        Downloads.cancel()
        db.close()
        context.deleteDatabase(name)
        context.deleteSharedPreferences("attachment_settings")
        File(context.filesDir, "attachment-objects").deleteRecursively()
    }

    private suspend fun install() {
        files.receive(MAX_ATTACHMENT_BYTES, bytes.inputStream()::read).use { files.install(it) }
    }
    private suspend fun deliver(publish: suspend (PreparedAttachment) -> Unit) {
        files.receive(MAX_ATTACHMENT_BYTES, bytes.inputStream()::read).use { publish(it) }
    }

    private suspend fun fetch(automatic: Boolean = false) =
        Downloads.fetch(context, db, pair, row, automatic) { _, _, publish -> deliver(publish) }

    @Test fun manualJoinsAutomaticAndPinsOriginalAcrossReferences() = runBlocking {
        val duplicate = row.copy(id = newId())
        db.attachments().save(duplicate)
        val started = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        val auto = launch {
            Downloads.fetch(context, db, pair, row, true) { _, report, publish ->
                report(37)
                started.complete(Unit)
                finish.await()
                deliver(publish)
            }
        }
        started.await()
        assertEquals(37, Downloads.progress.value[row.sha256]?.percent)
        assertNull(local.openOrRequest(duplicate.id, true))
        val manual = launch(start = CoroutineStart.UNDISPATCHED) {
            Downloads.fetch(context, db, pair, duplicate, false) { _, _, _ -> fail("Duplicate download") }
        }
        finish.complete(Unit)
        joinAll(auto, manual)
        assertFalse(policy.temporary(row.sha256))
        assertTrue(db.attachments().downloads(pair.datasetId, false).isEmpty())
        assertTrue(local.storage.usage().candidates.isEmpty())
        assertEquals(row.size, local.storage.usage().occupied)
        assertArrayEquals(bytes, local.openOrRequest(duplicate.id)!!.readBytes())
    }

    @Test fun temporaryBytesExportThenPromoteWithoutNetwork() = runBlocking {
        assertNull(local.openOrRequest(row.id, false))
        fetch()
        assertEquals(row.size, local.storage.usage().bytes(true))
        val output = ByteArrayOutputStream()
        store.exportArchive(output)
        KeevoArchive.prepare(output.toByteArray().inputStream(), context.cacheDir).use {
            assertEquals(listOf(row.file()), it.attachments)
            assertEquals(52L, it.ledger.expenses.single().amountCents)
        }
        assertArrayEquals(bytes, local.openOrRequest(row.id, true)!!.readBytes())
        assertFalse(policy.temporary(row.sha256))
        assertEquals(row.size, local.storage.usage().bytes(false))
        assertTrue(db.attachments().downloads(pair.datasetId, false).isEmpty())
    }

    @Test fun verifyBeforeReleasingCacheAndPreventAutomaticRefetch() = runBlocking {
        assertNull(local.openOrRequest(row.id, false))
        fetch()
        val selected = local.storage.usage().candidates
        assertEquals(0L, local.storage.releaseVerified(selected) { false })
        assertTrue(files.verified(row.sha256, row.size))
        assertEquals(row.size, local.storage.releaseVerified(selected) { true })
        assertEquals(row, db.attachments().get(row.id))
        assertTrue(runCatching { store.exportArchive(ByteArrayOutputStream()) }.isFailure)
        Downloads.fetch(context, db, pair, row, true) { _, _, _ -> fail("Automatic refetch") }
        assertNull(local.verified(row.id))
        assertNull(local.openOrRequest(row.id, true))
        fetch()
        assertTrue(files.verified(row.sha256, row.size))
        assertFalse(policy.released(row.sha256))
    }

    @Test fun cleanupRechecksConcurrentUploadsRecoveryOutboxAndSession() = runBlocking {
        install()
        val selected = local.storage.usage().candidates
        assertEquals(1, selected.size)
        val key = OutboxKey("EXPENSE", row.expenseId)
        db.sync().mark(listOf(key))
        assertTrue(local.storage.usage().candidates.isEmpty())
        db.sync().clear(listOf(key))
        db.sync().clearSession()
        assertTrue(local.storage.usage().candidates.isEmpty())
        assertArrayEquals(bytes, local.request(row, false)!!.readBytes())
        db.sync().save(session)
        db.attachments().saveRecovery()
        assertTrue(local.storage.usage().candidates.isEmpty())
        db.attachments().clearRecovery()
        val freed = local.storage.releaseVerified(selected) {
            db.attachments().save(row.copy(id = newId(), revision = null))
            true
        }
        assertEquals(0L, freed)
        assertTrue(files.verified(row.sha256, row.size))
        assertTrue(local.storage.usage().candidates.isEmpty())
    }

    @Test fun manualRequestSurvivesReopenWithoutOverwritingOfflinePriority() = runBlocking {
        assertNull(local.openOrRequest(row.id, true))
        db.close()
        val reopened = KeevoDatabase.builder(context, name).build()
        try {
            val previous = reopened.attachments().downloads(session.datasetId, false).single()
            assertEquals(row.id, previous.id)
            assertNull(LocalAttachments(context, reopened).openOrRequest(row.id, false))
            Downloads.fetch(context, reopened, pair, previous, false) { _, _, publish -> deliver(publish) }
            assertFalse(AttachmentPolicy(context).temporary(row.sha256))
            assertTrue(reopened.attachments().downloads(session.datasetId, false).isEmpty())
        } finally { reopened.close() }
    }

    @Test fun draftAndPendingDeletionAreProtectedFromCleanup() = runBlocking {
        install()
        val selected = local.storage.usage().candidates
        val draft = File(context.cacheDir, "attachment-drafts/" + newId() + "/" + row.sha256.take(2) + "/" + row.sha256)
        try {
            draft.parentFile!!.mkdirs()
            draft.writeBytes(bytes)
            assertTrue(local.storage.usage().candidates.isEmpty())
            assertEquals(0L, local.storage.releaseVerified(selected) { true })
        } finally { draft.delete() }
        local.remove(row.id)
        assertEquals(0L, local.storage.releaseVerified(selected) { true })
        assertEquals(row.id, db.attachments().deletes(session.datasetId).single().id)
        assertTrue(files.verified(row.sha256, row.size))
    }

    @Test fun permissionLossDuringTransferPreventsPublication() = runBlocking {
        assertNull(local.openOrRequest(row.id, false))
        val result = runCatching {
            Downloads.fetch(context, db, pair, row, false) { _, _, publish ->
                db.sync().save(session.copy(permissionsMask = 0))
                deliver(publish)
            }
        }
        assertTrue(result.isFailure)
        assertFalse(files.objectFile(row.sha256).exists())
        assertTrue(db.attachments().get(row.id)!!.downloadRequested)
    }

    @Test fun failureCancellationAndPermissionChangeKeepQueueForRetry() = runBlocking {
        assertNull(local.openOrRequest(row.id, false))
        for (cause in listOf(IOException(), CancellationException())) {
            assertTrue(runCatching { Downloads.fetch(context, db, pair, row, false) { _, _, _ -> throw cause } }.isFailure)
            assertTrue(db.attachments().get(row.id)!!.downloadRequested)
            assertFalse(Downloads.active(row.sha256))
        }
        db.sync().save(session.copy(permissionsMask = 0))
        Downloads.fetch(context, db, pair, row, false) { _, _, _ -> fail("Denied") }
        assertTrue(db.attachments().get(row.id)!!.downloadRequested)
        db.sync().save(session)
        assertNull(local.openOrRequest(row.id, true))
        fetch()
        assertFalse(db.attachments().get(row.id)!!.downloadRequested)
        assertFalse(policy.temporary(row.sha256))
        assertArrayEquals(bytes, local.verified(row.id)!!.readBytes())
    }
}
