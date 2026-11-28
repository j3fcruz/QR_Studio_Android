package com.patronhubdevs.qrstudio.domain.shield

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UrlHeuristicAnalyzerTest {
    private val analyzer = UrlHeuristicAnalyzer()
    private fun r(url: String) = analyzer.analyzeNow(UrlNormalizer.normalize(url))
    private fun ids(url: String) = r(url).indicators.map { it.id }.toSet()
    private fun strength(url: String, id: String) = r(url).indicators.first { it.id == id }.strength

    @Test fun httpsAloneIsNeitherSafeNorSuspicious_andHttpAloneIsOnlyWeak() {
        assertEquals(Outcome.NOTHING_FOUND, r("https://example.org/").outcome); assertTrue(r("https://example.org/").detail.contains("not proof"))
        val http = r("http://example.org/"); assertEquals(setOf("NO_HTTPS"), http.indicators.map { it.id }.toSet()); assertEquals(Strength.WEAK, http.indicators.single().strength)
        assertTrue(http.indicators.sumOf { it.points } < 35)
    }

    @Test fun ipBasedUrls() {
        assertTrue("IP_HOST" in ids("http://203.0.113.5/login")); assertEquals(Strength.MODERATE, strength("http://203.0.113.5/login", "IP_HOST"))
        assertEquals(Strength.STRONG, strength("http://2130706433/", "OBFUSCATED_IP")); assertTrue("OBFUSCATED_IP" in ids("http://0x7f.0.0.1/"))
    }

    @Test fun embeddedCredentials() {
        assertEquals(Strength.STRONG, strength("https://paypal.com@evil.example/", "USERINFO_DECEPTIVE"))
        assertEquals(Strength.MODERATE, strength("https://user:pw@example.com/", "USERINFO_PRESENT"))
    }

    @Test fun shortenersAndUnusualPorts() {
        assertEquals(Strength.MODERATE, strength("https://bit.ly/abc", "SHORTENER")); assertTrue("ODD_PORT" in ids("https://example.com:8443/"))
    }

    @Test fun brandDeception() {
        assertEquals(Strength.STRONG, strength("https://paypal.com.evil.example/login", "BRAND_IN_SUBDOMAIN"))
        assertEquals(Strength.STRONG, strength("https://login.microsoft.com.account-verify.example/", "BRAND_IN_SUBDOMAIN"))
        assertEquals(Strength.MODERATE, strength("https://secure-paypal-login.example/", "BRAND_LOOKALIKE"))
        assertEquals(Strength.MODERATE, strength("https://paypa1.com/", "BRAND_TYPO")); assertTrue("BRAND_TYPO" in ids("https://g00gle.com/") || "BRAND_LOOKALIKE" in ids("https://g00gle.com/"))
        assertTrue(ids("https://paypall.com/").any { it == "BRAND_TYPO" || it == "BRAND_LOOKALIKE" })
        for (legit in listOf("https://paypal.com/signin", "https://www.paypal.com/", "https://accounts.google.com/", "https://login.microsoftonline.com/", "https://www.amazon.co.jp/", "https://github.com/x", "https://mail.google.com/"))
            assertFalse("$legit must not look like brand deception", ids(legit).any { it.startsWith("BRAND") || it == "HOMOGRAPH_BRAND" })
    }

    @Test fun unicodeHomographsAndPunycode() {
        assertTrue("MIXED_SCRIPT" in ids("https://\u0430pple.com/")); assertTrue("HOMOGRAPH_BRAND" in ids("https://\u0430pple.com/"))
        val allCyrillic = "https://\u0430\u0440\u0440\u04CF\u0435.com/" // looks like "apple.com", every letter Cyrillic
        assertTrue("HOMOGRAPH_BRAND" in ids(allCyrillic)); assertEquals(Strength.STRONG, strength(allCyrillic, "HOMOGRAPH_BRAND")); assertTrue("NON_ASCII_HOST" in ids(allCyrillic))
        assertTrue("PUNYCODE" in ids("https://xn--bcher-kva.example/")); assertFalse("HOMOGRAPH_BRAND" in ids("https://bücher.example/"))
    }

    @Test fun subdomainAndNameStructure() {
        assertTrue("MANY_SUBDOMAINS" in ids("https://a.b.c.d.e.f.example.com/")); assertTrue("MANY_HYPHENS" in ids("https://a-b-c-d.example.com/")); assertTrue("ABUSED_TLD" in ids("https://example.xyz/"))
        assertFalse("MANY_SUBDOMAINS" in ids("https://www.example.com/"))
    }

    @Test fun redirectIndicators() {
        val x = r("https://example.com/go?url=https://evil.example/x").indicators.first { it.id == "REDIRECT_PARAM" }
        assertEquals(Strength.MODERATE, x.strength); assertTrue(x.explanation.contains("evil.example"))
        assertTrue("REDIRECT_PARAM" in ids("https://example.com/out?redirect=https%3A%2F%2Fevil.example")); assertTrue("REDIRECT_PARAM" in ids("https://example.com/?next=//evil.example"))
        assertFalse("REDIRECT_PARAM" in ids("https://example.com/search?url=cats")); assertTrue("PATH_EMBEDDED_URL" in ids("https://example.com/redirect/http://evil.example"))
    }

    @Test fun obfuscationAndMalformedInput() {
        assertTrue("DOUBLE_ENCODING" in ids("https://example.com/a%252Fb")); assertTrue("PERCENT_HOST" in ids("https://%65xample.com/"))
        assertTrue("HEAVY_ENCODING" in ids("https://example.com/%61%62%63%64%65%66%67%68%69%6a%6b"))
        assertTrue("MALFORMED" in ids("https://")); assertTrue("MALFORMED" in ids("not a url")); assertTrue("MALFORMED" in ids("https://exa mple.com")); assertTrue("CONTROL_CHARS" in ids("https://example.com/\u0007"))
        assertEquals(Strength.STRONG, strength("javascript:alert(1)", "DANGEROUS_SCHEME")); assertTrue("NON_WEB_SCHEME" in ids("market://details?id=x"))
    }

    @Test fun keywordsAreWeakAlone_moderateInBulk() {
        assertEquals(Strength.WEAK, strength("https://example.com/login", "KEYWORDS")); assertEquals(Strength.MODERATE, strength("https://example.com/login/verify/account", "KEYWORDS"))
    }

    @Test fun everyIndicatorExplainsItself_andOrderingIsStrongestFirst() {
        val x = r("http://paypal.com.evil.example:8443/login?url=https://a.example")
        assertTrue(x.indicators.all { it.title.isNotBlank() && it.explanation.isNotBlank() && it.points > 0 })
        assertEquals(x.indicators.sortedByDescending { it.strength.ordinal }.map { it.strength }, x.indicators.map { it.strength })
        assertEquals(EngineKind.LOCAL_HEURISTIC, x.kind); assertFalse(analyzer.requiresNetwork)
    }

    @Test fun neverThrows_onHostileInput() {
        val rnd = java.util.Random(7); val alphabet = "ab./:@?&=%#\\ \u0430[]-_0123456789xX\n"
        repeat(5_000) { val s = (0 until rnd.nextInt(80)).map { alphabet[rnd.nextInt(alphabet.length)] }.joinToString(""); runBlocking { analyzer.analyze(UrlNormalizer.normalize(s)) } }
    }
}
