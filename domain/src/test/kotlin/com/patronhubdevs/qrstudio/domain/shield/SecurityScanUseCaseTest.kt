package com.patronhubdevs.qrstudio.domain.shield

import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SecurityScanUseCaseTest {
    private var now = 1_000_000L
    private val clean = { _: NormalizedUrl -> intelClean("net") }
    private fun net(behavior: suspend (NormalizedUrl) -> EngineResult = { intelClean("net") }) = FakeEngine("net", EngineKind.THREAT_INTELLIGENCE, true, behavior)
    private fun local() = FakeEngine("local-heuristics", EngineKind.LOCAL_HEURISTIC, false) { UrlHeuristicAnalyzer().analyzeNow(it) }
    private fun useCase(vararg e: ThreatEngine, cache: ReputationCache = InMemoryReputationCache(), limiter: QuotaLimiter = QuotaLimiter(), timeout: Long = 8_000) =
        SecurityScanUseCase(e.toList(), cache, limiter, clock = { now }, onlineTimeoutMs = timeout)
    private val on = ScanOptions(onlineAllowed = true)

    @Test fun offline_theOnlineEngineIsNeverCalled_andTheResultIsUnknownNotSafe() = runBlocking {
        val n = net(); val r = useCase(local(), n).scan("https://example.com/", ScanOptions(onlineAllowed = false))
        assertEquals(0, n.calls); assertEquals(Verdict.UNKNOWN, r.assessment.verdict); assertFalse(r.onlineAttempted)
        val e = r.engineResults.first { it.engineId == "net" }; assertEquals(UnavailableReason.DISABLED, e.unavailable); assertTrue(e.detail.contains("Nothing was sent"))
    }

    @Test fun online_aCleanAnswerGivesNoKnownThreat_andIsCachedUntilItExpires() = runBlocking {
        val n = net(); val uc = useCase(local(), n)
        assertEquals(Verdict.NO_KNOWN_THREAT, uc.scan("https://example.com/a", on).assessment.verdict); assertEquals(1, n.calls)
        val again = uc.scan("https://example.com/a", on); assertEquals(1, n.calls); assertTrue(again.engineResults.first { it.engineId == "net" }.fromCache)
        now += 29 * 60_000; uc.scan("https://example.com/a", on); assertEquals("still fresh at 29 minutes", 1, n.calls)
        now += 2 * 60_000; uc.scan("https://example.com/a", on); assertEquals("expired after the 30-minute window", 2, n.calls)
    }

    @Test fun aMatchIsCachedOnlyUntilItsOwnExpireTime() = runBlocking {
        val n = net { intelHit("net").copy(expiresAtMs = now + 10 * 60_000) }; val uc = useCase(local(), n)
        uc.scan("https://bad.example/", on); uc.scan("https://bad.example/", on); assertEquals(1, n.calls)
        now += 11 * 60_000; uc.scan("https://bad.example/", on); assertEquals("must not be served past expireTime", 2, n.calls)
    }

    @Test fun differentAddressesAreNotMixedUp() = runBlocking {
        val n = net(); val uc = useCase(local(), n); uc.scan("https://a.example/", on); uc.scan("https://b.example/", on); assertEquals(2, n.calls)
    }

    @Test fun aTimeoutBecomesUnavailable_notSafe() = runBlocking {
        val n = net { delay(2_000); intelClean("net") }
        val r = useCase(local(), n, timeout = 50).scan("https://example.com/", on)
        assertEquals(UnavailableReason.TIMEOUT, r.engineResults.first { it.engineId == "net" }.unavailable); assertEquals(Verdict.UNKNOWN, r.assessment.verdict)
    }

    @Test fun aCrashingProviderNeverCrashesTheScan_andLeaksNothing() = runBlocking {
        val n = net { throw IllegalStateException("secret-token-123") }
        val r = useCase(local(), n).scan("https://example.com/", on)
        val e = r.engineResults.first { it.engineId == "net" }
        assertEquals(UnavailableReason.ERROR, e.unavailable); assertFalse(e.toString().contains("secret-token-123")); assertEquals(Verdict.UNKNOWN, r.assessment.verdict)
    }

    @Test fun failuresAreNotCached() = runBlocking {
        var fail = true; val n = net { if (fail) throw RuntimeException("x") else intelClean("net") }; val uc = useCase(local(), n)
        uc.scan("https://example.com/", on); fail = false
        assertEquals(Verdict.NO_KNOWN_THREAT, uc.scan("https://example.com/", on).assessment.verdict); assertEquals(2, n.calls)
    }

    @Test fun theQuotaIsRespected() = runBlocking {
        val n = net(); val uc = useCase(local(), n, limiter = QuotaLimiter(perMinute = 1, perDay = 100))
        uc.scan("https://a.example/", on); val r = uc.scan("https://b.example/", on)
        assertEquals(1, n.calls); assertEquals(UnavailableReason.RATE_LIMITED, r.engineResults.first { it.engineId == "net" }.unavailable)
        now += 61_000; uc.scan("https://c.example/", on); assertEquals(2, n.calls)
    }

    @Test fun conflictingProviders_theThreatWins() = runBlocking {
        val r = useCase(local(), FakeEngine("a", EngineKind.THREAT_INTELLIGENCE, true) { intelClean("a") }, FakeEngine("b", EngineKind.THREAT_INTELLIGENCE, true) { intelHit("b") }).scan("https://example.com/", on)
        assertEquals(Verdict.DANGEROUS, r.assessment.verdict)
    }

    @Test fun oneProviderDownDoesNotHideAnother() = runBlocking {
        val r = useCase(local(), FakeEngine("a", EngineKind.THREAT_INTELLIGENCE, true) { throw RuntimeException() }, FakeEngine("b", EngineKind.THREAT_INTELLIGENCE, true) { intelHit("b") }).scan("https://example.com/", on)
        assertEquals(Verdict.DANGEROUS, r.assessment.verdict); assertEquals(listOf("local-heuristics", "a", "b"), r.engineResults.map { it.engineId })
    }

    @Test fun theCacheNeverHoldsTheUrl() = runBlocking {
        val keys = ArrayList<String>()
        val cache = object : ReputationCache { val m = HashMap<String, EngineResult>()
            override fun get(key: String, nowMs: Long) = m[key]; override fun put(key: String, result: EngineResult, expiresAtMs: Long) { keys += key; m[key] = result }
            override fun clear() = m.clear(); override val size get() = m.size }
        useCase(local(), net(), cache = cache).scan("https://very-private.example/path?token=abc", on)
        assertTrue(keys.isNotEmpty()); for (k in keys) assertFalse(k.contains("private") || k.contains("token") || k.contains("example"))
    }

    @Test fun clearingTheCacheForcesFreshChecks() = runBlocking {
        val n = net(); val uc = useCase(local(), n); uc.scan("https://example.com/", on); uc.clearCache(); uc.scan("https://example.com/", on); assertEquals(2, n.calls)
    }

    @Test fun malformedAndHostileInput_neverThrows() = runBlocking {
        val uc = useCase(local(), net())
        for (s in listOf("", "   ", "javascript:alert(1)", "https://", "\u0000\u0001", "https://exa mple.com", "https://" + "a".repeat(10_000), "data:text/html,<script>", "http://[::1", "%%%", "https://\u202Eevil.example")) {
            val r = uc.scan(s, on); assertNotNull(r.assessment); assertTrue(r.assessment.explanations.isNotEmpty())
        }
    }

    @Test fun quickLocalUsesNoNetworkEngine_andCanSkipTheClassifier() {
        val n = net(); val adv = FakeEngine("adv", EngineKind.ADVISORY_CLASSIFIER, false) { advisory(99).copy(engineId = "adv") }
        val uc = useCase(local(), adv, n)
        val a = uc.quickLocal("http://paypal.com.evil.example/login"); assertEquals(Verdict.SUSPICIOUS, a.verdict); assertEquals(0, n.calls); assertEquals(1, adv.calls)
        uc.quickLocal("https://example.com", classifierEnabled = false); assertEquals("classifier skipped when disabled", 1, adv.calls)
    }

    @Test fun theClassifierSwitchIsHonoured() = runBlocking {
        val adv = FakeEngine("adv", EngineKind.ADVISORY_CLASSIFIER, false) { advisory(10).copy(engineId = "adv") }
        val r = useCase(local(), adv).scan("https://example.com/", ScanOptions(onlineAllowed = false, classifierEnabled = false))
        assertEquals(0, adv.calls); assertEquals(UnavailableReason.DISABLED, r.engineResults.first { it.engineId == "adv" }.unavailable)
    }

}
