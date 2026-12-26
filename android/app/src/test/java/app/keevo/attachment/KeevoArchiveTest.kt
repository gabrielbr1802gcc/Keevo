package app.keevo.attachment

import app.keevo.core.*
import app.keevo.core.attachment.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.Random
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

class KeevoArchiveTest {
    @get:Rule val folder = TemporaryFolder()
    private val ledger = initialLedger().let { base ->
        base.copy(expenses = listOf(Expense(id = "synthetic-archive-expense", space = Space.HOME,
            categoryId = base.categories.first().id, amountCents = 2034, paymentId = "cash")))
    }
    private val original = "%PDF-1.4\nDocumento sintético".encodeToByteArray()

    private fun metadata(obj: PreparedAttachment) = Attachment(UUID.randomUUID().toString(), ledger.expenses.single().id,
        obj.sha256, "Sintético.pdf", obj.mime, obj.size, "2024-01-01T00:00:00Z")

    private suspend fun fixture(files: CasFiles, content: ByteArray = original): Attachment =
        files.receive(MAX_ATTACHMENT_BYTES, content.inputStream()::read).use {
            files.install(it)
            metadata(it)
        }

    private fun export(files: CasFiles, refs: List<Attachment>): File = folder.newFile().also { file ->
        file.outputStream().use { KeevoArchive.write(it, ledger, refs, files) }
    }

    private suspend fun read(file: File, scratch: File = folder.newFolder()): PreparedArchive =
        file.inputStream().use { KeevoArchive.prepare(it, scratch) }

    // The fixtures here are small. Production archive I/O streams object bytes.
    private fun rewrite(original: File, change: (String, ByteArray) -> Pair<String, ByteArray>?): File =
        folder.newFile().also { changed ->
            ZipFile(original).use { source ->
                ZipOutputStream(changed.outputStream()).use { output ->
                    source.entries().asSequence().forEach { entry ->
                        val raw = source.getInputStream(entry).use { it.readBytes() }
                        change(entry.name, raw)?.let { (name, bytes) ->
                            output.putNextEntry(ZipEntry(name))
                            output.write(bytes)
                            output.closeEntry()
                        }
                    }
                }
            }
        }

    @Test fun `two references share one object and restore byte for byte`() = runBlocking {
        val files = CasFiles(folder.newFolder())
        val first = fixture(files)
        assertEquals("7380a975c4dba6855968cb41dff5ac95e73dd01c79808713dbc954659388c26b", first.sha256)
        val other = first.copy(id = UUID.randomUUID().toString(), name = "Outra referência.pdf")
        val archive = export(files, listOf(first, other))
        ZipFile(archive).use { zip ->
            assertEquals(setOf("manifest.json", "ledger.json", "objects/${first.sha256}"), zip.entries().asSequence().map { it.name }.toSet())
        }
        read(archive).use { restored ->
            assertEquals(ledger, restored.ledger)
            assertEquals(listOf(first, other), restored.attachments)
            val target = CasFiles(folder.newFolder())
            restored.installObjects(target)
            assertArrayEquals(original, target.objectFile(first.sha256).readBytes())
        }
    }

    @Test fun `missing objects financial corruption and same size object corruption all fail preview`() = runBlocking {
        val files = CasFiles(folder.newFolder())
        val attachment = fixture(files)
        val archive = export(files, listOf(attachment))
        val missing = rewrite(archive) { name, bytes -> if (name.startsWith("objects/")) null else name to bytes }
        val corruptObject = rewrite(archive) { name, bytes ->
            if (name.startsWith("objects/")) bytes[bytes.lastIndex] = 0
            name to bytes
        }
        val corruptLedger = rewrite(archive) { name, bytes ->
            if (name == "ledger.json") bytes[bytes.lastIndex] = 0
            name to bytes
        }
        for (bad in listOf(missing, corruptObject, corruptLedger)) {
            val scratch = folder.newFolder()
            assertTrue(runCatching { read(bad, scratch) }.isFailure)
            assertTrue(scratch.listFiles()!!.isEmpty())
        }
    }

    @Test fun `unexpected paths duplicate entries and unsupported versions fail preview`() = runBlocking {
        val files = CasFiles(folder.newFolder())
        val first = fixture(files)
        val second = fixture(files, original + byteArrayOf(7))
        val archive = export(files, listOf(first, second))
        val outside = rewrite(archive) { name, bytes ->
            (if (name.startsWith("objects/")) "../${name.substringAfter('/')}" else name) to bytes
        }
        val future = rewrite(archive) { name, bytes ->
            name to if (name == "manifest.json") JsonObject(Json.parseToJsonElement(bytes.decodeToString()).jsonObject +
                ("version" to JsonPrimitive(2))).toString().encodeToByteArray() else bytes
        }
        val duplicateId = rewrite(archive) { name, bytes ->
            name to if (name == "manifest.json") {
                val manifest = Json.parseToJsonElement(bytes.decodeToString()).jsonObject
                val firstRow = manifest.getValue("attachments").jsonArray[0]
                JsonObject(manifest + ("attachments" to JsonArray(listOf(firstRow, firstRow)))).toString().encodeToByteArray()
            } else bytes
        }
        val duplicateEntry = folder.newFile().also { file ->
            // Equal-length entry names can be altered in the synthetic ZIP directory without changing content.
            val old = "objects/${second.sha256}"
            val same = "objects/${first.sha256}"
            file.writeBytes(archive.readBytes().toString(Charsets.ISO_8859_1).replace(old, same).toByteArray(Charsets.ISO_8859_1))
        }
        for (bad in listOf(outside, future, duplicateId, duplicateEntry)) assertTrue(runCatching { read(bad) }.isFailure)
    }

    @Test fun `truncated and interrupted streams leave neither a preview nor staged files`() = runBlocking {
        val files = CasFiles(folder.newFolder())
        val archive = export(files, listOf(fixture(files)))
        val bytes = archive.readBytes()
        val short = folder.newFile().apply { writeBytes(bytes.copyOf(bytes.size - 10)) }
        val scratch = folder.newFolder()
        assertTrue(runCatching { read(short, scratch) }.isFailure)
        var sent = false
        val failing = object : InputStream() {
            override fun read(): Int = throw IOException("Synthetic interruption")
            override fun read(buffer: ByteArray): Int {
                if (sent) throw IOException("Synthetic interruption")
                sent = true
                bytes.copyInto(buffer, endIndex = bytes.size / 2)
                return bytes.size / 2
            }
        }
        assertTrue(runCatching { KeevoArchive.prepare(failing, scratch) }.exceptionOrNull() is IOException)
        assertTrue(scratch.listFiles()!!.isEmpty())
    }

    @Test fun `large backups stream independent objects and preserve the financial JSON limit`() = runBlocking {
        val files = CasFiles(folder.newFolder())
        val refs = (1..3).map { seed ->
            val random = Random(seed.toLong())
            val fileSize = 16L * 1024 * 1024
            var remaining = fileSize
            files.receive(fileSize) { buffer ->
                if (remaining == 0L) -1 else {
                    random.nextBytes(buffer)
                    if (remaining == fileSize) "%PDF-1.4\n".encodeToByteArray().copyInto(buffer)
                    val count = minOf(remaining, buffer.size.toLong()).toInt()
                    remaining -= count
                    count
                }
            }.use { files.install(it); metadata(it) }
        }
        val archive = export(files, refs)
        assertTrue(archive.length() > 45L * 1024 * 1024)
        read(archive).use { prepared ->
            val target = CasFiles(folder.newFolder())
            prepared.installObjects(target)
            assertEquals(refs, prepared.attachments)
            assertTrue(refs.all { target.verified(it.sha256, it.size) })
        }
    }

    @Test fun `cancelling an empty archive write before the document handoff reports cancellation`() {
        val files = CasFiles(folder.newFolder())
        var wroteBytes = false
        val output = object : ByteArrayOutputStream() {
            override fun write(bytes: ByteArray, offset: Int, length: Int) {
                super.write(bytes, offset, length)
                wroteBytes = true
            }
        }
        assertThrows(CancellationException::class.java) {
            KeevoArchive.write(output, ledger, emptyList(), files) {
                if (wroteBytes) throw CancellationException("Synthetic cancellation")
            }
        }
    }

    @Test fun `complete export refuses missing and altered originals instead of omitting them`() = runBlocking {
        val files = CasFiles(folder.newFolder())
        val attachment = fixture(files)
        val file = files.objectFile(attachment.sha256)
        file.writeBytes(original.copyOf().apply { this[lastIndex] = 0 })
        assertTrue(runCatching { export(files, listOf(attachment)) }.isFailure)
        assertTrue(file.delete())
        assertTrue(runCatching { export(files, listOf(attachment)) }.isFailure)
    }

    @Test fun `empty archives round trip and oversized metadata is refused before staging objects`() = runBlocking {
        val files = CasFiles(folder.newFolder())
        read(export(files, emptyList())).use {
            assertEquals(ledger, it.ledger)
            assertTrue(it.attachments.isEmpty())
        }
        val zip = export(files, listOf(fixture(files)))
        val oversized = rewrite(zip) { name, bytes ->
            name to if (name == "manifest.json") {
                val manifest = Json.parseToJsonElement(bytes.decodeToString()).jsonObject
                val row = manifest.getValue("attachments").jsonArray.single().jsonObject
                val enlarged = JsonObject(row + ("size" to JsonPrimitive(MAX_ATTACHMENT_BYTES + 1)))
                JsonObject(manifest + ("attachments" to JsonArray(listOf(enlarged)))).toString().encodeToByteArray()
            } else bytes
        }
        val scratch = folder.newFolder()
        assertTrue(runCatching { read(oversized, scratch) }.isFailure)
        assertTrue(scratch.listFiles()!!.isEmpty())
    }
}
