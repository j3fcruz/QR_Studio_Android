package com.patronhubdevs.qrstudio

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Inspects the MERGED, installed manifest, so permissions added by any transitive library are caught too. */
@RunWith(AndroidJUnit4::class)
class ManifestPermissionsTest {
    private val ctx = ApplicationProvider.getApplicationContext<Context>()

    @Suppress("DEPRECATION")
    private fun requested(): Set<String> =
        ctx.packageManager.getPackageInfo(ctx.packageName, PackageManager.GET_PERMISSIONS).requestedPermissions?.toSet().orEmpty()

    @Test fun cameraIsRequested_andNothingBroaderThanExpected() {
        val allowed = setOf(Manifest.permission.CAMERA, Manifest.permission.INTERNET, "${ctx.packageName}.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION")
        val unexpected = requested() - allowed
        assertTrue("unexpected permissions: $unexpected", unexpected.isEmpty())
        assertTrue(Manifest.permission.CAMERA in requested())
    }

    @Test fun noStoragePermissions_scopedStorageAndPhotoPickerAreUsedInstead() {
        val storage = requested().filter { it.contains("STORAGE") || it.contains("READ_MEDIA") || it.contains("MANAGE_") }
        assertTrue("storage permissions found: $storage", storage.isEmpty())
    }

    @Test fun offlineFlavor_requestsNoNetworkPermissionAtAll() {
        assumeFalse(BuildConfig.ONLINE_FEATURES)
        val net = requested().filter { it.contains("INTERNET") || it.contains("NETWORK") || it.contains("WIFI") }
        assertTrue("network permissions in the offline build: $net", net.isEmpty())
    }

    @Test fun onlineFlavor_declaresInternet() {
        assumeTrue(BuildConfig.ONLINE_FEATURES)
        assertTrue(Manifest.permission.INTERNET in requested())
    }

    @Test fun backupsAreDisabled_andCleartextTrafficIsOff() {
        val flags = ctx.applicationInfo.flags
        assertFalse(flags and android.content.pm.ApplicationInfo.FLAG_ALLOW_BACKUP != 0)
        assertFalse(flags and android.content.pm.ApplicationInfo.FLAG_USES_CLEARTEXT_TRAFFIC != 0)
    }
}
