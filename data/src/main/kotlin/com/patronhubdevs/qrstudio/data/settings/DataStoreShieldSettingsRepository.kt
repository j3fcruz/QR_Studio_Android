package com.patronhubdevs.qrstudio.data.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import com.patronhubdevs.qrstudio.domain.crypto.ContentProtector
import com.patronhubdevs.qrstudio.domain.shield.CredentialCodec
import com.patronhubdevs.qrstudio.domain.shield.ShieldSettings
import com.patronhubdevs.qrstudio.domain.shield.ShieldSettingsRepository
import com.patronhubdevs.qrstudio.domain.shield.WebRiskMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

/**
 * QR Shield settings in their own DataStore file. The three credentials are stored ONLY as Keystore-encrypted tokens ([CredentialCodec]); if encryption
 * is unavailable, saving a credential throws IllegalStateException and nothing is written (no plaintext fallback). Other values are not secrets.
 */
class DataStoreShieldSettingsRepository(private val store: DataStore<Preferences>, private val protector: ContentProtector) : ShieldSettingsRepository {
    private object K {
        val ONLINE = booleanPreferencesKey("online_checks_enabled"); val CONSENT = booleanPreferencesKey("disclosure_acknowledged"); val AUTO = booleanPreferencesKey("auto_check")
        val MODE = stringPreferencesKey("webrisk_mode"); val PROXY_URL = stringPreferencesKey("proxy_url")
        val PROXY_TOKEN = stringPreferencesKey("proxy_token_enc"); val WR_KEY = stringPreferencesKey("webrisk_key_enc"); val PT_KEY = stringPreferencesKey("phishtank_key_enc")
        val FEED = booleanPreferencesKey("phishtank_feed_enabled"); val CLASSIFIER = booleanPreferencesKey("classifier_enabled"); val OVERRIDE = booleanPreferencesKey("allow_override_dangerous")
        val BLOCK_PORN = booleanPreferencesKey("block_pornography"); val BLOCK_GAMBLING = booleanPreferencesKey("block_gambling")
        val BLOCK_ADS = booleanPreferencesKey("block_advertising"); val BLOCK_TRACKING = booleanPreferencesKey("block_tracking")
    }

    override val settings: Flow<ShieldSettings> = store.data.catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }.map { it.toSettings() }

    override suspend fun update(transform: (ShieldSettings) -> ShieldSettings) {
        store.edit { p ->
            val n = transform(p.toSettings())
            p[K.ONLINE] = n.onlineChecksEnabled; p[K.CONSENT] = n.disclosureAcknowledged; p[K.AUTO] = n.autoCheckAfterScan; p[K.MODE] = n.webRiskMode.name; p[K.PROXY_URL] = n.proxyUrl
            p[K.PROXY_TOKEN] = CredentialCodec.encode(n.proxyToken, "proxyToken", protector)
            p[K.WR_KEY] = CredentialCodec.encode(n.webRiskApiKey, "webRiskApiKey", protector)
            p[K.PT_KEY] = CredentialCodec.encode(n.phishTankAppKey, "phishTankAppKey", protector)
            p[K.FEED] = n.phishTankFeedEnabled; p[K.CLASSIFIER] = n.classifierEnabled; p[K.OVERRIDE] = n.allowOverrideDangerous
            p[K.BLOCK_PORN] = n.blockPornography; p[K.BLOCK_GAMBLING] = n.blockGambling; p[K.BLOCK_ADS] = n.blockAdvertising; p[K.BLOCK_TRACKING] = n.blockTracking
        }
    }

    private fun Preferences.toSettings(): ShieldSettings {
        val d = ShieldSettings()
        return ShieldSettings(
            onlineChecksEnabled = this[K.ONLINE] ?: d.onlineChecksEnabled, disclosureAcknowledged = this[K.CONSENT] ?: d.disclosureAcknowledged, autoCheckAfterScan = this[K.AUTO] ?: d.autoCheckAfterScan,
            webRiskMode = WebRiskMode.values().firstOrNull { it.name == this[K.MODE] } ?: d.webRiskMode, proxyUrl = this[K.PROXY_URL] ?: d.proxyUrl,
            proxyToken = CredentialCodec.decode(this[K.PROXY_TOKEN], "proxyToken", protector), webRiskApiKey = CredentialCodec.decode(this[K.WR_KEY], "webRiskApiKey", protector),
            phishTankFeedEnabled = this[K.FEED] ?: d.phishTankFeedEnabled, phishTankAppKey = CredentialCodec.decode(this[K.PT_KEY], "phishTankAppKey", protector),
            classifierEnabled = this[K.CLASSIFIER] ?: d.classifierEnabled, allowOverrideDangerous = this[K.OVERRIDE] ?: d.allowOverrideDangerous,
            blockPornography = this[K.BLOCK_PORN] ?: d.blockPornography, blockGambling = this[K.BLOCK_GAMBLING] ?: d.blockGambling,
            blockAdvertising = this[K.BLOCK_ADS] ?: d.blockAdvertising, blockTracking = this[K.BLOCK_TRACKING] ?: d.blockTracking,
        )
    }
}
