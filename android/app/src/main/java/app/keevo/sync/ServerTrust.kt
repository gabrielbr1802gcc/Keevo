package app.keevo.sync

import android.content.Context
import android.util.AtomicFile
import app.keevo.core.sync.syncJson
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileNotFoundException
import java.io.InputStream
import java.security.KeyStore
import java.security.MessageDigest
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.Base64
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

internal const val MAX_CA_FILE_BYTES = 64 * 1024
internal const val SERVER_AUTH_OID = "1.3.6.1.5.5.7.3.1"

@Serializable internal data class ServerTrust(val endpoint: String, val caDer: String? = null) {
    fun canonical() = copy(endpoint = SyncTransport.validateEndpoint(endpoint).toString())
    fun certificate(): ImportedCa? = caDer?.let { ImportedCa.fromDer(Base64.getDecoder().decode(it)) }
}

internal class ImportedCa private constructor(val certificate: X509Certificate) {
    val name: String get() = certificate.subjectX500Principal.name
    val fingerprint: String get() = MessageDigest.getInstance("SHA-256").digest(certificate.encoded)
        .joinToString(":") { "%02X".format(it.toInt() and 0xff) }
    val encoded: String get() = Base64.getEncoder().encodeToString(certificate.encoded)

    fun trustManager(): X509TrustManager {
        val anchors = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
            load(null, null)
            setCertificateEntry("keevo-profile-ca", certificate)
        }
        return TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(anchors) }
            .trustManagers.filterIsInstance<X509TrustManager>().single()
    }

    companion object {
        private val pem = Regex("-----BEGIN CERTIFICATE-----[ \\t\\r\\n]+([A-Za-z0-9+/= \\t\\r\\n]+)-----END CERTIFICATE-----")

        fun import(stream: InputStream): ImportedCa {
            val bytes = stream.readSyncBytes(MAX_CA_FILE_BYTES)
            val text = bytes.toString(Charsets.US_ASCII).trim()
            val der = if (text.startsWith("-----")) {
                val match = requireNotNull(pem.matchEntire(text)) { "Use um arquivo PEM com apenas um certificado de CA." }
                Base64.getDecoder().decode(match.groupValues[1].filterNot(Char::isWhitespace))
            } else bytes
            return fromDer(der)
        }

        fun fromDer(der: ByteArray): ImportedCa {
            require(der.isNotEmpty() && der.size <= MAX_CA_FILE_BYTES)
            val certificate = CertificateFactory.getInstance("X.509")
                .generateCertificate(ByteArrayInputStream(der)) as X509Certificate
            require(certificate.encoded.contentEquals(der)) { "O arquivo deve conter exatamente um certificado X.509." }
            certificate.checkValidity()
            require(certificate.basicConstraints >= 0 && certificate.keyUsage?.getOrNull(5) == true) {
                "O certificado deve ser de uma CA autorizada a assinar certificados."
            }
            require(certificate.extendedKeyUsage?.let { SERVER_AUTH_OID in it || "2.5.29.37.0" in it } != false) {
                "A CA deve permitir certificados de servidor TLS."
            }
            return ImportedCa(certificate)
        }
    }
}

/** The unpaired draft is private and explicitly outside Android backup. */
internal class ServerTrustDraft(context: Context) {
    private val file = AtomicFile(File(context.noBackupFilesDir, "sync-server-trust.json"))

    fun read(): ServerTrust? = try {
        file.openRead().use { syncJson.decodeFromString<ServerTrust>(it.readSyncBytes(MAX_CA_FILE_BYTES * 2).decodeToString()) }.canonical()
    } catch (_: FileNotFoundException) { null }

    fun save(trust: ServerTrust) {
        val valid = trust.canonical()
        valid.certificate()
        val data = syncJson.encodeToString(valid).encodeToByteArray()
        val stream = file.startWrite()
        try { stream.write(data); file.finishWrite(stream) }
        catch (failure: Exception) { file.failWrite(stream); throw failure }
    }

    fun clear() = file.delete()
}
