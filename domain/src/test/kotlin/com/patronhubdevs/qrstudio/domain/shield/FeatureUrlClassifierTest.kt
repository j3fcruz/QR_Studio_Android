package com.patronhubdevs.qrstudio.domain.shield

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FeatureUrlClassifierTest {
    private val c = FeatureUrlClassifier()
    private fun run(url: String) = runBlocking { c.analyze(UrlNormalizer.normalize(url)) }

    @Test fun ordinaryAddressesScoreLow() {
        for (u in listOf("https://www.wikipedia.org/wiki/Cat", "https://github.com/", "https://example.com/menu?table=12")) assertTrue("$u -> ${run(u).score}", run(u).score!! < 35)
    }

    @Test fun addressesWithManyWarningFeaturesScoreHigh_andListWhy() {
        val r = run("http://secure-login-paypal-verify-account.example.top/signin?redirect=http://x")
        assertTrue("score ${r.score}", r.score!! >= 70); assertTrue(r.indicators.isNotEmpty() && r.indicators.size <= 5); assertTrue(r.indicators.any { it.title.contains("Brand") })
        assertTrue(r.indicators.all { it.points == 0 && it.strength == Strength.WEAK }) // advisory features are never counted as evidence
        assertTrue(run("http://203.0.113.5:8080/login").score!! > run("https://example.com/menu").score!! + 20)
    }

    @Test fun deterministicAndMonotonic() {
        assertEquals(run("https://a-b-c.example/x").score, run("https://a-b-c.example/x").score)
        assertTrue(run("http://a-b-c-d-e.example.top/login").score!! >= run("https://a-b.example.top/login").score!!)
    }

    @Test fun honestAboutWhatItIs() {
        assertTrue(FeatureUrlClassifier.MODEL_DESCRIPTION.contains("not a trained or evaluated machine-learning model")); assertTrue(c.name.contains("advisory"))
        assertEquals(EngineKind.ADVISORY_CLASSIFIER, c.kind); assertFalse(c.requiresNetwork); assertTrue(run("https://example.com").detail.contains("not threat intelligence"))
        for (word in listOf("accuracy", "precision", "recall", "AI-powered", "deep learning")) assertFalse("must not claim '$word'", run("https://example.com").detail.contains(word, ignoreCase = true))
    }

    @Test fun notApplicableToNonWebAddresses() {
        for (u in listOf("javascript:alert(1)", "not a url", "")) assertEquals(Outcome.UNAVAILABLE, run(u).outcome)
        assertNotNull(run("https://example.com").score)
    }

    @Test fun scoreStaysInRange_forHostileInput() {
        val rnd = java.util.Random(3); val alphabet = "ab./:@?&=%#- 0123456789xX"
        repeat(3_000) { val r = run("https://" + (0 until rnd.nextInt(60)).map { alphabet[rnd.nextInt(alphabet.length)] }.joinToString("")); r.score?.let { s -> assertTrue(s in 0..100) } }
    }
}
