package app.keevo.sync

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import app.keevo.core.sync.*
import app.keevo.core.attachment.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.URI
import java.net.Proxy
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit
import javax.net.SocketFactory
import javax.net.ssl.SSLContext
import okhttp3.ConnectionSpec
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.Response
import java.io.File
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.TlsVersion
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

@Serializable internal data class ConnectionProfile(val endpoint: String, val pairing: PairResult, val caDer: String? = null) {
    fun trust() = ServerTrust(endpoint, caDer).canonical()
    fun withTrust(next: ServerTrust): ConnectionProfile {
        val scoped = next.canonical()
        require(scoped.endpoint == trust().endpoint) { "Para trocar de servidor, desvincule primeiro este aparelho." }
        return copy(endpoint = scoped.endpoint, caDer = scoped.caDer)
    }
}

/** The Keystore holds a non-exportable AES key. Preferences contain only ciphertext. */
internal class SyncCredentials(context: Context) {
    private val prefs = context.getSharedPreferences("sync_credentials", Context.MODE_PRIVATE)
    private val alias = "keevo.sync.credentials.v1"
    private fun key(create: Boolean): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(alias, null) as? SecretKey)?.let { return it }
        if (!create) throw java.security.KeyStoreException("Credencial de sincronização indisponível.")
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build())
            generateKey()
        }
    }
    fun save(profile: ConnectionProfile) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key(true)) }
        val data = cipher.doFinal(syncJson.encodeToString(profile).encodeToByteArray())
        check(prefs.edit().putString("iv", Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
            .putString("data", Base64.encodeToString(data, Base64.NO_WRAP)).commit())
    }
    fun read(): ConnectionProfile? {
        val data = prefs.getString("data", null) ?: return null
        val iv = Base64.decode(checkNotNull(prefs.getString("iv", null)), Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key(false), GCMParameterSpec(128, iv)) }
        return syncJson.decodeFromString(cipher.doFinal(Base64.decode(data, Base64.NO_WRAP)).decodeToString())
    }
    fun clear() { check(prefs.edit().clear().commit()) }
}

internal class SyncHttpFailure(
    val status: Int, val code: String?, val permissions: SyncPermissions? = null, val revisionConflict: Boolean = false
) : IOException("Falha na API de sincronização.")

internal class SyncTransport(
    trust: ServerTrust,
    socketFactory: SocketFactory = SocketFactory.getDefault(),
    dns: Dns = Dns.SYSTEM
) : java.io.Closeable {
    constructor(trust: ServerTrust, network: Network) : this(trust, network.socketFactory, object : Dns {
        override fun lookup(hostname: String) = network.getAllByName(hostname).toList()
    })

    private val base = validateEndpoint(trust.endpoint)
    private val endpointHost = base.toString().toHttpUrl().host
    private val client = OkHttpClient.Builder().apply {
        socketFactory(socketFactory)
        dns(dns)
        proxy(Proxy.NO_PROXY)
        followRedirects(false)
        followSslRedirects(false)
        retryOnConnectionFailure(false)
        connectTimeout(8, TimeUnit.SECONDS)
        readTimeout(15, TimeUnit.SECONDS)
        callTimeout(30, TimeUnit.SECONDS)
        connectionSpecs(listOf(ConnectionSpec.Builder(ConnectionSpec.MODERN_TLS)
            .tlsVersions(TlsVersion.TLS_1_3, TlsVersion.TLS_1_2).build()))
        trust.certificate()?.trustManager()?.let { manager ->
            val context = SSLContext.getInstance("TLS").apply { init(null, arrayOf(manager), null) }
            sslSocketFactory(context.socketFactory, manager)
        }
        // Delegate SAN matching to OkHttp's verifier. Require a valid, explicit server leaf.
        hostnameVerifier { host, handshake ->
            val leaf = runCatching { handshake.peerCertificates.firstOrNull() as? X509Certificate }.getOrNull()
            host.equals(endpointHost, ignoreCase = true) &&
                defaultVerifier.verify(host, handshake) && leaf != null && runCatching {
                    leaf.checkValidity()
                    leaf.basicConstraints < 0 && leaf.extendedKeyUsage?.contains(SERVER_AUTH_OID) == true
                }.getOrDefault(false)
        }
    }.build()

    /** No credentials are sent during this probe. Existing v1 servers answer GET with 404/405. */
    suspend fun probe() = withContext(Dispatchers.IO) {
        client.newCall(requestBuilder("/v1/pair").get().build()).execute().use { response ->
            if (response.code !in listOf(200, 404, 405)) throw SyncHttpFailure(response.code, null)
        }
    }

    suspend fun pair(invitation: String, deviceName: String): PairResult {
        probe()
        return request("/v1/pair", body = syncJson.encodeToString(PairRequest(invitation, deviceName)))
    }
    suspend fun push(profile: PairResult, payload: PushRequest): PushResult =
        request("/v1/datasets/${profile.datasetId}/push", profile.token, syncJson.encodeToString(payload))
    suspend fun pull(profile: PairResult, cursor: Long): PullResult =
        request("/v1/datasets/${profile.datasetId}/pull?after=$cursor", profile.token)

    suspend fun permissions(profile: PairResult): SyncPermissions? {
        val result = try {
            request<PermissionsResult>("/v1/datasets/${profile.datasetId}/permissions", profile.token, responseLimit = 1024)
        } catch (failure: SyncHttpFailure) {
            if (failure.status in listOf(404, 405)) return null
            throw failure
        }
        return SyncPermissions.parse(result.permissions)
    }

    private fun attachmentPath(profile: PairResult): String {
        requireAttachmentId(profile.datasetId)
        return "/v1/datasets/${profile.datasetId}/$ATTACHMENT_API"
    }

    suspend fun attachmentPage(profile: PairResult, after: Long): AttachmentPage? = try {
        request("${attachmentPath(profile)}?after=$after", profile.token, responseLimit = 256 * 1024)
    } catch (failure: SyncHttpFailure) {
        if (failure.status !in listOf(404, 405)) throw failure
        null
    }

    suspend fun stageAttachment(profile: PairResult, value: Attachment): AttachmentStage =
        request(attachmentPath(profile), profile.token, syncJson.encodeToString(value), responseLimit = 1024)

    suspend fun uploadAttachment(profile: PairResult, value: Attachment, file: File) = withContext(Dispatchers.IO) {
        requireAttachmentId(value.id)
        val req = requestBuilder("${attachmentPath(profile)}/${value.id}/object")
            .header("Authorization", "Bearer ${profile.token}")
            .put(file.asRequestBody("application/octet-stream".toMediaType())).build()
        val call = client.newCall(req).also { it.timeout().timeout(65, TimeUnit.SECONDS) }
        call.execute().use { response ->
            if (response.code != 200) throw response.failure()
            val bytes = response.body?.byteStream()?.readSyncBytes(1024) ?: throw IOException("Resposta vazia.")
            require(syncJson.decodeFromString<AttachmentStage>(bytes.decodeToString()).confirmed)
        }
    }

    // attachments-v1 has no HEAD endpoint. Verify bytes without a second local file before eviction.
    suspend fun verifyRemote(profile: PairResult, value: Attachment): Boolean = withContext(Dispatchers.IO) {
        val hash = java.security.MessageDigest.getInstance("SHA-256")
        objectCall(profile, value).execute().use { response ->
            if (response.code != 200) throw response.failure()
            val input = response.body?.byteStream() ?: return@withContext false
            val buffer = ByteArray(64 * 1024)
            var count = 0L
            while (count <= value.size) {
                currentCoroutineContext().ensureActive()
                val n = input.read(buffer)
                if (n < 0) break
                hash.update(buffer, 0, n)
                count += n
            }
            count == value.size && hash.digest().joinToString("") { "%02x".format(it) } == value.sha256
        }
    }

    private fun objectCall(profile: PairResult, value: Attachment): okhttp3.Call {
        value.validate()
        val req = requestBuilder("${attachmentPath(profile)}/${value.id}/object")
            .header("Authorization", "Bearer ${profile.token}").header("Accept", "application/octet-stream").build()
        return client.newCall(req).also { it.timeout().timeout(65, TimeUnit.SECONDS) }
    }

    suspend fun downloadAttachment(profile: PairResult, value: Attachment, files: CasFiles,
                                   progress: (Int) -> Unit = {}, publish: suspend (PreparedAttachment) -> Unit) = withContext(Dispatchers.IO) {
        val job = currentCoroutineContext()
        objectCall(profile, value).execute().use { response ->
            if (response.code != 200) throw response.failure()
            val body = response.body ?: throw IOException("Resposta vazia.")
            body.contentLength().takeIf { it != -1L }?.let { if (it != value.size) throw InvalidAttachment() }
            val input = body.byteStream()
            var read = 0L
            var last = -1
            files.receive(value.size) { buffer ->
                job.ensureActive()
                val n = input.read(buffer)
                if (n > 0) {
                    read += n
                    val percent = (100L * read / value.size).coerceAtMost(99).toInt()
                    if (percent != last) { progress(percent); last = percent }
                }
                n
            }.use {
                it.verify(value)
                publish(it)
                progress(100)
            }
        }
    }

    suspend fun deleteAttachment(profile: PairResult, id: String) {
        requireAttachmentId(id)
        request<AttachmentStage>("${attachmentPath(profile)}/$id?revision=1", profile.token, responseLimit = 1024, delete = true)
    }

    override fun close() { client.connectionPool.evictAll() }
    fun cancelInFlight() { client.dispatcher.cancelAll() }

    private fun requestBuilder(path: String): Request.Builder {
        val destination = base.resolve(path)
        require(destination.scheme == base.scheme && destination.rawAuthority == base.rawAuthority)
        return Request.Builder().url(destination.toString()).header("Accept", "application/json")
    }

    private suspend inline fun <reified T> request(path: String, token: String? = null, body: String? = null,
        responseLimit: Int = SYNC_MAX_BYTES + 4096, delete: Boolean = false): T = withContext(Dispatchers.IO) {
        val request = requestBuilder(path).apply {
            if (token != null) header("Authorization", "Bearer $token")
            if (delete) delete()
            if (body != null) {
                val bytes = body.encodeToByteArray()
                require(bytes.size <= SYNC_MAX_BYTES)
                post(bytes.toRequestBody("application/json".toMediaType()))
            }
        }.build()
        client.newCall(request).execute().use { response ->
            if (response.code != 200) throw response.failure(revisionPush = body != null && path.endsWith("/push"))
            val bytes = response.body?.byteStream()?.readSyncBytes(responseLimit) ?: throw IOException("Resposta vazia.")
            syncJson.decodeFromString(bytes.decodeToString(throwOnInvalidSequence = true))
        }
    }

    private fun Response.failure(revisionPush: Boolean = false): SyncHttpFailure {
        val errorBody = body?.byteStream()?.let {
            val limit = if (code == 409 && revisionPush) SYNC_MAX_BYTES else 16 * 1024
            runCatching { it.readSyncBytes(limit).decodeToString(throwOnInvalidSequence = true) }.getOrNull()
        }
        val reason = errorBody?.let { runCatching { syncJson.decodeFromString<SyncError>(it).code }.getOrNull() }
        val conflict = code == 409 && revisionPush && reason == null && errorBody?.let {
            runCatching { syncJson.decodeFromString<ConflictResult>(it) }.isSuccess
        } == true
        val granted = header(SYNC_PERMISSIONS_HEADER)?.let { runCatching { SyncPermissions.parse(it) }.getOrNull() }
        return SyncHttpFailure(code, reason, granted, conflict)
    }

    companion object {
        private val defaultVerifier = OkHttpClient().hostnameVerifier

        fun validateEndpoint(text: String): URI {
            val uri = URI(text.trim())
            require(uri.scheme.equals("https", true) && uri.host != null && uri.rawUserInfo == null && uri.rawQuery == null && uri.rawFragment == null && uri.path in listOf("", "/") && (uri.port == -1 || uri.port in 1..65535)) {
                "Informe o endereço HTTPS do servidor, sem usuário ou caminho."
            }
            return URI("https", null, uri.host.lowercase(java.util.Locale.ROOT), uri.port.takeUnless { it == 443 } ?: -1, null, null, null)
        }
    }
}

/** Prefer the active VPN or local network, including a Wi-Fi network without internet. */
@Suppress("DEPRECATION")
internal fun localSyncNetwork(context: Context): Network? {
    val manager = context.getSystemService(ConnectivityManager::class.java) ?: return null
    fun isLocal(network: Network): Boolean {
        val caps = manager.getNetworkCapabilities(network) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    }
    return manager.activeNetwork?.takeIf(::isLocal) ?: manager.allNetworks.firstOrNull(::isLocal)
}

internal fun java.io.InputStream.readSyncBytes(limit: Int): ByteArray {
    val result = ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    while (true) {
        val count = read(buffer)
        if (count < 0) break
        if (result.size() + count > limit) throw IOException("Resposta acima do limite.")
        result.write(buffer, 0, count)
    }
    return result.toByteArray()
}
