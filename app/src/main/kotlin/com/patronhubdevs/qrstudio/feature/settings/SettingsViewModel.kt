package com.patronhubdevs.qrstudio.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.patronhubdevs.qrstudio.domain.library.BackupOutcome
import com.patronhubdevs.qrstudio.domain.library.BackupService
import com.patronhubdevs.qrstudio.domain.library.ItemKind
import com.patronhubdevs.qrstudio.domain.library.LibraryRepository
import com.patronhubdevs.qrstudio.domain.library.RestoreMode
import com.patronhubdevs.qrstudio.domain.payload.ErrorCorrectionLevel
import com.patronhubdevs.qrstudio.domain.scan.ScanMode
import com.patronhubdevs.qrstudio.domain.settings.AppSettings
import com.patronhubdevs.qrstudio.domain.settings.SettingsRepository
import com.patronhubdevs.qrstudio.domain.settings.ThemeMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SettingsUiState(
    val settings: AppSettings = AppSettings(),
    val busy: Boolean = false,
    val message: String? = null,
    /** A backup file the user picked; waiting for them to choose merge or replace. */
    val pendingRestore: String? = null,
)

class SettingsViewModel(
    private val settings: SettingsRepository,
    private val library: LibraryRepository,
    private val backup: BackupService,
) : ViewModel() {
    private data class Local(val busy: Boolean = false, val message: String? = null, val pendingRestore: String? = null)

    private val local = MutableStateFlow(Local())

    val state: StateFlow<SettingsUiState> = combine(settings.settings, local) { s, l ->
        SettingsUiState(s, l.busy, l.message, l.pendingRestore)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, SettingsUiState())

    fun setTheme(t: ThemeMode) = edit { it.copy(theme = t) }
    fun setDynamicColor(on: Boolean) = edit { it.copy(dynamicColor = on) }
    fun setAutoSaveScans(on: Boolean) = edit { it.copy(autoSaveScans = on) }
    fun setVibrate(on: Boolean) = edit { it.copy(vibrateOnScan = on) }
    fun setDefaultScanMode(m: ScanMode) = edit { it.copy(defaultScanMode = m) }
    fun setDefaultErrorCorrection(l: ErrorCorrectionLevel) = edit { it.copy(defaultErrorCorrection = l) }
    fun setApiKey(key: String) = edit { it.copy(reputationApiKey = key.trim().take(200)) }

    private fun edit(transform: (AppSettings) -> AppSettings) {
        viewModelScope.launch { settings.update(transform) }
    }

    fun consumeMessage() = local.update { it.copy(message = null) }

    fun exportBackup(destination: String) = runBusy {
        when (val r = backup.export(destination)) {
            is BackupOutcome.Exported -> "Backup saved (${r.itemCount} items). The file is not encrypted: keep it somewhere private."
            is BackupOutcome.Failed -> r.reason
            is BackupOutcome.Restored -> "Unexpected result."
        }
    }

    fun chooseRestoreFile(source: String) = local.update { it.copy(pendingRestore = source) }
    fun cancelRestore() = local.update { it.copy(pendingRestore = null) }

    fun restore(mode: RestoreMode) {
        val source = local.value.pendingRestore ?: return
        local.update { it.copy(pendingRestore = null) }
        runBusy {
            when (val r = backup.restore(source, mode)) {
                is BackupOutcome.Restored -> "Restored ${r.summary.itemsAdded} items" +
                    (if (r.summary.itemsSkipped > 0) ", skipped ${r.summary.itemsSkipped} already present" else "") +
                    (if (r.summary.foldersAdded > 0) ", added ${r.summary.foldersAdded} folders" else "") + "."
                is BackupOutcome.Failed -> r.reason
                is BackupOutcome.Exported -> "Unexpected result."
            }
        }
    }

    fun clearScanHistory(keepFavorites: Boolean) = runBusy {
        library.clear(ItemKind.SCANNED, keepFavorites)
        if (keepFavorites) "Scan history cleared (favorites kept)." else "Scan history cleared."
    }

    private fun runBusy(block: suspend () -> String) {
        if (local.value.busy) return
        local.update { it.copy(busy = true) }
        viewModelScope.launch {
            val msg = try { block() } catch (e: CancellationException) { throw e } catch (e: Exception) { "That did not work. Please try again." }
            local.update { it.copy(busy = false, message = msg) }
        }
    }
}
