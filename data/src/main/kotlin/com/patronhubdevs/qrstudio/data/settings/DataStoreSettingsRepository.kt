package com.patronhubdevs.qrstudio.data.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import com.patronhubdevs.qrstudio.domain.payload.ErrorCorrectionLevel
import com.patronhubdevs.qrstudio.domain.scan.ScanMode
import com.patronhubdevs.qrstudio.domain.settings.AppSettings
import com.patronhubdevs.qrstudio.domain.settings.SettingsRepository
import com.patronhubdevs.qrstudio.domain.settings.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

class DataStoreSettingsRepository(private val store: DataStore<Preferences>) : SettingsRepository {
    private object Keys {
        val THEME = stringPreferencesKey("theme")
        val DYNAMIC = booleanPreferencesKey("dynamic_color")
        val AUTO_SAVE = booleanPreferencesKey("auto_save_scans")
        val VIBRATE = booleanPreferencesKey("vibrate_on_scan")
        val SCAN_MODE = stringPreferencesKey("default_scan_mode")
        val EC = stringPreferencesKey("default_error_correction")
        val API_KEY = stringPreferencesKey("reputation_api_key")
    }

    override val settings: Flow<AppSettings> = store.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
        .map { it.toSettings() }

    override suspend fun update(transform: (AppSettings) -> AppSettings) {
        store.edit { prefs ->
            val next = transform(prefs.toSettings())
            prefs[Keys.THEME] = next.theme.name
            prefs[Keys.DYNAMIC] = next.dynamicColor
            prefs[Keys.AUTO_SAVE] = next.autoSaveScans
            prefs[Keys.VIBRATE] = next.vibrateOnScan
            prefs[Keys.SCAN_MODE] = next.defaultScanMode.name
            prefs[Keys.EC] = next.defaultErrorCorrection.name
            prefs[Keys.API_KEY] = next.reputationApiKey
        }
    }

    private fun Preferences.toSettings(): AppSettings {
        val d = AppSettings()
        return AppSettings(
            theme = ThemeMode.values().firstOrNull { it.name == this[Keys.THEME] } ?: d.theme,
            dynamicColor = this[Keys.DYNAMIC] ?: d.dynamicColor,
            autoSaveScans = this[Keys.AUTO_SAVE] ?: d.autoSaveScans,
            vibrateOnScan = this[Keys.VIBRATE] ?: d.vibrateOnScan,
            defaultScanMode = ScanMode.values().firstOrNull { it.name == this[Keys.SCAN_MODE] } ?: d.defaultScanMode,
            defaultErrorCorrection = ErrorCorrectionLevel.values().firstOrNull { it.name == this[Keys.EC] } ?: d.defaultErrorCorrection,
            reputationApiKey = this[Keys.API_KEY] ?: d.reputationApiKey,
        )
    }
}
