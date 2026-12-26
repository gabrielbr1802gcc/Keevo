package app.keevo.server

import app.keevo.core.*
import app.keevo.core.attachment.*
import app.keevo.core.sync.*
import io.ktor.client.call.body
import io.ktor.client.request.*
import io.ktor.http.*
import io.ktor.server.testing.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import java.security.MessageDigest
import java.sql.DriverManager
import java.util.UUID

class AttachmentTest {
    @get:Rule val temp = TemporaryFolder()
    private val bytes = "%PDF-1.4\nSynthetic fixture\n%%EOF".encodeToByteArray()
    private val expenseId = "synthetic-expense"
    private fun fixture() = SyncStore(temp.root.resolve("fixture.sqlite").toPath())
    private fun SyncStore.device(rights: String = "rcud") = pair(PairRequest(invite(SyncPermissions.parse(rights)), "Synthetic"))
    private fun initial(store: SyncStore, owner: PairResult) {
        val ledger = initialLedger().let { it.copy(expenses = listOf(
            Expense(id = expenseId, space = Space.HOME, categoryId = it.categories.first().id, amountCents = 100, paymentId = "cash"))) }
        val changes = SharedLedger.project(ledger).map { (key, value) -> Mutation(key, null, value) }
        store.push(store.datasetId, owner.token, PushRequest(UUID.randomUUID().toString(), changes, requireEmpty = true))
    }
    private fun attachment(data: ByteArray = bytes) = Attachment(UUID.randomUUID().toString(), expenseId,
        MessageDigest.getInstance("SHA-256").digest(data).joinToString("") { "%02x".format(it) },
        "Documento sintético.pdf", "application/pdf", data.size.toLong(), "2024-01-01T00:00:00Z")

    @Test fun `streaming API rejects hash and size mismatches and serves only authorized confirmed references`() = testApplication {
        val store = fixture()
        val a = store.device()
        val reader = store.device("r")
        val uploadOnly = store.device("c")
        val service = AttachmentService(temp.newFolder(), 256, 1024)
        val desc = attachment()
        initial(store, a)
        application { syncApi(store, service) }
        val route = "/v1/datasets/${store.datasetId}/$ATTACHMENT_API"
        suspend fun stage(file: Attachment, device: PairResult) = client.post(route) {
            bearerAuth(device.token)
            contentType(ContentType.Application.Json)
            setBody(syncJson.encodeToString(file))
        }
        suspend fun putObject(id: String, data: ByteArray, device: PairResult) = client.put("$route/$id/object") {
            bearerAuth(device.token)
            contentType(ContentType.Application.OctetStream)
            setBody(data)
        }
        suspend fun getObject(id: String, device: PairResult) = client.get("$route/$id/object") { bearerAuth(device.token) }

        assertEquals(HttpStatusCode.Unauthorized, client.get("$route?after=0").status)
        assertEquals(HttpStatusCode.Forbidden, stage(desc, reader).status)
        assertEquals(HttpStatusCode.OK, stage(desc, a).status)
        assertEquals(HttpStatusCode.NotFound, getObject(desc.id, reader).status)
        assertEquals(HttpStatusCode.NotFound, putObject(desc.id, bytes, uploadOnly).status)
        assertEquals(HttpStatusCode.BadRequest, putObject(desc.id, bytes.copyOf().also { it[it.lastIndex] = 0 }, a).status)
        assertEquals(HttpStatusCode.BadRequest, putObject(desc.id, bytes.copyOf(bytes.size - 1), a).status)
        assertTrue(store.listAttachments(store.datasetId, reader.token, 0).changes.isEmpty())
        assertFalse(service.files.objectFile(desc.sha256).exists())
        assertEquals(HttpStatusCode.PayloadTooLarge, stage(attachment(ByteArray(257)), a).status)
        assertEquals(HttpStatusCode.OK, putObject(desc.id, bytes, a).status)
        assertArrayEquals(bytes, getObject(desc.id, reader).body<ByteArray>())
        assertEquals(HttpStatusCode.Forbidden, getObject(desc.id, uploadOnly).status)
        assertEquals(HttpStatusCode.BadRequest, getObject(desc.sha256, reader).status)
        assertEquals(HttpStatusCode.Unauthorized, client.get("/v1/datasets/other/$ATTACHMENT_API?after=0") { bearerAuth(a.token) }.status)
        assertEquals(1, store.listAttachments(store.datasetId, reader.token, 0).changes.size)
        assertTrue(service.files.verified(desc.sha256, desc.size))

        val duplicate = attachment()
        assertEquals(HttpStatusCode.OK, stage(duplicate, a).status)
        assertEquals(HttpStatusCode.OK, putObject(duplicate.id, bytes, a).status)
        assertEquals(2, store.listAttachments(store.datasetId, reader.token, 0).changes.size)
        val hashFiles = service.files.objectFile(desc.sha256).parentFile!!.listFiles()!!
        assertEquals(listOf(desc.sha256), hashFiles.map { it.name })
        assertEquals(HttpStatusCode.Forbidden, client.delete("$route/${desc.id}?revision=1") { bearerAuth(reader.token) }.status)
        assertEquals(HttpStatusCode.OK, client.delete("$route/${desc.id}?revision=1") { bearerAuth(a.token) }.status)
        assertEquals(HttpStatusCode.NotFound, getObject(desc.id, reader).status)
        assertArrayEquals(bytes, getObject(duplicate.id, reader).body<ByteArray>())
        assertTrue(store.listAttachments(store.datasetId, a.token, 2).changes.single().deleted)

        val financial = store.pull(store.datasetId, a.token, 0)
        assertEquals(1L, financial.cursor)
        assertEquals("100", financial.batches.single().aggregates.single { it.key.id == expenseId }.value!!.body.getValue("amountCents").toString())
    }

    @Test fun `permission changes and legacy expense deletion preserve objects without allowing access`() = runBlocking {
        val store = fixture()
        val owner = store.device()
        val writer = store.device()
        initial(store, owner)
        val desc = attachment()
        val files = CasFiles(temp.newFolder())
        store.stageAttachment(store.datasetId, writer.token, desc, MAX_ATTACHMENT_BYTES)
        val expected = store.pendingAttachment(store.datasetId, writer.token, desc.id)
        files.receive(expected.size, bytes.inputStream()::read).use { prepared ->
            assertTrue(store.setPermissions(writer.deviceId, SyncPermissions.parse("r")))
            assertThrows(PermissionDenied::class.java) {
                store.confirmAttachment(store.datasetId, writer.token, desc.id) { files.install(prepared, durable = true) }
            }
            assertFalse(files.objectFile(desc.sha256).exists())
            assertTrue(store.setPermissions(writer.deviceId, SyncPermissions.ALL))
            assertTrue(store.confirmAttachment(store.datasetId, writer.token, desc.id) { files.install(prepared, durable = true) }.confirmed)
        }
        val key = AggregateKey(AggregateKind.EXPENSE, expenseId)
        val edit = store.pull(store.datasetId, owner.token, 0).batches.single().aggregates.single { it.key == key }
        store.push(store.datasetId, owner.token, PushRequest(UUID.randomUUID().toString(), listOf(Mutation(key, 1, edit.value))))
        assertEquals(desc, store.readAttachment(store.datasetId, owner.token, desc.id))
        store.push(store.datasetId, owner.token, PushRequest(UUID.randomUUID().toString(), listOf(Mutation(key, 2, null))))
        assertThrows(AttachmentMissing::class.java) { store.readAttachment(store.datasetId, owner.token, desc.id) }
        assertEquals(desc, store.listAttachments(store.datasetId, owner.token, 0).changes.single().attachment)
        assertTrue(files.verified(desc.sha256, desc.size))
    }

    @Test fun `interruption and quota failure publish neither bytes nor a reference`() = runBlocking {
        val root = temp.newFolder()
        val files = CasFiles(root)
        var read = false
        assertTrue(runCatching { files.receive(256) {
            if (read) throw IOException("Synthetic interruption")
            read = true; bytes.copyInto(it); bytes.size
        } }.exceptionOrNull() is IOException)
        assertTrue(root.listFiles()!!.isEmpty())
        assertTrue(runCatching { files.receive(10, bytes.inputStream()::read) }.exceptionOrNull() is AttachmentLimit)
        val store = fixture()
        val writer = store.device()
        initial(store, writer)
        val desc = attachment()
        store.stageAttachment(store.datasetId, writer.token, desc, 256)
        files.receive(desc.size, bytes.inputStream()::read).use { prepared ->
            assertThrows(AttachmentLimit::class.java) {
                store.confirmAttachment(store.datasetId, writer.token, desc.id) { files.install(prepared, quota = 10, durable = true) }
            }
        }
        assertTrue(store.listAttachments(store.datasetId, writer.token, 0).changes.isEmpty())
        assertTrue(root.listFiles()!!.isEmpty())
    }

    @Test fun `migrating schema 2 keeps credentials and v1 cursor`() {
        val store = fixture()
        val owner = store.device()
        initial(store, owner)
        val path = temp.root.resolve("fixture.sqlite")
        DriverManager.getConnection("jdbc:sqlite:$path").use { db -> db.createStatement().use {
            it.execute("DROP TABLE attachment_refs")
            it.execute("PRAGMA user_version=2")
        } }
        val upgraded = fixture()
        assertEquals(store.datasetId, upgraded.datasetId)
        assertEquals(1L, upgraded.pull(upgraded.datasetId, owner.token, 0).cursor)
        assertTrue(upgraded.listAttachments(upgraded.datasetId, owner.token, 0).changes.isEmpty())
    }

    @Test fun `the 20 MiB ceiling is enforced on a generated streaming original`() = runBlocking {
        val root = temp.newFolder()
        val files = CasFiles(root)
        suspend fun receive(size: Long): PreparedAttachment {
            var remaining = size
            return files.receive(MAX_ATTACHMENT_BYTES) { buffer ->
                if (remaining == 0L) -1 else {
                    val count = minOf(remaining, buffer.size.toLong()).toInt()
                    buffer.fill(0, 0, count)
                    if (remaining == size) "%PDF-1.4\n".encodeToByteArray().copyInto(buffer)
                    remaining -= count
                    count
                }
            }
        }
        receive(MAX_ATTACHMENT_BYTES).use { assertEquals(MAX_ATTACHMENT_BYTES, it.size) }
        assertTrue(runCatching { receive(MAX_ATTACHMENT_BYTES + 1) }.exceptionOrNull() is AttachmentLimit)
        assertTrue(root.listFiles()!!.isEmpty())
    }

    @Test fun `CAS installs private bytes and repairs a damaged local copy without retaining it`() = runBlocking {
        val root = temp.newFolder()
        val files = CasFiles(root)
        val desc = attachment()
        files.receive(desc.size, bytes.inputStream()::read).use { prepared ->
            files.install(prepared)
        }
        val original = files.objectFile(desc.sha256)
        val privateMode = PosixFilePermissions.fromString("rw-------")
        assertEquals(privateMode, Files.getPosixFilePermissions(original.toPath()))
        original.writeBytes(bytes.copyOf().also { it[it.lastIndex] = 0 })
        assertFalse(files.verified(desc.sha256, desc.size))

        files.receive(desc.size, bytes.inputStream()::read).use { prepared ->
            assertThrows(CancellationException::class.java) {
                files.install(prepared, repairLocalCopy = true) { throw CancellationException("Synthetic cancellation") }
            }
            assertFalse(files.verified(desc.sha256, desc.size))
            files.install(prepared, repairLocalCopy = true)
        }
        assertArrayEquals(bytes, original.readBytes())
        assertEquals(privateMode, Files.getPosixFilePermissions(original.toPath()))
        assertEquals(listOf(desc.sha256.take(2)), root.list()!!.toList())
    }

    @Test fun `CAS quota counts canonical bytes and deduplicates verified originals`() = runBlocking {
        val files = CasFiles(temp.newFolder())
        files.receive(bytes.size.toLong(), bytes.inputStream()::read).use { prepared ->
            files.install(prepared, quota = prepared.size)
            files.install(prepared, quota = prepared.size)
        }
        val another = bytes + byteArrayOf(1)
        files.receive(another.size.toLong(), another.inputStream()::read).use { prepared ->
            assertThrows(AttachmentLimit::class.java) { files.install(prepared, quota = prepared.size) }
            assertFalse(files.objectFile(prepared.sha256).exists())
            files.install(prepared, quota = bytes.size + prepared.size)
        }
        assertTrue(files.verified(attachment(another).sha256, another.size.toLong()))
    }
}
