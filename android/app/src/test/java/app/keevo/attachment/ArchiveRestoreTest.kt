package app.keevo.attachment

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import app.keevo.KeevoApplication
import app.keevo.core.*
import app.keevo.core.attachment.*
import app.keevo.data.KeevoDatabase
import app.keevo.data.LedgerStore
import app.keevo.data.StorageCheckpoint
import app.keevo.sync.ACTIVE
import app.keevo.sync.SyncSession
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.*
import org.junit.Assert.*
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class ArchiveRestoreTest {
    @get:Rule val folder = TemporaryFolder()
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val name = "full-archive-fixture.db"
    private val sharedId = "fixture-expense"
    private val originalBytes = "%PDF-1.4\nSynthetic local original".encodeToByteArray()
    private val importedBytes = "%PDF-1.4\nSynthetic imported original".encodeToByteArray()
    private val before = initialLedger().let { base ->
        base.copy(expenses = listOf(Expense(id = sharedId, space = Space.HOME, categoryId = base.categories.first().id,
            amountCents = 123, paymentId = "cash")))
    }
    private val incoming = before.copy(expenses = before.expenses.map { it.copy(amountCents = 701) })
    private val opened = mutableListOf<KeevoDatabase>()

    private fun db() = KeevoDatabase.builder(context, name).build().also(opened::add)

    @After fun clean() {
        opened.forEach { it.close() }
        context.deleteDatabase(name)
        File(context.filesDir, "attachment-objects").deleteRecursively()
    }

    private suspend fun install(files: CasFiles, bytes: ByteArray, id: String = UUID.randomUUID().toString()): Attachment =
        files.receive(MAX_ATTACHMENT_BYTES, bytes.inputStream()::read).use {
            files.install(it)
            Attachment(id, sharedId, it.sha256, "Synthetic fixture.pdf", it.mime, it.size, "2024-01-01T00:00:00Z")
        }

    private suspend fun prepare(attachment: Attachment, files: CasFiles): PreparedArchive {
        val file = folder.newFile()
        file.outputStream().use { KeevoArchive.write(it, incoming, listOf(attachment), files) }
        // The production path is also on the private internal volume with the CAS.
        return file.inputStream().use { KeevoArchive.prepare(it, folder.newFolder()) }
    }

    @Test fun `first archive use clears interrupted staging without removing a live preview or the CAS`() = runBlocking {
        val application = ApplicationProvider.getApplicationContext<KeevoApplication>()
        val staging = File(application.filesDir, "archive-staging")
        val orphan = File(staging, "keevo-import-interrupted/source.zip")
        check(orphan.parentFile!!.mkdirs())
        orphan.writeBytes(importedBytes)
        val partialExport = File(staging, "keevo-archive-interrupted.zip").apply { writeBytes(originalBytes) }
        val files = attachmentFiles(context)
        val attachment = install(files, originalBytes)

        assertEquals(staging, application.archiveStaging)
        assertFalse(orphan.exists())
        assertFalse(partialExport.exists())
        assertTrue(files.verified(attachment.sha256, attachment.size))

        val archive = folder.newFile()
        archive.outputStream().use { KeevoArchive.write(it, before, listOf(attachment), files) }
        archive.inputStream().use { KeevoArchive.prepare(it, application.archiveStaging) }.use { preview ->
            assertEquals(staging, application.archiveStaging)
            assertEquals(listOf(attachment), preview.attachments)
            assertTrue(staging.listFiles()!!.isNotEmpty())
        }
        assertTrue(staging.listFiles()!!.isEmpty())
    }

    @Test fun `fresh offline restore installs financial data and verified originals`() = runBlocking {
        val db = db()
        val store = LedgerStore(context, db)
        val origin = CasFiles(folder.newFolder())
        val attachment = install(origin, importedBytes)
        prepare(attachment, origin).use { verified ->
            assertNull(db.sync().session())
            assertTrue(store.load().expenses.isEmpty())
            assertEquals(incoming, store.restoreArchive(verified))
            val installed = attachmentFiles(context).objectFile(attachment.sha256)
            installed.writeBytes(byteArrayOf(0))
            assertEquals(incoming, store.restoreArchive(verified))
            assertEquals(listOf(attachment.sha256), installed.parentFile!!.list()!!.toList())
        }
        assertEquals(incoming, store.load())
        val row = db.attachments().get(attachment.id)!!
        assertNull(row.datasetId)
        assertNull(row.revision)
        assertArrayEquals(importedBytes, LocalAttachments(context, db).openOrRequest(row.id)!!.readBytes())
        val exported = folder.newFile()
        exported.outputStream().use { store.exportArchive(it) }
        exported.inputStream().use { KeevoArchive.prepare(it, folder.newFolder()) }.use {
            assertEquals(incoming, it.ledger)
            assertEquals(listOf(attachment), it.attachments)
        }
    }

    @Test fun `interrupted restore rolls back both ledgers and attachment references and can be retried`() = runBlocking {
        val database = db()
        val store = LedgerStore(context, database)
        store.restore(before)
        val old = install(attachmentFiles(context), originalBytes)
        database.attachments().save(AttachmentRow.from(old, null))
        val earlier = store.recoverySnapshot()
        val source = CasFiles(folder.newFolder())
        val replacement = install(source, importedBytes, id = old.id)

        prepare(replacement, source).use { archive ->
            for (point in StorageCheckpoint.entries) {
                val interrupted = LedgerStore(context, database, checkpoint = {
                    if (it == point) error("Synthetic restoration interruption")
                })
                assertTrue(runCatching { interrupted.restoreArchive(archive) }.isFailure)
                assertEquals(before, store.load())
                assertEquals(old, database.attachments().get(old.id)!!.file())
                assertEquals(earlier, store.recoverySnapshot())
                assertArrayEquals(originalBytes, LocalAttachments(context, database).openOrRequest(old.id)!!.readBytes())
            }
            store.restoreArchive(archive)
            assertEquals(replacement, database.attachments().get(old.id)!!.file())
            assertEquals(incoming, store.load())
            database.close()
            val reopened = db()
            val recovered = LedgerStore(context, reopened)
            val back = recovered.recoverySnapshot()
            assertEquals(before, back.ledger)
            assertEquals(old, back.attachments!!.single().file())
            recovered.restoreRecovery(back)
            assertEquals(before, recovered.load())
            assertArrayEquals(originalBytes, LocalAttachments(context, reopened).openOrRequest(old.id)!!.readBytes())
        }
    }

    @Test fun `financial JSON still preserves local references and complete restore refuses a paired ledger`() = runBlocking {
        val database = db()
        val store = LedgerStore(context, database)
        store.restore(before)
        val old = install(attachmentFiles(context), originalBytes)
        database.attachments().save(AttachmentRow.from(old, null))
        val json = Backups.encode(incoming)
        assertFalse(json.contains(old.sha256))
        assertFalse(json.contains(old.id))
        store.restore(Backups.decode(json))
        assertEquals(old, database.attachments().get(old.id)!!.file())
        assertEquals(incoming, store.load())
        database.sync().save(SyncSession(datasetId = UUID.randomUUID().toString(), deviceId = UUID.randomUUID().toString(), mode = ACTIVE))
        val source = CasFiles(folder.newFolder())
        val new = install(source, importedBytes)
        prepare(new, source).use { archive ->
            assertTrue(runCatching { store.restoreArchive(archive) }.isFailure)
            assertEquals(old, database.attachments().get(old.id)!!.file())
            assertFalse(attachmentFiles(context).objectFile(new.sha256).exists())
        }
    }

    @Test fun `Room 6 migration keeps historical references and legacy financial recovery`() = runBlocking {
        val originalDb = db()
        val store = LedgerStore(context, originalDb)
        val seeded = store.load()
        store.restore(before)
        val attachment = install(attachmentFiles(context), originalBytes)
        originalDb.attachments().save(AttachmentRow.from(attachment, null))
        originalDb.close()
        SQLiteDatabase.openDatabase(context.getDatabasePath(name).path, null, SQLiteDatabase.OPEN_READWRITE).use { sql ->
            sql.execSQL("DROP TABLE archive_recovery_refs")
            sql.execSQL("DROP TABLE archive_recovery_state")
            val schema = JSONObject(File("schemas/app.keevo.data.KeevoDatabase/6.json").readText()).getJSONObject("database")
            val setup = schema.getJSONArray("setupQueries")
            for (i in 0 until setup.length()) sql.execSQL(setup.getString(i))
            sql.version = 6
        }
        val migrated = db()
        val migratedStore = LedgerStore(context, migrated)
        assertEquals(7, migrated.openHelper.readableDatabase.version)
        assertEquals(before, migratedStore.load())
        assertEquals(attachment, migrated.attachments().get(attachment.id)!!.file())
        assertEquals(seeded, migratedStore.recovery())
        assertNull(migratedStore.recoverySnapshot().attachments)
    }
}
