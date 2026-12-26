package app.keevo.core.attachment

import java.io.Closeable
import java.io.File
import java.io.FileOutputStream
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.StandardOpenOption
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

class AttachmentLimit : IllegalArgumentException("O anexo excede o limite de armazenamento.")
class InvalidAttachment : IllegalArgumentException("Formato ou integridade de anexo inválido.")

class PreparedAttachment internal constructor(
    internal val file: File, val sha256: String, val size: Long, val mime: String
) : Closeable {
    override fun close() { Files.deleteIfExists(file.toPath()) }
    fun verify(expected: Attachment) {
        if (size != expected.size || sha256 != expected.sha256 ||
            (mime != expected.mime && !(mime == "image/heic" && expected.mime == "image/heif"))) throw InvalidAttachment()
    }
}

/** The caller coordinates quota accounting and publication with its repository transaction. */
class CasFiles(private val root: File) {
    fun objectFile(hash: String): File {
        requireAttachmentHash(hash)
        return File(File(root, hash.take(2)), hash)
    }

    suspend fun receive(limit: Long, read: suspend (ByteArray) -> Int): PreparedAttachment {
        require(limit in 1..MAX_ATTACHMENT_BYTES)
        check(root.isDirectory || root.mkdirs() || root.isDirectory)
        val temp = File.createTempFile(".incoming-", ".part", root)
        var complete = false
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(64 * 1024)
            var size = 0L
            FileOutputStream(temp).use { output ->
                while (true) {
                    val count = read(buffer)
                    if (count < 0) break
                    if (count == 0) continue
                    size += count
                    if (size > limit) throw AttachmentLimit()
                    digest.update(buffer, 0, count)
                    output.write(buffer, 0, count)
                }
                output.fd.sync()
            }
            val mime = attachmentMime(temp) ?: throw InvalidAttachment()
            val prepared = PreparedAttachment(temp, digest.digest().hex(), size, mime)
            complete = true
            return prepared
        } finally {
            if (!complete) Files.deleteIfExists(temp.toPath())
        }
    }

    fun install(prepared: PreparedAttachment, quota: Long = Long.MAX_VALUE, durable: Boolean = false,
                repairLocalCopy: Boolean = false): File {
        if (repairLocalCopy && !verifiedFile(prepared.file, prepared.sha256, prepared.size)) throw InvalidAttachment()
        val target = objectFile(prepared.sha256)
        if (!target.exists()) {
            if (quota != Long.MAX_VALUE) {
                val storedBytes = root.walkTopDown().filter { it.isFile && it.name.matches(Regex("[0-9a-f]{64}")) }.sumOf(File::length)
                if (storedBytes > quota - prepared.size) throw AttachmentLimit()
            }
            val parent = target.parentFile!!
            check(parent.isDirectory || parent.mkdirs() || parent.isDirectory)
            try { Files.createLink(target.toPath(), prepared.file.toPath()) }
            catch (_: java.nio.file.FileAlreadyExistsException) { /* Parallel install of an immutable object. */ }
        }
        if (!verified(prepared.sha256, prepared.size)) {
            if (!repairLocalCopy) throw InvalidAttachment()
            val quarantine = File(root, ".corrupt-${java.util.UUID.randomUUID()}")
            Files.createLink(quarantine.toPath(), target.toPath())
            val replacement = File(root, ".repair-${java.util.UUID.randomUUID()}").toPath()
            Files.createLink(replacement, prepared.file.toPath())
            try { Files.move(replacement, target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING) }
            finally { Files.deleteIfExists(replacement) }
        }
        if (durable) {
            syncDirectory(target.parentFile!!)
            syncDirectory(root)
        }
        return target
    }

    fun verified(hash: String, size: Long): Boolean = verifiedFile(objectFile(hash), hash, size)

    private fun verifiedFile(file: File, hash: String, size: Long): Boolean {
        if (!Files.isRegularFile(file.toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS) || file.length() != size) return false
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().hex() == hash
    }

    private fun syncDirectory(file: File) {
        FileChannel.open(file.toPath(), StandardOpenOption.READ).use { it.force(true) }
    }
}

internal fun ByteArray.hex() = joinToString("") { "%02x".format(it) }

internal fun attachmentMime(file: File): String? = file.inputStream().use { detectMime(it.readNBytesCompat(64)) }

private fun java.io.InputStream.readNBytesCompat(size: Int): ByteArray {
    val buffer = ByteArray(size)
    var length = 0
    while (length < buffer.size) {
        val n = read(buffer, length, buffer.size - length)
        if (n < 0) break
        length += n
    }
    return buffer.copyOf(length)
}

private fun detectMime(header: ByteArray): String? {
    fun match(offset: Int, bytes: ByteArray) = header.size >= offset + bytes.size &&
        bytes.indices.all { header[offset + it] == bytes[it] }
    fun text(offset: Int, value: String) = match(offset, value.encodeToByteArray())
    return when {
        text(0, "%PDF-") -> "application/pdf"
        match(0, byteArrayOf(0xff.toByte(), 0xd8.toByte(), 0xff.toByte())) -> "image/jpeg"
        match(0, byteArrayOf(0x89.toByte(), 0x50, 0x4e, 0x47, 13, 10, 26, 10)) -> "image/png"
        text(0, "GIF87a") || text(0, "GIF89a") -> "image/gif"
        text(0, "RIFF") && text(8, "WEBP") -> "image/webp"
        text(4, "ftyp") && listOf("heic", "heix", "hevc", "hevx", "mif1", "msf1").any { text(8, it) } -> "image/heic"
        else -> null
    }
}
