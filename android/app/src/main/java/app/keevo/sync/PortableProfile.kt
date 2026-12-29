package app.keevo.sync

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.InputStream

/** Explicit allowlist. Never serialize ConnectionProfile (it contains a bearer credential). */
@Serializable
internal data class PortableProfile(
    val format: String, val version: Int, val origin: String, val caDer: String?,
    val wifiDownloads: Boolean, val keepOffline: Boolean
) {
    fun trust(): ServerTrust {
        require(format == FORMAT && version == 1 && origin.length <= 300)
        val trust = ServerTrust(origin, caDer).canonical()
        require(trust.endpoint == origin && trust.certificate()?.encoded == caDer)
        return trust
    }

    fun bytes(): ByteArray {
        trust()
        return Json.encodeToString(this).encodeToByteArray()
    }

    companion object {
        private const val FORMAT = "keevo-connection"
        fun from(trust: ServerTrust, wifi: Boolean, keep: Boolean) =
            PortableProfile(FORMAT, 1, trust.canonical().endpoint, trust.caDer, wifi, keep)

        fun read(input: InputStream): PortableProfile {
            val text = input.readSyncBytes(MAX_CA_FILE_BYTES * 2).decodeToString(throwOnInvalidSequence = true)
            return Json.decodeFromString<PortableProfile>(text).also { it.trust() }
        }
    }
}
