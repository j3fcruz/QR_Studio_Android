package com.patronhubdevs.qrstudio.domain

import com.patronhubdevs.qrstudio.domain.about.AboutInfoFactory
import com.patronhubdevs.qrstudio.domain.about.AboutInputs
import com.patronhubdevs.qrstudio.domain.about.Changelog
import com.patronhubdevs.qrstudio.domain.about.EngineVersion
import com.patronhubdevs.qrstudio.domain.about.ProductIdentity
import com.patronhubdevs.qrstudio.domain.about.PublisherIdentity
import com.patronhubdevs.qrstudio.domain.about.SafeLinks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AboutTest {
    private fun inputs(version: String = "0.2.0", engines: List<EngineVersion> = listOf(EngineVersion("ZXing", "3.5.3"))) =
        AboutInputs("QR Studio", version, 2L, "com.patronhubdevs.qrstudio", "debug", "14", 34, engines, 2031)

    @Test fun officialIdentityIsExactlyAsMandated() {
        assertEquals("PatronHubDevs IT Services", PublisherIdentity.NAME); assertEquals("https://patronhubdevs.com", PublisherIdentity.WEBSITE)
        assertEquals("Official Website", PublisherIdentity.WEBSITE_LABEL); assertEquals("Official Product Website", ProductIdentity.WEBSITE_LABEL)
        assertEquals("https://qr-studio.patronhubdevs.com", ProductIdentity.WEBSITE)
    }

    @Test fun bothOfficialAddressesAreSafe_httpsOnly() {
        assertTrue(SafeLinks.isSafeHttps(PublisherIdentity.WEBSITE)); assertTrue(SafeLinks.isSafeHttps(ProductIdentity.WEBSITE, ProductIdentity.HOST))
        assertTrue(PublisherIdentity.WEBSITE.startsWith("https://")); assertTrue(ProductIdentity.WEBSITE.startsWith("https://"))
    }

    @Test fun theProductSiteBelongsToThisProductOnly() {
        assertFalse("another product's site must be refused", SafeLinks.isSafeHttps("https://secure-contact.patronhubdevs.com", ProductIdentity.HOST))
        assertFalse(SafeLinks.isSafeHttps("https://my-weather.patronhubdevs.com", ProductIdentity.HOST))
        assertFalse(SafeLinks.isSafeHttps("https://patronhubdevs.com", ProductIdentity.HOST))
    }

    @Test fun unsafeAddressesAreRefused() {
        for (bad in listOf(
            "http://patronhubdevs.com", "ftp://patronhubdevs.com", "javascript:alert(1)", "https://patronhubdevs.com.evil.example", "https://evilpatronhubdevs.com",
            "https://patronhubdevs.com@evil.example", "https://evil.example@patronhubdevs.com", "https://user:pw@patronhubdevs.com", "https://patronhubdevs.com:8443",
            "https://patronhubdevs.com:443", "https://pаtronhubdevs.com", "https://patronhubdevs.com\\@evil.example", "https://patronhubdevs.com/a b", "https://", "patronhubdevs.com",
            "HTTP://patronhubdevs.com", "https://.patronhubdevs.com", "https://a..patronhubdevs.com", "https://-x.patronhubdevs.com", "", "https://patronhubdevs.org",
        )) assertFalse("'$bad' must be refused", SafeLinks.isSafeHttps(bad))
        assertTrue(SafeLinks.isSafeHttps("https://PATRONHUBDEVS.com")); assertTrue(SafeLinks.isSafeHttps("https://qr-studio.patronhubdevs.com/privacy"))
    }

    @Test fun fieldsComeFromTheInputs_notFromConstants() {
        val a = AboutInfoFactory.build(inputs())
        assertEquals("QR Studio", a.appName); assertEquals("0.2.0", a.versionName); assertEquals(2L, a.buildNumber); assertEquals("com.patronhubdevs.qrstudio", a.packageName)
        assertEquals("Debug", a.buildType); assertEquals("Android 14 (API 34)", a.androidVersion); assertEquals("PatronHubDevs IT Services", a.publisher)
        val b = AboutInfoFactory.build(inputs().copy(versionName = "9.9.9", versionCode = 77, packageName = "x.y", buildType = "RELEASE", androidRelease = "11", sdkInt = 30))
        assertEquals("9.9.9", b.versionName); assertEquals(77L, b.buildNumber); assertEquals("x.y", b.packageName); assertEquals("Release", b.buildType); assertEquals("Android 11 (API 30)", b.androidVersion)
    }

    @Test fun technologySectionIsOmittedWhenThereIsNothingMeaningful() {
        assertTrue(AboutInfoFactory.build(inputs(engines = emptyList())).technology.isEmpty())
        assertTrue(AboutInfoFactory.build(inputs(engines = listOf(EngineVersion("ZXing", ""), EngineVersion("", "1.0")))).technology.isEmpty())
        assertEquals(listOf(EngineVersion("ZXing", "3.5.3")), AboutInfoFactory.build(inputs()).technology)
        assertFalse("no LibVLC entry unless the app uses LibVLC", AboutInfoFactory.build(inputs()).technology.any { it.name.contains("VLC", true) })
    }

    @Test fun copyrightUsesTheCurrentYearAndThePublisherName() {
        assertEquals("© 2031 PatronHubDevs IT Services. All rights reserved.", AboutInfoFactory.build(inputs()).copyright)
        assertEquals("© 2026 PatronHubDevs IT Services. All rights reserved.", AboutInfoFactory.copyright(2026))
        assertFalse(AboutInfoFactory.copyright(2026).contains("QR Studio"))
    }

    @Test fun changelogIsMatchedToTheInstalledVersionExactly() {
        assertEquals("0.4.1", Changelog.forVersion("0.4.1")!!.version); assertEquals("0.4.0", Changelog.forVersion("0.4.0")!!.version); assertEquals("0.3.0", Changelog.forVersion("0.3.0")!!.version); assertEquals("0.2.0", Changelog.forVersion("0.2.0")!!.version); assertEquals("0.1.0", Changelog.forVersion("0.1.0")!!.version)
        assertEquals("the online edition shows its base version's notes", "0.2.0", Changelog.forVersion("0.2.0-online")!!.version)
        for (unknown in listOf("0.5.0", "1.0.0", "0.2", "0.2.0-beta", "0.2.0-online-online", "", "latest")) assertNull("no fallback for '$unknown'", Changelog.forVersion(unknown))
        assertNull(AboutInfoFactory.build(inputs("0.5.0")).changelog); assertEquals("0.2.0", AboutInfoFactory.build(inputs("0.2.0-online")).changelog!!.version)
    }

    @Test fun changelogNeverMixesVersions() {
        val seen = HashSet<String>()
        for (e in Changelog.entries) {
            assertTrue("duplicate entry ${e.version}", seen.add(e.version)); assertFalse("empty entry ${e.version}", e.isEmpty)
            assertTrue(e.version, Regex("^\\d+\\.\\d+\\.\\d+$").matches(e.version))
            for (line in e.newFeatures + e.improvements + e.bugFixes + e.performance + e.security) assertTrue(line.isNotBlank() && line.length < 300)
        }
        val v4 = Changelog.forVersion("0.4.0")!!
        assertFalse("0.4.0 notes must not describe the 0.4.1 icon", (v4.newFeatures + v4.improvements + v4.security).any { it.contains("icon") })
        val v3 = Changelog.forVersion("0.3.0")!!
        assertFalse("0.3.0 notes must not describe 0.4.0 features", (v3.newFeatures + v3.improvements + v3.security).any { it.contains("QR Shield") || it.contains("encrypted on the device") })
        val v2 = Changelog.forVersion("0.2.0")!!
        assertFalse("0.2.0 notes must not describe 0.3.0 behaviour", (v2.newFeatures + v2.improvements + v2.security).any { it.contains("always asks") })
        val e = Changelog.forVersion("0.1.0")!!
        assertFalse("0.1.0 notes must not describe 0.2.0 features", (e.newFeatures + e.security).any { it.contains("About screen") || it.contains("Keystore") })
    }

    @Test fun productWebsiteIsPresentOnlyAsTheAssignedHttpsAddress() {
        val a = AboutInfoFactory.build(inputs())
        assertEquals("https://qr-studio.patronhubdevs.com", a.productWebsite); assertEquals("https://patronhubdevs.com", a.publisherWebsite)
        assertNotNull(a.productWebsite); assertTrue(a.productWebsite != a.publisherWebsite)
    }
}
