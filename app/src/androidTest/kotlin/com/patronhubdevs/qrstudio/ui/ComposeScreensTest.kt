package com.patronhubdevs.qrstudio.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.patronhubdevs.qrstudio.domain.library.ItemKind
import com.patronhubdevs.qrstudio.domain.library.LibraryFilter
import com.patronhubdevs.qrstudio.domain.library.LibraryItem
import com.patronhubdevs.qrstudio.domain.payload.Fields
import com.patronhubdevs.qrstudio.domain.payload.PayloadType
import com.patronhubdevs.qrstudio.domain.scan.BarcodeFormat
import com.patronhubdevs.qrstudio.domain.security.UrlInspector
import com.patronhubdevs.qrstudio.domain.settings.AppSettings
import com.patronhubdevs.qrstudio.feature.common.UrlSecurityCard
import com.patronhubdevs.qrstudio.feature.create.CreateActions
import com.patronhubdevs.qrstudio.feature.create.CreateContent
import com.patronhubdevs.qrstudio.feature.create.CreateUiState
import com.patronhubdevs.qrstudio.feature.create.PayloadForm
import com.patronhubdevs.qrstudio.feature.create.PreviewState
import com.patronhubdevs.qrstudio.feature.create.QrPreviewCard
import com.patronhubdevs.qrstudio.feature.library.LibraryActions
import com.patronhubdevs.qrstudio.feature.library.LibraryContent
import com.patronhubdevs.qrstudio.feature.library.LibraryUiState
import com.patronhubdevs.qrstudio.feature.settings.SettingsActions
import com.patronhubdevs.qrstudio.feature.settings.SettingsContent
import com.patronhubdevs.qrstudio.feature.settings.SettingsUiState
import com.patronhubdevs.qrstudio.qr.QrDesign
import com.patronhubdevs.qrstudio.qr.QrStyle
import com.patronhubdevs.qrstudio.ui.components.EmptyState
import com.patronhubdevs.qrstudio.ui.components.ErrorState
import com.patronhubdevs.qrstudio.ui.components.LoadingState
import com.patronhubdevs.qrstudio.ui.components.PermissionState
import com.patronhubdevs.qrstudio.ui.nav.AppBottomBar
import com.patronhubdevs.qrstudio.ui.nav.TopLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Stateless-composable UI tests: states, forms, previews, library, settings and navigation chrome. */
@RunWith(AndroidJUnit4::class)
class ComposeScreensTest {
    @get:Rule val rule = createComposeRule()

    @Test fun permissionState_offersBothPathsAndReportsClicks() {
        var primary = 0; var secondary = 0
        rule.setContent { MaterialTheme { PermissionState(Icons.Rounded.CameraAlt, "Camera access", "why", "Enable camera", { primary++ }, secondaryLabel = "Scan from gallery instead", onSecondary = { secondary++ }) } }
        rule.onNodeWithText("Camera access").assertIsDisplayed()
        rule.onNodeWithTag("permission_primary").performClick(); rule.onNodeWithTag("permission_secondary").performClick()
        assertEquals(1, primary); assertEquals(1, secondary)
    }

    @Test fun loadingEmptyAndErrorStates() {
        var retried = false
        rule.setContent { MaterialTheme { androidx.compose.foundation.layout.Column {
            LoadingState("Loading…"); EmptyState(Icons.Rounded.CameraAlt, "Nothing here", "Add something"); ErrorState("Broken", onRetry = { retried = true })
        } } }
        rule.onNodeWithTag("state_loading").assertExists(); rule.onNodeWithTag("state_empty").assertExists(); rule.onNodeWithTag("state_error").assertExists()
        rule.onNodeWithText("Try again").performClick(); assertTrue(retried)
    }

    @Test fun urlCard_showsHeuristicWording_neverClaimsSafe() {
        rule.setContent { MaterialTheme { UrlSecurityCard(UrlInspector.inspect("https://xn--bcher-kva.example/")) } }
        rule.onNodeWithText("Heuristic check: Caution").assertIsDisplayed()
        rule.onNodeWithTag("heuristic_disclaimer").assertIsDisplayed()
        rule.onNodeWithText("bücher.example", substring = true).assertExists()
        rule.onAllNodesWithText("safe", substring = true, ignoreCase = true).assertCountEquals(0)
    }

    @Test fun urlCard_cleanLinkIsNotCalledSafe() {
        rule.setContent { MaterialTheme { UrlSecurityCard(UrlInspector.inspect("https://example.com/")) } }
        rule.onNodeWithText("Heuristic check: No heuristic warnings").assertIsDisplayed()
        rule.onAllNodesWithText("safe", substring = true, ignoreCase = true).assertCountEquals(0)
    }

    @Test fun urlCard_reputationButtonOnlyWhenProvided() {
        var asked = 0
        rule.setContent { MaterialTheme { UrlSecurityCard(UrlInspector.inspect("https://example.com/"), reputationProvider = "Test Service", onCheckReputation = { asked++ }) } }
        rule.onNodeWithTag("reputation_check").performClick(); assertEquals(1, asked)
    }

    @Test fun payloadForm_showsFieldErrors_andReportsInput() {
        val changes = ArrayList<Pair<String, String>>()
        rule.setContent { MaterialTheme { PayloadForm(PayloadType.WIFI, mapOf(Fields.SSID to "Home"), mapOf(Fields.PASSWORD to "WPA passwords must be 8–63 characters."), { k, v -> changes += k to v }) } }
        rule.onNodeWithText("WPA passwords must be 8–63 characters.").assertIsDisplayed()
        rule.onNodeWithTag("field_${Fields.SSID}").performTextInput("X")
        assertTrue(changes.any { it.first == Fields.SSID })
    }

    @Test fun previewCard_statesAndReadabilityBadge() {
        val ok = QrDesign.create("https://example.com", QrStyle(foreground = 0xFF0B3D91.toInt()))
        val bad = QrDesign.create("https://example.com", QrStyle(foreground = 0xFFFFFFFF.toInt(), background = 0xFF000000.toInt()))
        var state: PreviewState by androidx.compose.runtime.mutableStateOf(PreviewState.Idle)
        rule.setContent { MaterialTheme { QrPreviewCard(state, rendering = false) } }
        rule.onNodeWithText("Your QR code appears here", substring = true).assertIsDisplayed()
        state = PreviewState.Ready(ok.render(400), ok.verify(), ok.text); rule.waitForIdle()
        rule.onNodeWithText("Passed our scan test").assertIsDisplayed(); rule.onNodeWithText("Tested with one decoder", substring = true).assertExists()
        state = PreviewState.Ready(bad.render(400), bad.verify(), bad.text); rule.waitForIdle()
        rule.onNodeWithText("May not scan: change the design").assertIsDisplayed()
        state = PreviewState.Error("Too long"); rule.waitForIdle(); rule.onNodeWithText("Too long").assertIsDisplayed()
    }

    @Test fun createScreen_exportsAreDisabledUntilThereIsAPassingPreview() {
        val noop = CreateActions({}, { _, _ -> }, {}, {}, {}, {}, {}, {}, {}, {})
        var state by androidx.compose.runtime.mutableStateOf(CreateUiState())
        rule.setContent { MaterialTheme { CreateContent(state, SnackbarHostState(), noop) } }
        rule.onNodeWithTag("export_png").assertIsNotEnabled(); rule.onNodeWithTag("save_library").assertIsNotEnabled()
        val d = QrDesign.create("hello", QrStyle())
        state = CreateUiState(preview = PreviewState.Ready(d.render(300), d.verify(), "hello")); rule.waitForIdle()
        rule.onNodeWithTag("export_png").assertIsEnabled(); rule.onNodeWithTag("save_library").assertIsEnabled()
        val bad = QrDesign.create("hello", QrStyle(foreground = 0xFFFFFFFF.toInt(), background = 0xFF000000.toInt()))
        state = CreateUiState(preview = PreviewState.Ready(bad.render(300), bad.verify(), "hello")); rule.waitForIdle()
        rule.onNodeWithTag("export_png").assertIsNotEnabled(); rule.onNodeWithTag("share_png").assertIsNotEnabled()
        rule.onNodeWithText("Exporting is disabled", substring = true).assertExists()
    }

    private fun libraryActions(log: MutableList<String>) = LibraryActions(
        { log += "query:$it" }, {}, {}, {}, {}, { log += "clear" }, { log += "open:${it.id}" }, { log += "fav:${it.id}" }, { _, _ -> }, {}, {}, { _, _ -> }, {}, {}, { _, _ -> }, {},
    )

    private fun item(id: String) = LibraryItem(id, ItemKind.SCANNED, "https://example.com/$id", BarcodeFormat.QR_CODE, PayloadType.URL, "Title $id", 1_700_000_000_000L, 1_700_000_000_000L)

    @Test fun library_loadingEmptyFilteredAndError() {
        var s by androidx.compose.runtime.mutableStateOf(LibraryUiState(loading = true))
        val log = ArrayList<String>()
        rule.setContent { MaterialTheme { LibraryContent(s, libraryActions(log)) } }
        rule.onNodeWithTag("state_loading").assertExists()
        s = LibraryUiState(loading = false); rule.waitForIdle(); rule.onNodeWithText("Your library is empty").assertIsDisplayed()
        s = LibraryUiState(loading = false, filter = LibraryFilter(query = "zzz")); rule.waitForIdle()
        rule.onNodeWithText("Nothing matches").assertIsDisplayed(); rule.onNodeWithText("Clear filters").performClick(); assertTrue("clear" in log)
        s = LibraryUiState(loading = false, loadError = "Your library could not be loaded."); rule.waitForIdle(); rule.onNodeWithTag("state_error").assertExists()
    }

    @Test fun library_rowsOpenAndToggleFavorites() {
        val log = ArrayList<String>()
        rule.setContent { MaterialTheme { LibraryContent(LibraryUiState(items = listOf(item("a"), item("b")), loading = false), libraryActions(log)) } }
        rule.onNodeWithText("Title a").assertIsDisplayed()
        rule.onNodeWithTag("item_b").performClick(); rule.onNodeWithTag("favorite_a").performClick()
        assertEquals(listOf("open:b", "fav:a"), log)
        rule.onNodeWithTag("library_search").performTextInput("x"); assertTrue(log.any { it.startsWith("query:") })
    }

    private fun settingsActions() = SettingsActions({}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {})

    @Test fun settings_privacyTextMatchesTheBuild_andNoKeyFieldsLiveHere() {
        var online by androidx.compose.runtime.mutableStateOf(false)
        rule.setContent { MaterialTheme { SettingsContent(SettingsUiState(AppSettings()), online, settingsActions()) } }
        rule.onNodeWithText("no network permission at all", substring = true).assertExists(); rule.onAllNodesWithTag("api_key").assertCountEquals(0)
        online = true; rule.waitForIdle(); rule.onNodeWithText("configured in the Shield tab", substring = true).assertExists(); rule.onAllNodesWithTag("api_key").assertCountEquals(0)
    }

    @Test fun settings_restoreAsksForModeBeforeAnythingHappens() {
        val modes = ArrayList<String>()
        val actions = SettingsActions({}, {}, {}, {}, {}, {}, {}, {}, {}, { mode, _ -> modes += mode.name }, { modes += "cancel" })
        rule.setContent { MaterialTheme { SettingsContent(SettingsUiState(AppSettings(), pendingRestore = "content://x"), false, actions) } }
        rule.onNodeWithText("Restore backup").assertExists(); rule.onNodeWithTag("restore_merge").performClick()
        assertEquals(listOf("MERGE"), modes)
    }

    @Test fun bottomBar_hasFiveDestinations_andReportsSelection() {
        assertEquals(5, TopLevel.values().size); assertTrue(TopLevel.values().any { it == TopLevel.SHIELD })
        var picked: TopLevel? = null
        rule.setContent { MaterialTheme { AppBottomBar(TopLevel.SCAN, { picked = it }) } }
        for (t in TopLevel.values()) rule.onNodeWithTag("tab_${t.route}").assertExists()
        rule.onNodeWithTag("tab_library").performClick(); assertEquals(TopLevel.LIBRARY, picked)
        assertEquals(listOf("Scan", "Create", "Library", "Settings"), TopLevel.values().map { it.label })
    }

    @Test fun sensitiveDetails_areMaskedUntilTheUserAsks() {
        val raw = "otpauth://totp/Example:alice@example.com?secret=JBSWY3DPEHPK3PXP&issuer=Example"
        val payload = com.patronhubdevs.qrstudio.domain.payload.PayloadParser.parse(raw)
        rule.setContent { MaterialTheme { com.patronhubdevs.qrstudio.feature.common.PayloadDetails(payload, raw, sensitive = true) } }
        rule.onAllNodesWithText("JBSWY3DPEHPK3PXP", substring = true).assertCountEquals(0)
        rule.onNodeWithText("••••", substring = true).assertExists()
        rule.onNodeWithTag("reveal_sensitive").performClick()
        rule.onNodeWithText("JBSWY3DPEHPK3PXP", substring = true).assertExists()
        rule.onNodeWithText("Hide sensitive values").performClick()
        rule.onAllNodesWithText("JBSWY3DPEHPK3PXP", substring = true).assertCountEquals(0)
    }
}
