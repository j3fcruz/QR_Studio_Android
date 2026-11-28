package com.patronhubdevs.qrstudio.about

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.patronhubdevs.qrstudio.BuildConfig
import com.patronhubdevs.qrstudio.domain.about.AboutInfoFactory
import com.patronhubdevs.qrstudio.domain.about.Changelog
import com.patronhubdevs.qrstudio.feature.about.aboutInputs
import com.patronhubdevs.qrstudio.feature.common.IntentFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Every displayed value must come from the installed app and the running system, not from a typed-in constant. */
@RunWith(AndroidJUnit4::class)
class AboutBuildInfoTest {
    private val ctx = ApplicationProvider.getApplicationContext<Context>()
    private val info get() = AboutInfoFactory.build(aboutInputs(ctx))

    @Suppress("DEPRECATION")
    @Test fun valuesMatchTheInstalledPackageAndSystem() {
        val pkg = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
        assertEquals(ctx.packageName, info.packageName); assertEquals(pkg.versionName, info.versionName); assertEquals(pkg.longVersionCode, info.buildNumber)
        assertEquals(BuildConfig.VERSION_NAME, info.versionName); assertEquals(BuildConfig.VERSION_CODE.toLong(), info.buildNumber)
        assertTrue(info.androidVersion.contains(Build.VERSION.RELEASE) && info.androidVersion.contains(Build.VERSION.SDK_INT.toString()))
        val debuggable = ctx.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
        assertEquals(if (debuggable) "Debug" else "Release", info.buildType)
        assertEquals("PatronHubDevs IT Services", info.publisher)
    }

    @Test fun theInstalledVersionHasItsOwnReleaseNotes() {
        assertNotNull("add a Changelog entry for ${BuildConfig.VERSION_NAME}", info.changelog)
        assertEquals(BuildConfig.VERSION_NAME.removeSuffix("-online"), info.changelog!!.version)
        assertNotNull(Changelog.forVersion(BuildConfig.VERSION_NAME))
    }

    @Test fun libraryVersionsAreTheOnesGeneratedAtBuildTime() {
        assertEquals(mapOf("ZXing" to BuildConfig.ZXING_VERSION, "ML Kit Barcode Scanning" to BuildConfig.MLKIT_BARCODE_VERSION, "CameraX" to BuildConfig.CAMERAX_VERSION),
            info.technology.associate { it.name to it.version })
        assertTrue(info.technology.all { it.version.matches(Regex("\\d+\\.\\d+.*")) })
    }

    @Test fun productSiteIsThisProductsOwn_andLinksOpenOnlyInTheDefaultBrowser() {
        assertEquals("https://qr-studio.patronhubdevs.com", info.productWebsite); assertEquals("https://patronhubdevs.com", info.publisherWebsite)
        for (url in listOf(info.productWebsite!!, info.publisherWebsite)) {
            val i = IntentFactory.viewHttps(url)!!
            assertEquals(android.content.Intent.ACTION_VIEW, i.action); assertEquals("https", i.data!!.scheme); assertTrue(i.hasCategory(android.content.Intent.CATEGORY_BROWSABLE)); assertNull(i.component)
        }
        for (bad in listOf("http://patronhubdevs.com", "https://evil.example", "javascript:alert(1)", "https://patronhubdevs.com@evil.example")) assertNull(bad, IntentFactory.viewHttps(bad))
    }
}
