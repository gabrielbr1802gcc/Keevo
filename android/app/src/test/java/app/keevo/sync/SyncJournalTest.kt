package app.keevo.sync

import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import app.keevo.core.*
import app.keevo.core.sync.*
import app.keevo.data.*
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class SyncJournalTest {
    private val context: android.content.Context = ApplicationProvider.getApplicationContext()
    private val pairing = PairResult("dataset-synthetic", "device-synthetic", "test-only-credential")
    private val opened = mutableListOf<KeevoDatabase>()
    private fun db(name: String = "sync-journal-test.db") = KeevoDatabase.builder(context, name).build().also(opened::add)
    @After fun clean() {
        opened.forEach { it.close() }
        context.deleteDatabase("sync-journal-test.db")
        context.deleteDatabase("sync-join-test.db")
    }
    private fun Ledger.withExpense(cents: Long) = copy(expenses = listOf(Expense(id = "synthetic-expense", space = Space.HOME, categoryId = categories.first().id, amountCents = cents, paymentId = "cash")))
    private fun PushRequest.page(cursor: Long, ours: Boolean = true) = PullResult(cursor,
        listOf(ChangeBatch(cursor, mutations.map { VersionedAggregate(it.key, (it.baseRevision ?: 0) + 1, it.value) }, if (ours) pairing.deviceId else "other-device", operationId)), false)

    @Test fun `outbox and operation survive reopening and acknowledgement retains a later edit`() = runBlocking {
        val originalDb = db(); val original = LedgerStore(context, originalDb)
        original.update { it.withExpense(100) }
        val journal = SyncJournal(originalDb); journal.start(pairing, publish = true)
        val request = journal.prepare(journal.session()!!)!!
        assertTrue(request.requireEmpty)
        originalDb.close()
        val reopened = db(); val data = LedgerStore(context, reopened); val sync = SyncJournal(reopened)
        assertEquals(request, sync.prepare(sync.session()!!))
        data.update { ledger -> ledger.copy(expenses = ledger.expenses.map { it.copy(amountCents = 200) }) }
        sync.acknowledge(sync.session()!!, request, PushResult(1))
        assertTrue(sync.applyPage(sync.session()!!, request.page(1)))
        assertEquals(200L, data.load().expenses.single().amountCents)
        val edit = sync.prepare(sync.session()!!)!!
        assertEquals(1L, edit.mutations.single().baseRevision)
        assertEquals("200", edit.mutations.single().value!!.body.getValue("amountCents").toString())
        sync.acknowledge(sync.session()!!, edit, PushResult(2))
        assertTrue(sync.applyPage(sync.session()!!, edit.page(2)))
        assertNull(sync.prepare(sync.session()!!))
        data.update { it.copy(preferences = it.preferences.copy(hideAmounts = true)) }
        assertNull(sync.prepare(sync.session()!!))
        data.update { it.copy(expenses = emptyList()) }
        assertNull(sync.prepare(sync.session()!!)!!.mutations.single().value)
    }

    @Test fun `join keeps preferences and conflict preserves local state until explicit recovery`() = runBlocking {
        val publisherDb = db(); val publisher = LedgerStore(context, publisherDb)
        publisher.update { it.withExpense(100) }
        val sender = SyncJournal(publisherDb); sender.start(pairing, publish = true)
        val seed = sender.prepare(sender.session()!!)!!
        val recipientDb = db("sync-join-test.db"); val recipient = LedgerStore(context, recipientDb)
        val prior = recipient.update { it.withExpense(73).copy(preferences = it.preferences.copy(hideAmounts = true)) }
        val sync = SyncJournal(recipientDb); sync.start(pairing.copy(deviceId = "other-device"), publish = false)
        assertTrue(sync.applyPage(sync.session()!!, seed.page(1)))
        assertEquals(prior, recipient.recovery())
        assertTrue(recipient.load().preferences.hideAmounts)
        val remote = publisher.load().let { ledger -> ledger.copy(expenses = ledger.expenses.map { it.copy(amountCents = 300) }) }
        val (key, body) = SharedLedger.project(remote).entries.single { it.key.kind == AggregateKind.EXPENSE }
        val conflict = PushRequest("remote-operation", listOf(Mutation(key, 1, body))).page(2)
        val competing = recipient.update { ledger -> ledger.copy(expenses = ledger.expenses.map { it.copy(amountCents = 200) }) }
        assertFalse(sync.applyPage(sync.session()!!, conflict))
        assertEquals("conflict", sync.session()!!.blocked)
        assertEquals(1L, sync.session()!!.cursor)
        assertEquals(competing, recipient.load())
        sync.acceptServer()
        assertTrue(sync.applyPage(sync.session()!!, seed.page(1).copy(hasMore = true)))
        assertEquals(competing, recipient.load())
        assertTrue(sync.applyPage(sync.session()!!, conflict))
        assertEquals(300L, recipient.load().expenses.single().amountCents)
        assertEquals(competing, recipient.recovery())
        assertNull(sync.prepare(sync.session()!!))
    }

    @Test fun `financial rollback also rolls back outbox and a paired backup restore needs explicit detach`() = runBlocking {
        val database = db(); val recipient = LedgerStore(context, database); val before = recipient.load()
        val sync = SyncJournal(database); sync.start(pairing, publish = true)
        val seed = sync.prepare(sync.session()!!)!!
        sync.acknowledge(sync.session()!!, seed, PushResult(1)); sync.applyPage(sync.session()!!, seed.page(1))
        database.openHelper.writableDatabase.execSQL("""CREATE TRIGGER synthetic_abort BEFORE INSERT ON sync_outbox BEGIN SELECT RAISE(ABORT, 'synthetic'); END""")
        assertTrue(runCatching { recipient.update { it.withExpense(100) } }.isFailure)
        assertEquals(before, recipient.load()); assertTrue(database.sync().dirty().isEmpty())
        assertTrue(runCatching { recipient.restore(before.withExpense(100)) }.isFailure)
        sync.detach(); assertEquals(before.withExpense(100).expenses.size, recipient.restore(before.withExpense(100)).expenses.size)
    }

    @Test fun `Room 2 upgrade adds only sync state and preserves existing aggregates`() = runBlocking {
        val name = "sync-journal-test.db"
        val sample = StorageFixtures.ledger()
        val schema = JSONObject(File("schemas/app.keevo.data.KeevoDatabase/2.json").readText()).getJSONObject("database")
        val location = context.getDatabasePath(name).also { it.parentFile?.mkdirs() }
        SQLiteDatabase.openOrCreateDatabase(location, null).use { raw ->
            Schema2Sql.createStatements.forEach(raw::execSQL)
            val setup = schema.getJSONArray("setupQueries")
            for (i in 0 until setup.length()) raw.execSQL(setup.getString(i))
            raw.version = 2
        }
        val builder = androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory()
            .create(androidx.sqlite.db.SupportSQLiteOpenHelper.Configuration.builder(context).name(name)
                .callback(object : androidx.sqlite.db.SupportSQLiteOpenHelper.Callback(2) {
                    override fun onCreate(db: androidx.sqlite.db.SupportSQLiteDatabase) = error("Expected Room 2")
                    override fun onUpgrade(db: androidx.sqlite.db.SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = error("Unexpected migration")
                }).build())
        builder.use { helper ->
            val raw = helper.writableDatabase
            Schema2Sql.installChecks(raw)
            raw.execSQL("INSERT INTO storage_slots VALUES (0)")
            Schema2Sql.insertSnapshot(raw, LedgerRows.from(sample, ACTIVE_SLOT))
        }
        val migrated = db(name)
        assertEquals(sample, LedgerStore(context, migrated).load())
        assertEquals(3, migrated.openHelper.readableDatabase.version)
        assertNull(migrated.sync().session())
        assertTrue(migrated.sync().dirty().isEmpty())
    }

    @Test fun `an outbox payload larger than one cursor window is persisted in limited rows`() = runBlocking {
        val first = db()
        val store = LedgerStore(context, first)
        store.update { ledger -> ledger.copy(expenses = (1..1300).map { index ->
            Expense(id = "bulk-synthetic-$index", space = Space.HOME, categoryId = ledger.categories.first().id,
                amountCents = 100, paymentId = "cash", note = "N".repeat(1500))
        }) }
        val journal = SyncJournal(first)
        journal.start(pairing, publish = true)
        val pending = journal.prepare(journal.session()!!)!!
        val chunks = first.sync().pendingChunks()
        assertTrue(chunks.sumOf { it.bytes.size } > 2 * 1024 * 1024)
        assertTrue(chunks.all { it.bytes.size <= 128 * 1024 })
        first.close()
        val reopened = SyncJournal(db())
        assertEquals(pending, reopened.prepare(reopened.session()!!))
    }

    @Test fun `confirmed CA survives reopening and rotation preserves pending operations and local amounts`() = runBlocking {
        val oldCa = TlsFixtures.first.ca()
        val newCa = TlsFixtures.second.ca()
        val origin = "https://localhost:8443"
        val first = ServerTrust(origin, oldCa.encoded)
        val draft = ServerTrustDraft(context)
        draft.save(first)
        try {
            assertEquals(first, ServerTrustDraft(context).read())
            assertEquals(oldCa.fingerprint, ServerTrustDraft(context).read()!!.certificate()!!.fingerprint)
            val database = db()
            val data = LedgerStore(context, database)
            val before = data.update { it.withExpense(555) }
            val journal = SyncJournal(database)
            journal.start(pairing, publish = true)
            val pending = journal.prepare(journal.session()!!)
            journal.block(journal.session()!!, "tls")
            var paired = ConnectionProfile(origin, pairing, oldCa.encoded)
            val session = journal.session()
            val replacement = ServerTrust(origin, newCa.encoded)
            assertTrue(runCatching {
                journal.replaceTrust(paired, replacement, { throw javax.net.ssl.SSLHandshakeException("synthetic") }, { paired = it })
            }.isFailure)
            assertEquals(first, paired.trust())
            assertEquals(session, journal.session())
            assertEquals(before, data.load())
            assertTrue(runCatching {
                journal.replaceTrust(paired, replacement.copy(endpoint = "https://127.0.0.1:8443"), { error("Must not probe a different origin") }, { paired = it })
            }.exceptionOrNull() is IllegalArgumentException)
            journal.replaceTrust(paired, replacement, { assertEquals(replacement, it) }, { paired = it })
            assertEquals(pairing, paired.pairing)
            assertEquals(replacement, paired.trust())
            assertNull(journal.session()!!.blocked)
            assertEquals(pending, journal.prepare(journal.session()!!))
            assertEquals(before, data.load())
            assertEquals(paired, syncJson.decodeFromString<ConnectionProfile>(syncJson.encodeToString(ConnectionProfile.serializer(), paired)))
            val legacy = syncJson.encodeToString(ConnectionProfile.serializer(), ConnectionProfile(origin, pairing)).replace(",\"caDer\":null", "")
            assertNull(syncJson.decodeFromString<ConnectionProfile>(legacy).caDer)
        } finally { draft.clear() }
    }

    @Test fun `endpoint only accepts HTTPS origins without credentials or additional URL components`() {
        assertEquals("https://localhost:8443", SyncTransport.validateEndpoint("https://localhost:8443").toString())
        for (url in listOf("http://localhost", "https://user@localhost", "https://localhost/api", "https://localhost/?token=synthetic", "https://localhost/#fragment")) {
            assertThrows(IllegalArgumentException::class.java) { SyncTransport.validateEndpoint(url) }
        }
    }
}
