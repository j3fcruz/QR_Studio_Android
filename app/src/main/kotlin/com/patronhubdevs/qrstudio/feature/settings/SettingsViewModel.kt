package com.patronhubdevs.qrstudio.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.patronhubdevs.qrstudio.domain.library.BackupFileKind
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
    /** A backup file the user picked; waiting for them to choose merge or replace (and, if encrypted, to enter its password). */
    val pendingRestore: String? = null,
    val pendingRestoreEncrypted: Boolean = false,
)

class SettingsViewModel(
    private val settings: SettingsRepository,
    private val library: LibraryRepository,
    private val backup: BackupService,
) : ViewModel() {
    private data class Local(val busy: Boolean = false, val message: String? = null, val pendingRestore: String? = null, val pendingEncrypted: Boolean = false)

    private val local = MutableStateFlow(Local())
    /** The export password lives only between the password dialog and the file picker result, then is zeroed. */
    private var pendingExportPassword: CharArray? = null

    val state: StateFlow<SettingsUiState> = combine(settings.settings, local) { s, l ->
        SettingsUiState(s, l.busy, l.message, l.pendingRestore, l.pendingEncrypted)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, SettingsUiState())

    fun setTheme(t: ThemeMode) = edit { it.copy(theme = t) }
    fun setDynamicColor(on: Boolean) = edit { it.copy(dynamicColor = on) }
    fun setAutoSaveScans(on: Boolean) = edit { it.copy(autoSaveScans = on) }
    fun setVibrate(on: Boolean) = edit { it.copy(vibrateOnScan = on) }
    fun setDefaultScanMode(m: ScanMode) = edit { it.copy(defaultScanMode = m) }
    fun setDefaultErrorCorrection(l: ErrorCorrectionLevel) = edit { it.copy(defaultErrorCorrection = l) }

    private fun edit(transform: (AppSettings) -> AppSettings) {
        viewModelScope.launch { settings.update(transform) }
    }

    fun consumeMessage() = local.update { it.copy(message = null) }

    /** [password] null = the user explicitly chose an UNENCRYPTED export (sensitive items are then left out). */
    fun prepareExport(password: CharArray?) {
        pendingExportPassword?.fill('\u0000')
        pendingExportPassword = password
    }

    fun cancelExport() = prepareExport(null)

    fun exportBackup(destination: String) {
        val password = pendingExportPassword
        pendingExportPassword = null
        runBusy {
            when (val r = backup.export(destination, password)) {
                is BackupOutcome.Exported ->
                    if (r.encrypted) "Encrypted backup saved (${r.itemCount} items). Keep the password safe: it cannot be recovered."
                    else "UNENCRYPTED backup saved (${r.itemCount} items). It is not protected" +
                        (if (r.excludedSensitive > 0) "; ${r.excludedSensitive} sensitive items were left out." else ".")
                is BackupOutcome.Failed -> r.reason
                else -> "Unexpected result."
            }
        }
    }

    fun chooseRestoreFile(source: String) {
        viewModelScope.launch {
            when (backup.inspect(source)) {
                BackupFileKind.UNREADABLE -> local.update { it.copy(message = "That file is not a QR Studio backup.") }
                BackupFileKind.ENCRYPTED -> local.update { it.copy(pendingRestore = source, pendingEncrypted = true) }
                BackupFileKind.PLAIN -> local.update { it.copy(pendingRestore = source, pendingEncrypted = false) }
            }
        }
    }

    fun cancelRestore() = local.update { it.copy(pendingRestore = null, pendingEncrypted = false) }

    fun restore(mode: RestoreMode, password: CharArray? = null) {
        val source = local.value.pendingRestore ?: return
        if (local.value.busy) { password?.fill('\u0000'); return }
        local.update { it.copy(busy = true) }
        viewModelScope.launch {
            val outcome = try { backup.restore(source, mode, password) } catch (e: CancellationException) { throw e } catch (e: Exception) { BackupOutcome.Failed("That did not work. Please try again.") }
            val retry = outcome is BackupOutcome.WrongPassphrase || outcome is BackupOutcome.PassphraseRequired
            val msg = when (outcome) {
                is BackupOutcome.Restored -> "Restored ${outcome.summary.itemsAdded} items" +
                    (if (outcome.summary.itemsSkipped > 0) ", skipped ${outcome.summary.itemsSkipped} already present" else "") +
                    (if (outcome.summary.foldersAdded > 0) ", added ${outcome.summary.foldersAdded} folders" else "") + "."
                is BackupOutcome.Failed -> outcome.reason
                BackupOutcome.WrongPassphrase -> "Wrong password, or the file was modified. Nothing was changed."
                BackupOutcome.PassphraseRequired -> "This backup is password-protected. Enter its password."
                is BackupOutcome.Exported -> "Unexpected result."
            }
            // On a wrong password the file stays selected so the user can try again; nothing in the library was touched.
            local.update { it.copy(busy = false, message = msg, pendingRestore = if (retry) it.pendingRestore else null, pendingEncrypted = if (retry) it.pendingEncrypted else false) }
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
