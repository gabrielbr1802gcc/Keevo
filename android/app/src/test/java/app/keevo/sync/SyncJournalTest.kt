package app.keevo.sync

import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import app.keevo.core.*
import app.keevo.core.sync.*
import app.keevo.data.*
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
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
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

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
    private fun Ledger.key(id: String) = AggregateKey(AggregateKind.EXPENSE, id)
    private fun Ledger.amount(id: String, value: Long) = copy(expenses = expenses.map { if (it.id == id) it.copy(amountCents = value) else it })
    private fun Ledger.addExpense(id: String, value: Long) = copy(expenses = expenses + Expense(
        id = id, space = Space.HOME, categoryId = categories.first().id, paymentId = "cash", amountCents = value))
    private suspend fun SyncJournal.seedRemote() {
        start(pairing, publish = true)
        val seed = prepare(session()!!)!!
        acknowledge(session()!!, seed, PushResult(1))
        assertTrue(applyPage(session()!!, seed.page(1)))
    }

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
        assertEquals(7, migrated.openHelper.readableDatabase.version)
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
                raw.execSQL("DROP TABLE sync_conflict_chunks")
                raw.execSQL("DROP TABLE attachment_refs")
                raw.execSQL("DROP TABLE attachment_cursors")
                raw.execSQL("DROP TABLE archive_recovery_refs")
                raw.execSQL("DROP TABLE archive_recovery_state")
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
        assertEquals(7, upgraded.openHelper.readableDatabase.version)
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
            val successfulAt = journal.session()!!.lastSuccessAt
            assertNotNull(successfulAt)
            assertEquals(local, ledger.load())
            journal.recordAttempt(journal.session()!!, SyncAttemptFailure.CONNECTION)
            val diagnostic = ledger.observeSyncDiagnostic().first()!!
            assertEquals(successfulAt, diagnostic.lastSuccessAt)
            assertEquals(SyncAttemptFailure.CONNECTION.name, diagnostic.lastFailure)
            assertEquals(0, diagnostic.pendingCount)
        }
    }

    @Test fun `simultaneous conflicts keep independent queue entries and use the received revision`() = runBlocking {
        val initialDb = db()
        val store = LedgerStore(context, initialDb)
        val initial = store.update { it.addExpense("conflict-a", 100).addExpense("conflict-b", 110) }
        val journal = SyncJournal(initialDb)
        journal.seedRemote()
        val local = store.update { it.amount("conflict-a", 200).amount("conflict-b", 210).addExpense("independent", 250) }
        val a = initial.key("conflict-a")
        val b = initial.key("conflict-b")
        val incoming = SharedLedger.project(initial.amount(a.id, 300).amount(b.id, 310).addExpense("remote-only", 360))
        val page = PushRequest("synthetic-remote", listOf(
            Mutation(a, 1, incoming[a]), Mutation(b, 1, incoming[b]),
            Mutation(initial.key("remote-only"), null, incoming[initial.key("remote-only")])
        )).page(2, ours = false)
        assertFalse(journal.applyPage(journal.session()!!, page))
        val status = store.observeSyncDiagnostic().first()!!
        assertTrue(status.canCompare)
        assertEquals(3, status.pendingCount)
        initialDb.close()
        val reopened = db()
        val recovered = SyncJournal(reopened)
        val preview = recovered.previewConflicts()!!
        assertEquals(setOf(a, b), preview.expenses.map { it.key }.toSet())
        assertEquals(local, LedgerStore(context, reopened).load())

        val choices = mapOf(a to ConflictChoice.LOCAL, b to ConflictChoice.SERVER)
        recovered.refreshPermissions(recovered.session()!!, SyncPermissions.parse("r"))
        assertTrue(runCatching { recovered.resolveConflicts(preview, choices) }.isFailure)
        assertEquals(1L, recovered.session()!!.cursor)
        assertEquals(3, reopened.sync().dirty().size)
        assertEquals(local, LedgerStore(context, reopened).load())
        recovered.refreshPermissions(recovered.session()!!, SyncPermissions.parse("rcud"))
        recovered.resolveConflicts(recovered.previewConflicts()!!, choices)
        val ledger = LedgerStore(context, reopened).load()
        assertEquals(mapOf(a.id to 200L, b.id to 310L, "independent" to 250L, "remote-only" to 360L),
            ledger.expenses.associate { it.id to it.amountCents })
        val send = recovered.prepare(recovered.session()!!)!!
        assertEquals(mapOf(a to 2L, initial.key("independent") to null), send.mutations.associate { it.key to it.baseRevision })
        assertFalse(LedgerStore(context, reopened).observeSyncDiagnostic().first()!!.canCompare)
    }

    @Test fun `a tombstoned expense can be kept under a new id only with create permission`() = runBlocking {
        val database = db()
        val store = LedgerStore(context, database)
        val initial = store.update { it.addExpense("tombstone-fixture", 100) }
        val key = initial.key("tombstone-fixture")
        val journal = SyncJournal(database)
        journal.seedRemote()
        store.update { it.amount(key.id, 220) }
        val deletion = PushRequest("remote-delete", listOf(Mutation(key, 1, null))).page(2, ours = false)
        assertFalse(journal.applyPage(journal.session()!!, deletion))
        journal.refreshPermissions(journal.session()!!, SyncPermissions.parse("ru"))
        val explicitlyBlocked = journal.previewConflicts()!!
        assertFalse(explicitlyBlocked.expenses.single().localAllowed)
        assertTrue(runCatching { journal.resolveConflicts(explicitlyBlocked, mapOf(key to ConflictChoice.LOCAL)) }.isFailure)
        assertEquals(key.id, store.load().expenses.single().id)
        journal.refreshPermissions(journal.session()!!, SyncPermissions.parse("rc"))
        journal.resolveConflicts(journal.previewConflicts()!!, mapOf(key to ConflictChoice.LOCAL))
        val replacement = store.load().expenses.single()
        assertNotEquals(key.id, replacement.id)
        assertEquals(220L, replacement.amountCents)
        assertNull(database.sync().remote().single { it.key == key }.value())
        val queued = journal.prepare(journal.session()!!)!!.mutations.single()
        assertEquals(replacement.id, queued.key.id)
        assertNull(queued.baseRevision)
    }

    @Test fun `remote position changes rebase a pending edit without discarding its body`() = runBlocking {
        val database = db()
        val store = LedgerStore(context, database)
        val initial = store.update { it.addExpense("position-fixture", 100) }
        val key = initial.key("position-fixture")
        val journal = SyncJournal(database)
        journal.seedRemote()
        store.update { it.amount(key.id, 200) }
        val position = SharedLedger.project(initial).getValue(key).copy(position = 3)
        val page = PushRequest("remote-position", listOf(Mutation(key, 1, position))).page(2, ours = false)
        assertTrue(journal.applyPage(journal.session()!!, page))
        assertNull(journal.previewConflicts())
        assertEquals(200L, store.load().expenses.single().amountCents)
        assertEquals(2L, journal.prepare(journal.session()!!)!!.mutations.single().baseRevision)
    }

    @Test fun `invalid references roll back conflict choices without losing the blocked page or queue`() = runBlocking {
        val database = db()
        val store = LedgerStore(context, database)
        val base = store.update { it.addExpense("fixture-deleted-with-category", 100) }
        val journal = SyncJournal(database)
        journal.seedRemote()
        val expense = base.expenses.single()
        val key = base.key(expense.id)
        val local = store.update { it.amount(key.id, 200) }
        val deleted = PushRequest("remote-delete", listOf(Mutation(key, 1, null),
            Mutation(AggregateKey(AggregateKind.CATEGORY, expense.categoryId), 1, null))).page(2, ours = false)
        assertFalse(journal.applyPage(journal.session()!!, deleted))
        val preview = journal.previewConflicts()!!
        assertTrue(runCatching { journal.resolveConflicts(preview, mapOf(key to ConflictChoice.LOCAL)) }.isFailure)
        assertEquals(preview, journal.previewConflicts())
        assertEquals(local, store.load())
        assertEquals(1, database.sync().dirty().size)
        assertEquals(1L, journal.session()!!.cursor)
        journal.resolveConflicts(preview, mapOf(key to ConflictChoice.SERVER))
        assertTrue(store.load().expenses.isEmpty())
        assertTrue(database.sync().dirty().isEmpty())
    }

    @Test fun `a typed push conflict pulls the differing revision without clearing other local changes`() = runBlocking {
        val database = db()
        val store = LedgerStore(context, database)
        val initial = store.update { it.addExpense("fixture-expense", 100) }
        val journal = SyncJournal(database)
        journal.seedRemote()
        val key = initial.key("fixture-expense")
        val local = store.update { it.amount(key.id, 200).addExpense("fixture-independent", 80) }
        val pending = journal.prepare(journal.session()!!)!!
        val remote = SharedLedger.project(initial.amount(key.id, 300))
        val page = PushRequest("concurrent-commit", listOf(Mutation(key, 1, remote[key]))).page(2, ours = false)
        val tls = TlsFixtures.first
        MockWebServer().use { server ->
            server.useHttps(TlsFixtures.serverContext(tls.valid).socketFactory, false)
            server.start(InetAddress.getByName("127.0.0.1"), 0)
            server.enqueue(MockResponse().setBody(syncJson.encodeToString(PermissionsResult("rcud"))))
            server.enqueue(MockResponse().setResponseCode(409).setBody(syncJson.encodeToString(ConflictResult(listOf(key)))))
            server.enqueue(MockResponse().setBody(syncJson.encodeToString(page)))
            SyncTransport(ServerTrust("https://localhost:${server.port}", tls.ca().encoded)).use {
                assertFalse(PrivateSync.exchange(journal, journal.session()!!, pairing, it))
            }
            val requests = List(3) { checkNotNull(server.takeRequest(1, TimeUnit.SECONDS)) }
            assertEquals(pending, syncJson.decodeFromString<PushRequest>(requests[1].body.readUtf8()))
            assertTrue(requests[2].path!!.endsWith("/pull?after=1"))
            assertNull(journal.session()!!.pending)
            assertEquals(2, database.sync().dirty().size)
            assertEquals(local, store.load())
            assertEquals(key, journal.previewConflicts()!!.expenses.single().key)
        }
    }

    @Test fun `interrupted Room 4 migration rolls back schema additions and keeps durable pending bytes`() = runBlocking {
        val name = "sync-journal-test.db"
        val previous = db(name)
        val store = LedgerStore(context, previous)
        val original = store.update { it.addExpense("migration-fixture", 102) }
        val journal = SyncJournal(previous)
        journal.start(pairing, publish = true)
        val queued = journal.prepare(journal.session()!!)!!
        previous.close()
        val path = context.getDatabasePath(name).path
        SQLiteDatabase.openDatabase(path, null, SQLiteDatabase.OPEN_READWRITE).use { raw ->
            raw.beginTransaction()
            try {
                val schema = JSONObject(File("schemas/app.keevo.data.KeevoDatabase/4.json").readText()).getJSONObject("database")
                val entities = schema.getJSONArray("entities")
                val table = (0 until entities.length()).map(entities::getJSONObject).single { it.getString("tableName") == "sync_session" }
                raw.execSQL("ALTER TABLE sync_session RENAME TO synthetic_version_five")
                raw.execSQL(table.getString("createSql").replace("\${TABLE_NAME}", "sync_session"))
                raw.execSQL("""INSERT INTO sync_session SELECT id, datasetId, deviceId, mode, cursor, pending,
                    acknowledged, blocked, permissionsMask FROM synthetic_version_five""")
                raw.execSQL("DROP TABLE synthetic_version_five")
                raw.execSQL("DROP TABLE sync_conflict_chunks")
                raw.execSQL("DROP TABLE attachment_refs")
                raw.execSQL("DROP TABLE attachment_cursors")
                raw.execSQL("DROP TABLE archive_recovery_refs")
                raw.execSQL("DROP TABLE archive_recovery_state")
                val setup = schema.getJSONArray("setupQueries")
                for (i in 0 until setup.length()) raw.execSQL(setup.getString(i))
                raw.version = 4
                raw.setTransactionSuccessful()
            } finally { raw.endTransaction() }
        }
        val interrupted = KeevoDatabase.builder(context, name).addMigrations(object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                SyncRecoveryMigration.migrate(db)
                error("Synthetic interruption")
            }
        }).build()
        try { assertTrue(runCatching { SyncJournal(interrupted).session() }.isFailure) }
        finally { interrupted.close() }
        SQLiteDatabase.openDatabase(path, null, SQLiteDatabase.OPEN_READONLY).use { raw ->
            assertEquals(4, raw.version)
            raw.rawQuery("SELECT name FROM sqlite_master WHERE name = 'sync_conflict_chunks'", null).use { assertFalse(it.moveToFirst()) }
        }
        val reopened = db(name)
        val recovered = SyncJournal(reopened)
        assertEquals(original, LedgerStore(context, reopened).load())
        assertEquals(queued, recovered.prepare(recovered.session()!!))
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
