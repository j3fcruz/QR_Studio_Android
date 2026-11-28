package com.patronhubdevs.qrstudio.reputation

import com.patronhubdevs.qrstudio.domain.shield.HttpRequest
import com.patronhubdevs.qrstudio.domain.shield.ResponseTooLargeException
import com.patronhubdevs.qrstudio.domain.shield.fetchBytes
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import com.sun.net.httpserver.HttpsConfigurator
import com.sun.net.httpserver.HttpsServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.SocketTimeoutException
import java.security.KeyStore
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLException

/** Real sockets on localhost: these tests observe actual connection behaviour, not mocks. */
class HttpsTransportTest {
    private val servers = ArrayList<com.sun.net.httpserver.HttpServer>()
    private val hits = AtomicInteger()

    @After fun stop() { servers.forEach { it.stop(0) } }

    private fun server(vararg routes: Pair<String, (HttpExchange) -> Unit>): Int {
        val s = HttpServer.create(InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0)
        routes.forEach { (path, h) -> s.createContext(path) { ex -> hits.incrementAndGet(); try { h(ex) } finally { ex.close() } } }
        s.start(); servers += s; return s.address.port
    }

    private fun reply(ex: HttpExchange, status: Int, body: ByteArray = ByteArray(0), headers: Map<String, String> = emptyMap()) {
        headers.forEach { (k, v) -> ex.responseHeaders.add(k, v) }
        ex.sendResponseHeaders(status, if (body.isEmpty()) -1 else body.size.toLong()); if (body.isNotEmpty()) ex.responseBody.write(body)
    }

    private val local = HttpsTransport(requireHttps = false, blockPrivateAddresses = false)
    private fun req(port: Int, path: String = "/", timeout: Int = 2_000, max: Long = 64 * 1024, headers: Map<String, String> = emptyMap()) = HttpRequest("http://127.0.0.1:$port$path", headers, timeout, max)

    @Test fun returnsStatusHeadersAndBody_andSendsTheRequestedHeaders() {
        var seen: Map<String, List<String>> = emptyMap()
        val port = server("/" to { ex -> seen = ex.requestHeaders.toMap(); reply(ex, 200, "{\"ok\":true}".toByteArray(), mapOf("X-Test" to "v")) })
        val (res, body) = local.fetchBytes(req(port, headers = mapOf("User-Agent" to "phishtank/test", "X-Goog-Api-Key" to "k")))
        assertEquals(200, res.status); assertEquals("{\"ok\":true}", String(body)); assertEquals("v", res.headers["X-Test"])
        assertEquals("phishtank/test", seen["User-agent"]?.single()); assertEquals("k", seen["X-goog-api-key"]?.single())
    }

    @Test fun redirectsAreNeverFollowed() {
        val port = server("/r" to { ex -> reply(ex, 302, headers = mapOf("Location" to "/target")) }, "/target" to { ex -> reply(ex, 200, "x".toByteArray()) })
        val (res, _) = local.fetchBytes(req(port, "/r")); assertEquals(302, res.status); assertEquals("only the first request may reach the server", 1, hits.get())
    }

    @Test fun oversizedResponsesAreCutOff() {
        val port = server("/big" to { ex -> reply(ex, 200, ByteArray(10_000) { 'a'.code.toByte() }) }, "/chunk" to { ex -> ex.sendResponseHeaders(200, 0); repeat(50) { ex.responseBody.write(ByteArray(1_000)) } })
        assertThrows(ResponseTooLargeException::class.java) { local.fetchBytes(req(port, "/big", max = 1_000)) }
        assertThrows(ResponseTooLargeException::class.java) { local.fetchBytes(req(port, "/chunk", max = 5_000)) }
        assertEquals(10_000, local.fetchBytes(req(port, "/big", max = 20_000)).second.size)
    }

    @Test fun slowServersTimeOut_includingOnesThatDripData() {
        val port = server("/slow" to { ex -> Thread.sleep(1_500); reply(ex, 200, "late".toByteArray()) }, "/drip" to { ex -> ex.sendResponseHeaders(200, 0); try { repeat(40) { ex.responseBody.write(1); ex.responseBody.flush(); Thread.sleep(100) } } catch (e: IOException) { } })
        assertThrows(SocketTimeoutException::class.java) { local.fetchBytes(req(port, "/slow", timeout = 300)) }
        assertThrows(SocketTimeoutException::class.java) { local.fetchBytes(req(port, "/drip", timeout = 300)) } // total limit, not just per-read
    }

    @Test fun errorStatusesAreReturned_notThrown() {
        val port = server("/e" to { ex -> reply(ex, 500, "oops".toByteArray()) }); val (res, body) = local.fetchBytes(req(port, "/e")); assertEquals(500, res.status); assertEquals("oops", String(body))
    }

    @Test fun plainHttpIsRefusedByDefault_beforeAnyConnection() {
        val port = server("/" to { ex -> reply(ex, 200, "x".toByteArray()) })
        assertThrows(IOException::class.java) { HttpsTransport(requireHttps = true, blockPrivateAddresses = false).fetchBytes(req(port)) }; assertEquals(0, hits.get())
    }

    @Test fun addressesThatResolveToPrivateRangesAreRefused_beforeAnyConnection() {
        val port = server("/" to { ex -> reply(ex, 200, "x".toByteArray()) })
        assertThrows(IOException::class.java) { HttpsTransport(requireHttps = false, blockPrivateAddresses = true).fetchBytes(req(port)) }; assertEquals(0, hits.get())
        for (ip in listOf("127.0.0.1", "10.1.2.3", "192.168.0.1", "172.16.5.5", "169.254.169.254", "100.64.0.1", "0.0.0.0", "224.0.0.1", "255.255.255.255", "::1", "fd00::1", "fe80::1"))
            assertTrue(ip, HttpsTransport.isPrivateOrReserved(InetAddress.getByName(ip)))
        for (ip in listOf("8.8.8.8", "203.0.113.5", "2606:4700:4700::1111")) assertFalse(ip, HttpsTransport.isPrivateOrReserved(InetAddress.getByName(ip)))
    }

    @Test fun credentialsInTheAddressAndOtherSchemesAreRefused() {
        for (u in listOf("http://user:pw@127.0.0.1:1/", "ftp://example.com/", "file:///etc/passwd", "not a url", "")) assertThrows(u, IOException::class.java) { local.fetchBytes(HttpRequest(u)) }
    }

    @Test fun aSelfSignedCertificateIsRejected_theDefaultTrustChecksAreNotBypassed() {
        val ks = File.createTempFile("selfsigned", ".jks").also { it.delete(); it.deleteOnExit() }
        val keytool = File(System.getProperty("java.home"), "bin/keytool").path
        val p = ProcessBuilder(keytool, "-genkeypair", "-alias", "t", "-keyalg", "RSA", "-keysize", "2048", "-validity", "1", "-dname", "CN=localhost", "-keystore", ks.path,
            "-storepass", "changeit", "-keypass", "changeit", "-ext", "san=dns:localhost,ip:127.0.0.1").redirectErrorStream(true).start()
        p.inputStream.readBytes(); assertEquals(0, p.waitFor())
        val store = KeyStore.getInstance("JKS").apply { ks.inputStream().use { load(it, "changeit".toCharArray()) } }
        val kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(store, "changeit".toCharArray()) }
        val ctx = SSLContext.getInstance("TLS").apply { init(kmf.keyManagers, null, null) }
        val https = HttpsServer.create(InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0).apply { httpsConfigurator = HttpsConfigurator(ctx); createContext("/") { ex -> hits.incrementAndGet(); reply(ex, 200, "secret".toByteArray()); ex.close() }; start() }
        servers += https
        val e = assertThrows(SSLException::class.java) { HttpsTransport(requireHttps = true, blockPrivateAddresses = false).fetchBytes(HttpRequest("https://localhost:${https.address.port}/", timeoutMs = 3_000)) }
        assertTrue("expected a certificate validation failure: $e", e.toString().contains("PKIX") || e.toString().contains("certificate") || e.toString().contains("trust", ignoreCase = true))
        assertEquals("no application data may be exchanged over an unverified connection", 0, hits.get())
    }
}
