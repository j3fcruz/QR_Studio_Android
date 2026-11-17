package com.patronhubdevs.qrstudio.domain

import com.patronhubdevs.qrstudio.domain.security.FindingKind
import com.patronhubdevs.qrstudio.domain.security.RiskLevel
import com.patronhubdevs.qrstudio.domain.security.Severity
import com.patronhubdevs.qrstudio.domain.security.UrlInspection
import com.patronhubdevs.qrstudio.domain.security.UrlInspector
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UrlInspectorTest {
    private fun kinds(url: String) = UrlInspector.inspect(url).findings.map { it.kind }.toSet()
    private fun has(url: String, k: FindingKind) = assertTrue("'$url' should raise $k but raised ${kinds(url)}", k in kinds(url))

    @Test fun ordinaryHttpsUrl_hasNoFlags() {
        val r = UrlInspector.inspect("https://example.com/path?q=1")
        assertEquals(RiskLevel.NO_HEURISTIC_FLAGS, r.risk); assertTrue(r.findings.isEmpty()); assertTrue(r.canOpenInBrowser)
        assertEquals("example.com", r.asciiHost)
    }

    @Test fun plainHttp_isCaution() {
        val r = UrlInspector.inspect("http://example.com")
        assertEquals(RiskLevel.CAUTION, r.risk); has("http://example.com", FindingKind.INSECURE_HTTP); assertTrue(r.canOpenInBrowser)
    }

    @Test fun dangerousSchemes_areHighRiskAndNeverOpenable() {
        for (u in listOf("javascript:alert(1)", "JaVaScRiPt:alert(1)", "vbscript:x", "data:text/html,<script>1</script>", "file:///etc/passwd", "intent://x#Intent;scheme=a;end", "content://media/x")) {
            val r = UrlInspector.inspect(u)
            assertEquals(u, RiskLevel.HIGH_RISK, r.risk); assertFalse(u, r.canOpenInBrowser); has(u, FindingKind.DANGEROUS_SCHEME)
        }
    }

    @Test fun nonWebScheme_warnsAndIsNotOpenableAsWeb() {
        val r = UrlInspector.inspect("market://details?id=com.example")
        assertEquals(RiskLevel.CAUTION, r.risk); assertFalse(r.canOpenInBrowser); has("market://details?id=x", FindingKind.NON_WEB_SCHEME)
    }

    @Test fun userInfoTrick_isHighRisk_andRealHostIsReported() {
        val r = UrlInspector.inspect("https://paypal.com@evil.example/login")
        assertEquals(RiskLevel.HIGH_RISK, r.risk); assertEquals("evil.example", r.asciiHost); has("https://paypal.com@evil.example/", FindingKind.EMBEDDED_CREDENTIALS)
        assertEquals(RiskLevel.CAUTION, UrlInspector.inspect("https://user:pw@example.com/").risk)
    }

    @Test fun ipAddressHosts() {
        has("https://203.0.113.5/x", FindingKind.IP_ADDRESS_HOST)
        has("https://192.168.1.10/admin", FindingKind.LOCAL_ADDRESS)
        has("https://[2001:db8::1]/", FindingKind.IP_ADDRESS_HOST)
        for (u in listOf("http://2130706433/", "http://0x7f.1/", "http://0177.0.0.1/", "http://127.1/")) {
            assertEquals(u, RiskLevel.HIGH_RISK, UrlInspector.inspect(u).risk); has(u, FindingKind.OBFUSCATED_IP_HOST)
        }
    }

    @Test fun shorteners_includingSubdomains() {
        has("https://bit.ly/abc", FindingKind.URL_SHORTENER); has("https://www.tinyurl.com/x", FindingKind.URL_SHORTENER)
        assertFalse(FindingKind.URL_SHORTENER in kinds("https://notbit.ly.example.com/"))
    }

    @Test fun punycode_isDecodedForDisplay() {
        val r = UrlInspector.inspect("https://xn--bcher-kva.example/")
        assertEquals("bücher.example", r.displayHost); assertEquals("xn--bcher-kva.example", r.asciiHost)
        assertEquals(RiskLevel.CAUTION, r.risk); has("https://xn--bcher-kva.example/", FindingKind.PUNYCODE_HOST)
    }

    @Test fun mixedScriptHomograph_isHighRisk() {
        val url = "https://\u0430pple.com/" // Cyrillic 'а' followed by Latin 'pple'
        val r = UrlInspector.inspect(url)
        assertEquals(RiskLevel.HIGH_RISK, r.risk); has(url, FindingKind.MIXED_SCRIPT_HOST); has(url, FindingKind.NON_ASCII_HOST)
        assertTrue(r.asciiHost.startsWith("xn--"))
    }

    @Test fun portsBackslashesWhitespaceAndShape() {
        has("https://example.com:8443/", FindingKind.NONSTANDARD_PORT)
        assertEquals(RiskLevel.NO_HEURISTIC_FLAGS, UrlInspector.inspect("https://example.com:8443/").risk)
        assertFalse(FindingKind.NONSTANDARD_PORT in kinds("https://example.com:443/"))
        has("https://example.com:notaport/", FindingKind.MALFORMED_URL)
        val bs = UrlInspector.inspect("https://example.com\\@evil.example/")
        has("https://example.com\\@evil.example/", FindingKind.BACKSLASH); assertEquals("example.com", bs.asciiHost)
        has("https://example.com/a b", FindingKind.CONTROL_OR_WHITESPACE)
        has("https://a.b.c.d.e.f.example.com/", FindingKind.EXCESSIVE_SUBDOMAINS)
        has("https://example.com/" + "a".repeat(2100), FindingKind.LONG_URL)
        has("https://%65xample.com/", FindingKind.PERCENT_ENCODED_HOST)
    }

    @Test fun missingSchemeAndGarbage() {
        has("www.example.com", FindingKind.ASSUMED_SCHEME)
        assertTrue(UrlInspector.inspect("www.example.com").canOpenInBrowser)
        val g = UrlInspector.inspect("not a url")
        has("not a url", FindingKind.MALFORMED_URL); assertFalse(g.canOpenInBrowser)
        assertFalse(UrlInspector.inspect("https://").canOpenInBrowser)
    }

    @Test fun everyFindingIsAHeuristicAndDisclaimerSaysSo() {
        assertTrue(UrlInspection.DISCLAIMER.contains("heuristics"))
        assertTrue(UrlInspection.DISCLAIMER.contains("not verified threat intelligence"))
        val r = UrlInspector.inspect("http://bit.ly/x")
        assertTrue(r.findings.all { it.severity in Severity.values() && it.message.isNotBlank() })
    }
}
