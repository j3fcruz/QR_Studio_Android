package com.patronhubdevs.qrstudio.domain.shield

import com.patronhubdevs.qrstudio.domain.security.ReputationResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ShieldSettingsTest {
    @Test fun defaultsAreTheMostPrivateChoice() {
        val s = ShieldSettings()
        assertFalse(s.onlineChecksEnabled); assertFalse(s.disclosureAcknowledged); assertFalse(s.onlineAllowed); assertFalse(s.autoCheckAfterScan); assertEquals(WebRiskMode.OFF, s.webRiskMode)
        assertFalse(s.phishTankFeedEnabled); assertFalse(s.allowOverrideDangerous); assertTrue(s.classifierEnabled); assertEquals("", s.webRiskApiKey)
    }

    @Test fun onlineChecksNeedBothTheSwitchAndTheAcknowledgedDisclosure() {
        assertFalse(ShieldSettings(onlineChecksEnabled = true).onlineAllowed); assertFalse(ShieldSettings(disclosureAcknowledged = true).onlineAllowed)
        assertTrue(ShieldSettings(onlineChecksEnabled = true, disclosureAcknowledged = true).onlineAllowed)
    }

    @Test fun settingsNeverPrintCredentials() {
        val s = ShieldSettings(webRiskApiKey = "AIzaSECRET1", proxyToken = "TOKENSECRET2", phishTankAppKey = "PTKEYSECRET3", proxyUrl = "https://proxy.example.com")
        val text = s.toString(); for (secret in listOf("AIzaSECRET1", "TOKENSECRET2", "PTKEYSECRET3")) assertFalse(text.contains(secret)); assertTrue(text.contains("***"))
    }

    @Test fun proxyAddressesAreValidated() {
        for (ok in listOf("https://proxy.example.com", "https://proxy.example.com/", "https://proxy.example.com/qr-shield", "https://proxy.example.com:8443/x", "https://a.b.example.org")) assertNull(ok, EndpointValidator.validateProxyUrl(ok))
        for (bad in listOf("", "  ", "http://proxy.example.com", "proxy.example.com", "https://", "https://localhost", "https://localhost:8080", "https://127.0.0.1", "https://0x7f.1", "https://2130706433", "https://10.1.2.3", "https://192.168.0.10",
            "https://172.16.0.1", "https://169.254.169.254", "https://100.64.0.1", "https://8.8.8.8", "https://[::1]", "https://user@proxy.example.com", "https://user:pw@proxy.example.com", "https://proxy.example.com?x=1",
            "https://proxy.example.com#f", "https://proxy.example.com/a b", "https://foo", "https://metadata.google.internal", "https://printer.local", "https://router.lan", "ftp://proxy.example.com", "https://" + "a".repeat(250) + ".com", "https://proxy.example.com:99999"))
            assertNotNull("'$bad' must be refused", EndpointValidator.validateProxyUrl(bad))
    }

    @Test fun privateRangeChecks() {
        for (ip in listOf(intArrayOf(10, 0, 0, 1), intArrayOf(127, 0, 0, 1), intArrayOf(172, 31, 255, 255), intArrayOf(192, 168, 1, 1), intArrayOf(169, 254, 1, 1), intArrayOf(100, 127, 0, 1), intArrayOf(0, 0, 0, 0), intArrayOf(224, 0, 0, 1))) assertTrue(ip.joinToString("."), EndpointValidator.isPrivateOrReserved(ip))
        for (ip in listOf(intArrayOf(8, 8, 8, 8), intArrayOf(172, 32, 0, 1), intArrayOf(100, 128, 0, 1), intArrayOf(203, 0, 113, 5))) assertFalse(ip.joinToString("."), EndpointValidator.isPrivateOrReserved(ip))
    }

    @Test fun disclosuresStateWhatIsSentAndWhatIsNot() {
        assertTrue(ShieldDisclosure.ONLINE_TEXT.contains("Nothing is sent while online checks are off")); assertTrue(ShieldDisclosure.ONLINE_TEXT.contains("QR images are never uploaded"))
        assertTrue(ShieldDisclosure.FEED_TEXT.contains("No scanned address is sent")); assertTrue(ShieldDisclosure.ATTRIBUTION.contains("PhishTank"))
    }

    private class Repo(initial: ShieldSettings) : ShieldSettingsRepository { val f = MutableStateFlow(initial); override val settings = f
        override suspend fun update(transform: (ShieldSettings) -> ShieldSettings) { f.value = transform(f.value) } }

    @Test fun theReputationAdapter_neverSendsAnythingWithoutConsent_andMapsOutcomesHonestly() {
        var calls = 0
        fun adapter(outcome: Outcome, s: ShieldSettings, reason: UnavailableReason? = null): ShieldReputationProvider {
            val e = FakeEngine(WebRiskEngine.ID, EngineKind.THREAT_INTELLIGENCE, true) { calls++; result(WebRiskEngine.ID, EngineKind.THREAT_INTELLIGENCE, outcome, types = if (outcome == Outcome.THREAT_CONFIRMED) listOf("MALWARE") else emptyList(), reason = reason) }
            return ShieldReputationProvider(SecurityScanUseCase(listOf(e), clock = { 1L }), Repo(s))
        }
        val allowed = ShieldSettings(onlineChecksEnabled = true, disclosureAcknowledged = true)
        assertTrue(adapter(Outcome.NOTHING_FOUND, ShieldSettings()).check("https://example.com", "") is ReputationResult.Unavailable); assertEquals("no consent, no engine call", 0, calls)
        assertTrue(adapter(Outcome.NOTHING_FOUND, ShieldSettings(onlineChecksEnabled = true)).check("https://example.com", "") is ReputationResult.Unavailable); assertEquals(0, calls)
        val hit = adapter(Outcome.THREAT_CONFIRMED, allowed).check("https://example.com", "") as ReputationResult.Checked; assertTrue(hit.flagged); assertEquals(listOf("MALWARE"), hit.threatTypes)
        val clean = adapter(Outcome.NOTHING_FOUND, allowed).check("https://example.com", "") as ReputationResult.Checked; assertFalse(clean.flagged)
        assertTrue(adapter(Outcome.UNAVAILABLE, allowed, UnavailableReason.TIMEOUT).check("https://example.com", "") is ReputationResult.Unavailable)
    }

    @Test fun miniJson_acceptsValidAndRejectsEverythingElseWithOnlyJsonException() {
        assertEquals(mapOf("a" to listOf(1.0, "x", true, null)), MiniJson.parse("""{"a":[1,"x",true,null]}"""))
        assertEquals("é\n\"", MiniJson.parse("\"\\u00e9\\n\\\"\""))
        for (bad in listOf("", "{", "[1,]", "{\"a\":}", "{\"a\" 1}", "\"unterminated", "\"bad\\q\"", "tru", "{\"a\":1} extra", "[" .repeat(100), "\"\u0001\"", "{'a':1}", "01x"))
            assertThrows("'${bad.take(20)}'", JsonException::class.java) { MiniJson.parse(bad) }
        assertThrows(JsonException::class.java) { MiniJson.parse(" ".repeat(300_000)) }
        val rnd = java.util.Random(11); val alphabet = "{}[]\",:0123456789.eE+-tfnul\\ a\n"
        repeat(20_000) { try { MiniJson.parse((0 until rnd.nextInt(40)).map { alphabet[rnd.nextInt(alphabet.length)] }.joinToString("")) } catch (e: JsonException) { } }
    }

    @Test fun quotaLimiterSlidesAndLimitsPerDay() {
        val q = QuotaLimiter(perMinute = 2, perDay = 3); var t = 0L
        assertTrue(q.tryAcquire(t)); assertTrue(q.tryAcquire(t)); assertFalse(q.tryAcquire(t)); t += 61_000; assertTrue(q.tryAcquire(t)); t += 61_000; assertFalse("daily limit", q.tryAcquire(t))
        t += 86_400_000; assertTrue(q.tryAcquire(t))
    }

    @Test fun inMemoryCacheEvictsAndExpires() {
        val c = InMemoryReputationCache(maxEntries = 2); val r = intelClean()
        c.put("a", r, 100); c.put("b", r, 100); c.put("c", r, 100)
        assertNull(c.get("a", 1)); assertNotNull(c.get("b", 1)); assertNull("expired", c.get("b", 100)); assertEquals(1, c.size); c.clear(); assertEquals(0, c.size)
        assertEquals("log description holds no URL", "url(length=24)", UrlRedactor.forLog("https://secret.example/x"))
    }
}
