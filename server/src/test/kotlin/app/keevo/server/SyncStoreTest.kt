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
import java.util.UUID
import java.util.concurrent.Executors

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
}
