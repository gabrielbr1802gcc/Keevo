package app.keevo.attachment

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import app.keevo.core.*
import app.keevo.core.attachment.*
import app.keevo.core.sync.PairResult
import app.keevo.core.sync.SyncPermissions
import app.keevo.data.KeevoDatabase
import app.keevo.data.LedgerStore
import app.keevo.sync.ACTIVE
import app.keevo.sync.SyncSession
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class LocalAttachmentsTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val name = "attachment-fixture.db"
    private val expenseId = "synthetic-local-expense"
    private val profile = PairResult(UUID.randomUUID().toString(), UUID.randomUUID().toString(), "fixture-token")
    private val bytes = "%PDF-1.4\nSynthetic test document\n%%EOF".encodeToByteArray()

    @After fun clean() {
        context.deleteDatabase(name)
        File(context.filesDir, "attachment-objects").deleteRecursively()
        File(context.cacheDir, "attachment-drafts").deleteRecursively()
    }

    private suspend fun seed(db: KeevoDatabase) = LedgerStore(context, db).update {
        it.copy(expenses = listOf(Expense(id = expenseId, space = Space.HOME, categoryId = it.categories.first().id,
            amountCents = 120, paymentId = "cash")))
    }

    private fun Ledger.created() = copy(expenses = expenses + Expense(id = "synthetic-created",
        space = Space.HOME, categoryId = categories.first().id, amountCents = 590, paymentId = "cash"))

    @Test fun `unsaved attachments stay out of queues and committed originals are deduplicated across expenses`() = runBlocking {
        val draftId = newId()
        val drafts = DraftAttachmentFiles(context)
        val db = KeevoDatabase.builder(context, name).build()
        val local = LocalAttachments(context, db)
        val input = File.createTempFile("synthetic-input", ".pdf", context.cacheDir)
        try {
            seed(db)
            input.writeBytes(bytes)
            val pdf = drafts.add(draftId, Uri.fromFile(input), "Sintético.pdf")
            val shared = local.add(expenseId, Uri.fromFile(input), "Referência existente.pdf")
            val copy = drafts.add(draftId, Uri.fromFile(input), "Cópia removida.pdf")
            drafts.remove(copy, listOf(pdf))
            val pngBytes = java.util.Base64.getDecoder().decode(
                "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+aN58AAAAASUVORK5CYII=")
            input.writeBytes(pngBytes)
            val image = drafts.add(draftId, Uri.fromFile(input), "Sintético.png")
            val session = SyncSession(datasetId = profile.datasetId, deviceId = profile.deviceId, mode = ACTIVE)
            db.sync().save(session)
            assertNull(db.attachments().get(pdf.id))
            assertNull(db.attachments().get(image.id))
            assertTrue(db.sync().dirty().isEmpty())
            val ledger = LedgerStore(context, db).updateExpense("synthetic-created", listOf(pdf, image), emptySet()) { it.created() }
            drafts.clear(draftId)
            assertEquals(710L, ledger.expenses.sumOf { it.amountCents })
            assertEquals("synthetic-created", db.sync().dirty().single().aggregateId)
            assertEquals(setOf(pdf.id, image.id), db.attachments().uploads(profile.datasetId)
                .filter { it.expenseId == "synthetic-created" }.map { it.id }.toSet())
            assertNull(db.attachments().get(copy.id))
            assertEquals(shared.sha256, db.attachments().get(pdf.id)?.sha256)
            assertArrayEquals(bytes, local.openOrRequest(shared.id)!!.readBytes())
            assertArrayEquals(bytes, local.openOrRequest(pdf.id)!!.readBytes())
            assertArrayEquals(pngBytes, local.openOrRequest(image.id)!!.readBytes())
            assertEquals(2, File(context.filesDir, "attachment-objects").walk().count { it.isFile })
        } finally { input.delete(); db.close() }
    }

    @Test fun `permission loss and partial attachment failure preserve the draft and roll back the expense and outbox`() = runBlocking {
        val draftId = newId()
        val drafts = DraftAttachmentFiles(context)
        val db = KeevoDatabase.builder(context, name).build()
        val input = File.createTempFile("synthetic-rollback", ".pdf", context.cacheDir)
        try {
            val before = seed(db)
            input.writeBytes(bytes)
            val local = LocalAttachments(context, db)
            val saved = local.add(expenseId, Uri.fromFile(input), "PDF existente.pdf")
            val staged = drafts.add(draftId, Uri.fromFile(input), "PDF temporário.pdf")
            val session = SyncSession(datasetId = profile.datasetId, deviceId = profile.deviceId, mode = ACTIVE,
                permissionsMask = SyncPermissions.parse("ru").mask)
            db.sync().save(session)
            val store = LedgerStore(context, db)
            assertTrue(runCatching {
                store.updateExpense(expenseId, listOf(staged), emptySet()) { it.copy(expenses = it.expenses.map { row -> row.copy(note = "Edição sintética") }) }
            }.isFailure)
            db.sync().save(session.copy(permissionsMask = SyncPermissions.parse("rcu").mask))
            assertTrue(runCatching {
                store.updateExpense(expenseId, emptyList(), setOf(saved.id)) { it }
            }.isFailure)
            val unavailable = staged.copy(id = newId(), sha256 = "f".repeat(64))
            assertTrue(runCatching {
                store.updateExpense("synthetic-created", listOf(staged, unavailable), emptySet()) { it.created() }
            }.isFailure)
            assertEquals(before, store.load())
            assertTrue(db.sync().dirty().isEmpty())
            assertNull(db.attachments().get(staged.id))
            assertArrayEquals(bytes, drafts.original(staged).readBytes())
            assertEquals(saved.id, local.list(expenseId).single().row.id)
            drafts.clear(draftId)
            assertTrue(runCatching { drafts.original(staged) }.isFailure)
            assertArrayEquals(bytes, local.openOrRequest(saved.id)!!.readBytes())
        } finally { input.delete(); db.close() }
    }

    @Test fun `offline import preserves original bytes and json restore leaves independent references intact`() = runBlocking {
        val db = KeevoDatabase.builder(context, name).build()
        val input = File.createTempFile("synthetic-document", ".pdf", context.cacheDir)
        try {
            val ledger = seed(db)
            input.writeBytes(bytes)
            val local = LocalAttachments(context, db)
            val first = local.add(expenseId, Uri.fromFile(input), "Sintético.pdf")
            val duplicate = local.add(expenseId, Uri.fromFile(input), "Cópia.pdf")
            assertNotEquals(first.id, duplicate.id)
            assertEquals(first.sha256, duplicate.sha256)
            assertArrayEquals(bytes, local.openOrRequest(first.id)!!.readBytes())
            assertEquals(2, local.list(expenseId).size)
            val backup = Backups.encode(ledger)
            assertFalse(backup.contains(first.sha256))
            LedgerStore(context, db).restore(Backups.decode(backup))
            assertEquals(2, local.list(expenseId).size)
            local.remove(first.id)
            assertEquals(duplicate.id, local.list(expenseId).single().row.id)
            assertArrayEquals(bytes, local.openOrRequest(duplicate.id)!!.readBytes())
        } finally { input.delete(); db.close() }
    }

    @Test fun `remote deltas preserve independent originals and local deletion across Room reopen`() = runBlocking {
        val db = KeevoDatabase.builder(context, name).build()
        val input = File.createTempFile("synthetic-document", ".pdf", context.cacheDir)
        try {
            seed(db)
            input.writeBytes(bytes)
            val local = LocalAttachments(context, db)
            val draft = local.add(expenseId, Uri.fromFile(input), "Cópia privada.pdf")
            db.sync().save(SyncSession(datasetId = profile.datasetId, deviceId = profile.deviceId, mode = ACTIVE))
            val incoming = draft.copy(id = UUID.randomUUID().toString(), name = "Documento remoto.pdf")
            assertTrue(applyAttachmentPage(db, profile, 0, AttachmentPage(listOf(AttachmentChange(incoming, 1, 1)))))
            local.remove(incoming.id)
            assertTrue(applyAttachmentPage(db, profile, 1, AttachmentPage(listOf(AttachmentChange(incoming, 2, 2)))))
            assertEquals(2L, db.attachments().cursor(profile.datasetId))
            assertTrue(db.attachments().get(incoming.id)!!.remoteDeleted)
            assertEquals(draft.id, db.attachments().uploads(profile.datasetId).single().id)
            db.close()
            val reopened = KeevoDatabase.builder(context, name).build()
            try {
                assertEquals(2L, reopened.attachments().cursor(profile.datasetId))
                assertEquals(draft.id, LocalAttachments(context, reopened).list(expenseId).single().row.id)
                assertArrayEquals(bytes, LocalAttachments(context, reopened).openOrRequest(draft.id)!!.readBytes())
            } finally { reopened.close() }
        } finally { input.delete(); db.close() }
    }

    @Test fun `restoring a ledger without the expense hides its preserved attachment until recovery`() = runBlocking {
        val db = KeevoDatabase.builder(context, name).build()
        val input = File.createTempFile("synthetic-document", ".pdf", context.cacheDir)
        try {
            val ledger = seed(db)
            val store = LedgerStore(context, db)
            val local = LocalAttachments(context, db)
            input.writeBytes(bytes)
            val attachment = local.add(expenseId, Uri.fromFile(input), "Sintético.pdf")

            store.restore(ledger.copy(expenses = emptyList()))
            assertTrue(local.list(expenseId).isEmpty())
            assertTrue(runCatching { local.openOrRequest(attachment.id) }.exceptionOrNull() is IllegalArgumentException)
            assertFalse(db.attachments().get(attachment.id)!!.downloadRequested)
            assertTrue(attachmentFiles(context).verified(attachment.sha256, attachment.size))

            store.restoreRecovery(store.recoverySnapshot())
            assertEquals(attachment.id, local.list(expenseId).single().row.id)
            assertArrayEquals(bytes, local.openOrRequest(attachment.id)!!.readBytes())
        } finally { input.delete(); db.close() }
    }

    @Test fun `Room 5 upgrade preserves financial and sync state while creating empty attachment tables`() = runBlocking {
        val before = KeevoDatabase.builder(context, name).build()
        val initial = seed(before)
        val session = SyncSession(datasetId = profile.datasetId, deviceId = profile.deviceId, mode = ACTIVE, cursor = 17)
        before.sync().save(session)
        before.close()
        SQLiteDatabase.openDatabase(context.getDatabasePath(name).path, null, SQLiteDatabase.OPEN_READWRITE).use { raw ->
            raw.execSQL("DROP TABLE attachment_refs")
            raw.execSQL("DROP TABLE attachment_cursors")
            raw.execSQL("DROP TABLE archive_recovery_refs")
            raw.execSQL("DROP TABLE archive_recovery_state")
            val schema = JSONObject(File("schemas/app.keevo.data.KeevoDatabase/5.json").readText()).getJSONObject("database")
            val setup = schema.getJSONArray("setupQueries")
            for (i in 0 until setup.length()) raw.execSQL(setup.getString(i))
            raw.version = 5
        }
        val after = KeevoDatabase.builder(context, name).build()
        try {
            assertEquals(initial, LedgerStore(context, after).load())
            assertEquals(session, after.sync().session())
            assertTrue(LocalAttachments(context, after).list(expenseId).isEmpty())
            assertEquals(7, after.openHelper.readableDatabase.version)
        } finally { after.close() }
    }
}
