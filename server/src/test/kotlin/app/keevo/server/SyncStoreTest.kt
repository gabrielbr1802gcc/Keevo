package app.keevo.server

import app.keevo.core.*
import app.keevo.core.sync.*
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.server.testing.*
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.sql.DriverManager
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class SyncStoreTest {
    @get:Rule val folder = TemporaryFolder()
    private fun store() = SyncStore(folder.root.toPath().resolve("test.sqlite"))
    private fun SyncStore.device(name: String) = pair(PairRequest(invite(), name))
    private fun operation(vararg mutations: Mutation) = PushRequest(UUID.randomUUID().toString(), mutations.toList())
    private fun seed() = initialLedger().let { base -> base.copy(expenses = listOf(
        Expense(id = "expense-synthetic", space = Space.HOME, categoryId = base.categories.first().id, amountCents = 8501, paymentId = "cash")
    ), preferences = base.preferences.copy(hideAmounts = true)) }
    private fun bootstrap(ledger: Ledger) = operation(*SharedLedger.project(ledger).map { (key, value) -> Mutation(key, null, value) }.toTypedArray()).copy(requireEmpty = true)
    private fun expense(ledger: Ledger) = SharedLedger.project(ledger).entries.single { it.key.kind == AggregateKind.EXPENSE }

    @Test fun `replacement revokes exactly one UUID preserves history and grants a single new identity`() {
        val db = store()
        val old = db.device("Synthetic")
        val other = db.device("Synthetic")
        db.push(db.datasetId, old.token, bootstrap(seed()))
        val read = SyncPermissions.parse("r")
        db.setPermissions(old.deviceId, read)
        assertThrows(IllegalArgumentException::class.java) { db.replaceDevice(old.deviceId, false) }
        assertThrows(IllegalArgumentException::class.java) { db.replaceDevice("Synthetic", true) }
        assertEquals(read, db.permissions(db.datasetId, old.token))
        val invitation = db.replaceDevice(old.deviceId, true)
        assertThrows(IllegalArgumentException::class.java) { db.replaceDevice(old.deviceId, true) }
        assertThrows(Denied::class.java) { db.pull(db.datasetId, old.token, 0) }
        val next = store().pair(PairRequest(invitation, "Synthetic"))
        assertThrows(Denied::class.java) { db.pair(PairRequest(invitation, "Duplicate")) }
        assertNotEquals(old.deviceId, next.deviceId)
        assertNotEquals(old.token, next.token)
        assertEquals(read, db.permissions(db.datasetId, next.token))
        assertEquals(db.pull(db.datasetId, other.token, 0), db.pull(db.datasetId, next.token, 0))
        val restricted = db.replaceDevice(next.deviceId, true, SyncPermissions.NONE)
        val blocked = db.pair(PairRequest(restricted, "Synthetic"))
        assertThrows(PermissionDenied::class.java) { db.pull(db.datasetId, blocked.token, 0) }
    }

    @Test fun `invitation storage failure rolls back revocation`() {
        val db = store()
        val old = db.device("Rollback")
        DriverManager.getConnection("jdbc:sqlite:" + folder.root.resolve("test.sqlite")).use {
            it.createStatement().execute("CREATE TRIGGER reject BEFORE INSERT ON invitations BEGIN SELECT RAISE(ABORT, 'fixture'); END")
        }
        assertThrows(java.sql.SQLException::class.java) { db.replaceDevice(old.deviceId, true) }
        assertEquals(SyncPermissions.ALL, db.permissions(db.datasetId, old.token))
    }

    @Test fun `invites expire are single use and revocation blocks both directions`() {
        val path = folder.root.toPath().resolve("expiry.sqlite")
        val first = SyncStore(path, Clock.fixed(Instant.EPOCH, ZoneOffset.UTC))
        val code = first.invite()
        val later = SyncStore(path, Clock.fixed(Instant.EPOCH.plusSeconds(600), ZoneOffset.UTC))
        assertThrows(Denied::class.java) { later.pair(PairRequest(code, "Expired")) }
        val valid = later.invite(); val device = later.pair(PairRequest(valid, "Test device"))
        assertThrows(Denied::class.java) { later.pair(PairRequest(valid, "Second")) }
        assertThrows(Denied::class.java) { later.pull("other-dataset", device.token, 0) }
        assertTrue(later.revoke(device.deviceId))
        assertThrows(Denied::class.java) { later.pull(later.datasetId, device.token, 0) }
        assertThrows(Denied::class.java) { later.push(later.datasetId, device.token, bootstrap(seed())) }
    }

    @Test fun `retries and revisions preserve financial versions and tombstones across reopen`() {
        val server = store(); val a = server.device("A"); val b = server.device("B")
        val initial = seed(); val request = bootstrap(initial)
        assertEquals(1L, server.push(server.datasetId, a.token, request).cursor)
        assertEquals(1L, store().push(server.datasetId, a.token, request).cursor)
        assertThrows(OperationReused::class.java) { server.push(server.datasetId, a.token, request.copy(requireEmpty = false)) }
        val first = server.pull(server.datasetId, b.token, 0).batches.single()
        val ledger = SharedLedger.assemble(first.aggregates.associate { it.key to it.value!! })
        assertEquals(8501L, Money.sum(ledger.expenses)); assertFalse(ledger.preferences.hideAmounts)
        val changed = initial.copy(expenses = initial.expenses.map { it.copy(amountCents = 9000) })
        val (key, value) = expense(changed)
        assertEquals(2L, server.push(server.datasetId, a.token, operation(Mutation(key, 1, value))).cursor)
        val conflict = assertThrows(Conflicting::class.java) { server.push(server.datasetId, b.token, operation(Mutation(key, 1, null))) }
        assertEquals(listOf(key), conflict.keys)
        assertEquals(3L, server.push(server.datasetId, b.token, operation(Mutation(key, 2, null))).cursor)
        assertTrue(server.pull(server.datasetId, a.token, 1).hasMore)
        val tombstone = store().pull(server.datasetId, a.token, 2).batches.single().aggregates.single()
        assertEquals(3L, tombstone.revision); assertNull(tombstone.value)
        assertThrows(IllegalArgumentException::class.java) { server.push(server.datasetId, a.token, operation(Mutation(key, 3, value))) }
        assertThrows(CursorAhead::class.java) { server.pull(server.datasetId, a.token, 99) }
    }

    @Test fun `invalid batch rolls back and concurrent clients cannot both commit the same revision`() {
        val server = store(); val a = server.device("A"); val b = server.device("B")
        val initial = seed()
        server.push(server.datasetId, a.token, bootstrap(initial))
        val (key, value) = expense(initial)
        val orphan = expense(initial.copy(expenses = initial.expenses.map { it.copy(paymentId = "missing") })).value
        val payment = SharedLedger.project(initial).keys.first { it.kind == AggregateKind.PAYMENT && it.id == "pix" }
        assertThrows(IllegalArgumentException::class.java) { server.push(server.datasetId, a.token, operation(Mutation(payment, 1, null), Mutation(key, 1, orphan))) }
        assertTrue(server.pull(server.datasetId, a.token, 1).batches.isEmpty())
        val executor = Executors.newFixedThreadPool(2)
        try {
            val result = listOf(a, b).map { device -> executor.submit<Boolean> {
                try { store().push(server.datasetId, device.token, operation(Mutation(key, 1, value))); true }
                catch (_: Conflicting) { false }
            } }.map { it.get(10, java.util.concurrent.TimeUnit.SECONDS) }
            assertEquals(1, result.count { it })
        } finally { executor.shutdownNow() }
    }

    @Test fun `Ktor API enforces credentials content type request size and atomic pull`() = testApplication {
        val server = store()
        application { syncApi(server) }
        val route = "/v1/datasets/${server.datasetId}"
        assertEquals(HttpStatusCode.Unauthorized, client.get("$route/pull?after=0").status)
        assertEquals(HttpStatusCode.UnsupportedMediaType, client.post("/v1/pair") { setBody("plain") }.status)
        assertEquals(HttpStatusCode.PayloadTooLarge, client.post("/v1/pair") {
            contentType(ContentType.Application.Json); setBody("x".repeat(5000))
        }.status)
        val pair = client.post("/v1/pair") {
            contentType(ContentType.Application.Json)
            setBody(syncJson.encodeToString(PairRequest(server.invite(), "Test")))
        }
        assertEquals(HttpStatusCode.OK, pair.status)
        val device = syncJson.decodeFromString<PairResult>(pair.bodyAsText())
        val request = bootstrap(seed())
        val push = client.post("$route/push") {
            bearerAuth(device.token); contentType(ContentType.Application.Json); setBody(syncJson.encodeToString(request))
        }
        assertEquals(HttpStatusCode.OK, push.status)
        val pulled = client.get("$route/pull?after=0") { bearerAuth(device.token) }
        assertEquals(1L, syncJson.decodeFromString<PullResult>(pulled.bodyAsText()).cursor)
        assertEquals("no-store", pulled.headers[HttpHeaders.CacheControl])
    }

    @Test fun `v1 database keeps existing tokens invites idempotency and revisions on upgrade`() {
        val path = folder.root.toPath().resolve("test.sqlite")
        val original = store()
        val device = original.device("Existing device")
        val invite = original.invite()
        val initial = bootstrap(seed())
        val result = original.push(original.datasetId, device.token, initial)
        DriverManager.getConnection("jdbc:sqlite:$path").use { db ->
            db.createStatement().use {
                it.execute("ALTER TABLE devices DROP COLUMN permissions")
                it.execute("ALTER TABLE invitations DROP COLUMN permissions")
                it.execute("PRAGMA user_version = 1")
            }
        }
        val migrated = store()
        assertEquals(original.datasetId, migrated.datasetId)
        assertEquals(result, migrated.push(migrated.datasetId, device.token, initial))
        assertEquals(1L, migrated.pull(migrated.datasetId, device.token, 0).cursor)
        assertEquals(SyncPermissions.ALL, migrated.permissions(migrated.datasetId, device.token))
        val fromOldInvite = migrated.pair(PairRequest(invite, "Invited before migration"))
        assertEquals(SyncPermissions.ALL, migrated.devicePermissions(fromOldInvite.deviceId))
    }

    @Test fun `server migration rolls back when the second schema change fails`() {
        val path = folder.root.toPath().resolve("test.sqlite")
        val original = store()
        val device = original.device("Migration fixture")
        val data = bootstrap(seed())
        original.push(original.datasetId, device.token, data)
        DriverManager.getConnection("jdbc:sqlite:$path").use { db ->
            db.createStatement().use {
                it.execute("ALTER TABLE devices DROP COLUMN permissions")
                it.execute("PRAGMA user_version = 1")
            }
        }
        // The invitation column causes the second ALTER to fail after the first was executed.
        assertThrows(java.sql.SQLException::class.java) { store() }
        DriverManager.getConnection("jdbc:sqlite:$path").use { db ->
            db.createStatement().use { sql ->
                sql.executeQuery("PRAGMA user_version").use { assertTrue(it.next()); assertEquals(1, it.getInt(1)) }
                sql.executeQuery("SELECT count(*) FROM pragma_table_info('devices') WHERE name = 'permissions'").use {
                    assertTrue(it.next()); assertEquals(0, it.getInt(1))
                }
                sql.executeQuery("SELECT count(*) FROM operations").use { assertTrue(it.next()); assertEquals(1, it.getInt(1)) }
                sql.execute("ALTER TABLE invitations DROP COLUMN permissions")
            }
        }
        val recovered = store()
        assertEquals(1L, recovered.push(recovered.datasetId, device.token, data).cursor)
    }

    @Test fun `operator limits verbs per device and mixed batches are atomic`() {
        val server = store()
        val writer = server.device("Writer")
        val ledger = seed()
        server.push(server.datasetId, writer.token, bootstrap(ledger))
        val scoped = server.pair(PairRequest(server.invite(SyncPermissions.parse("rc")), "Limited"))
        fun push(request: PushRequest) = store().push(server.datasetId, scoped.token, request)
        val (key, value) = expense(ledger)
        val added = ledger.expenses.single().copy(id = "expense-created")
        val new = expense(ledger.copy(expenses = listOf(added)))
        val mixed = operation(Mutation(new.key, null, new.value), Mutation(key, 1, value))
        assertThrows(PermissionDenied::class.java) { push(mixed) }
        assertThrows(PermissionDenied::class.java) { push(operation(Mutation(key, 1, null))) }
        assertThrows(Conflicting::class.java) { push(operation(Mutation(key, null, value))) }
        assertTrue(server.pull(server.datasetId, writer.token, 1).batches.isEmpty())
        val create = operation(Mutation(new.key, null, new.value))
        assertEquals(2L, push(create).cursor)
        assertTrue(server.setPermissions(scoped.deviceId, SyncPermissions.parse("u")))
        assertEquals(SyncPermissions.parse("u"), store().devicePermissions(scoped.deviceId))
        assertThrows(PermissionDenied::class.java) { server.pull(server.datasetId, scoped.token, 0) }
        assertEquals(2L, push(create).cursor) // Only the exact receipt, with no new write.
        assertThrows(PermissionDenied::class.java) { push(operation(Mutation(new.key, 1, null))) }
        assertEquals(3L, push(operation(Mutation(new.key, 1, new.value))).cursor)
        assertTrue(server.setPermissions(scoped.deviceId, SyncPermissions.parse("rd")))
        assertThrows(PermissionDenied::class.java) { push(operation(Mutation(new.key, 2, new.value))) }
        assertEquals(4L, push(operation(Mutation(new.key, 2, null))).cursor)
        assertEquals(SyncPermissions.ALL, server.devicePermissions(writer.deviceId))
        assertTrue(server.revoke(scoped.deviceId))
        assertFalse(store().setPermissions(scoped.deviceId, SyncPermissions.ALL))
        assertThrows(Denied::class.java) { push(create) }
        assertThrows(Denied::class.java) { store().permissions(server.datasetId, scoped.token) }
    }

    @Test fun `permissions endpoint exposes only own grants and distinguishes forbidden from revoked`() = testApplication {
        val server = store()
        val device = server.pair(PairRequest(server.invite(SyncPermissions.NONE), "Restricted"))
        application { syncApi(server) }
        val path = "/v1/datasets/${server.datasetId}"
        val grants = client.get("$path/permissions") { bearerAuth(device.token) }
        assertEquals(HttpStatusCode.OK, grants.status)
        assertEquals(PermissionsResult("-"), syncJson.decodeFromString<PermissionsResult>(grants.bodyAsText()))
        assertEquals("no-store", grants.headers[HttpHeaders.CacheControl])
        assertEquals(HttpStatusCode.Unauthorized, client.get("/v1/datasets/other-dataset/permissions") { bearerAuth(device.token) }.status)
        val pull = client.get("$path/pull?after=0") { bearerAuth(device.token) }
        assertEquals(HttpStatusCode.Forbidden, pull.status)
        assertEquals("-", pull.headers[SYNC_PERMISSIONS_HEADER])
        assertEquals(SyncError("permission_denied"), syncJson.decodeFromString<SyncError>(pull.bodyAsText()))
        val push = client.post("$path/push") {
            bearerAuth(device.token); contentType(ContentType.Application.Json)
            setBody(syncJson.encodeToString(bootstrap(seed())))
        }
        assertEquals(HttpStatusCode.Forbidden, push.status)
        assertEquals("-", push.headers[SYNC_PERMISSIONS_HEADER])
        assertTrue(server.revoke(device.deviceId))
        assertEquals(HttpStatusCode.Unauthorized, client.get("$path/permissions") { bearerAuth(device.token) }.status)
    }

    @Test fun `aggregate and mutation count limits reject without advancing the cursor`() {
        val server = store()
        val device = server.device("Synthetic limits")
        val data = seed()
        server.push(server.datasetId, device.token, bootstrap(data))
        val oversized = expense(data.copy(expenses = data.expenses.map { it.copy(note = "x".repeat(SYNC_MAX_AGGREGATE_BYTES)) }))
        assertThrows(IllegalArgumentException::class.java) {
            server.push(server.datasetId, device.token, operation(Mutation(oversized.key, 1, oversized.value)))
        }
        val bulk = (1..SYNC_MAX_MUTATIONS + 1).map { Mutation(AggregateKey(AggregateKind.EXPENSE, "synthetic-$it"), null, null) }
        assertThrows(IllegalArgumentException::class.java) { server.push(server.datasetId, device.token, operation(*bulk.toTypedArray())) }
        assertTrue(server.pull(server.datasetId, device.token, 1).batches.isEmpty())
    }

    @Test fun `revocation racing a push serializes with its write and denies later requests`() {
        val server = store()
        val operatorDevice = server.device("Synthetic observer")
        val writer = server.device("Synthetic writer")
        val ledger = seed()
        server.push(server.datasetId, operatorDevice.token, bootstrap(ledger))
        assertEquals(1L, server.pull(server.datasetId, writer.token, 0).cursor)
        val (key, value) = expense(ledger)
        val change = operation(Mutation(key, 1, value))
        val ready = CountDownLatch(1)
        val executor = Executors.newFixedThreadPool(2)
        try {
            val push = executor.submit<Boolean> {
                check(ready.await(10, TimeUnit.SECONDS))
                try { server.push(server.datasetId, writer.token, change); true }
                catch (_: Denied) { false }
            }
            val revoke = executor.submit<Boolean> {
                ready.countDown()
                server.revoke(writer.deviceId)
            }
            assertTrue(revoke.get(10, TimeUnit.SECONDS))
            val accepted = push.get(10, TimeUnit.SECONDS)
            assertEquals(if (accepted) 2L else 1L, server.pull(server.datasetId, operatorDevice.token, 1).cursor)
            assertThrows(Denied::class.java) { server.push(server.datasetId, writer.token, change) }
            assertThrows(Denied::class.java) { server.pull(server.datasetId, writer.token, 1) }
        } finally { executor.shutdownNow() }
    }
}
