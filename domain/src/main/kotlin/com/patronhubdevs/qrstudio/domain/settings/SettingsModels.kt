package com.patronhubdevs.qrstudio.domain.settings

import com.patronhubdevs.qrstudio.domain.payload.ErrorCorrectionLevel
import com.patronhubdevs.qrstudio.domain.scan.ScanMode
import kotlinx.coroutines.flow.Flow

enum class ThemeMode { SYSTEM, LIGHT, DARK }

data class AppSettings(
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = true,
    /** Record every scan in the library automatically. Off = scans are kept only if the user taps Save. */
    val autoSaveScans: Boolean = true,
    val vibrateOnScan: Boolean = true,
    val defaultScanMode: ScanMode = ScanMode.SINGLE,
    val defaultErrorCorrection: ErrorCorrectionLevel = ErrorCorrectionLevel.M,
    /** Only used by the `online` build flavor's optional reputation check. */
    val reputationApiKey: String = "",
)

interface SettingsRepository {
    val settings: Flow<AppSettings>
    suspend fun update(transform: (AppSettings) -> AppSettings)
}
