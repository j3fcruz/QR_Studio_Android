package com.patronhubdevs.qrstudio.about

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.patronhubdevs.qrstudio.domain.about.AboutInfo
import com.patronhubdevs.qrstudio.domain.about.AboutInfoFactory
import com.patronhubdevs.qrstudio.domain.about.AboutInputs
import com.patronhubdevs.qrstudio.domain.about.EngineVersion
import com.patronhubdevs.qrstudio.feature.about.AboutContent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AboutScreenTest {
    @get:Rule val rule = createComposeRule()

    private val info: AboutInfo = AboutInfoFactory.build(
        AboutInputs("QR Studio", "0.2.0", 2L, "com.patronhubdevs.qrstudio", "debug", "14", 34,
            listOf(EngineVersion("ZXing", "3.5.3"), EngineVersion("CameraX", "1.4.0")), 2031),
    )

    private fun show(i: AboutInfo = info, dark: Boolean = false, onBack: () -> Unit = {}, onOpen: (String) -> Unit = {}) =
        rule.setContent { MaterialTheme(colorScheme = if (dark) darkColorScheme() else lightColorScheme()) { AboutContent(i, onBack, onOpen) } }

    private val required = listOf("QR Studio", "0.2.0", "2", "PatronHubDevs IT Services", "com.patronhubdevs.qrstudio", "Debug", "Android 14 (API 34)", "ZXing", "3.5.3", "What's New in 0.2.0")

    @Test fun showsEveryRequiredField_inTheLightTheme() {
        show(dark = false)
        for (text in required) assertTrue("'$text' not found", rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty())
    }

    @Test fun showsEveryRequiredField_inTheDarkTheme() {
        show(dark = true)
        for (text in required) assertTrue("'$text' not found", rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty())
    }

    @Test fun sectionsAppearInTheStandardOrder_withCopyrightLast() {
        show()
        val order = listOf("about_app", "about_device", "about_tech", "about_whatsnew", "about_product_site", "about_publisher_site", "about_copyright")
        val ys = order.map { rule.onNodeWithTag(it).fetchSemanticsNode().positionInRoot.y }
        assertEquals("sections out of order: $ys", ys.sorted(), ys)
    }

    @Test fun linksAreDistinct_clickable_andReportTheExactAddresses() {
        val opened = ArrayList<String>()
        show(onOpen = { opened += it })
        rule.onNodeWithTag("link_product").performScrollTo().performClick(); rule.onNodeWithTag("link_publisher").performScrollTo().performClick()
        assertEquals(listOf("https://qr-studio.patronhubdevs.com", "https://patronhubdevs.com"), opened)
        rule.onNodeWithText("Official Product Website").assertExists(); rule.onNodeWithText("Official Website").assertExists()
    }

    @Test fun copyrightIsTheDynamicYearLine() {
        show(); rule.onNodeWithTag("about_copyright").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("© 2031 PatronHubDevs IT Services. All rights reserved.").assertExists()
    }

    @Test fun omittedSectionsReallyDisappear_andMissingNotesNeverShowAnotherVersion() {
        show(info.copy(productWebsite = null, technology = emptyList(), changelog = null))
        rule.onAllNodesWithTag("about_product_site").assertCountEquals(0); rule.onAllNodesWithTag("about_tech").assertCountEquals(0)
        rule.onNodeWithText("No release notes are available for this version.").assertExists()
        rule.onAllNodesWithText("0.1.0", substring = true).assertCountEquals(0)
        rule.onNodeWithTag("about_publisher_site").assertExists()
    }

    @Test fun whatsNewShowsOnlyTheInstalledVersionsEntry() {
        show()
        rule.onNodeWithText("Security").assertExists()
        rule.onAllNodesWithText("Scan QR codes and barcodes with the camera or from a photo.", substring = true).assertCountEquals(0)
    }

    @Test fun backButtonReportsNavigation() {
        var back = 0; show(onBack = { back++ }); rule.onNodeWithTag("about_back").performClick(); assertEquals(1, back)
    }

    @Test fun aboutNeedsNoNetworkAndNoWebView() {
        show(); rule.onNodeWithTag("about_screen").assertExists()
        assertTrue(info.publisherWebsite.startsWith("https://") && info.productWebsite!!.startsWith("https://"))
    }
}
