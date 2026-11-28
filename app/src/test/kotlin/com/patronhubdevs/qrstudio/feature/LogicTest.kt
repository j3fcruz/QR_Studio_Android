package com.patronhubdevs.qrstudio.feature

import com.patronhubdevs.qrstudio.domain.payload.PayloadParser
import com.patronhubdevs.qrstudio.domain.payload.QrPayload
import com.patronhubdevs.qrstudio.domain.security.UrlInspector
import com.patronhubdevs.qrstudio.feature.common.ActionKind
import com.patronhubdevs.qrstudio.domain.security.ReputationResult
import com.patronhubdevs.qrstudio.domain.shield.EngineKind
import com.patronhubdevs.qrstudio.domain.shield.EngineResult
import com.patronhubdevs.qrstudio.domain.shield.Outcome
import com.patronhubdevs.qrstudio.domain.shield.ThreatAssessmentEngine
import com.patronhubdevs.qrstudio.domain.shield.UrlHeuristicAnalyzer
import com.patronhubdevs.qrstudio.domain.shield.UrlNormalizer
import com.patronhubdevs.qrstudio.domain.shield.Verdict
import com.patronhubdevs.qrstudio.feature.common.LinkGate
import com.patronhubdevs.qrstudio.feature.common.LinkOpenPolicy
import com.patronhubdevs.qrstudio.feature.common.LinkRecommendation
import com.patronhubdevs.qrstudio.feature.common.PayloadActions
import com.patronhubdevs.qrstudio.feature.scan.CameraPermissionState
import com.patronhubdevs.qrstudio.feature.scan.resolveCameraPermission
import com.patronhubdevs.qrstudio.ui.nav.NavRoutes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CameraPermissionLogicTest {
    @Test fun granted_winsOverEverything() {
        for (asked in listOf(true, false)) for (rationale in listOf(true, false))
            assertEquals(CameraPermissionState.GRANTED, resolveCameraPermission(true, asked, rationale))
    }
    @Test fun neverAsked_needsARequest_evenThoughRationaleIsFalse() = assertEquals(CameraPermissionState.NEEDS_REQUEST, resolveCameraPermission(false, false, false))
    @Test fun deniedOnce_canAskAgain() = assertEquals(CameraPermissionState.DENIED_CAN_ASK_AGAIN, resolveCameraPermission(false, true, true))
    @Test fun deniedWithDontAskAgain_isPermanent_andNeedsSettings() = assertEquals(CameraPermissionState.DENIED_PERMANENTLY, resolveCameraPermission(false, true, false))
}

class PayloadActionsTest {
    private fun action(raw: String): ActionKind? {
        val p = PayloadParser.parse(raw)
        return PayloadActions.primaryFor(p, (p as? QrPayload.Url)?.let { UrlInspector.inspect(it.url) })?.kind
    }

    @Test fun ordinaryLinks_getAnOpenAction_butDangerousSchemesNeverDo() {
        assertEquals(ActionKind.OPEN_LINK, action("https://example.com"))
        assertEquals(ActionKind.OPEN_LINK, action("http://example.com"))
        for (bad in listOf("javascript:alert(1)", "data:text/html,x", "file:///etc/passwd", "intent://x#Intent;end", "market://details?id=x", "https://")) assertNull(bad, action(bad))
    }

    @Test fun otherTypesGetTheirNaturalAction() {
        assertEquals(ActionKind.DIAL, action("tel:+15551234"))
        assertEquals(ActionKind.SMS, action("smsto:+15551234:hi"))
        assertEquals(ActionKind.EMAIL, action("mailto:a@b.com"))
        assertEquals(ActionKind.MAP, action("geo:1.5,2.5"))
        assertEquals(ActionKind.ADD_CONTACT, action("BEGIN:VCARD\nN:L;F;;;\nEND:VCARD"))
        assertEquals(ActionKind.ADD_EVENT, action("BEGIN:VEVENT\nSUMMARY:x\nDTSTART:20250101T100000\nEND:VEVENT"))
        assertEquals(ActionKind.WIFI_SETTINGS, action("WIFI:T:WPA;S:N;P:12345678;;"))
    }

    @Test fun plainTextAndMalformedContent_getNoAction() {
        assertNull(action("just some text")); assertNull(action("WIFI:T:WPA;P:x;;")); assertNull(action("PRODUCT\nName: Mug"))
    }

}

class LinkOpenPolicyTest {
    private fun w(url: String, online: Boolean = false, rep: ReputationResult? = null) = LinkOpenPolicy.warning(UrlInspector.inspect(url), online, rep)
    private val clean = "https://example.com/menu"

    @Test fun everyLinkNeedsPermission_evenOneWithNoWarnings_butOtherActionsDoNot() {
        assertTrue(LinkOpenPolicy.requiresPermission(ActionKind.OPEN_LINK))
        for (k in ActionKind.values().filter { it != ActionKind.OPEN_LINK }) assertFalse("$k only opens another app with prefilled data", LinkOpenPolicy.requiresPermission(k))
    }

    @Test fun aCleanLink_getsAWarningThatNeverCallsItSafe() {
        val x = w(clean)
        assertTrue(x.headline.contains("does not prove")); assertFalse("an unqualified safety claim", Regex("(?i)(?<!prove )(this|the) link is safe|safe to open").containsMatchIn(x.headline))
        assertEquals("Open link", x.openLabel); assertFalse(x.severe); assertTrue(x.openAllowed); assertTrue(x.reasons.isEmpty()); assertTrue(x.generalWarning.contains("Anyone can put any link"))
    }

    @Test fun riskyLinksGetSpecificReasons_andStrongerLabels() {
        val caution = w("http://example.com/login")
        assertEquals("This link has warning signs.", caution.headline); assertEquals("Open anyway", caution.openLabel); assertFalse(caution.severe)
        assertTrue(caution.reasons.any { it.contains("unencrypted") })
        val high = w("https://paypal.com@evil.example/login")
        assertEquals("This link looks dangerous.", high.headline); assertEquals("Open anyway (high risk)", high.openLabel); assertTrue(high.severe)
        assertTrue("most severe reason first", high.reasons.first().contains("paypal.com"))
        assertTrue(w("https://a.b.c.d.e.f.example.com/x?y=1&z=2").reasons.size <= 4)
    }

    @Test fun informationalNotesAreNotPresentedAsWarnings() = assertTrue(w("https://example.com:8443/").reasons.isEmpty())

    @Test fun whereOnlineChecksExist_theRecommendationIsToCheckFirst_butNeverAutomatically() {
        val before = w(clean, online = true)
        assertEquals(LinkRecommendation.CHECK_ONLINE_FIRST, before.recommendation); assertTrue(before.recommendationText.contains("only if you agree"))
    }

    @Test fun inTheOfflineBuild_itRecommendsManualVerification_andSaysOnlineChecksAreUnavailable() {
        val x = w(clean, online = false)
        assertEquals(LinkRecommendation.VERIFY_MANUALLY, x.recommendation); assertTrue(x.recommendationText.contains("cannot check links online"))
    }

    @Test fun aCleanReputationResult_isNotAGuarantee_andAFlaggedOneMeansDoNotOpen() {
        val ok = w(clean, true, ReputationResult.Checked("Safe Browsing", false, emptyList(), 1L))
        assertEquals(LinkRecommendation.VERIFY_MANUALLY, ok.recommendation); assertTrue(ok.recommendationText.contains("not a guarantee")); assertEquals("Open link", ok.openLabel)
        val bad = w(clean, true, ReputationResult.Checked("Safe Browsing", true, listOf("SOCIAL_ENGINEERING"), 1L))
        assertEquals(LinkRecommendation.DO_NOT_OPEN, bad.recommendation); assertTrue(bad.severe); assertEquals("Open anyway (high risk)", bad.openLabel)
        assertTrue(bad.headline.startsWith("Do not open")); assertTrue(bad.reasons.first().contains("social engineering"))
        val failed = w(clean, true, ReputationResult.Failed("net")); assertEquals(LinkRecommendation.VERIFY_MANUALLY, failed.recommendation); assertTrue(failed.recommendationText.contains("could not be completed"))
    }

    @Test fun addressesThatMustNeverBeOpenedFromAScan_areNotOpenable() {
        for (u in listOf("javascript:alert(1)", "file:///etc/passwd", "intent://x#Intent;end", "market://details?id=x", "https://")) assertFalse(u, w(u).openAllowed)
    }

    private fun assessed(url: String, vararg r: EngineResult) = ThreatAssessmentEngine().assess(UrlNormalizer.normalize(url), r.toList())
    private val hit = EngineResult("x", "Feed X", EngineKind.THREAT_INTELLIGENCE, Outcome.THREAT_CONFIRMED, threatTypes = listOf("PHISHING"))
    private val cleanResult = EngineResult("x", "Feed X", EngineKind.THREAT_INTELLIGENCE, Outcome.NOTHING_FOUND)

    @Test fun blockedCategoryIsNotUnlockedByTheDangerousLinksOverride() {
        val cat = assessed("https://casino.example/", EngineResult("domain-blocklist", "Domain blocklist", EngineKind.THREAT_INTELLIGENCE, Outcome.CATEGORY_BLOCKED))
        assertEquals(Verdict.CATEGORY_BLOCKED, cat.verdict)
        assertEquals(LinkGate.BLOCKED, LinkOpenPolicy.gate(cat, allowOverrideDangerous = false))
        assertEquals("the override is for confirmed threats only; a category is switched off in its own setting", LinkGate.BLOCKED, LinkOpenPolicy.gate(cat, allowOverrideDangerous = true))
    }

    @Test fun dangerousLinksStayBlockedByDefault_withAnExplicitOverrideAndNeverForUnopenableAddresses() {
        val danger = assessed("https://phish.example/a", hit)
        assertEquals(LinkGate.BLOCKED, LinkOpenPolicy.gate(danger, allowOverrideDangerous = false)); assertEquals(LinkGate.OVERRIDABLE_BLOCK, LinkOpenPolicy.gate(danger, allowOverrideDangerous = true))
        assertEquals(LinkGate.NEVER, LinkOpenPolicy.gate(assessed("javascript:alert(1)", UrlHeuristicAnalyzer().analyzeNow(UrlNormalizer.normalize("javascript:alert(1)"))), true))
        assertEquals(LinkGate.OPEN_WITH_PERMISSION, LinkOpenPolicy.gate(assessed("https://example.com/", cleanResult), false)); assertEquals(LinkGate.OPEN_WITH_PERMISSION, LinkOpenPolicy.gate(null, false))
        val suspicious = assessed("http://paypal.com.evil.example/", UrlHeuristicAnalyzer().analyzeNow(UrlNormalizer.normalize("http://paypal.com.evil.example/")))
        assertEquals("suspicious links are not blocked, they get warnings", LinkGate.OPEN_WITH_PERMISSION, LinkOpenPolicy.gate(suspicious, false))
    }

    @Test fun theWarningUsesQrShieldsFindings_whenAnAssessmentIsAvailable() {
        val url = "http://paypal.com.evil.example/login"
        val sus = assessed(url, UrlHeuristicAnalyzer().analyzeNow(UrlNormalizer.normalize(url)))
        val w = LinkOpenPolicy.warning(UrlInspector.inspect(url), false, null, sus)
        assertTrue(w.headline.startsWith("QR Shield found warning signs")); assertEquals("Open anyway", w.openLabel); assertTrue(w.reasons.any { it.contains("Brand name used as a subdomain") }); assertTrue(w.openAllowed)
        val d = LinkOpenPolicy.warning(UrlInspector.inspect("https://phish.example/a"), true, null, assessed("https://phish.example/a", hit))
        assertTrue(d.headline.startsWith("Do not open")); assertTrue(d.severe); assertEquals(LinkRecommendation.DO_NOT_OPEN, d.recommendation); assertEquals("Open anyway (high risk)", d.openLabel)
        assertEquals("without an assessment nothing changes", LinkOpenPolicy.warning(UrlInspector.inspect(clean), false, null), LinkOpenPolicy.warning(UrlInspector.inspect(clean), false, null, null))
    }

    @Test fun theSaferChoiceIsNeverTheOnlyOneRemoved_openLabelsAreAlwaysExplicit() {
        for (u in listOf(clean, "http://example.com", "https://bit.ly/x", "https://203.0.113.5/", "https://xn--bcher-kva.example/")) assertTrue(u, w(u).openLabel.startsWith("Open"))
    }
}

class NavRoutesTest {
    @Test fun mapsRoutesWithAndWithoutArguments() {
        assertEquals("scan", NavRoutes.topLevelRoute("scan")); assertEquals("create", NavRoutes.topLevelRoute("create?itemId={itemId}"))
        assertEquals("create", NavRoutes.topLevelRoute("create?itemId=abc")); assertEquals("settings", NavRoutes.topLevelRoute("settings"))
        assertNull(NavRoutes.topLevelRoute(null)); assertNull(NavRoutes.topLevelRoute("unknown")); assertNull(NavRoutes.topLevelRoute("scanner"))
    }

    @Test fun shieldIsATopLevelTab() {
        assertEquals("shield", NavRoutes.topLevelRoute("shield")); assertEquals("shield", NavRoutes.topLevelRoute("shield/result")); assertNull(NavRoutes.topLevelRoute("shielded"))
        assertEquals(listOf("scan", "create", "library", "shield", "settings"), NavRoutes.TOP_LEVEL)
    }

    @Test fun aboutBelongsToTheSettingsTab() {
        assertEquals("settings", NavRoutes.topLevelRoute(NavRoutes.ABOUT)); assertEquals("settings/about", NavRoutes.ABOUT)
        assertEquals("settings", NavRoutes.topLevelRoute("settings/other?x=1")); assertNull(NavRoutes.topLevelRoute("settingsx")); assertNull(NavRoutes.topLevelRoute("scan2/about"))
    }

    @Test fun editRouteEncodesIds() {
        assertEquals("create?itemId=a%2Fb%26c", NavRoutes.editRoute("a/b&c")); assertEquals("create?itemId=abc-123", NavRoutes.editRoute("abc-123"))
    }
}
