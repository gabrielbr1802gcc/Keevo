package app.keevo.server

import app.keevo.core.attachment.*
import io.ktor.http.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import io.ktor.utils.io.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.slf4j.Logger
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions

internal class AttachmentBusy : RuntimeException()
internal class AttachmentTimeout : RuntimeException()

internal class AttachmentService(root: File, val objectLimit: Long, val quota: Long) {
    val files = CasFiles(root)
    private val uploads = Semaphore(2)
    private val downloads = Semaphore(4)

    init { require(objectLimit in 1..MAX_ATTACHMENT_BYTES && quota >= objectLimit) }

    suspend fun <T> upload(block: suspend () -> T): T = transfer(uploads, block)
    suspend fun <T> download(block: suspend () -> T): T = transfer(downloads, block)

    private suspend fun <T> transfer(slots: Semaphore, block: suspend () -> T): T {
        if (!slots.tryAcquire()) throw AttachmentBusy()
        try { return block() } finally { slots.release() }
    }

    companion object {
        fun configured(): AttachmentService? {
            val path = System.getenv("KEEVO_CAS_ROOT")?.takeIf(String::isNotBlank) ?: return null
            val root = File(path).toPath()
            require(root.isAbsolute && !Files.isSymbolicLink(root)) { "Configure a private absolute CAS directory." }
            val privateMode = PosixFilePermissions.fromString("rwx------")
            Files.createDirectories(root, PosixFilePermissions.asFileAttribute(privateMode))
            require(Files.getPosixFilePermissions(root).all { it in privateMode }) { "The CAS directory must be private." }
            val objectLimit = System.getenv("KEEVO_CAS_MAX_OBJECT_BYTES")?.toLong() ?: MAX_ATTACHMENT_BYTES
            val quota = System.getenv("KEEVO_CAS_MAX_BYTES")?.toLong() ?: 1024L * 1024 * 1024
            return AttachmentService(root.toFile(), objectLimit, quota)
        }
    }
}

internal fun Route.attachmentRoutes(store: SyncStore, service: AttachmentService, logger: Logger) {
    route("/$ATTACHMENT_API") {
        get {
            call.handle(logger) {
                val dataset = call.parameters["dataset"].orEmpty()
                val token = call.token()
                val after = call.request.queryParameters["after"]?.toLongOrNull() ?: throw IllegalArgumentException()
                call.answer(withContext(Dispatchers.IO) { store.listAttachments(dataset, token, after) })
            }
        }
        post {
            call.handle(logger) {
                val dataset = call.parameters["dataset"].orEmpty()
                val token = call.token()
                val value = call.readJson<Attachment>(4096)
                call.answer(withContext(Dispatchers.IO) { store.stageAttachment(dataset, token, value, service.objectLimit) })
            }
        }
        put("/{id}/object") {
            call.handle(logger) {
                if (!call.request.contentType().match(ContentType.Application.OctetStream)) throw WrongType()
                val dataset = call.parameters["dataset"].orEmpty()
                val id = call.parameters["id"].orEmpty()
                val token = call.token()
                val result = service.upload {
                    withContext(Dispatchers.IO) {
                        val expected = store.pendingAttachment(dataset, token, id)
                        if (expected.size > service.objectLimit) throw AttachmentLimit()
                        call.request.header(HttpHeaders.ContentLength)?.toLongOrNull()?.let {
                            if (it > expected.size) throw TooLarge()
                            if (it != expected.size) throw InvalidAttachment()
                        }
                        val body = call.receiveChannel()
                        withTimeoutOrNull(60_000) {
                            val job = currentCoroutineContext()
                            service.files.receive(expected.size) { buffer ->
                                job.ensureActive()
                                body.readAvailable(buffer, 0, buffer.size)
                            }.use {
                                it.verify(expected)
                                job.ensureActive()
                                store.confirmAttachment(dataset, token, id) { actual ->
                                    it.verify(actual)
                                    service.files.install(it, service.quota, durable = true, checkActive = { job.ensureActive() })
                                    job.ensureActive()
                                }
                            }
                        } ?: throw AttachmentTimeout()
                    }
                }
                call.answer(result)
            }
        }
        get("/{id}/object") {
            call.handle(logger) {
                val dataset = call.parameters["dataset"].orEmpty()
                val id = call.parameters["id"].orEmpty()
                val token = call.token()
                service.download {
                    val file = withContext(Dispatchers.IO) {
                        val job = currentCoroutineContext()
                        val attachment = store.readAttachment(dataset, token, id)
                        if (!service.files.verified(attachment.sha256, attachment.size) { job.ensureActive() }) throw AttachmentMissing()
                        service.files.objectFile(attachment.sha256)
                    }
                    call.response.headers.append(HttpHeaders.CacheControl, "no-store")
                    call.response.headers.append("X-Content-Type-Options", "nosniff")
                    call.respondOutputStream(ContentType.Application.OctetStream, contentLength = file.length()) {
                        withContext(Dispatchers.IO) { file.inputStream().use { it.copyTo(this@respondOutputStream) } }
                    }
                }
            }
        }
        delete("/{id}") {
            call.handle(logger) {
                val dataset = call.parameters["dataset"].orEmpty()
                val id = call.parameters["id"].orEmpty()
                val token = call.token()
                val revision = call.request.queryParameters["revision"]?.toIntOrNull() ?: throw IllegalArgumentException()
                call.answer(withContext(Dispatchers.IO) { store.deleteAttachment(dataset, token, id, revision) })
            }
        }
    }
}
