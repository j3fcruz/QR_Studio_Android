package com.patronhubdevs.qrstudio.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.patronhubdevs.qrstudio.data.settings.DataStoreShieldSettingsRepository
import com.patronhubdevs.qrstudio.domain.crypto.AesGcmContentProtector
import com.patronhubdevs.qrstudio.domain.crypto.ContentProtector
import com.patronhubdevs.qrstudio.domain.crypto.SecretKeyProvider
import com.patronhubdevs.qrstudio.domain.crypto.UnavailableContentProtector
import com.patronhubdevs.qrstudio.domain.shield.ShieldSettings
import com.patronhubdevs.qrstudio.domain.shield.WebRiskMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec

/** The credentials must never reach disk in readable form: these tests read the raw DataStore file. */
@RunWith(AndroidJUnit4::class)
class ShieldSettingsStoreTest {
    private val ctx = ApplicationProvider.getApplicationContext<Context>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val file = File(ctx.cacheDir, "shield_test_${System.nanoTime()}.preferences_pb")
    private val store = PreferenceDataStoreFactory.create(scope = scope, produceFile = { file })
    private fun keyOf(seed: Int) = object : SecretKeyProvider { override fun key(): SecretKey = SecretKeySpec(ByteArray(32) { (it + seed).toByte() }, "AES") }
    private fun repo(p: ContentProtector = AesGcmContentProtector(keyOf(1))) = DataStoreShieldSettingsRepository(store, p)
    private fun raw() = String(file.readBytes(), Charsets.ISO_8859_1)

    private val secrets = ShieldSettings(
        onlineChecksEnabled = true, disclosureAcknowledged = true, autoCheckAfterScan = true, webRiskMode = WebRiskMode.PROXY, proxyUrl = "https://proxy.example.com/qr",
        proxyToken = "tok-SECRET-123", webRiskApiKey = "AIzaSECRETKEY-456", phishTankFeedEnabled = true, phishTankAppKey = "PTSECRET789012", classifierEnabled = false, allowOverrideDangerous = true,
    )

    @After fun tearDown() { scope.cancel(); file.delete() }

    @Test fun anEmptyStoreGivesTheMostPrivateDefaults() = runBlocking { assertEquals(ShieldSettings(), repo().settings.first()) }

    @Test fun everythingRoundTrips_butNoCredentialIsReadableOnDisk() = runBlocking {
        val r = repo(); r.update { secrets }
        assertEquals(secrets, r.settings.first())
        val bytes = raw()
        for (secret in listOf("tok-SECRET-123", "AIzaSECRETKEY-456", "PTSECRET789012")) assertFalse("$secret found in the file", bytes.contains(secret))
        assertTrue(bytes.contains("enc1:")); assertTrue("non-secret values stay readable", bytes.contains("https://proxy.example.com/qr"))
    }

    @Test fun changingAnotherSettingKeepsTheCredentials() = runBlocking {
        val r = repo(); r.update { secrets }; r.update { it.copy(classifierEnabled = true) }
        assertEquals(secrets.copy(classifierEnabled = true), r.settings.first()); assertFalse(raw().contains("AIzaSECRETKEY-456"))
    }

    @Test fun withoutEncryption_aCredentialIsNeverSaved_butOtherSettingsStillWork() = runBlocking {
        val r = repo(UnavailableContentProtector)
        assertThrows(IllegalStateException::class.java) { runBlocking { r.update { it.copy(webRiskApiKey = "AIzaSECRETKEY-456") } } }
        assertFalse(raw().contains("AIzaSECRETKEY-456")); assertEquals("", r.settings.first().webRiskApiKey)
        r.update { it.copy(classifierEnabled = false, webRiskMode = WebRiskMode.DIRECT) }
        assertEquals(WebRiskMode.DIRECT, r.settings.first().webRiskMode); assertFalse(r.settings.first().classifierEnabled)
    }

    @Test fun aLostKeyHidesTheCredentialsButKeepsTheRest() = runBlocking {
        repo().update { secrets }
        val other = repo(AesGcmContentProtector(keyOf(2))).settings.first()
        assertEquals("", other.webRiskApiKey); assertEquals("", other.proxyToken); assertEquals("", other.phishTankAppKey); assertEquals("https://proxy.example.com/qr", other.proxyUrl); assertEquals(WebRiskMode.PROXY, other.webRiskMode)
    }

    @Test fun plaintextPlantedInACredentialSlot_isNeverReturned() = runBlocking {
        store.edit { it[stringPreferencesKey("webrisk_key_enc")] = "AIzaPLANTED"; it[stringPreferencesKey("webrisk_mode")] = "BOGUS" }
        val s = repo().settings.first(); assertEquals("", s.webRiskApiKey); assertEquals("an unknown mode falls back to OFF", WebRiskMode.OFF, s.webRiskMode)
    }
}
