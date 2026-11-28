package com.patronhubdevs.qrstudio.feature

import com.patronhubdevs.qrstudio.domain.library.ItemKind
import com.patronhubdevs.qrstudio.domain.library.LibraryItem
import com.patronhubdevs.qrstudio.domain.payload.PayloadType
import com.patronhubdevs.qrstudio.domain.scan.BarcodeFormat
import com.patronhubdevs.qrstudio.domain.shield.EngineKind
import com.patronhubdevs.qrstudio.domain.shield.FeedMeta
import com.patronhubdevs.qrstudio.domain.shield.FeedUpdateOutcome
import com.patronhubdevs.qrstudio.domain.shield.ImportOutcome
import com.patronhubdevs.qrstudio.domain.shield.QuotaLimiter
import com.patronhubdevs.qrstudio.domain.shield.SecurityScanUseCase
import com.patronhubdevs.qrstudio.domain.shield.ShieldSettings
import com.patronhubdevs.qrstudio.domain.shield.UrlHeuristicAnalyzer
import com.patronhubdevs.qrstudio.domain.shield.Verdict
import com.patronhubdevs.qrstudio.domain.shield.WebRiskMode
import com.patronhubdevs.qrstudio.domain.shield.Outcome
import com.patronhubdevs.qrstudio.domain.shield.ThreatEngine
import com.patronhubdevs.qrstudio.fakes.CountingEngine
import com.patronhubdevs.qrstudio.fakes.FakeFeedController
import com.patronhubdevs.qrstudio.fakes.FakeLibraryRepository
import com.patronhubdevs.qrstudio.fakes.FakeShieldSettings
import com.patronhubdevs.qrstudio.feature.shield.QRShieldViewModel
import com.patronhubdevs.qrstudio.feature.shield.ShieldHandoff
import com.patronhubdevs.qrstudio.feature.shield.ShieldScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class QRShieldViewModelTest {
    private val settings = FakeShieldSettings()
    private val feed = FakeFeedController()
    private val library = FakeLibraryRepository()
    private val handoff = ShieldHandoff()
    private val net = CountingEngine("net", EngineKind.THREAT_INTELLIGENCE, true)
    private val adv = CountingEngine("adv", EngineKind.ADVISORY_CLASSIFIER, false)
    private var now = 2_000_000L

    @Before fun setUp() { Dispatchers.setMain(UnconfinedTestDispatcher()) }
    @After fun tearDown() = Dispatchers.resetMain()

    private fun vm(online: Boolean = true, engines: List<ThreatEngine> = listOf(UrlHeuristicAnalyzer(), adv, net)) =
        QRShieldViewModel(SecurityScanUseCase(engines, limiter = QuotaLimiter(1000, 1000), clock = { now }), settings, feed, library, handoff, online, Dispatchers.Unconfined, { now })

    private val allowed = ShieldSettings(onlineChecksEnabled = true, disclosureAcknowledged = true, webRiskMode = WebRiskMode.DIRECT)

    @Test fun startsOnTheOverview_withEverythingOffAndNothingSent() {
        val s = vm().state.value
        assertEquals(ShieldScreen.OVERVIEW, s.screen); assertNull(s.result); assertFalse(s.settings.onlineAllowed); assertFalse(s.onlineReady); assertEquals(0, net.calls)
    }

    @Test fun anInspectionIsLocalOnlyByDefault_theOnlineEngineIsNotCalled() {
        val v = vm(); v.inspectUrl("https://example.com/menu")
        val s = v.state.value
        assertEquals(ShieldScreen.RESULT, s.screen); assertEquals(0, net.calls); assertEquals(1, adv.calls); assertEquals(Verdict.UNKNOWN, s.result!!.assessment.verdict)
        assertFalse(s.result!!.onlineAttempted)
    }

    @Test fun blankInputIsRefused() { val v = vm(); v.setInput("   "); v.inspect(); assertTrue(v.state.value.message!!.contains("Type or paste")); assertNull(v.state.value.result) }

    @Test fun typedInputIsInspected_andBounded() {
        val v = vm(); v.setInput("x".repeat(10_000)); assertEquals(4096, v.state.value.input.length)
        v.setInput("  http://203.0.113.5/login  "); v.inspect(); assertEquals("http://203.0.113.5/login", v.state.value.input); assertNotNull(v.state.value.result)
    }

    @Test fun onlineCheckAsksForConsentFirst_andSendsNothingUntilItIsGiven() {
        val v = vm(); v.inspectUrl("https://example.com/")
        v.runOnlineChecks(); assertTrue(v.state.value.needsOnlineDisclosure); assertEquals(0, net.calls)
        v.dismissOnlineDisclosure(); assertFalse(v.state.value.needsOnlineDisclosure); assertFalse(settings.current.onlineAllowed)
        v.runOnlineChecks(); v.acknowledgeOnlineDisclosure()
        assertTrue(settings.current.onlineAllowed); assertEquals("consent alone does not send anything", 0, net.calls)
        v.runOnlineChecks(); assertEquals("a way to reach Web Risk must be chosen first", 0, net.calls); assertEquals(ShieldScreen.SETTINGS, v.state.value.screen); assertTrue(v.state.value.message!!.contains("Choose how"))
        v.setWebRiskMode(WebRiskMode.PROXY); v.runOnlineChecks()
        assertEquals(1, net.calls); assertEquals(Verdict.NO_KNOWN_THREAT, v.state.value.result!!.assessment.verdict); assertTrue(v.state.value.result!!.onlineAttempted)
    }

    @Test fun theSwitchAloneIsNotConsent() {
        settings.failWith = null; kotlinx.coroutines.runBlocking { settings.update { it.copy(onlineChecksEnabled = true, webRiskMode = WebRiskMode.DIRECT) } }
        val v = vm(); v.inspectUrl("https://example.com/"); v.runOnlineChecks(); assertTrue(v.state.value.needsOnlineDisclosure); assertEquals(0, net.calls)
    }

    @Test fun anOfflineBuildNeverGoesOnline_whateverTheSettingsSay() {
        kotlinx.coroutines.runBlocking { settings.update { allowed.copy(autoCheckAfterScan = true) } }
        val v = vm(online = false); v.inspectUrl("https://example.com/"); v.runOnlineChecks()
        assertEquals(0, net.calls); assertTrue(v.state.value.message!!.contains("no online checks")); assertFalse(v.state.value.onlineReady)
        v.setOnlineEnabled(true); assertTrue(v.state.value.message!!.contains("no online checks"))
    }

    @Test fun theAutomaticCheckIsASeparateOptIn() {
        kotlinx.coroutines.runBlocking { settings.update { allowed } }
        vm().inspectUrl("https://example.com/"); assertEquals("no auto-check without its own switch", 0, net.calls)
        kotlinx.coroutines.runBlocking { settings.update { allowed.copy(autoCheckAfterScan = true) } }
        vm().inspectUrl("https://example.com/"); assertEquals(1, net.calls)
        kotlinx.coroutines.runBlocking { settings.update { allowed.copy(autoCheckAfterScan = true, webRiskMode = WebRiskMode.OFF) } }
        vm().inspectUrl("https://example.org/"); assertEquals("mode OFF means no online call", 1, net.calls)
    }

    @Test fun autoCheckCannotBeSwitchedOnWithoutOnlineChecks() { val v = vm(); v.setAutoCheck(true); assertFalse(settings.current.autoCheckAfterScan); assertTrue(v.state.value.message!!.contains("online checks first")) }

    @Test fun turningOnlineChecksOffAlsoTurnsTheAutomaticCheckOff() {
        kotlinx.coroutines.runBlocking { settings.update { allowed.copy(autoCheckAfterScan = true) } }
        vm().setOnlineEnabled(false); assertFalse(settings.current.onlineChecksEnabled); assertFalse(settings.current.autoCheckAfterScan); assertTrue("consent record is kept", settings.current.disclosureAcknowledged)
    }

    @Test fun backNavigation() {
        val v = vm(); assertFalse(v.back()); v.inspectUrl("https://example.com/"); assertTrue(v.back()); assertEquals(ShieldScreen.OVERVIEW, v.state.value.screen)
        v.openSettings(); assertEquals(ShieldScreen.SETTINGS, v.state.value.screen); assertTrue(v.back()); assertEquals(ShieldScreen.OVERVIEW, v.state.value.screen)
        v.inspectUrl("https://example.com/"); v.openSettings(); assertTrue(v.back()); assertEquals("returns to the result it came from", ShieldScreen.RESULT, v.state.value.screen)
    }

    @Test fun proxyAddressesAreValidatedBeforeTheyAreSaved() {
        val v = vm()
        for (bad in listOf("http://proxy.example.com", "https://localhost", "https://10.0.0.1", "https://user:pw@proxy.example.com")) { v.setProxyUrl(bad); assertNotNull(bad, v.state.value.proxyError); assertEquals("", settings.current.proxyUrl) }
        v.setProxyUrl("  https://proxy.example.com/qr-shield  "); assertNull(v.state.value.proxyError); assertEquals("https://proxy.example.com/qr-shield", settings.current.proxyUrl)
        v.setProxyUrl(""); assertNull(v.state.value.proxyError); assertEquals("", settings.current.proxyUrl)
    }

    @Test fun credentialsAreTrimmedAndNeverPrinted() {
        val v = vm(); v.setWebRiskApiKey("  AIzaFAKE-KEY-123  "); v.setProxyToken(" tok-SECRET "); v.setPhishTankKey(" ptKEY1234567 ")
        assertEquals("AIzaFAKE-KEY-123", settings.current.webRiskApiKey); assertEquals("tok-SECRET", settings.current.proxyToken); assertEquals("ptKEY1234567", settings.current.phishTankAppKey)
        val shown = v.state.value.toString() + settings.current.toString()
        for (secret in listOf("AIzaFAKE-KEY-123", "tok-SECRET", "ptKEY1234567")) assertFalse("$secret leaked", shown.contains(secret))
    }

    @Test fun ifEncryptionIsUnavailable_theUserIsToldAndNothingIsStored() {
        settings.failWith = IllegalStateException("no keystore"); val v = vm(); v.setWebRiskApiKey("AIzaFAKE")
        assertTrue(v.state.value.message!!.contains("encryption is unavailable")); assertEquals("", settings.current.webRiskApiKey)
        settings.failWith = RuntimeException("disk"); v.consumeMessage(); v.setClassifierEnabled(false); assertTrue(v.state.value.message!!.contains("could not be saved"))
    }

    @Test fun theClassifierSwitchIsHonoured() { val v = vm(); v.setClassifierEnabled(false); v.inspectUrl("https://example.com/"); assertEquals(0, adv.calls); assertFalse(settings.current.classifierEnabled) }

    @Test fun overrideForDangerousLinksIsOffByDefault_andExplicitlySettable() { val v = vm(); assertFalse(v.state.value.settings.allowOverrideDangerous); v.setAllowOverride(true); assertTrue(settings.current.allowOverrideDangerous) }

    @Test fun threatListUpdates_needConsent_andReportEachOutcome() {
        val v = vm(); v.setFeedEnabled(true); assertTrue(v.state.value.needsFeedDisclosure); assertFalse(settings.current.phishTankFeedEnabled); assertTrue(feed.updates.isEmpty())
        v.dismissFeedDisclosure(); assertTrue(feed.updates.isEmpty())
        v.setFeedEnabled(true); v.acknowledgeFeedDisclosure()
        assertTrue(settings.current.phishTankFeedEnabled); assertEquals(listOf(false), feed.updates); assertEquals("PhishTank list updated: 42 entries.", v.state.value.message); assertEquals(42, v.state.value.feedMeta!!.entries)
        for ((r, text) in listOf(FeedUpdateOutcome.NotModified to "already up to date", FeedUpdateOutcome.TooSoon(1L) to "limited to once", FeedUpdateOutcome.RateLimited to "limiting requests", FeedUpdateOutcome.Failed("The download timed out.") to "timed out")) {
            feed.updateResult = r; v.updateFeed(true); assertTrue("$r -> ${v.state.value.message}", v.state.value.message!!.contains(text)); assertFalse(v.state.value.feedBusy)
        }
    }

    @Test fun updatingWithoutOptingIn_orInAnOfflineBuild_doesNothing() {
        val v = vm(); v.updateFeed(false); assertTrue(v.state.value.message!!.contains("Turn on list updates")); assertTrue(feed.updates.isEmpty())
        val off = FakeFeedController(canDownload = false); val v2 = QRShieldViewModel(SecurityScanUseCase(listOf(UrlHeuristicAnalyzer())), settings, off, library, handoff, false, Dispatchers.Unconfined)
        v2.updateFeed(true); assertTrue(v2.state.value.message!!.contains("cannot download")); assertTrue(off.updates.isEmpty()); v2.setFeedEnabled(true); assertFalse(v2.state.value.needsFeedDisclosure)
    }

    @Test fun importingAFile_worksInEveryBuild_andClearingRemovesTheList() {
        val off = FakeFeedController(canDownload = false); val v = QRShieldViewModel(SecurityScanUseCase(listOf(UrlHeuristicAnalyzer())), settings, off, library, handoff, false, Dispatchers.Unconfined)
        v.importFeed("content://picked"); assertEquals(listOf("content://picked"), off.imports); assertTrue(v.state.value.message!!.contains("Imported 7")); assertEquals(7, v.state.value.feedMeta!!.entries)
        off.importResult = ImportOutcome.Rejected("This does not look like a PhishTank CSV file."); v.importFeed("content://bad"); assertEquals("This does not look like a PhishTank CSV file.", v.state.value.message)
        v.clearFeed(); assertNull(v.state.value.feedMeta); assertTrue(v.state.value.message!!.contains("deleted"))
    }

    @Test fun anAddressHandedOverFromAScan_isInspectedOnce() {
        val v = vm(); handoff.offer("https://example.org/x"); v.onShown()
        assertEquals(ShieldScreen.RESULT, v.state.value.screen); assertEquals("https://example.org/x", v.state.value.result!!.url.original)
        v.back(); v.onShown(); assertEquals("a hand-over is used only once", ShieldScreen.OVERVIEW, v.state.value.screen)
    }

    @Test fun theListIsRefreshedOnShowOnlyWhenOptedInAndOld() {
        kotlinx.coroutines.runBlocking { settings.update { it.copy(phishTankFeedEnabled = true) } }
        feed.meta = FeedMeta(5, now - 2 * 3_600_000L, "x", null); vm().onShown(); assertTrue("fresh list: no download", feed.updates.isEmpty())
        feed.meta = FeedMeta(5, now - 30 * 3_600_000L, "x", null); vm().onShown(); assertEquals(listOf(false), feed.updates)
        feed.updates.clear(); kotlinx.coroutines.runBlocking { settings.update { it.copy(phishTankFeedEnabled = false) } }; feed.meta = null; vm().onShown(); assertTrue("not opted in: never", feed.updates.isEmpty())
    }

    @Test fun recentAddressesComeFromTheLibrary_withLocalVerdicts_andSecretsStayHidden() {
        fun item(id: String, content: String, type: PayloadType = PayloadType.URL, title: String = "t-$id", sensitive: Boolean = false, unreadable: Boolean = false) =
            LibraryItem(id, ItemKind.SCANNED, content, BarcodeFormat.QR_CODE, type, title, 1, 1, sensitive = sensitive, unreadable = unreadable)
        library.items.value = listOf(item("a", "https://example.com/menu"), item("b", "http://paypal.com.evil.example/login"), item("c", "otpauth://totp/x?secret=ABC", title = "One-time-password code", sensitive = true),
            item("d", "", unreadable = true), item("e", "plain text", type = PayloadType.TEXT))
        val r = vm().state.value.recent
        assertEquals(setOf("a", "b", "c"), r.map { it.itemId }.toSet())
        assertEquals("example.com", r.first { it.itemId == "a" }.label); assertEquals(Verdict.SUSPICIOUS, r.first { it.itemId == "b" }.verdict)
        assertEquals("One-time-password code", r.first { it.itemId == "c" }.label); assertFalse(r.any { it.label.contains("ABC") })
    }

    @Test fun clearingTheCacheForcesFreshOnlineChecks() {
        kotlinx.coroutines.runBlocking { settings.update { allowed.copy(autoCheckAfterScan = true) } }
        val v = vm(); v.inspectUrl("https://example.com/"); v.inspectUrl("https://example.com/"); assertEquals("second scan served from cache", 1, net.calls)
        v.clearCache(); v.inspectUrl("https://example.com/"); assertEquals(2, net.calls)
    }

    @Test fun aCrashingEngineNeverBreaksTheScreen_orLeaksItsMessage() {
        val boom = CountingEngine("boom", EngineKind.THREAT_INTELLIGENCE, false, boom = true)
        val v = vm(engines = listOf(UrlHeuristicAnalyzer(), boom)); v.inspectUrl("https://example.com/")
        assertEquals(ShieldScreen.RESULT, v.state.value.screen); assertEquals(Verdict.UNKNOWN, v.state.value.result!!.assessment.verdict); assertFalse(v.state.value.toString().contains("secret-token-xyz"))
    }

    @Test fun aConfirmedThreatFromTheStoredList_worksFullyOffline() {
        val listed = CountingEngine("phishtank-list", EngineKind.THREAT_INTELLIGENCE, false, Outcome.THREAT_CONFIRMED)
        val v = vm(online = false, engines = listOf(UrlHeuristicAnalyzer(), listed)); v.inspectUrl("https://phish.example/a")
        assertEquals(Verdict.DANGEROUS, v.state.value.result!!.assessment.verdict); assertEquals(0, net.calls)
    }
}
