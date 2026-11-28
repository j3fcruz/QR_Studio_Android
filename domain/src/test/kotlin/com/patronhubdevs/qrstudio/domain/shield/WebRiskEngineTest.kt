package com.patronhubdevs.qrstudio.domain.shield

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.URLDecoder
import java.net.UnknownHostException
import javax.net.ssl.SSLHandshakeException

class WebRiskEngineTest {
    private val now = 1_800_000_000_000L
    private val key = "AIzaSyFAKE-SECRET-KEY-123456"
    private val direct = WebRiskConfig(WebRiskMode.DIRECT, apiKey = key)
    private val proxy = WebRiskConfig(WebRiskMode.PROXY, proxyUrl = "https://proxy.example.com/qr-shield", proxyToken = "tok-SECRET-789")
    private fun engine(t: HttpTransport, cfg: WebRiskConfig = direct) = WebRiskEngine(t, { cfg }, { now })
    private fun run(e: WebRiskEngine, url: String) = runBlocking { e.analyze(UrlNormalizer.normalize(url)) }
    private fun uriParam(req: HttpRequest) = URLDecoder.decode(req.url.substringAfter("uri=").substringBefore('&'), "UTF-8")

    @Test fun directMode_usesTheOfficialLookupEndpoint_withTheKeyInAHeaderNeverInTheUrl() {
        val t = MockTransport.responding(200, "{}"); run(engine(t), "https://example.com/a?x=1")
        val req = t.requests.single()
        assertTrue(req.url.startsWith("https://webrisk.googleapis.com/v1/uris:search?threatTypes=MALWARE&threatTypes=SOCIAL_ENGINEERING&threatTypes=UNWANTED_SOFTWARE&uri="))
        assertEquals("https://example.com/a?x=1", uriParam(req)); assertEquals(key, req.headers["X-Goog-Api-Key"]); assertFalse(req.url.contains(key)); assertFalse(req.url.contains("key="))
        assertFalse(req.headers.keys.contains("Authorization")); assertTrue(req.headers["User-Agent"]!!.startsWith("PatronHubDevs"))
    }

    @Test fun aMatchIsConfirmedThreatIntelligence_withTypesAndExpiry() {
        val body = """{"threat":{"threatTypes":["SOCIAL_ENGINEERING","MALWARE"],"expireTime":"2027-01-15T08:00:00.123456789Z"}}"""
        val r = run(engine(MockTransport.responding(200, body)), "https://bad.example/")
        assertEquals(Outcome.THREAT_CONFIRMED, r.outcome); assertEquals(listOf("SOCIAL_ENGINEERING", "MALWARE"), r.threatTypes); assertEquals(java.time.Instant.parse("2027-01-15T08:00:00.123Z").toEpochMilli(), r.expiresAtMs)
        assertTrue(r.detail.contains("social engineering")); assertEquals("Google Web Risk", r.source); assertEquals(EngineKind.THREAT_INTELLIGENCE, r.kind)
    }

    @Test fun anEmptyAnswerMeansNotListed_notSafe() {
        val r = run(engine(MockTransport.responding(200, "{}")), "https://example.com/")
        assertEquals(Outcome.NOTHING_FOUND, r.outcome); assertEquals(now + 30 * 60_000, r.expiresAtMs); assertTrue(r.detail.contains("not a guarantee")); assertFalse(r.detail.contains("safe", ignoreCase = true))
    }

    @Test fun httpErrorsBecomeUnavailable_withTheRightReason() {
        for ((status, reason) in mapOf(400 to UnavailableReason.AUTH_ERROR, 401 to UnavailableReason.AUTH_ERROR, 403 to UnavailableReason.AUTH_ERROR, 429 to UnavailableReason.RATE_LIMITED,
            500 to UnavailableReason.NETWORK_ERROR, 503 to UnavailableReason.NETWORK_ERROR, 302 to UnavailableReason.UNEXPECTED_RESPONSE, 301 to UnavailableReason.UNEXPECTED_RESPONSE, 404 to UnavailableReason.ERROR)) {
            val r = run(engine(MockTransport.responding(status, "{}")), "https://example.com/"); assertEquals("HTTP $status", Outcome.UNAVAILABLE, r.outcome); assertEquals("HTTP $status", reason, r.unavailable)
        }
    }

    @Test fun malformedOrOddAnswersAreRejected_notTrusted() {
        for (body in listOf("", "not json", "[]", "\"x\"", "{\"threat\":5}", "{\"threat\":{}}", "{\"threat\":{\"threatTypes\":[]}}", "{\"threat\":{\"threatTypes\":[\"<script>\"]}}", "{\"threat\":{\"threatTypes\":[1,2]}}", "{"))
            assertEquals("'$body'", UnavailableReason.UNEXPECTED_RESPONSE, run(engine(MockTransport.responding(200, body)), "https://example.com/").unavailable)
    }

    @Test fun networkProblemsBecomeUnavailable_neverACrashOrASafeVerdict() {
        assertEquals(UnavailableReason.TIMEOUT, run(engine(MockTransport.throwing(SocketTimeoutException())), "https://example.com/").unavailable)
        assertEquals(UnavailableReason.NETWORK_ERROR, run(engine(MockTransport.throwing(UnknownHostException("x"))), "https://example.com/").unavailable)
        assertEquals(UnavailableReason.NETWORK_ERROR, run(engine(MockTransport.throwing(IOException("reset"))), "https://example.com/").unavailable)
        val tls = run(engine(MockTransport.throwing(SSLHandshakeException("PKIX path building failed"))), "https://example.com/")
        assertEquals(UnavailableReason.NETWORK_ERROR, tls.unavailable); assertTrue(tls.detail.contains("certificate")); assertEquals("a bad certificate must never be accepted", Outcome.UNAVAILABLE, tls.outcome)
        assertEquals(UnavailableReason.UNEXPECTED_RESPONSE, run(engine(MockTransport.throwing(ResponseTooLargeException())), "https://example.com/").unavailable)
    }

    @Test fun unconfiguredModes_neverTouchTheNetwork() {
        for (cfg in listOf(WebRiskConfig(WebRiskMode.OFF), WebRiskConfig(WebRiskMode.DIRECT, apiKey = "  "), WebRiskConfig(WebRiskMode.PROXY, proxyUrl = ""))) {
            val t = MockTransport.responding(200, "{}"); val r = run(engine(t, cfg), "https://example.com/")
            assertEquals(UnavailableReason.NOT_CONFIGURED, r.unavailable); assertTrue(t.requests.isEmpty())
        }
    }

    @Test fun unsafeProxyAddressesAreRefusedBeforeAnyRequest() {
        for (bad in listOf("http://proxy.example.com", "https://localhost", "https://127.0.0.1", "https://10.0.0.5", "https://192.168.1.2", "https://169.254.169.254", "https://user:pw@proxy.example.com", "https://proxy.example.com/x?y=1")) {
            val t = MockTransport.responding(200, "{}"); val r = run(engine(t, WebRiskConfig(WebRiskMode.PROXY, proxyUrl = bad)), "https://example.com/")
            assertEquals(bad, UnavailableReason.NOT_CONFIGURED, r.unavailable); assertTrue(t.requests.isEmpty())
        }
    }

    @Test fun proxyMode_sendsOnlyTheOptionalBearerToken_noGoogleKey() {
        val t = MockTransport.responding(200, "{}"); run(engine(t, proxy), "https://example.com/a")
        val req = t.requests.single()
        assertTrue(req.url.startsWith("https://proxy.example.com/qr-shield/v1/check?uri=")); assertEquals("Bearer tok-SECRET-789", req.headers["Authorization"]); assertNull(req.headers["X-Goog-Api-Key"]); assertFalse(req.url.contains("tok-SECRET"))
        val t2 = MockTransport.responding(200, "{}"); run(engine(t2, proxy.copy(proxyToken = "")), "https://example.com/a"); assertNull(t2.requests.single().headers["Authorization"])
        assertEquals("Google Web Risk via your proxy", run(engine(MockTransport.responding(200, "{}"), proxy), "https://example.com/").source)
    }

    @Test fun whatIsSent_dropsCredentialsAndFragments_andSecretLookingQueries() {
        fun sent(url: String) = MockTransport.responding(200, "{}").also { run(engine(it), url) }.requests.single().let(::uriParam)
        assertEquals("https://example.com/a", sent("https://user:pw@example.com/a#frag-secret"))
        assertEquals("https://example.com/p?x=1", sent("https://example.com/p?x=1"))
        assertEquals("https://api.example.com/cb", sent("https://api.example.com/cb?token=abc123&x=1"))
        assertEquals("https://example.com/", sent("https://example.com/?password=hunter2"))
        assertEquals("https://x.example/magic", sent("https://x.example/magic?access_token=ey123"))
    }

    @Test fun credentialsNeverAppearInResultsOrDescriptions() {
        val all = listOf(MockTransport.responding(200, "{}"), MockTransport.responding(403, "{}"), MockTransport.responding(200, """{"threat":{"threatTypes":["MALWARE"]}}"""), MockTransport.throwing(IOException(key)))
        for (t in all) { val r = run(engine(t), "https://example.com/"); assertFalse(r.toString().contains(key)); assertFalse(r.toString().contains("SECRET")) }
        assertFalse(direct.toString().contains(key)); assertFalse(proxy.toString().contains("SECRET")); assertTrue(direct.toString().contains("key=***"))
    }

    @Test fun nonWebAddressesAreNotSentAnywhere() {
        val t = MockTransport.responding(200, "{}")
        for (u in listOf("javascript:alert(1)", "market://x", "not a url", "https://")) { assertEquals(UnavailableReason.NO_DATA, run(engine(t), u).unavailable) }
        assertTrue(t.requests.isEmpty())
    }
}
