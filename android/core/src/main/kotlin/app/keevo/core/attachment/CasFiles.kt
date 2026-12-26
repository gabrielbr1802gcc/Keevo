package app.keevo.core.attachment

import java.io.Closeable
import java.io.File
import java.io.FileOutputStream
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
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
class CasFiles(private val root: File, private val useHardLinks: Boolean = true) {
    fun objectFile(hash: String): File {
        requireAttachmentHash(hash)
        val shard = File(root, hash.take(2))
        for (directory in listOf(root, shard)) {
            val path = directory.toPath()
            if (Files.exists(path, NOFOLLOW_LINKS) && !Files.isDirectory(path, NOFOLLOW_LINKS)) throw InvalidAttachment()
        }
        return File(shard, hash)
    }

    suspend fun receive(limit: Long, read: suspend (ByteArray) -> Int): PreparedAttachment {
        require(limit in 1..MAX_ATTACHMENT_BYTES)
        Files.createDirectories(root.toPath())
        if (!Files.isDirectory(root.toPath(), NOFOLLOW_LINKS)) throw InvalidAttachment()
        val temp = Files.createTempFile(root.toPath(), ".incoming-", ".part").toFile()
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
                repairLocalCopy: Boolean = false, checkActive: () -> Unit = {}): File {
        checkActive()
        val target = objectFile(prepared.sha256)
        if (repairLocalCopy && !verifiedFile(prepared.file, prepared.sha256, prepared.size, checkActive)) throw InvalidAttachment()
        if (!Files.exists(target.toPath(), NOFOLLOW_LINKS)) {
            if (prepared.size > quota) throw AttachmentLimit()
            if (quota != Long.MAX_VALUE) checkQuota(quota - prepared.size, checkActive)
            val parent = target.parentFile!!
            Files.createDirectories(parent.toPath())
            checkActive()
            if (useHardLinks) {
                try { Files.createLink(target.toPath(), prepared.file.toPath()) }
                catch (_: java.nio.file.FileAlreadyExistsException) { /* Parallel install of an immutable object. */ }
            } else {
                copyAndPublish(prepared, target, checkActive)
            }
        }
        if (!verifiedFile(target, prepared.sha256, prepared.size, checkActive)) {
            if (!repairLocalCopy) throw InvalidAttachment()
            if (!Files.isRegularFile(target.toPath(), NOFOLLOW_LINKS)) throw InvalidAttachment()
            checkActive()
            if (useHardLinks) {
                val replacement = File(root, ".repair-${java.util.UUID.randomUUID()}").toPath()
                Files.createLink(replacement, prepared.file.toPath())
                try { Files.move(replacement, target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING) }
                finally { Files.deleteIfExists(replacement) }
            } else {
                copyAndPublish(prepared, target, checkActive)
            }
        }
        if (durable) {
            syncDirectory(target.parentFile!!)
            syncDirectory(root)
        }
        return target
    }

    private fun copyAndPublish(prepared: PreparedAttachment, target: File, checkActive: () -> Unit) {
        // Android's app sandbox forbids hard links. Keep the reviewed source available for retries.
        val staged = Files.createTempFile(target.parentFile!!.toPath(), ".publishing-", ".part").toFile()
        try {
            Files.newInputStream(prepared.file.toPath(), NOFOLLOW_LINKS).use { input ->
                FileOutputStream(staged).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var remaining = prepared.size
                    while (remaining > 0) {
                        checkActive()
                        val count = input.read(buffer, 0, minOf(remaining, buffer.size.toLong()).toInt())
                        if (count < 0) throw InvalidAttachment()
                        output.write(buffer, 0, count)
                        remaining -= count
                    }
                    if (input.read() != -1) throw InvalidAttachment()
                    output.fd.sync()
                }
            }
            if (!verifiedFile(staged, prepared.sha256, prepared.size, checkActive)) throw InvalidAttachment()
            checkActive()
            // A concurrent publication under the same digest also holds verified bytes.
            Files.move(staged.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally { Files.deleteIfExists(staged.toPath()) }
    }

    fun verified(hash: String, size: Long, checkActive: () -> Unit = {}): Boolean =
        size in 1..MAX_ATTACHMENT_BYTES && verifiedFile(objectFile(hash), hash, size, checkActive)

    private fun verifiedFile(file: File, hash: String, size: Long, checkActive: () -> Unit): Boolean {
        val path = file.toPath()
        if (!Files.isRegularFile(path, NOFOLLOW_LINKS) || Files.size(path) != size) return false
        val digest = MessageDigest.getInstance("SHA-256")
        Files.newInputStream(path, NOFOLLOW_LINKS).use { input ->
            val buffer = ByteArray(64 * 1024)
            var remaining = size
            while (remaining > 0) {
                checkActive()
                val count = input.read(buffer, 0, minOf(remaining, buffer.size.toLong()).toInt())
                if (count < 0) return false
                digest.update(buffer, 0, count)
                remaining -= count
            }
            if (input.read() != -1) return false
        }
        return digest.digest().hex() == hash
    }

    private fun checkQuota(available: Long, checkActive: () -> Unit) {
        var remaining = available
        Files.newDirectoryStream(root.toPath()) { shardName.matches(it.fileName.toString()) }.use { shards ->
            for (shard in shards) {
                if (!Files.isDirectory(shard, NOFOLLOW_LINKS)) throw InvalidAttachment()
                val prefix = shard.fileName.toString()
                Files.newDirectoryStream(shard) { candidate ->
                    val name = candidate.fileName.toString()
                    name.startsWith(prefix) && objectHash.matches(name)
                }.use { objects ->
                    for (file in objects) {
                        checkActive()
                        if (!Files.isRegularFile(file, NOFOLLOW_LINKS)) throw InvalidAttachment()
                        remaining -= Files.size(file)
                        if (remaining < 0) throw AttachmentLimit()
                    }
                }
            }
        }
    }

    private fun syncDirectory(file: File) {
        FileChannel.open(file.toPath(), StandardOpenOption.READ).use { it.force(true) }
    }

    private companion object {
        val shardName = Regex("[0-9a-f]{2}")
        val objectHash = Regex("[0-9a-f]{64}")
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
