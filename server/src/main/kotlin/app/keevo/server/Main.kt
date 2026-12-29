package app.keevo.server

import app.keevo.core.sync.*
import app.keevo.core.attachment.*
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.engine.*
import io.ktor.server.netty.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import io.ktor.utils.io.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.io.readByteArray
import kotlinx.serialization.SerializationException
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import java.net.InetAddress
import java.nio.file.Files
import java.nio.file.Path
import java.security.KeyStore
import java.sql.SQLException

fun main(args: Array<String>) {
    val store = SyncStore(Path.of(setting("KEEVO_DB")))
    when (args.firstOrNull() ?: "serve") {
        "invite" -> {
            require(args.size in 1..2) { "Use invite [rcud|-]" }
            println(store.invite(args.getOrNull(1)?.let(SyncPermissions::parse) ?: SyncPermissions.ALL))
        }
        "devices" -> {
            require(args.size == 1)
            store.devices().forEach { println("${it.id}\t${if (it.active) "active" else "revoked"}\t${it.name}\t${it.permissions.codes()}") }
        }
        "permissions" -> {
            require(args.size in 2..3) { "Use permissions DEVICE_ID [rcud|-]" }
            if (args.size == 3) require(store.setPermissions(args[1], SyncPermissions.parse(args[2]))) { "Device not active" }
            println(checkNotNull(store.devicePermissions(args[1])) { "Device not found" }.codes())
        }
        "replace-device" -> {
            require(args.size in 3..4 && args[2] == "--confirm") { "Use replace-device DEVICE_UUID --confirm [rcud|-]" }
            println(store.replaceDevice(args[1], confirmed = true, permissions = args.getOrNull(3)?.let(SyncPermissions::parse)))
        }
        "revoke" -> { require(args.size == 2); require(store.revoke(args[1])) { "Device not active" } }
        "serve" -> serve(store)
        else -> error("Use serve, invite, devices, permissions, replace-device or revoke")
    }
}

private fun setting(name: String): String = System.getenv(name)?.takeIf(String::isNotBlank) ?: error("Configure $name")
private fun serve(store: SyncStore) {
    val host = InetAddress.getByName(setting("KEEVO_BIND"))
    require(host.isLoopbackAddress || host.isSiteLocalAddress) { "Bind to a loopback or private LAN address" }
    val credentials = System.getenv("CREDENTIALS_DIRECTORY")?.let(Path::of)
    val keyFile = credentials?.resolve("tls.p12") ?: Path.of(setting("KEEVO_TLS_KEYSTORE"))
    val passwordFile = credentials?.resolve("tls-password") ?: Path.of(setting("KEEVO_TLS_PASSWORD_FILE"))
    val password = Files.readString(passwordFile).trimEnd('\r', '\n').toCharArray()
    val keys = KeyStore.getInstance("PKCS12").apply { Files.newInputStream(keyFile).use { load(it, password) } }
    val alias = setting("KEEVO_TLS_ALIAS")
    require(keys.isKeyEntry(alias)) { "TLS key alias not found" }
    embeddedServer(Netty, configure = {
        sslConnector(keys, alias, { password }, { password }) {
            this.host = host.hostAddress
            port = (System.getenv("KEEVO_PORT") ?: "8443").toInt()
            enabledProtocols = listOf("TLSv1.3", "TLSv1.2")
        }
    }) { syncApi(store, AttachmentService.configured()) }.start(wait = true)
}

internal fun Application.syncApi(store: SyncStore, attachments: AttachmentService? = null) {
    val logger = log
    routing {
        route("/v1") {
            post("/pair") {
                call.handle(logger) {
                    val request = call.readJson<PairRequest>(4096)
                    call.answer(withContext(Dispatchers.IO) { store.pair(request) })
                }
            }
            route("/datasets/{dataset}") {
                if (attachments != null) attachmentRoutes(store, attachments, logger)
                get("/permissions") {
                    call.handle(logger) {
                        val token = call.token()
                        val dataset = call.parameters["dataset"].orEmpty()
                        val permissions = withContext(Dispatchers.IO) { store.permissions(dataset, token) }
                        call.answer(PermissionsResult(permissions.codes()))
                    }
                }
                post("/push") {
                    call.handle(logger) {
                        val token = call.token()
                        val dataset = call.parameters["dataset"].orEmpty()
                        val request = call.readJson<PushRequest>(SYNC_MAX_BYTES)
                        call.answer(withContext(Dispatchers.IO) { store.push(dataset, token, request) })
                    }
                }
                get("/pull") {
                    call.handle(logger) {
                        val token = call.token()
                        val dataset = call.parameters["dataset"].orEmpty()
                        val after = call.request.queryParameters["after"]?.toLongOrNull() ?: throw IllegalArgumentException()
                        call.answer(withContext(Dispatchers.IO) { store.pull(dataset, token, after) })
                    }
                }
            }
        }
    }
}

internal class TooLarge : RuntimeException()
internal class WrongType : RuntimeException()
internal fun ApplicationCall.token(): String = request.headers[HttpHeaders.Authorization]?.takeIf { it.startsWith("Bearer ") }?.substring(7) ?: throw Denied()
internal suspend inline fun <reified T> ApplicationCall.readJson(limit: Int): T {
    if (!request.contentType().match(ContentType.Application.Json)) throw WrongType()
    if ((request.header(HttpHeaders.ContentLength)?.toLongOrNull() ?: 0) > limit) throw TooLarge()
    val bytes = receiveChannel().readRemaining(limit.toLong() + 1).readByteArray()
    if (bytes.size > limit) throw TooLarge()
    return syncJson.decodeFromString(bytes.decodeToString(throwOnInvalidSequence = true))
}
internal suspend inline fun <reified T> ApplicationCall.answer(value: T, status: HttpStatusCode = HttpStatusCode.OK) {
    response.headers.append(HttpHeaders.CacheControl, "no-store")
    respondText(syncJson.encodeToString(value), ContentType.Application.Json, status)
}
internal suspend fun ApplicationCall.handle(logger: org.slf4j.Logger, block: suspend () -> Unit) {
    try { block() }
    catch (_: Denied) { answer(SyncError("unauthorized"), HttpStatusCode.Unauthorized) }
    catch (e: PermissionDenied) {
        response.headers.append(SYNC_PERMISSIONS_HEADER, e.permissions.codes())
        answer(SyncError("permission_denied"), HttpStatusCode.Forbidden)
    }
    catch (e: Conflicting) { answer(ConflictResult(e.keys), HttpStatusCode.Conflict) }
    catch (_: OperationReused) { answer(SyncError("operation_id_reused"), HttpStatusCode.Conflict) }
    catch (_: CursorAhead) { answer(SyncError("cursor_ahead"), HttpStatusCode.Conflict) }
    catch (_: AttachmentMissing) { answer(SyncError("attachment_unavailable"), HttpStatusCode.NotFound) }
    catch (_: AttachmentConflict) { answer(SyncError("attachment_conflict"), HttpStatusCode.Conflict) }
    catch (_: AttachmentLimit) { answer(SyncError("attachment_limit"), HttpStatusCode.PayloadTooLarge) }
    catch (_: AttachmentBusy) { answer(SyncError("attachment_busy"), HttpStatusCode.TooManyRequests) }
    catch (_: AttachmentTimeout) { answer(SyncError("attachment_timeout"), HttpStatusCode.RequestTimeout) }
    catch (_: TooLarge) { answer(SyncError("payload_too_large"), HttpStatusCode.PayloadTooLarge) }
    catch (_: WrongType) { answer(SyncError("unsupported_content_type"), HttpStatusCode.UnsupportedMediaType) }
    catch (_: SerializationException) { answer(SyncError("invalid_request"), HttpStatusCode.BadRequest) }
    catch (_: IllegalArgumentException) { answer(SyncError("invalid_request"), HttpStatusCode.BadRequest) }
    catch (_: java.nio.charset.CharacterCodingException) { answer(SyncError("invalid_request"), HttpStatusCode.BadRequest) }
    catch (_: ArithmeticException) { answer(SyncError("invalid_amount_or_revision"), HttpStatusCode.BadRequest) }
    catch (e: SQLException) {
        logger.warn("SQLite operation failed (code {})", e.errorCode)
        answer(SyncError("storage_unavailable"), HttpStatusCode.ServiceUnavailable)
    }
    catch (failure: Exception) {
        if (failure is kotlinx.coroutines.CancellationException) throw failure
        logger.error("Unexpected sync request failure")
        answer(SyncError("internal_error"), HttpStatusCode.InternalServerError)
    }
}
