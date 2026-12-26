package app.keevo.sync

import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import app.keevo.core.*
import app.keevo.core.sync.*
import app.keevo.data.*
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.json.JSONObject
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.util.concurrent.TimeUnit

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
        assertEquals(4, migrated.openHelper.readableDatabase.version)
        assertNull(migrated.sync().session())
        assertTrue(migrated.sync().dirty().isEmpty())
    }

    @Test fun `Room 3 upgrades with pending bytes local values and cursor intact`() = runBlocking {
        val name = "sync-journal-test.db"
        val previous = db(name)
        val ledger = LedgerStore(context, previous)
        val journal = SyncJournal(previous)
        val original = ledger.update { it.withExpense(845) }
        journal.start(pairing, publish = true)
        val pending = journal.prepare(journal.session()!!)!!
        val session = journal.session()!!
        previous.close()
        SQLiteDatabase.openDatabase(context.getDatabasePath(name).path, null, SQLiteDatabase.OPEN_READWRITE).use { raw ->
            raw.beginTransaction()
            try {
                raw.execSQL("ALTER TABLE sync_session RENAME TO sync_session_upgrade_fixture")
                raw.execSQL("""CREATE TABLE sync_session (id INTEGER NOT NULL PRIMARY KEY, datasetId TEXT NOT NULL,
                    deviceId TEXT NOT NULL, mode TEXT NOT NULL, cursor INTEGER NOT NULL, pending TEXT, acknowledged INTEGER, blocked TEXT)""")
                raw.execSQL("""INSERT INTO sync_session SELECT id, datasetId, deviceId, mode, cursor, pending,
                    acknowledged, blocked FROM sync_session_upgrade_fixture""")
                raw.execSQL("DROP TABLE sync_session_upgrade_fixture")
                val setup = JSONObject(File("schemas/app.keevo.data.KeevoDatabase/3.json").readText())
                    .getJSONObject("database").getJSONArray("setupQueries")
                for (i in 0 until setup.length()) raw.execSQL(setup.getString(i))
                raw.version = 3
                raw.setTransactionSuccessful()
            } finally { raw.endTransaction() }
        }
        val upgraded = db(name)
        val upgradedJournal = SyncJournal(upgraded)
        assertEquals(original, LedgerStore(context, upgraded).load())
        assertEquals(session, upgradedJournal.session())
        assertEquals(pending, upgradedJournal.prepare(session))
        assertEquals(4, upgraded.openHelper.readableDatabase.version)
    }

    @Test fun `shared commit schedules once and deleted record does not mark shifted records as updates`() = runBlocking {
        val database = db()
        var scheduled = 0
        val journal = SyncJournal(database)
        val store = LedgerStore(context, database, onSharedWrite = {
            assertTrue(database.sync().dirty().isNotEmpty())
            scheduled++
        })
        val initial = store.update {
            val first = it.withExpense(700)
            first.copy(expenses = first.expenses + first.expenses.single().copy(id = "synthetic-neighbor"))
        }
        journal.start(pairing, publish = true)
        val seed = journal.prepare(journal.session()!!)!!
        journal.acknowledge(journal.session()!!, seed, PushResult(1))
        journal.applyPage(journal.session()!!, seed.page(1))
        journal.refreshPermissions(journal.session()!!, SyncPermissions.parse("rd"))
        assertTrue(runCatching { store.update { it.withExpense(800) } }.isFailure)
        assertEquals(initial, store.load())
        store.update { it.copy(preferences = it.preferences.copy(hideAmounts = true)) }
        assertEquals(0, scheduled)
        store.update { it.copy(expenses = it.expenses.drop(1)) }
        assertEquals(1, scheduled)
        val delete = journal.prepare(journal.session()!!)!!.mutations.single()
        assertEquals(initial.expenses.first().id, delete.key.id)
        assertEquals(DevicePermission.DELETE, delete.requiredPermission())
    }

    @Test fun `permission denial preserves exact pending work and grant resumes it after reopening`() = runBlocking {
        val database = db()
        val ledger = LedgerStore(context, database)
        val local = ledger.update { it.withExpense(678) }
        val journal = SyncJournal(database)
        journal.start(pairing, publish = true)
        val pending = journal.prepare(journal.session()!!)!!
        val tls = TlsFixtures.first
        MockWebServer().use { server ->
            server.useHttps(TlsFixtures.serverContext(tls.valid).socketFactory, false)
            server.start(InetAddress.getByName("127.0.0.1"), 0)
            val trust = ServerTrust("https://localhost:${server.port}", tls.ca().encoded)
            server.enqueue(MockResponse().setResponseCode(404)) // Original v1 server fallback.
            server.enqueue(MockResponse().setResponseCode(403).addHeader(SYNC_PERMISSIONS_HEADER, "r")
                .setBody(syncJson.encodeToString(SyncError("permission_denied"))))
            SyncTransport(trust).use { assertFalse(PrivateSync.exchange(journal, journal.session()!!, pairing, it)) }
            assertEquals("permissions", journal.session()!!.blocked)
            assertEquals(SyncPermissions.parse("r").mask, journal.session()!!.permissionsMask)
            assertEquals(local, ledger.load())
            assertEquals(pending.operationId, journal.session()!!.pending)
            assertTrue(database.sync().pendingChunks().isNotEmpty())
            database.close()
            val reopened = db()
            val next = SyncJournal(reopened)
            assertEquals(local, LedgerStore(context, reopened).load())
            server.enqueue(MockResponse().setBody(syncJson.encodeToString(PermissionsResult("r"))))
            SyncTransport(trust).use { assertFalse(PrivateSync.exchange(next, next.session()!!, pairing, it)) }
            assertEquals(3, server.requestCount)
            server.enqueue(MockResponse().setBody(syncJson.encodeToString(PermissionsResult("rc"))))
            server.enqueue(MockResponse().setBody(syncJson.encodeToString(PushResult(1))))
            server.enqueue(MockResponse().setBody(syncJson.encodeToString(pending.page(1))))
            server.enqueue(MockResponse().setBody(syncJson.encodeToString(PullResult(1, emptyList(), false))))
            SyncTransport(trust).use { assertFalse(PrivateSync.exchange(next, next.session()!!, pairing, it)) }
            val posts = List(7) { checkNotNull(server.takeRequest(1, TimeUnit.SECONDS)) }.filter { it.method == "POST" }
            assertEquals(listOf(pending, pending), posts.map { syncJson.decodeFromString<PushRequest>(it.body.readUtf8()) })
            assertNull(next.session()!!.pending)
            assertEquals(local, LedgerStore(context, reopened).load())
        }
    }

    @Test fun `transport losses retry the same push and resume pull without another push`() = runBlocking {
        val database = db()
        val ledger = LedgerStore(context, database)
        val local = ledger.update { it.withExpense(929) }
        val journal = SyncJournal(database)
        journal.start(pairing, publish = true)
        val pending = journal.prepare(journal.session()!!)!!
        val tls = TlsFixtures.first
        MockWebServer().use { server ->
            server.useHttps(TlsFixtures.serverContext(tls.valid).socketFactory, false)
            server.start(InetAddress.getByName("127.0.0.1"), 0)
            val trust = ServerTrust("https://localhost:${server.port}", tls.ca().encoded)
            fun grant() = server.enqueue(MockResponse().setBody(syncJson.encodeToString(PermissionsResult("rcud"))))
            suspend fun exchange() = SyncTransport(trust).use { PrivateSync.exchange(journal, journal.session()!!, pairing, it) }
            grant()
            server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST))
            assertTrue(runCatching { exchange() }.exceptionOrNull() is IOException)
            assertEquals(pending.operationId, journal.session()!!.pending)
            assertNull(journal.session()!!.acknowledged)
            grant()
            server.enqueue(MockResponse().setBody(syncJson.encodeToString(PushResult(1))))
            val page = syncJson.encodeToString(pending.page(1))
            server.enqueue(MockResponse().setBody(page).setSocketPolicy(SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY))
            assertTrue(runCatching { exchange() }.exceptionOrNull() is IOException)
            assertEquals(1L, journal.session()!!.acknowledged)
            assertEquals(0L, journal.session()!!.cursor)
            assertEquals(local, ledger.load())
            grant()
            server.enqueue(MockResponse().setBody(page))
            server.enqueue(MockResponse().setBody(syncJson.encodeToString(PullResult(1, emptyList(), false))))
            assertFalse(exchange())
            val requests = List(8) { checkNotNull(server.takeRequest(1, TimeUnit.SECONDS)) }
            assertEquals(listOf(pending, pending), requests.filter { it.method == "POST" }
                .map { syncJson.decodeFromString<PushRequest>(it.body.readUtf8()) })
            assertEquals(1L, journal.session()!!.cursor)
            assertEquals(local, ledger.load())
        }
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
