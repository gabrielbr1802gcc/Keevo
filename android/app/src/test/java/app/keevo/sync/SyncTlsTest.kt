package app.keevo.sync

import app.keevo.core.attachment.*
import app.keevo.core.sync.PairResult
import app.keevo.core.sync.syncJson
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.IOException
import java.net.InetAddress
import java.nio.file.Files
import java.nio.file.Path
import java.security.KeyStore
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLException

/** Real loopback handshakes against certificates created for this run. No keys in the repo. */
class SyncTlsTest {
    @Test fun `scoped trust validates SAN, dates and server purpose before credentials`() {
        val one = TlsFixtures.first
        val two = TlsFixtures.second
        val default = SSLContext.getDefault()
        val globalSocket = HttpsURLConnection.getDefaultSSLSocketFactory()
        val globalHostname = HttpsURLConnection.getDefaultHostnameVerifier()
        withServer(one.valid) { endpoint, received, _ ->
            withServer(two.valid) { other, otherReceived, _ ->
                val ca = one.ca()
                runBlocking { SyncTransport(ServerTrust(endpoint, ca.encoded)).probe() }
                val result = runBlocking { SyncTransport(ServerTrust(endpoint, ca.encoded)).pair("synthetic-invite", "synthetic-device") }
                assertEquals("synthetic-credential", result.token)
                assertEquals(1, received.get())
                assertTlsRejection(other, ca)
                assertTlsRejection(endpoint, two.ca())
                assertTlsRejection(endpoint, null)
                assertTlsRejection(endpoint.replace("localhost", "127.0.0.1"), ca)
                runBlocking { SyncTransport(ServerTrust(other.replace("localhost", "127.0.0.1"), two.ca().encoded)).probe() }
                assertEquals(0, otherReceived.get())
                assertEquals(1, received.get())
            }
        }
        for (leaf in listOf(one.expired, one.clientOnly, one.noSan)) {
            withServer(leaf) { endpoint, received, _ ->
                assertTlsRejection(endpoint, one.ca())
                assertEquals(0, received.get())
            }
        }
        assertSame(default, SSLContext.getDefault())
        assertSame(globalSocket, HttpsURLConnection.getDefaultSSLSocketFactory())
        assertSame(globalHostname, HttpsURLConnection.getDefaultHostnameVerifier())
    }

    @Test fun `redirects from probes and token-bearing requests never reach the target`() {
        val fixture = TlsFixtures.first
        withServer(fixture.valid) { target, targetReceived, _ ->
            withServer(fixture.valid, redirect = target) { endpoint, _, _ ->
                val transport = SyncTransport(ServerTrust(endpoint, fixture.ca().encoded))
                assertEquals(307, assertThrows(SyncHttpFailure::class.java) {
                    runBlocking { transport.pair("synthetic-invite", "synthetic-device") }
                }.status)
                assertEquals(307, assertThrows(SyncHttpFailure::class.java) {
                    runBlocking { transport.pull(PairResult("test-set", "test-device", "synthetic-token"), 0) }
                }.status)
                assertEquals(0, targetReceived.get())
            }
        }
    }

    @Test fun `CA files accept exactly one current authorized X509 certificate`() {
        val fixture = TlsFixtures.first
        val bytes = Files.readAllBytes(fixture.caDer)
        val ca = ImportedCa.import(ByteArrayInputStream(bytes))
        val pem = "-----BEGIN CERTIFICATE-----\n${java.util.Base64.getMimeEncoder().encodeToString(bytes)}\n-----END CERTIFICATE-----\n"
        assertEquals(ca.fingerprint, ImportedCa.import(pem.byteInputStream()).fingerprint)
        assertEquals(32, ca.fingerprint.split(':').size)
        for (bad in listOf("not-a-certificate".encodeToByteArray(), bytes + bytes, (pem + pem).encodeToByteArray(),
            "-----BEGIN PRIVATE KEY-----\nVGVzdA==\n-----END PRIVATE KEY-----".encodeToByteArray(),
            "-----BEGIN CERTIFICATE-----\n?\n-----END CERTIFICATE-----".encodeToByteArray(), Files.readAllBytes(fixture.validDer),
            Files.readAllBytes(TlsFixtures.expiredCaDer), Files.readAllBytes(TlsFixtures.nonSigningCaDer))) {
            assertThrows(Exception::class.java) { ImportedCa.import(ByteArrayInputStream(bad)) }
        }
        assertThrows(IOException::class.java) { ImportedCa.import(ByteArrayInputStream(ByteArray(MAX_CA_FILE_BYTES + 1))) }
        assertThrows(IllegalArgumentException::class.java) { SyncTransport(ServerTrust("http://localhost")) }
    }

    @Test fun `portable profile only carries verified public trust and local preferences`() {
        val ca = TlsFixtures.first.ca()
        val private = ConnectionProfile("https://localhost:443", PairResult("set", "device", "synthetic-secret"), ca.encoded)
        val profile = PortableProfile.from(private.trust(), true, false)
        val text = profile.bytes().decodeToString()
        val decoded = PortableProfile.read(text.byteInputStream())
        assertEquals(ca.fingerprint, decoded.trust().certificate()?.fingerprint)
        assertEquals("https://localhost", decoded.origin)
        assertTrue(decoded.wifiDownloads)
        assertFalse(decoded.keepOffline)
        assertFalse(text.contains("synthetic-secret"))
        assertFalse(text.contains("pairing"))
        assertNull(PortableProfile.from(ServerTrust("https://localhost"), false, false).trust().certificate())
        for (invalid in listOf(text.replace("https://", "http://"), text.replace("localhost", "user@localhost"),
            text.replace("localhost", "localhost?token=fixture"), text.replace(ca.encoded, "bad"),
            text.replace("\"version\":1", "\"version\":2"), text.dropLast(1) + ",\"token\":\"fixture\"}",
            "x".repeat(2 * MAX_CA_FILE_BYTES + 1))) {
            assertThrows(Exception::class.java) { PortableProfile.read(invalid.byteInputStream()) }
        }
    }

    @Test fun `attachment extension negotiates on HTTPS and verifies downloaded originals`() = runBlocking {
        val tls = TlsFixtures.first
        val folder = Files.createTempDirectory("keevo-attachment-tls").toFile()
        try {
            MockWebServer().use { server ->
                server.useHttps(TlsFixtures.serverContext(tls.valid).socketFactory, false)
                server.start(InetAddress.getByName("127.0.0.1"), 0)
                val input = "%PDF-1.4\nSynthetic loopback original".encodeToByteArray()
                val digest = MessageDigest.getInstance("SHA-256").digest(input).joinToString("") { "%02x".format(it) }
                val value = Attachment(UUID.randomUUID().toString(), "expense-fixture", digest, "Synthetic.pdf",
                    "application/pdf", input.size.toLong(), "2024-01-01T00:00:00Z")
                val device = PairResult(UUID.randomUUID().toString(), UUID.randomUUID().toString(), "synthetic-token")
                val files = CasFiles(folder)
                val origin = ServerTrust("https://localhost:${server.port}", tls.ca().encoded)
                SyncTransport(origin).use { transport ->
                    server.enqueue(MockResponse().setResponseCode(404))
                    assertNull(transport.attachmentPage(device, 0))
                    server.enqueue(MockResponse().setBody(syncJson.encodeToString(AttachmentPage(listOf(AttachmentChange(value, 1, 1))))))
                    assertEquals(value, transport.attachmentPage(device, 0)!!.changes.single().attachment)
                    server.enqueue(MockResponse().setBody(okio.Buffer().write(input.copyOf().also { it[it.lastIndex] = 0 })))
                    assertTrue(runCatching { transport.downloadAttachment(device, value, files) { files.install(it) } }.exceptionOrNull() is InvalidAttachment)
                    assertFalse(files.objectFile(digest).exists())
                    server.enqueue(MockResponse().setBody(okio.Buffer().write(input)))
                    val progress = mutableListOf<Int>()
                    transport.downloadAttachment(device, value, files, { progress.add(it) }) { files.install(it) }
                    assertEquals(100, progress.last())
                    assertEquals(progress.sorted(), progress)
                    server.enqueue(MockResponse().setBody(okio.Buffer().write(input)))
                    assertTrue(transport.verifyRemote(device, value))
                    server.enqueue(MockResponse().setBody(okio.Buffer().write(input.reversedArray())))
                    assertFalse(transport.verifyRemote(device, value))
                    assertArrayEquals(input, files.objectFile(digest).readBytes())
                    server.enqueue(MockResponse().setBody(syncJson.encodeToString(AttachmentStage(true))))
                    transport.uploadAttachment(device, value, files.objectFile(digest))
                    val requests = List(7) { checkNotNull(server.takeRequest(1, java.util.concurrent.TimeUnit.SECONDS)) }
                    assertTrue(requests.all { it.path!!.contains("/$ATTACHMENT_API") })
                    assertEquals("PUT", requests.last().method)
                    assertArrayEquals(input, requests.last().body.readByteArray())
                }
            }
        } finally { folder.deleteRecursively() }
    }

    private fun assertTlsRejection(endpoint: String, ca: ImportedCa?) {
        val transport = SyncTransport(ServerTrust(endpoint, ca?.encoded))
        assertThrows(SSLException::class.java) { runBlocking { transport.pair("synthetic-invite", "synthetic-device") } }
        assertThrows(SSLException::class.java) {
            runBlocking { transport.pull(PairResult("test-set", "test-device", "synthetic-token"), 0) }
        }
    }

    private fun withServer(keystore: Path, redirect: String? = null, block: (String, AtomicInteger, MockWebServer) -> Unit) {
        val received = AtomicInteger()
        MockWebServer().use { server ->
            server.useHttps(TlsFixtures.serverContext(keystore).socketFactory, false)
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    check(request.handshake?.tlsVersion?.javaName in listOf("TLSv1.2", "TLSv1.3"))
                    if (request.getHeader("Authorization") != null || request.method == "POST") received.incrementAndGet()
                    return when {
                        redirect != null -> MockResponse().setResponseCode(307).setHeader("Location", "$redirect/v1/pair")
                        request.method == "GET" -> MockResponse().setResponseCode(404)
                        else -> MockResponse().setBody("""{"datasetId":"test-set","deviceId":"test-device","token":"synthetic-credential"}""")
                    }
                }
            }
            server.start(InetAddress.getByName("127.0.0.1"), 0)
            block("https://localhost:${server.port}", received, server)
        }
    }
}

internal object TlsFixtures {
    const val password = "fixture-only"
    private val folder = Files.createTempDirectory("keevo-ca-fixtures").also { directory ->
        Runtime.getRuntime().addShutdownHook(Thread { directory.toFile().deleteRecursively() })
    }
    data class Family(val caDer: Path, val valid: Path, val validDer: Path, val expired: Path, val clientOnly: Path, val noSan: Path) {
        fun ca(): ImportedCa = ImportedCa.fromDer(Files.readAllBytes(caDer))
    }
    val first by lazy { family("ca-one") }
    val second by lazy { family("ca-two", full = false) }
    val expiredCaDer by lazy { authority("ca-expired", expired = true).second }
    val nonSigningCaDer by lazy { authority("ca-without-signing", usage = "cRLSign").second }
    fun serverContext(keystore: Path): SSLContext {
        val keys = KeyStore.getInstance("PKCS12").apply {
            Files.newInputStream(keystore).use { load(it, password.toCharArray()) }
        }
        val manager = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply {
            init(keys, password.toCharArray())
        }
        return SSLContext.getInstance("TLS").apply { init(manager.keyManagers, null, null) }
    }
    private fun run(vararg arguments: String) {
        val command = Path.of(System.getProperty("java.home"), "bin", "keytool").toString()
        val process = ProcessBuilder(listOf(command) + arguments).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().use { it.readText() }
        check(process.waitFor() == 0) { output }
    }
    private fun authority(name: String, expired: Boolean = false, usage: String = "keyCertSign,cRLSign"): Pair<Path, Path> {
        val store = folder.resolve("$name.p12")
        val der = folder.resolve("$name.der")
        val dates = if (expired) arrayOf("-startdate", "-15d", "-validity", "1") else arrayOf("-validity", "3")
        run("-genkeypair", "-alias", name, "-keyalg", "EC", "-dname", "CN=$name", "-keystore", store.toString(), "-storepass", password,
            "-ext", "BC:critical=ca:true", "-ext", "KU:critical=$usage", *dates)
        run("-exportcert", "-alias", name, "-keystore", store.toString(), "-storepass", password, "-file", der.toString())
        return store to der
    }
    private fun family(name: String, full: Boolean = true): Family {
        val (root, ca) = authority(name)
        fun leaf(label: String, eku: String, expired: Boolean = false, san: Boolean = true): Pair<Path, Path> {
            val store = folder.resolve("$name-$label.p12")
            val csr = folder.resolve("$name-$label.csr")
            val der = folder.resolve("$name-$label.der")
            run("-genkeypair", "-alias", "leaf", "-keyalg", "EC", "-dname", "CN=localhost", "-keystore", store.toString(), "-storepass", password)
            run("-certreq", "-alias", "leaf", "-keystore", store.toString(), "-storepass", password, "-file", csr.toString())
            val dates = if (expired) arrayOf("-startdate", "-10d", "-validity", "1") else arrayOf("-validity", "2")
            val names = if (!san) emptyArray() else arrayOf("-ext", if (full) "SAN=dns:localhost" else "SAN=dns:localhost,ip:127.0.0.1")
            run("-gencert", "-alias", name, "-keystore", root.toString(), "-storepass", password, "-infile", csr.toString(), "-outfile", der.toString(),
                "-ext", "KU=digitalSignature", "-ext", "EKU=$eku", *names, *dates)
            run("-importcert", "-noprompt", "-alias", name, "-keystore", store.toString(), "-storepass", password, "-file", ca.toString())
            run("-importcert", "-noprompt", "-alias", "leaf", "-keystore", store.toString(), "-storepass", password, "-file", der.toString())
            return store to der
        }
        val (valid, der) = leaf("valid", "serverAuth")
        return Family(ca, valid, der,
            if (full) leaf("expired", "serverAuth", expired = true).first else valid,
            if (full) leaf("client", "clientAuth").first else valid,
            if (full) leaf("sans-absent", "serverAuth", san = false).first else valid)
    }
}
