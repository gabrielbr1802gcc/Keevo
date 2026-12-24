package app.keevo.sync

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import app.keevo.core.sync.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.URI
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.net.ssl.HttpsURLConnection

@Serializable internal data class ConnectionProfile(val endpoint: String, val pairing: PairResult)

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

internal class SyncHttpFailure(val status: Int, val code: String?) : IOException("Falha na API de sincronização.")

internal class SyncTransport(endpoint: String, private val network: Network) {
    private val base = validateEndpoint(endpoint)
    suspend fun pair(invitation: String, deviceName: String): PairResult =
        request("/v1/pair", body = syncJson.encodeToString(PairRequest(invitation, deviceName)))
    suspend fun push(profile: PairResult, payload: PushRequest): PushResult =
        request("/v1/datasets/${profile.datasetId}/push", profile.token, syncJson.encodeToString(payload))
    suspend fun pull(profile: PairResult, cursor: Long): PullResult =
        request("/v1/datasets/${profile.datasetId}/pull?after=$cursor", profile.token)

    private suspend inline fun <reified T> request(path: String, token: String? = null, body: String? = null): T = withContext(Dispatchers.IO) {
        val connection = network.openConnection(base.resolve(path).toURL()) as HttpsURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 8000
            connection.readTimeout = 15000
            connection.useCaches = false
            connection.setRequestProperty("Accept", "application/json")
            token?.let { connection.setRequestProperty("Authorization", "Bearer $it") }
            if (body != null) {
                val bytes = body.encodeToByteArray()
                require(bytes.size <= SYNC_MAX_BYTES)
                connection.requestMethod = "POST"
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.setFixedLengthStreamingMode(bytes.size)
                connection.outputStream.use { it.write(bytes) }
            }
            val status = connection.responseCode
            if (status != 200) {
                val code = connection.errorStream?.use { input ->
                    runCatching { syncJson.decodeFromString<SyncError>(input.readSyncBytes(16 * 1024).decodeToString()).code }.getOrNull()
                }
                throw SyncHttpFailure(status, code)
            }
            val bytes = connection.inputStream.use { it.readSyncBytes(SYNC_MAX_BYTES + 4096) }
            syncJson.decodeFromString(bytes.decodeToString(throwOnInvalidSequence = true))
        } finally { connection.disconnect() }
    }

    companion object {
        fun validateEndpoint(text: String): URI {
            val uri = URI(text.trim())
            require(uri.scheme == "https" && uri.host != null && uri.rawUserInfo == null && uri.rawQuery == null && uri.rawFragment == null && uri.path in listOf("", "/") && (uri.port == -1 || uri.port in 1..65535)) {
                "Informe o endereço HTTPS do servidor, sem usuário ou caminho."
            }
            return uri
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

private fun java.io.InputStream.readSyncBytes(limit: Int): ByteArray {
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
