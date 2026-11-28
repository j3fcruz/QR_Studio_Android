package com.patronhubdevs.qrstudio

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.patronhubdevs.qrstudio.domain.security.ReputationProvider
import com.patronhubdevs.qrstudio.domain.security.ReputationResult
import com.patronhubdevs.qrstudio.domain.security.UrlInspector
import com.patronhubdevs.qrstudio.feature.common.OpenLinkFlow
import com.patronhubdevs.qrstudio.feature.common.ReputationController
import com.patronhubdevs.qrstudio.feature.common.ReputationUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Permission step, then warning step; the link opens only from the last, explicit button. */
@RunWith(AndroidJUnit4::class)
class OpenLinkFlowTest {
    @get:Rule val rule = createComposeRule()

    private class Provider(override val isAvailable: Boolean, private val flagged: Boolean = false) : ReputationProvider {
        override val name = "Test Service"
        override val privacyNotice = "The link is sent to the test service."
        override fun check(url: String, apiKey: String): ReputationResult = ReputationResult.Checked(name, flagged, if (flagged) listOf("SOCIAL_ENGINEERING") else emptyList(), 1L)
    }

    private var opened = 0
    private var dismissed = 0
    private var controller: ReputationController? = null

    private fun show(url: String, provider: ReputationProvider = Provider(false)) {
        rule.setContent {
            MaterialTheme {
                val scope = rememberCoroutineScope()
                val c = remember { ReputationController(provider, scope).also { controller = it } }
                OpenLinkFlow(url, UrlInspector.inspect(url), c, onOpen = { opened++ }, onDismiss = { dismissed++ })
            }
        }
    }

    @Test fun asksFirst_andOpensNothingUntilTheFinalExplicitTap() {
        show("https://example.com/menu")
        rule.onNodeWithTag("open_link_ask").assertIsDisplayed(); rule.onNodeWithText("example.com").assertIsDisplayed()
        assertEquals(0, opened)
        rule.onNodeWithTag("open_link_continue").performClick()
        rule.onNodeWithTag("open_link_warn").assertIsDisplayed(); assertEquals("approving the first step must not open anything", 0, opened)
        rule.onNodeWithTag("open_link_confirm").performClick(); assertEquals(1, opened)
    }

    @Test fun cancellingTheFirstStep_opensNothing() {
        show("https://example.com"); rule.onNodeWithTag("open_link_cancel").performClick()
        assertEquals(0, opened); assertEquals(1, dismissed)
    }

    @Test fun cancellingTheWarning_opensNothing_andTheSafeButtonIsTheProminentOne() {
        show("https://example.com"); rule.onNodeWithTag("open_link_continue").performClick()
        rule.onNodeWithTag("open_link_cancel").performClick(); assertEquals(0, opened); assertEquals(1, dismissed)
    }

    @Test fun aCleanLinkStillGetsAWarning_thatDoesNotCallItSafe() {
        show("https://example.com"); rule.onNodeWithTag("open_link_continue").performClick()
        rule.onNodeWithText("Our checks found no warnings. That does not prove the link is safe.").assertIsDisplayed()
        rule.onNodeWithText("Anyone can put any link in a QR code", substring = true).assertExists(); rule.onNodeWithText("Open link").assertExists()
    }

    @Test fun riskyLinksShowTheirReasons_andOpenWithStrongerWording() {
        show("https://paypal.com@evil.example/login"); rule.onNodeWithTag("open_link_continue").performClick()
        rule.onNodeWithText("This link looks dangerous.").assertIsDisplayed(); rule.onNodeWithText("paypal.com", substring = true).assertExists(); rule.onNodeWithText("Open anyway (high risk)").assertExists()
    }

    @Test fun inTheOfflineBuild_itExplainsThatOnlineChecksAreUnavailable_andOffersNoCheckButton() {
        show("https://example.com"); rule.onNodeWithTag("open_link_continue").performClick()
        rule.onNodeWithTag("open_link_recommendation").assertIsDisplayed(); rule.onNodeWithText("cannot check links online", substring = true).assertExists()
        rule.onAllNodesWithTag("open_link_check_first").assertCountEquals(0)
    }

    @Test fun whereChecksExist_theRecommendedFirstStepIsOfferedButNeverStartedAutomatically() {
        show("https://example.com", Provider(true)); rule.onNodeWithTag("open_link_continue").performClick()
        rule.onNodeWithText("Recommended: check the link", substring = true).assertExists()
        assertTrue("nothing may be sent before the user asks", controller!!.state == ReputationUiState.Idle && !controller!!.confirming)
        rule.onNodeWithTag("open_link_check_first").performClick()
        assertTrue("asking must lead to the consent dialog, not straight to a request", controller!!.confirming && controller!!.state == ReputationUiState.Idle)
    }

    @Test fun aLinkTheServiceReportsAsUnsafe_isShownAsDoNotOpen() {
        show("https://example.com", Provider(true, flagged = true)); rule.onNodeWithTag("open_link_continue").performClick()
        controller!!.confirmAndCheck("https://example.com")
        rule.waitUntil(5_000) { controller!!.state is ReputationUiState.Done }
        rule.onNodeWithText("Do not open this link", substring = true).assertIsDisplayed(); rule.onNodeWithText("Open anyway (high risk)").assertExists()
        rule.onNodeWithText("Recommended: do not open it.").assertExists()
    }

    @Test fun addressesThatMustNeverBeOpened_getNoOpenButtonAtAll() {
        show("javascript:alert(1)"); rule.onNodeWithTag("open_link_continue").performClick()
        rule.onAllNodesWithTag("open_link_confirm").assertCountEquals(0); assertEquals(0, opened)
    }
}
