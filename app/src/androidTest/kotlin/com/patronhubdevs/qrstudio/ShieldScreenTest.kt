package com.patronhubdevs.qrstudio

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.patronhubdevs.qrstudio.domain.payload.PayloadParser
import com.patronhubdevs.qrstudio.domain.payload.QrPayload
import com.patronhubdevs.qrstudio.domain.security.NoReputationProvider
import com.patronhubdevs.qrstudio.domain.shield.EngineKind
import com.patronhubdevs.qrstudio.domain.shield.EngineResult
import com.patronhubdevs.qrstudio.domain.shield.FeatureUrlClassifier
import com.patronhubdevs.qrstudio.domain.shield.FeedMeta
import com.patronhubdevs.qrstudio.domain.shield.NormalizedUrl
import com.patronhubdevs.qrstudio.domain.shield.Outcome
import com.patronhubdevs.qrstudio.domain.shield.ScanOptions
import com.patronhubdevs.qrstudio.domain.shield.SecurityScanResult
import com.patronhubdevs.qrstudio.domain.shield.SecurityScanUseCase
import com.patronhubdevs.qrstudio.domain.shield.ShieldSettings
import com.patronhubdevs.qrstudio.domain.shield.ThreatEngine
import com.patronhubdevs.qrstudio.domain.shield.UrlHeuristicAnalyzer
import com.patronhubdevs.qrstudio.domain.shield.Verdict
import com.patronhubdevs.qrstudio.domain.shield.WebRiskMode
import com.patronhubdevs.qrstudio.feature.common.PayloadSheetContent
import com.patronhubdevs.qrstudio.feature.common.LocalShieldBridge
import com.patronhubdevs.qrstudio.feature.common.ReputationController
import com.patronhubdevs.qrstudio.feature.common.ShieldBridge
import com.patronhubdevs.qrstudio.feature.shield.ShieldActions
import com.patronhubdevs.qrstudio.feature.shield.ShieldContent
import com.patronhubdevs.qrstudio.feature.shield.ShieldRecent
import com.patronhubdevs.qrstudio.feature.shield.ShieldScreen
import com.patronhubdevs.qrstudio.feature.shield.ShieldUiState
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ShieldScreenTest {
    @get:Rule val rule = createComposeRule()

    private class Intel(private val outcome: Outcome) : ThreatEngine {
        override val id = "phishtank-list"; override val name = "PhishTank list"; override val kind = EngineKind.THREAT_INTELLIGENCE; override val requiresNetwork = false
        override suspend fun analyze(url: NormalizedUrl) = EngineResult(id, name, kind, outcome, detail = "from the test list", source = "Test list", threatTypes = if (outcome == Outcome.THREAT_CONFIRMED) listOf("PHISHING") else emptyList())
    }

    private fun scan(url: String, intel: Outcome? = null): SecurityScanResult = runBlocking {
        SecurityScanUseCase(listOfNotNull(UrlHeuristicAnalyzer(), FeatureUrlClassifier(), intel?.let { Intel(it) })).scan(url, ScanOptions(onlineAllowed = false))
    }

    private fun resultState(r: SecurityScanResult, settings: ShieldSettings = ShieldSettings(), onlineAvailable: Boolean = false) =
        ShieldUiState(screen = ShieldScreen.RESULT, result = r, settings = settings, onlineAvailable = onlineAvailable)

    private fun show(s: ShieldUiState, a: ShieldActions = ShieldActions(), dark: Boolean = false) = rule.setContent {
        MaterialTheme(colorScheme = if (dark) darkColorScheme() else lightColorScheme()) { val scope = rememberCoroutineScope(); val c = remember { ReputationController(NoReputationProvider, scope) }; ShieldContent(s, a, c) }
    }

    private fun has(text: String, substring: Boolean = false) = rule.onAllNodesWithText(text, substring = substring).fetchSemanticsNodes().isNotEmpty()

    @Test fun overview_offlineBuildSaysItHasNoNetwork_andInspectAndSettingsWork() {
        var typed = ""; var inspected = 0; var settings = 0
        show(ShieldUiState(), ShieldActions(setInput = { typed = it }, inspect = { inspected++ }, openSettings = { settings++ }))
        rule.onNodeWithTag("shield_mode_text").assertIsDisplayed(); assertTrue(has("Offline build", substring = true)); assertTrue(has("No threat list on this device", substring = true))
        rule.onNodeWithTag("shield_input").performTextInput("example.com"); assertEquals("example.com", typed)
        rule.onNodeWithTag("shield_inspect").performClick(); assertEquals(1, inspected); rule.onNodeWithTag("shield_open_settings").performClick(); assertEquals(1, settings)
    }

    @Test fun overview_onlineBuildDescribesItsState() {
        show(ShieldUiState(onlineAvailable = true)); assertTrue(has("Online checks are off", substring = true))
    }

    @Test fun overview_onlineReadyAndFeedStatus() {
        show(ShieldUiState(onlineAvailable = true, settings = ShieldSettings(onlineChecksEnabled = true, disclosureAcknowledged = true, webRiskMode = WebRiskMode.DIRECT), feedMeta = FeedMeta(1234, 1_800_000_000_000, "PhishTank", null)))
        assertTrue(has("Online checks are on (Google Web Risk)", substring = true)); assertTrue(has("1234 entries", substring = true))
    }

    @Test fun overview_savedLinksShowVerdictBadgesAndAreClickable() {
        var picked: ShieldRecent? = null
        show(ShieldUiState(recent = listOf(ShieldRecent("a", "example.com", Verdict.UNKNOWN, "https://example.com"), ShieldRecent("b", "evil.example", Verdict.SUSPICIOUS, "http://evil.example"))), ShieldActions(inspectRecent = { picked = it }))
        rule.onNodeWithTag("recent_b").performClick(); assertEquals("b", picked?.itemId)
        assertTrue(rule.onAllNodesWithText("Suspicious").fetchSemanticsNodes().isNotEmpty()); assertTrue(rule.onAllNodesWithText("Unknown").fetchSemanticsNodes().isNotEmpty())
    }

    @Test fun result_confirmedThreat_isDangerous_blockedByDefault_andNotOpenable() {
        show(resultState(scan("https://phish.example/a", Outcome.THREAT_CONFIRMED)))
        rule.onNodeWithTag("shield_verdict").assertIsDisplayed(); assertTrue(has("Dangerous")); rule.onNodeWithTag("shield_host").assertIsDisplayed(); assertTrue(has("phish.example"))
        rule.onNodeWithTag("shield_blocked").performScrollTo().assertIsDisplayed(); rule.onAllNodesWithTag("shield_open_link").assertCountEquals(0)
        rule.onNodeWithTag("shield_engine_local-heuristics").assertExists(); rule.onNodeWithTag("shield_engine_phishtank-list").assertExists(); assertTrue(has("blocks this link by default", substring = true))
    }

    @Test fun result_dangerousWithTheOverrideOn_offersOnlyAnExplicitlyDiscouragedOpen() {
        show(resultState(scan("https://phish.example/a", Outcome.THREAT_CONFIRMED), settings = ShieldSettings(allowOverrideDangerous = true)))
        rule.onNodeWithTag("shield_open_link").performScrollTo().assertIsDisplayed(); assertTrue(has("Open anyway (not recommended)")); rule.onAllNodesWithTag("shield_blocked").assertCountEquals(0)
        rule.onNodeWithTag("shield_open_link").performClick(); rule.onNodeWithTag("open_link_ask").assertIsDisplayed()
        rule.onNodeWithTag("open_link_continue").performClick(); assertTrue(has("Do not open this link", substring = true)); assertTrue(has("Open anyway (high risk)"))
    }

    @Test fun result_suspicious_isOpenableOnlyThroughPermissionAndWarning() {
        show(resultState(scan("http://paypal.com.evil.example/login")))
        assertTrue(has("Suspicious")); assertTrue(has("Brand name used as a subdomain", substring = true)); rule.onNodeWithTag("shield_open_link").performScrollTo().performClick()
        rule.onNodeWithTag("open_link_ask").assertIsDisplayed(); rule.onNodeWithTag("open_link_continue").performClick(); assertTrue(has("QR Shield found warning signs", substring = true))
    }

    @Test fun result_unknown_isNeverPresentedAsSafe() {
        show(resultState(scan("https://example.com/")))
        assertTrue(has("Unknown")); assertTrue(has("not a safety rating", substring = true)); assertTrue(has("does not mean safe", substring = true)); assertTrue("never claims safety", rule.onAllNodesWithText("is safe", substring = true, ignoreCase = true).fetchSemanticsNodes().isEmpty() && rule.onAllNodesWithText("safe to open", substring = true, ignoreCase = true).fetchSemanticsNodes().isEmpty())
    }

    @Test fun result_noKnownThreat_keepsItsCaveat() {
        show(resultState(scan("https://example.com/", Outcome.NOTHING_FOUND))); assertTrue(has("No known threat")); assertTrue(has("does not guarantee", substring = true))
    }

    @Test fun result_nonWebAddress_cannotBeOpened() {
        show(resultState(scan("javascript:alert(1)"))); rule.onNodeWithTag("shield_never").performScrollTo().assertIsDisplayed(); rule.onAllNodesWithTag("shield_open_link").assertCountEquals(0)
    }

    @Test fun result_lookAlikeHostShowsBothFormsAndASuspiciousVerdict() {
        show(resultState(scan("https://\u0430\u0440\u0440\u04CF\u0435.com/"))); assertTrue(has("Technical form: xn--", substring = true)); assertTrue(has("Suspicious"))
    }

    @Test fun result_secretsInTheAddressAreMaskedUntilRevealed() {
        show(resultState(scan("https://example.com/cb?token=abc123secret")))
        assertTrue(rule.onAllNodesWithText("abc123secret", substring = true).fetchSemanticsNodes().isEmpty()); rule.onNodeWithText("Show secrets").performScrollTo().performClick(); assertTrue(has("abc123secret", substring = true))
    }

    @Test fun result_onlineCheckButtonExistsOnlyWhereOnlineIsPossible() {
        var ran = 0; val r = scan("https://example.com/")
        show(resultState(r, onlineAvailable = true), ShieldActions(runOnline = { ran++ })); rule.onNodeWithTag("shield_check_online").performScrollTo().performClick(); assertEquals(1, ran)
    }

    @Test fun result_offlineBuild_hasNoOnlineButton_andSaysWebRiskIsUnavailable() {
        show(resultState(scan("https://example.com/"))); rule.onAllNodesWithTag("shield_check_online").assertCountEquals(0); assertTrue(has("not available in this offline build", substring = true))
    }

    @Test fun result_rendersInTheDarkTheme() {
        show(resultState(scan("https://phish.example/a", Outcome.THREAT_CONFIRMED)), dark = true); rule.onNodeWithTag("shield_verdict").assertIsDisplayed(); assertTrue(has("Dangerous"))
    }

    @Test fun settings_offlineBuildHidesOnlineControls_butKeepsImportAndSafetySwitches() {
        show(ShieldUiState(screen = ShieldScreen.SETTINGS))
        rule.onAllNodesWithTag("setting_online").assertCountEquals(0); rule.onAllNodesWithTag("feed_update").assertCountEquals(0); rule.onAllNodesWithTag("setting_feed").assertCountEquals(0)
        rule.onNodeWithTag("feed_import").assertExists(); rule.onNodeWithTag("setting_classifier").assertExists(); rule.onNodeWithTag("setting_override").assertExists(); assertTrue(has("not a trained or evaluated machine-learning model", substring = true))
    }

    @Test fun settings_onlineBuild_togglesAndModeChipsReportChanges() {
        var online: Boolean? = null; var mode: WebRiskMode? = null; var feed: Boolean? = null
        show(ShieldUiState(screen = ShieldScreen.SETTINGS, onlineAvailable = true, canDownloadFeed = true), ShieldActions(setOnlineEnabled = { online = it }, setMode = { mode = it }, setFeedEnabled = { feed = it }))
        rule.onNodeWithTag("setting_online").performScrollTo().performClick(); assertEquals(true, online); rule.onNodeWithTag("mode_proxy").performScrollTo().performClick(); assertEquals(WebRiskMode.PROXY, mode)
        rule.onNodeWithTag("setting_feed").performScrollTo().performClick(); assertEquals(true, feed); rule.onNodeWithTag("feed_update").assertExists()
        rule.onNodeWithTag("setting_auto").assertIsNotEnabled()
    }

    @Test fun settings_proxyModeShowsTheFieldAndItsValidationMessage() {
        show(ShieldUiState(screen = ShieldScreen.SETTINGS, onlineAvailable = true, settings = ShieldSettings(webRiskMode = WebRiskMode.PROXY), proxyError = "Only https:// addresses are allowed."))
        rule.onNodeWithTag("field_proxy_url").performScrollTo().assertIsDisplayed(); assertTrue(has("Only https:// addresses are allowed.")); rule.onNodeWithTag("field_proxy_token").assertExists()
    }

    @Test fun settings_aSavedCredentialIsNeverDisplayed_andSavingNeedsNewInput() {
        var saved: String? = null
        show(ShieldUiState(screen = ShieldScreen.SETTINGS, onlineAvailable = true, settings = ShieldSettings(webRiskMode = WebRiskMode.DIRECT, webRiskApiKey = "AIzaSECRETSHOWN")), ShieldActions(setApiKey = { saved = it }))
        assertTrue(rule.onAllNodesWithText("AIzaSECRETSHOWN", substring = true).fetchSemanticsNodes().isEmpty()); assertTrue(has("A value is saved (hidden)", substring = true))
        rule.onNodeWithTag("field_api_key_save").performScrollTo().assertIsNotEnabled(); rule.onNodeWithTag("field_api_key").performTextInput("NEWKEY123456")
        rule.onNodeWithTag("field_api_key_save").assertIsEnabled().performClick(); assertEquals("NEWKEY123456", saved)
        rule.onNodeWithTag("field_api_key_remove").performClick(); assertEquals("", saved)
    }

    @Test fun settings_overrideNeedsAConfirmation() {
        var override: Boolean? = null
        show(ShieldUiState(screen = ShieldScreen.SETTINGS), ShieldActions(setOverride = { override = it }))
        rule.onNodeWithTag("setting_override").performScrollTo().performClick(); rule.onNodeWithTag("dialog_override").assertIsDisplayed(); assertEquals(null, override)
        rule.onNodeWithTag("dialog_override_cancel").performClick(); assertEquals(null, override)
        rule.onNodeWithTag("setting_override").performClick(); rule.onNodeWithTag("dialog_override_confirm").performClick(); assertEquals(true, override)
    }

    @Test fun disclosureDialogs_stateWhatIsSent_andReportBothChoices() {
        var ack = 0; var dismissed = 0
        show(ShieldUiState(screen = ShieldScreen.SETTINGS, onlineAvailable = true, needsOnlineDisclosure = true), ShieldActions(acknowledgeOnline = { ack++ }, dismissOnline = { dismissed++ }))
        rule.onNodeWithTag("dialog_online").assertIsDisplayed(); assertTrue(has("Nothing is sent while online checks are off", substring = true)); assertTrue(has("QR images are never uploaded", substring = true))
        rule.onNodeWithTag("dialog_online_cancel").performClick(); assertEquals(1, dismissed); assertEquals(0, ack)
    }

    @Test fun disclosureDialogs_confirmReportsTheChoice() {
        var ack = 0
        show(ShieldUiState(screen = ShieldScreen.SETTINGS, onlineAvailable = true, canDownloadFeed = true, needsFeedDisclosure = true), ShieldActions(acknowledgeFeed = { ack++ }))
        assertTrue(has("No scanned address is sent", substring = true)); rule.onNodeWithTag("dialog_feed_confirm").performClick(); assertEquals(1, ack)
    }

    @Test fun settings_rendersInTheDarkTheme() { show(ShieldUiState(screen = ShieldScreen.SETTINGS, onlineAvailable = true), dark = true); rule.onNodeWithTag("shield_settings").assertIsDisplayed(); assertTrue(has("PhishTank", substring = true)) }

    // ---- integration with the scan / library sheet ----------------------------------------------------------------------------------------

    private fun sheet(url: String, intel: Outcome?, override: Boolean = false, inspected: MutableList<String> = ArrayList()) = rule.setContent {
        MaterialTheme {
            val scope = rememberCoroutineScope(); val c = remember { ReputationController(NoReputationProvider, scope) }
            val bridge = remember { ShieldBridge({ u -> SecurityScanUseCase(listOfNotNull(UrlHeuristicAnalyzer(), intel?.let { Intel(it) })).quickLocal(u) }, { inspected += it }, override) }
            CompositionLocalProvider(LocalShieldBridge provides bridge) { PayloadSheetContent(PayloadParser.parse(url) as QrPayload.Url, url, "QR code", c) }
        }
    }

    @Test fun sheet_aConfirmedDangerousLinkHidesTheOpenAction() {
        sheet("https://phish.example/a", Outcome.THREAT_CONFIRMED)
        rule.onNodeWithTag("shield_summary").assertIsDisplayed(); rule.onNodeWithTag("shield_blocked").assertIsDisplayed(); rule.onAllNodesWithTag("action_primary").assertCountEquals(0); rule.onNodeWithTag("action_copy").assertExists()
    }

    @Test fun sheet_theOverrideRestoresTheOpenAction_stillBehindPermissionAndWarning() {
        sheet("https://phish.example/a", Outcome.THREAT_CONFIRMED, override = true); rule.onNodeWithTag("action_primary").performScrollTo().performClick(); rule.onNodeWithTag("open_link_ask").assertIsDisplayed()
    }

    @Test fun sheet_aCleanLinkStaysOpenable_andTheFullReportIsOneTapAway() {
        val seen = ArrayList<String>(); sheet("https://example.com/menu", null, inspected = seen)
        assertTrue(has("Local checks only", substring = true)); rule.onNodeWithTag("action_primary").assertExists(); rule.onNodeWithTag("shield_inspect_more").performScrollTo().performClick(); assertEquals(listOf("https://example.com/menu"), seen)
    }

    @Test fun sheet_withoutTheBridgeNothingChanges() {
        rule.setContent { MaterialTheme { val scope = rememberCoroutineScope(); val c = remember { ReputationController(NoReputationProvider, scope) }; PayloadSheetContent(PayloadParser.parse("https://example.com/") as QrPayload.Url, "https://example.com/", "QR code", c) } }
        rule.onAllNodesWithTag("shield_summary").assertCountEquals(0); rule.onNodeWithTag("action_primary").assertExists()
    }
}
