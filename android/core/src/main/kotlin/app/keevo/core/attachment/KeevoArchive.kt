package app.keevo.core.attachment

import app.keevo.core.Backups
import app.keevo.core.Ledger
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.nio.file.LinkOption
import java.security.MessageDigest
import java.util.zip.CheckedInputStream
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

private const val FORMAT = "keevo-archive"
private const val VERSION = 1
private const val MANIFEST = "manifest.json"
private const val LEDGER = "ledger.json"
private const val MAX_REFERENCES = 10_000
private const val MAX_ENTRIES = MAX_REFERENCES + 2
private const val MAX_MANIFEST_BYTES = 16L * 1024 * 1024
private const val MAX_OBJECTS_BYTES = 2L * 1024 * 1024 * 1024
private const val MAX_ZIP_BYTES = MAX_OBJECTS_BYTES + 64L * 1024 * 1024
private const val MAX_DIRECTORY_BYTES = 4L * 1024 * 1024
private const val ZIP_END_BYTES = 22
private val objectName = Regex("objects/[0-9a-f]{64}")
private val archiveJson = Json { encodeDefaults = true }

private fun nameOf(hash: String) = "objects/$hash"

@Serializable internal data class ArchiveBlob(val sha256: String, val size: Long)
@Serializable internal data class ArchiveManifest(
    val format: String, val version: Int, val ledger: ArchiveBlob,
    val attachments: List<Attachment>, val objects: List<ArchiveBlob>
)

/** Owns only private temporary files. The reviewed data is independent of the document provider. */
class PreparedArchive internal constructor(
    private val directory: File,
    val ledger: Ledger,
    val attachments: List<Attachment>,
    private val objects: List<PreparedAttachment>
) : Closeable {
    fun installObjects(destination: CasFiles, checkActive: () -> Unit = {}) {
        for (obj in objects) {
            checkActive()
            destination.install(obj, durable = true, repairLocalCopy = true, checkActive = checkActive)
        }
    }

    override fun close() { directory.deleteRecursively() }
}

object KeevoArchive {
    /** The output should be a temporary document until this method finishes successfully. */
    fun write(output: OutputStream, ledger: Ledger, attachments: List<Attachment>, files: CasFiles,
              checkActive: () -> Unit = {}) {
        checkActive()
        val objects = validateReferences(ledger, attachments)
        val types = attachments.associate { it.sha256 to canonicalMime(it.mime) }
        val sources = objects.associate { blob ->
            checkActive()
            val file = files.objectFile(blob.sha256)
            require(Files.isRegularFile(file.toPath(), LinkOption.NOFOLLOW_LINKS) && file.length() == blob.size) {
                "Faltam originais ou há anexos danificados. Confira os anexos antes de exportar o backup completo."
            }
            require(attachmentMime(file) == types[blob.sha256]) { "Um original tem formato incompatível com seu cadastro." }
            blob to file
        }
        val financial = Backups.encode(ledger).encodeToByteArray()
        val manifest = ArchiveManifest(FORMAT, VERSION, ArchiveBlob(digest().digest(financial).hex(), financial.size.toLong()), attachments, objects)
        val manifestBytes = archiveJson.encodeToString(manifest).encodeToByteArray()
        require(manifestBytes.size <= MAX_MANIFEST_BYTES) { "O manifesto excede 16 MiB." }
        checkActive()
        ZipOutputStream(output.buffered()).use { zip ->
            zip.putNextEntry(ZipEntry(MANIFEST))
            zip.write(manifestBytes)
            zip.closeEntry()
            zip.putNextEntry(ZipEntry(LEDGER))
            zip.write(financial)
            zip.closeEntry()
            for ((blob, file) in sources) {
                zip.putNextEntry(ZipEntry(nameOf(blob.sha256)))
                val hash = digest()
                val size = file.inputStream().use { input -> chunks(input, blob.size, checkActive) { buffer, count ->
                    hash.update(buffer, 0, count)
                    zip.write(buffer, 0, count)
                } }
                require(size == blob.size && hash.digest().hex() == blob.sha256) {
                    "Um anexo local não corresponde ao original. Confira os anexos antes de exportar."
                }
                zip.closeEntry()
            }
        }
        checkActive()
    }

    suspend fun prepare(input: InputStream, scratch: File, checkActive: () -> Unit = {}): PreparedArchive {
        check(scratch.isDirectory || scratch.mkdirs() || scratch.isDirectory)
        val directory = Files.createTempDirectory(scratch.toPath(), "keevo-import-").toFile()
        var ready = false
        try {
            // A seekable copy permits preflighting the ZIP directory and rejects a missing footer.
            val file = File(directory, "source.zip")
            file.outputStream().buffered().use { output ->
                chunks(input, MAX_ZIP_BYTES, checkActive) { buffer, count -> output.write(buffer, 0, count) }
            }
            val count = checkDirectory(file)
            val result = ZipFile(file).use { zip -> read(zip, count, directory, checkActive) }
            checkActive()
            if (!file.delete()) throw java.io.IOException("Não foi possível liberar a cópia temporária do ZIP.")
            ready = true
            return result
        } catch (_: ZipException) {
            throw IllegalArgumentException("O arquivo ZIP está incompleto ou corrompido.")
        } catch (_: SerializationException) {
            throw IllegalArgumentException("O manifesto do backup completo é inválido.")
        } finally {
            if (!ready) directory.deleteRecursively()
        }
    }

    private suspend fun read(zip: ZipFile, count: Int, directory: File, checkActive: () -> Unit): PreparedArchive {
        val entries = mutableMapOf<String, ZipEntry>()
        val iterator = zip.entries()
        while (iterator.hasMoreElements()) {
            checkActive()
            val entry = iterator.nextElement()
            require(entry.name == MANIFEST || entry.name == LEDGER || objectName.matches(entry.name)) {
                "O backup contém um caminho interno inesperado."
            }
            require(!entry.isDirectory && entry.method in setOf(ZipEntry.STORED, ZipEntry.DEFLATED) &&
                entry.crc >= 0 && entry.compressedSize >= 0 && entries.put(entry.name, entry) == null && entries.size <= count) {
                "O backup contém uma entrada duplicada ou inválida."
            }
        }
        require(entries.size == count) { "O diretório do backup está incompleto." }
        val manifest = archiveJson.decodeFromString<ArchiveManifest>(
            readBytes(zip, requiredEntry(entries, MANIFEST), MAX_MANIFEST_BYTES, checkActive).decodeToString(throwOnInvalidSequence = true))
        require(manifest.format == FORMAT && manifest.version == VERSION) { "Versão de backup completo não suportada." }
        require(manifest.objects.size <= MAX_REFERENCES && manifest.attachments.size <= MAX_REFERENCES) { "Há anexos demais neste backup." }
        requireAttachmentHash(manifest.ledger.sha256)
        val financial = readBytes(zip, requiredEntry(entries, LEDGER), Backups.MAX_BYTES.toLong(), checkActive)
        require(financial.size.toLong() == manifest.ledger.size && digest().digest(financial).hex() == manifest.ledger.sha256) {
            "O JSON financeiro não corresponde ao manifesto."
        }
        val ledger = Backups.decode(financial.decodeToString(throwOnInvalidSequence = true))
        checkActive()
        val expected = validateReferences(ledger, manifest.attachments)
        require(manifest.objects.sortedBy(ArchiveBlob::sha256) == expected) { "O manifesto contém objetos duplicados, ausentes ou inconsistentes." }
        require(entries.keys == expected.mapTo(mutableSetOf(MANIFEST, LEDGER)) { nameOf(it.sha256) }) {
            "O backup tem objetos ausentes ou não declarados."
        }

        val references = manifest.attachments.groupBy(Attachment::sha256)
        val staging = CasFiles(directory)
        val verified = expected.map { obj ->
            val entry = requiredEntry(entries, nameOf(obj.sha256))
            require(entry.size == obj.size) { "O tamanho de um objeto não corresponde ao manifesto." }
            val crc = CRC32()
            CheckedInputStream(zip.getInputStream(entry), crc).use { input ->
                val staged = staging.receive(obj.size) { buffer -> checkActive(); input.read(buffer) }
                require(crc.value == entry.crc) { "Um objeto do backup está corrompido." }
                references.getValue(obj.sha256).forEach(staged::verify)
                staged
            }
        }
        return PreparedArchive(directory, ledger, manifest.attachments, verified)
    }

    private fun validateReferences(ledger: Ledger, attachments: List<Attachment>): List<ArchiveBlob> {
        require(attachments.size <= MAX_REFERENCES) { "O backup completo suporta até 10 mil anexos." }
        val expenses = ledger.expenses.mapTo(HashSet()) { it.id }
        val ids = HashSet<String>()
        val objects = mutableMapOf<String, Long>()
        val types = mutableMapOf<String, String>()
        for (row in attachments) {
            row.validate()
            require(ids.add(row.id) && row.expenseId in expenses) { "Há anexos duplicados ou sem lançamento válido." }
            val previous = objects.put(row.sha256, row.size)
            require(previous == null || previous == row.size) { "O mesmo objeto tem tamanhos incompatíveis no manifesto." }
            val type = canonicalMime(row.mime)
            val previousType = types.put(row.sha256, type)
            require(previousType == null || previousType == type) { "O mesmo objeto tem formatos incompatíveis no manifesto." }
        }
        require(objects.values.sum() <= MAX_OBJECTS_BYTES) { "Os originais do backup completo excedem 2 GiB." }
        return objects.entries.sortedBy { it.key }.map { ArchiveBlob(it.key, it.value) }
    }

    private fun requiredEntry(entries: Map<String, ZipEntry>, name: String) =
        requireNotNull(entries[name]) { "O backup está incompleto." }

    private fun readBytes(zip: ZipFile, entry: ZipEntry, limit: Long, checkActive: () -> Unit): ByteArray {
        require(entry.size in 1..limit) { "Um documento interno excede o tamanho permitido." }
        val output = ByteArrayOutputStream()
        val crc = CRC32()
        CheckedInputStream(zip.getInputStream(entry), crc).use { input ->
            val size = chunks(input, entry.size, checkActive) { buffer, count -> output.write(buffer, 0, count) }
            require(size == entry.size && crc.value == entry.crc) { "Um documento interno está corrompido." }
        }
        return output.toByteArray()
    }

    /** Bound allocations before ZipFile reads its central directory. ZIP64 and comments are outside v1. */
    private fun checkDirectory(file: File): Int = RandomAccessFile(file, "r").use { input ->
        require(input.length() >= ZIP_END_BYTES) { "O arquivo ZIP está incompleto." }
        val endOffset = input.length() - ZIP_END_BYTES
        val bytes = ByteArray(ZIP_END_BYTES)
        input.seek(endOffset)
        input.readFully(bytes)
        val end = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        fun u16() = end.short.toInt() and 0xffff
        require(end.int == 0x06054b50 && u16() == 0 && u16() == 0) { "O diretório ZIP é inválido." }
        val diskEntries = u16()
        val entries = u16()
        val size = end.int.toLong() and 0xffffffffL
        val offset = end.int.toLong() and 0xffffffffL
        require(entries == diskEntries && entries in 2..MAX_ENTRIES && size in 1..MAX_DIRECTORY_BYTES &&
            offset + size == endOffset && u16() == 0) { "O diretório ZIP está incompleto ou excede os limites." }
        entries
    }

    private fun digest() = MessageDigest.getInstance("SHA-256")
    private fun canonicalMime(mime: String) = if (mime == "image/heif") "image/heic" else mime

    private inline fun chunks(input: InputStream, limit: Long, checkActive: () -> Unit,
                              write: (ByteArray, Int) -> Unit): Long {
        val buffer = ByteArray(64 * 1024)
        var size = 0L
        while (true) {
            checkActive()
            val count = input.read(buffer)
            if (count < 0) return size
            size += count
            require(size <= limit) { "O arquivo excede o tamanho permitido." }
            write(buffer, count)
        }
    }
}
