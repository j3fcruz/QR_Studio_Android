package com.patronhubdevs.qrshield.proxy

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.atomic.AtomicInteger

class WebRiskProxyTest {
    private val key = "AIzaSyUPSTREAM-SECRET-KEY"
    private val servers = ArrayList<HttpServer>()
    private val upstreamHits = AtomicInteger(); private val victimHits = AtomicInteger()
    private var upstreamKeyHeader: String? = null; private var upstreamUrl: String? = null
    private var upstreamStatus = 200; private var upstreamBody = "{}"
    private val logs = ArrayList<String>()

    @After fun stop() { servers.forEach { it.stop(0) } }

    private fun serve(h: (HttpExchange) -> Unit): Int { val s = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0); s.createContext("/") { ex -> try { h(ex) } finally { ex.close() } }; s.start(); servers += s; return s.address.port }

    private fun upstream(): Int = serve { ex ->
        upstreamHits.incrementAndGet(); upstreamKeyHeader = ex.requestHeaders.getFirst("X-Goog-Api-Key"); upstreamUrl = ex.requestURI.toString()
        val b = upstreamBody.toByteArray(); ex.sendResponseHeaders(upstreamStatus, b.size.toLong()); ex.responseBody.write(b)
    }

    private fun proxy(token: String? = null, perMinute: Int = 100, up: Int = upstream()): Int {
        val p = WebRiskProxy(key, token, "http://127.0.0.1:$up", perMinute, allowInsecureUpstream = true, log = { logs += it })
        val s = p.start(0); servers += s; return s.address.port
    }

    private data class Reply(val status: Int, val body: String, val headers: Map<String, String>)
    private fun call(port: Int, path: String = "/v1/check", query: String? = null, method: String = "GET", auth: String? = null): Reply {
        val c = URL("http://127.0.0.1:$port$path" + (query?.let { "?$it" } ?: "")).openConnection() as HttpURLConnection
        c.requestMethod = method; c.connectTimeout = 3_000; c.readTimeout = 5_000; auth?.let { c.setRequestProperty("Authorization", it) }
        val status = c.responseCode; val body = (if (status < 400) c.inputStream else c.errorStream)?.readBytes()?.toString(Charsets.UTF_8).orEmpty()
        return Reply(status, body, c.headerFields.filterKeys { it != null }.mapValues { it.value.first() }).also { c.disconnect() }
    }
    private fun check(port: Int, uri: String, auth: String? = null) = call(port, query = "uri=" + URLEncoder.encode(uri, "UTF-8"), auth = auth)

    @Test fun forwardsTheCheckWithTheKeyInAHeader_andNeverShowsTheKeyToTheClient() {
        val port = proxy(); val r = check(port, "https://example.com/a?x=1")
        assertEquals(200, r.status); assertEquals("{}", r.body); assertEquals(key, upstreamKeyHeader)
        assertTrue(upstreamUrl!!.startsWith("/v1/uris:search?threatTypes=MALWARE&threatTypes=SOCIAL_ENGINEERING&threatTypes=UNWANTED_SOFTWARE&uri=")); assertFalse(upstreamUrl!!.contains(key))
        assertFalse(r.body.contains(key)); assertFalse(r.headers.values.any { it.contains(key) })
        assertEquals("no-store", r.headers["Cache-control"]); assertEquals("nosniff", r.headers["X-content-type-options"]); assertTrue(r.headers["Content-type"]!!.startsWith("application/json"))
    }

    @Test fun aThreatAnswerIsRebuiltFromValidatedValuesOnly() {
        upstreamBody = """{ "threat": { "threatTypes": ["MALWARE", "SOCIAL_ENGINEERING"], "expireTime": "2027-01-15T08:00:00.123456789Z", "evil": "<script>alert(1)</script>" } }"""
        val r = check(proxy(), "https://bad.example/")
        assertEquals("""{"threat":{"threatTypes":["MALWARE","SOCIAL_ENGINEERING"],"expireTime":"2027-01-15T08:00:00.123456789Z"}}""", r.body); assertFalse(r.body.contains("script"))
    }

    @Test fun theScannedAddressIsNeverFetched_noSsrf() {
        val victim = serve { ex -> victimHits.incrementAndGet(); ex.sendResponseHeaders(200, -1) }
        val port = proxy()
        for (target in listOf("http://127.0.0.1:$victim/admin", "http://localhost:$victim/", "http://169.254.169.254/latest/meta-data/", "http://10.0.0.1/", "https://example.com/redirect?to=http://127.0.0.1:$victim/")) check(port, target)
        assertEquals("the proxy must only ever talk to the fixed upstream", 0, victimHits.get()); assertEquals(5, upstreamHits.get())
    }

    @Test fun onlyPlainHttpAddressesAreAccepted() {
        val port = proxy()
        for (bad in listOf("", "ftp://example.com/", "javascript:alert(1)", "file:///etc/passwd", "https://user:pw@example.com/", "https://exa mple.com/", "https://example.com/\u0007", "example.com", "http://", "https://example.com/" + "a".repeat(2100), "https://example.com\\@evil.example/"))
            assertEquals("'${bad.take(30)}'", 400, check(port, bad).status)
        assertEquals("nothing invalid may reach the upstream", 0, upstreamHits.get())
    }

    @Test fun malformedRequestsAreRejected() {
        val port = proxy()
        assertEquals(400, call(port).status); assertEquals(400, call(port, query = "uri=https%3A%2F%2Fa.example&uri=https%3A%2F%2Fb.example").status)
        assertEquals(400, call(port, query = "uri=https%3A%2F%2Fa.example&extra=1").status); assertEquals(400, call(port, query = "uri=%zz").status); assertEquals(400, call(port, query = "url=https%3A%2F%2Fa.example").status)
        assertEquals(404, call(port, path = "/v1/other", query = "uri=https%3A%2F%2Fa.example").status); assertEquals(404, call(port, path = "/").status)
        assertEquals(405, call(port, method = "POST", query = "uri=https%3A%2F%2Fa.example").status); assertEquals(0, upstreamHits.get())
    }

    @Test fun theOptionalTokenIsEnforced() {
        val port = proxy(token = "s3cret-token")
        assertEquals(401, check(port, "https://a.example/").status); assertEquals(401, check(port, "https://a.example/", auth = "Bearer wrong").status); assertEquals(401, check(port, "https://a.example/", auth = "s3cret-token").status)
        assertEquals(200, check(port, "https://a.example/", auth = "Bearer s3cret-token").status); assertEquals(1, upstreamHits.get())
        assertEquals(401, check(port, "https://a.example/", auth = "Bearer s3cret-toke").status)
    }

    @Test fun clientsAreRateLimited() {
        val port = proxy(perMinute = 3); repeat(3) { assertEquals(200, check(port, "https://a.example/").status) }
        val r = check(port, "https://a.example/"); assertEquals(429, r.status); assertEquals("60", r.headers["Retry-after"]); assertEquals(3, upstreamHits.get())
    }

    @Test fun upstreamProblemsBecomeAGenericGatewayError_withoutLeakingTheirContent() {
        for ((status, body) in listOf(403 to """{"error":{"message":"API key not valid: $key"}}""", 429 to "quota", 500 to "<html>boom</html>", 200 to "<html>not json</html>", 200 to """{"threat":{"threatTypes":["lowercase"]}}""", 200 to """{"threat":{}}""", 302 to "")) {
            upstreamStatus = status; upstreamBody = body
            val r = check(proxy(), "https://a.example/"); assertEquals("$status $body", 502, r.status); assertEquals("""{"error":"upstream unavailable"}""", r.body); assertFalse(r.body.contains(key))
        }
        val dead = serve { }; servers.last().stop(0); val p = WebRiskProxy(key, null, "http://127.0.0.1:$dead", allowInsecureUpstream = true).start(0).also { servers += it }
        assertEquals(502, check(p.address.port, "https://a.example/").status)
    }

    @Test fun upstreamRedirectsAreNotFollowed() {
        val other = serve { ex -> victimHits.incrementAndGet(); ex.sendResponseHeaders(200, -1) }
        val up = serve { ex -> upstreamHits.incrementAndGet(); ex.responseHeaders.add("Location", "http://127.0.0.1:$other/x"); ex.sendResponseHeaders(302, -1) }
        assertEquals(502, check(proxy(up = up), "https://a.example/").status); assertEquals(0, victimHits.get())
    }

    @Test fun logsContainOnlyFixedEventNames_neverAddressesKeysOrTokens() {
        val port = proxy(token = "tok-123"); check(port, "https://very-private.example/path?token=abc"); check(port, "ftp://x", auth = "Bearer tok-123"); check(port, "https://a.example/")
        upstreamStatus = 500; check(port, "https://b.example/", auth = "Bearer tok-123")
        assertTrue(logs.isNotEmpty()); for (l in logs) { assertTrue(l, l.matches(Regex("[a-z_0-9]+"))); assertFalse(l.contains("private") || l.contains(key) || l.contains("tok-123") || l.contains("example")) }
    }

    @Test fun refusesToStartWithoutAKeyOrWithAPlainHttpUpstream() {
        assertThrows(IllegalArgumentException::class.java) { WebRiskProxy("  ") }
        assertThrows(IllegalArgumentException::class.java) { WebRiskProxy(key, upstreamBase = "http://webrisk.googleapis.com") }
        assertNull(runCatching { WebRiskProxy(key) }.exceptionOrNull())
    }

    @Test fun sanitizeAcceptsOnlyTheDocumentedShapes() {
        val p = WebRiskProxy(key)
        assertEquals("{}", p.sanitize(" {} ")); assertNull(p.sanitize("")); assertNull(p.sanitize("[]")); assertNull(p.sanitize("""{"threat":{"threatTypes":[]}}""")); assertNull(p.sanitize("""{"other":1}"""))
        assertEquals("""{"threat":{"threatTypes":["MALWARE"]}}""", p.sanitize("""{"threat":{"threatTypes":["MALWARE"]}}"""))
        assertNull(p.sanitize("""{"threat":{"threatTypes":["A_B","C_D","E_F","G_H","I_J","K_L","M_N","O_P","Q_R"]}}"""))
    }
}
