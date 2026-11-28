package com.patronhubdevs.qrstudio.domain.shield

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ThreatAssessmentEngineTest {
    private val engine = ThreatAssessmentEngine()
    private val web = UrlNormalizer.normalize("https://example.com/x")
    private fun assess(vararg r: EngineResult, url: NormalizedUrl = web) = engine.assess(url, r.toList())

    @Test fun aConfirmedIntelligenceMatchIsDangerous_andBlocked() {
        val a = assess(heur(), intelHit())
        assertEquals(Verdict.DANGEROUS, a.verdict); assertEquals(100, a.riskScore); assertEquals(OpenPolicy.BLOCKED_BY_DEFAULT, a.openPolicy)
        assertTrue(a.explanations.first().contains("Fake intel lists this address")); assertTrue(a.explanations.first().contains("Fake feed 2026"))
    }

    @Test fun nothingCanOverrideAConfirmedMatch_notCleanSources_notAHarmlessAddress_notTheAdvisoryScorer() {
        val a = assess(heur(), advisory(0), intelClean("other"), intelHit())
        assertEquals(Verdict.DANGEROUS, a.verdict); assertTrue(a.explanations.any { it.contains("confirmed threat-intelligence match decides") })
    }

    @Test fun strongLocalIndicatorsAreSuspicious_neverDangerous() {
        val a = assess(heur(ind("S", Strength.STRONG, 45)))
        assertEquals(Verdict.SUSPICIOUS, a.verdict); assertNotEquals(Verdict.DANGEROUS, a.verdict); assertEquals(OpenPolicy.ALLOWED_WITH_CONFIRMATION, a.openPolicy); assertTrue(a.riskScore in 40..89)
    }

    @Test fun thresholds_weakOnesAddUpOnlySoFar() {
        assertEquals(Verdict.SUSPICIOUS, assess(heur(ind("A", Strength.MODERATE, 20), ind("B", Strength.MODERATE, 20))).verdict)
        assertEquals(Verdict.UNKNOWN, assess(heur(ind("A", Strength.WEAK, 8), ind("B", Strength.WEAK, 8), ind("C", Strength.WEAK, 10))).verdict)
        assertEquals(Verdict.NO_KNOWN_THREAT, assess(heur(ind("A", Strength.WEAK, 8)), intelClean()).verdict)
    }

    @Test fun conflictingResults_useTheCautiousVerdict_andSayWhy() {
        val a = assess(heur(ind("S", Strength.STRONG, 45)), intelClean())
        assertEquals(Verdict.SUSPICIOUS, a.verdict); assertTrue(a.explanations.any { it.startsWith("Conflicting results") })
        assertEquals(Verdict.DANGEROUS, assess(intelClean("a"), intelHit("b")).verdict)
    }

    @Test fun noKnownThreatNeedsAnIntelligenceSourceThatActuallyAnswered() {
        val a = assess(heur(), intelClean())
        assertEquals(Verdict.NO_KNOWN_THREAT, a.verdict); assertTrue(a.caveat.contains("does not guarantee")); assertTrue(a.riskScore <= 34)
    }

    @Test fun whenNoIntelligenceCouldBeConsulted_theAnswerIsUnknown_neverSafe() {
        val a = assess(heur(), intelDown("a"), intelDown("b", UnavailableReason.TIMEOUT))
        assertEquals(Verdict.UNKNOWN, a.verdict); assertTrue(a.caveat.contains("does not mean safe")); assertTrue(a.explanations.any { it.contains("could not be checked against known threats") })
        assertTrue(a.explanations.any { it.contains("Fake a: not consulted") })
        assertEquals(Verdict.UNKNOWN, assess(heur()).verdict); assertEquals(Verdict.UNKNOWN, assess().verdict)
    }

    @Test fun allChecksUnavailable_isUnknown() {
        val down = result("local-heuristics", EngineKind.LOCAL_HEURISTIC, Outcome.UNAVAILABLE, reason = UnavailableReason.ERROR)
        assertEquals(Verdict.UNKNOWN, assess(down, intelDown(), result("adv", EngineKind.ADVISORY_CLASSIFIER, Outcome.UNAVAILABLE, reason = UnavailableReason.DISABLED)).verdict)
    }

    @Test fun aStaleSourceCannotVouchForAnAddress() {
        assertEquals(Verdict.UNKNOWN, assess(heur(), intelDown("feed", UnavailableReason.STALE)).verdict)
    }

    @Test fun theAdvisoryScorerOnlySupportsOtherEvidence() {
        assertNotEquals("advisory alone must not make a link suspicious", Verdict.SUSPICIOUS, assess(heur(), advisory(99), intelClean()).verdict)
        assertEquals(Verdict.SUSPICIOUS, assess(heur(ind("M", Strength.MODERATE, 20)), advisory(85)).verdict)
        assertNotEquals(Verdict.SUSPICIOUS, assess(heur(ind("M", Strength.MODERATE, 20)), advisory(40)).verdict)
        assertTrue(assess(heur(ind("S", Strength.STRONG, 45)), advisory(99)).explanations.any { it.contains("not confirmed intelligence") })
        assertNotEquals(Verdict.DANGEROUS, assess(heur(ind("S", Strength.STRONG, 60)), advisory(100)).verdict)
    }

    @Test fun openPolicy() {
        assertEquals(OpenPolicy.NEVER, assess(heur(ind("DANGEROUS_SCHEME", Strength.STRONG, 60)), url = UrlNormalizer.normalize("javascript:alert(1)")).openPolicy)
        assertEquals(OpenPolicy.NEVER, assess(heur(), url = UrlNormalizer.normalize("not a url")).openPolicy)
        assertEquals(OpenPolicy.NEVER, assess(intelHit(), url = UrlNormalizer.normalize("market://x")).openPolicy)
        assertEquals(OpenPolicy.ALLOWED_WITH_CONFIRMATION, assess(heur(), intelClean()).openPolicy)
    }

    @Test fun everyVerdictIsExplained_andTheAssessmentIsDeterministic() {
        val cases = listOf(listOf(intelHit()), listOf(heur(ind("S", Strength.STRONG, 45))), listOf(heur(), intelClean()), listOf(heur()))
        for (c in cases) { val a = engine.assess(web, c); assertTrue(a.headline.isNotBlank() && a.caveat.isNotBlank() && a.explanations.isNotEmpty()); assertEquals(a, engine.assess(web, c)) }
        assertEquals(setOf(Verdict.DANGEROUS, Verdict.SUSPICIOUS, Verdict.NO_KNOWN_THREAT, Verdict.UNKNOWN), cases.map { engine.assess(web, it).verdict }.toSet())
    }

    @Test fun nothingEverClaimsSafety() {
        for (v in Verdict.values()) assertFalse(v.label.contains("safe", ignoreCase = true))
        for (c in listOf(listOf(heur(), intelClean()), listOf(heur()))) { val a = engine.assess(web, c); assertFalse(Regex("(?i)(is|are) (completely |100% )?safe|safe to open").containsMatchIn(a.headline + a.explanations.joinToString())) }
    }
}
