package com.patronhubdevs.qrstudio.domain.shield

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UrlNormalizerTest {
    private fun n(s: String) = UrlNormalizer.normalize(s)

    @Test fun canonicalisation_lowercasesHost_dropsDefaultPortAndFragment_resolvesDotsAndSlashes() {
        val u = n("HTTP://Example.COM:80/a/../b//c?x=1#frag")
        assertEquals("http://example.com/b/c?x=1", u.canonical); assertEquals("example.com", u.host); assertNull(u.port); assertTrue(u.valid && u.isWeb)
        assertEquals("https://example.com/Path", n("https://EXAMPLE.com/Path").canonical)
        assertEquals("example.com", n("https://example.com./x").host)
        assertNull(n("https://example.com:443/").port); assertEquals(8443, n("https://example.com:8443/").port)
        assertEquals("https://example.com/b", n("https://example.com/a/%252e%252e/b").canonical)
    }

    @Test fun credentialsAreRemovedFromTheCanonicalForm_butRemembered() {
        val u = n("https://user:pw@example.com/a")
        assertEquals("https://example.com/a", u.canonical); assertEquals("user:pw", u.userInfo); assertFalse(u.canonical.contains("pw"))
    }

    @Test fun missingSchemeIsAssumedAndFlagged() {
        val u = n("example.com/login"); assertEquals("https://example.com/login", u.canonical); assertTrue(u.assumedScheme); assertTrue(UrlNormalizer.ISSUE_ASSUMED_SCHEME in u.issues)
        assertEquals("localhost", n("localhost:8080/x").host); assertEquals(8080, n("localhost:8080/x").port)
    }

    @Test fun obfuscatedIpv4FormsAreNormalisedAndFlagged() {
        for (raw in listOf("http://0x7f.1/", "http://2130706433/", "http://0177.0.0.1/", "http://127.1/", "http://1.2.3/")) {
            val u = n(raw); assertTrue("$raw -> ${u.host}", UrlNormalizer.ISSUE_OBFUSCATED_IP in u.issues)
        }
        assertEquals("127.0.0.1", n("http://0x7f.1/").host); assertEquals("127.0.0.1", n("http://2130706433/").host); assertEquals("1.2.0.3", n("http://1.2.3/").host)
        assertFalse(UrlNormalizer.ISSUE_OBFUSCATED_IP in n("http://127.0.0.1/").issues)
        assertNull(UrlNormalizer.parseIpv4("256.1.1.1")); assertNull(UrlNormalizer.parseIpv4("08.1.1.1")); assertNull(UrlNormalizer.parseIpv4("example.com")); assertNull(UrlNormalizer.parseIpv4("1..2"))
    }

    @Test fun idnHostsGetAsciiAndDisplayForms() {
        val u = n("https://bücher.example/"); assertEquals("xn--bcher-kva.example", u.host); assertEquals("bücher.example", u.displayHost)
        assertEquals("bücher.example", n("https://xn--bcher-kva.example/").displayHost)
    }

    @Test fun percentEncodedHostIsDecodedAndFlagged() {
        val u = n("https://%65xample.com/"); assertEquals("example.com", u.host); assertTrue(UrlNormalizer.ISSUE_PERCENT_HOST in u.issues)
    }

    @Test fun nonWebAndBrokenInput() {
        val js = n("javascript:alert(1)"); assertFalse(js.isWeb); assertEquals("javascript", js.scheme); assertEquals("", js.canonical); assertTrue(js.lookupKeys().isEmpty())
        for (bad in listOf("", "   ", "not a url", "https://", "https://exa mple.com", "https://example.com:99999/", "https://" + "a".repeat(9000))) assertFalse("'${bad.take(30)}' must be invalid", n(bad).valid)
        assertTrue(UrlNormalizer.ISSUE_TOO_LONG in n("https://" + "a".repeat(9000)).issues)
    }

    @Test fun whitespaceHandling() {
        assertEquals("https://example.com/", n("ht\ntps://exa\tmple.com").canonical.let { if (it.endsWith("/")) it else "$it/" })
        assertTrue(UrlNormalizer.ISSUE_CONTROL_CHARS in n("https://example.com/\u0007").issues)
    }

    @Test fun lookupKeysCoverTheSchemeAndTrailingSlashVariants() {
        assertEquals(listOf("https://example.com/a/", "http://example.com/a/", "https://example.com/a", "http://example.com/a"), n("https://example.com/a/").lookupKeys())
        assertEquals(listOf("https://example.com/a", "http://example.com/a", "https://example.com/a/", "http://example.com/a/"), n("https://example.com/a").lookupKeys())
        assertEquals(listOf("http://example.com/", "https://example.com/"), n("http://example.com/").lookupKeys())
        assertTrue(n("https://example.com/p?x=1").lookupKeys().all { it.contains("?x=1") })
    }

    @Test fun ipv6LiteralIsKeptAndValid() { val u = n("http://[::1]/x"); assertTrue(u.valid); assertEquals("[::1]", u.host) }

    @Test fun hashIsStableHex() { assertEquals(64, UrlNormalizer.sha256Hex("x").length); assertEquals(UrlNormalizer.sha256Hex("x"), UrlNormalizer.sha256Hex("x")) }
}
