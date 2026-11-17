@file:OptIn(ExperimentalLayoutApi::class)

package com.patronhubdevs.qrstudio.feature.settings

import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.patronhubdevs.qrstudio.BuildConfig
import com.patronhubdevs.qrstudio.domain.export.FileNames
import com.patronhubdevs.qrstudio.domain.library.RestoreMode
import com.patronhubdevs.qrstudio.domain.payload.ErrorCorrectionLevel
import com.patronhubdevs.qrstudio.domain.scan.ScanMode
import com.patronhubdevs.qrstudio.domain.settings.ThemeMode
import com.patronhubdevs.qrstudio.ui.components.SectionCard

class SettingsActions(
    val onTheme: (ThemeMode) -> Unit,
    val onDynamicColor: (Boolean) -> Unit,
    val onAutoSave: (Boolean) -> Unit,
    val onVibrate: (Boolean) -> Unit,
    val onScanMode: (ScanMode) -> Unit,
    val onErrorCorrection: (ErrorCorrectionLevel) -> Unit,
    val onApiKey: (String) -> Unit,
    val onExport: () -> Unit,
    val onRestore: () -> Unit,
    val onClearHistory: (Boolean) -> Unit,
    val onRestoreMode: (RestoreMode) -> Unit,
    val onCancelRestore: () -> Unit,
)

@Composable
fun SettingsRoute(vm: SettingsViewModel, onlineAvailable: Boolean) {
    val state by vm.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(state.message) { state.message?.let { snackbar.showSnackbar(it); vm.consumeMessage() } }
    // Storage Access Framework: the user picks the file, so no storage permission is needed.
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri -> if (uri != null) vm.exportBackup(uri.toString()) }
    val restoreLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) vm.chooseRestoreFile(uri.toString()) }
    val actions = remember(vm) {
        SettingsActions(
            vm::setTheme, vm::setDynamicColor, vm::setAutoSaveScans, vm::setVibrate, vm::setDefaultScanMode, vm::setDefaultErrorCorrection, vm::setApiKey,
            onExport = { exportLauncher.launch(FileNames.withTimestamp("qrstudio-backup", System.currentTimeMillis(), "json")) },
            onRestore = { restoreLauncher.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) },
            onClearHistory = vm::clearScanHistory, onRestoreMode = vm::restore, onCancelRestore = vm::cancelRestore,
        )
    }
    androidx.compose.foundation.layout.Box {
        SettingsContent(state, onlineAvailable, actions)
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(16.dp))
    }
}

@Composable
fun SettingsContent(state: SettingsUiState, onlineAvailable: Boolean, actions: SettingsActions, modifier: Modifier = Modifier) {
    val s = state.settings
    var licenses by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    var confirmReplace by remember { mutableStateOf(false) }
    Column(modifier.verticalScroll(rememberScrollState()).padding(16.dp).testTag("settings_content"), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text("Settings", style = MaterialTheme.typography.headlineSmall)

        SectionCard {
            Text("Appearance", style = MaterialTheme.typography.titleMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ThemeMode.values().forEach { m -> FilterChip(selected = s.theme == m, onClick = { actions.onTheme(m) }, label = { Text(m.name.lowercase().replaceFirstChar(Char::uppercase)) }) }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) SwitchRow("Use dynamic colours", "Follow your wallpaper colours", s.dynamicColor, actions.onDynamicColor, "dynamic")
        }

        SectionCard {
            Text("Scanning", style = MaterialTheme.typography.titleMedium)
            SwitchRow("Save scans to library", "Every scan is recorded on this device. Turn off to keep scans only when you tap Save.", s.autoSaveScans, actions.onAutoSave, "autosave")
            SwitchRow("Vibrate on scan", null, s.vibrateOnScan, actions.onVibrate, "vibrate")
            Text("Start in", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = s.defaultScanMode == ScanMode.SINGLE, onClick = { actions.onScanMode(ScanMode.SINGLE) }, label = { Text("Single scan") })
                FilterChip(selected = s.defaultScanMode == ScanMode.CONTINUOUS, onClick = { actions.onScanMode(ScanMode.CONTINUOUS) }, label = { Text("Continuous") })
            }
        }

        SectionCard {
            Text("Creating", style = MaterialTheme.typography.titleMedium)
            Text("Default error correction", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ErrorCorrectionLevel.values().forEach { l -> FilterChip(selected = s.defaultErrorCorrection == l, onClick = { actions.onErrorCorrection(l) }, label = { Text("${l.name} · ${l.recoveryPercent}%") }) }
            }
        }

        SectionCard {
            Text("Privacy", style = MaterialTheme.typography.titleMedium)
            Text(
                if (onlineAvailable) "No account, no ads and no analytics of our own. This is the online build, which has network access: it sends a link to a reputation service only when you tap the check button and confirm. Separately, Google's terms say its ML Kit scanning library may contact Google servers and send performance metrics when a network permission is present. The offline build cannot do this."
                else "No account, no ads, no analytics. This build contains no network permission at all, so nothing can leave your device.",
                style = MaterialTheme.typography.bodyMedium,
            )
            if (onlineAvailable) {
                OutlinedTextField(
                    value = s.reputationApiKey, onValueChange = actions.onApiKey, label = { Text("Safe Browsing API key (optional)") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(), supportingText = { Text("Stored in this app's private storage, unencrypted. Only used for checks you start.") },
                    modifier = Modifier.fillMaxWidth().testTag("api_key"),
                )
            }
        }

        SectionCard {
            Text("Data", style = MaterialTheme.typography.titleMedium)
            Text("Backups are plain JSON files containing everything in your library, including scanned content such as Wi-Fi passwords. Keep them private.", style = MaterialTheme.typography.bodySmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = actions.onExport, enabled = !state.busy, modifier = Modifier.testTag("backup_export")) { Text("Export backup") }
                OutlinedButton(onClick = actions.onRestore, enabled = !state.busy, modifier = Modifier.testTag("backup_restore")) { Text("Restore backup") }
                OutlinedButton(onClick = { confirmClear = true }, enabled = !state.busy, modifier = Modifier.testTag("clear_history")) { Text("Clear scan history") }
            }
        }

        SectionCard {
            Text("About", style = MaterialTheme.typography.titleMedium)
            Text("PatronHubDevs QR Studio ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.bodyMedium)
            TextButton(onClick = { licenses = true }) { Text("Open-source licences") }
        }
    }

    if (state.pendingRestore != null) {
        AlertDialog(
            onDismissRequest = actions.onCancelRestore, title = { Text("Restore backup") },
            text = { Text("Merge adds items that are not already here and never overwrites existing ones. Replace deletes everything currently in your library first.") },
            confirmButton = { TextButton(onClick = { actions.onRestoreMode(RestoreMode.MERGE) }, modifier = Modifier.testTag("restore_merge")) { Text("Merge") } },
            dismissButton = {
                Row {
                    TextButton(onClick = { confirmReplace = true }) { Text("Replace…") }
                    TextButton(onClick = actions.onCancelRestore) { Text("Cancel") }
                }
            },
        )
    }
    if (confirmReplace) {
        AlertDialog(
            onDismissRequest = { confirmReplace = false }, title = { Text("Replace your whole library?") }, text = { Text("Everything currently stored is deleted and replaced by the backup. This cannot be undone.") },
            confirmButton = { TextButton(onClick = { confirmReplace = false; actions.onRestoreMode(RestoreMode.REPLACE) }) { Text("Replace") } },
            dismissButton = { TextButton(onClick = { confirmReplace = false }) { Text("Cancel") } },
        )
    }
    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false }, title = { Text("Clear scan history?") }, text = { Text("Codes you created are not affected.") },
            confirmButton = { TextButton(onClick = { confirmClear = false; actions.onClearHistory(true) }) { Text("Keep favorites") } },
            dismissButton = { Row { TextButton(onClick = { confirmClear = false; actions.onClearHistory(false) }) { Text("Delete all") }; TextButton(onClick = { confirmClear = false }) { Text("Cancel") } } },
        )
    }
    if (licenses) {
        AlertDialog(
            onDismissRequest = { licenses = false }, title = { Text("Open-source licences") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    LICENSES.forEach { (name, license) -> Text("$name: $license", style = MaterialTheme.typography.bodySmall) }
                    Text("Full notices are in THIRD_PARTY_NOTICES.md in the source distribution.", style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = { TextButton(onClick = { licenses = false }) { Text("Close") } },
        )
    }
}

private val LICENSES = listOf(
    "ZXing core" to "Apache License 2.0", "AndroidX (Compose, CameraX, Room, DataStore, Navigation, Lifecycle)" to "Apache License 2.0",
    "Kotlin, kotlinx.coroutines, kotlinx.serialization" to "Apache License 2.0", "Google ML Kit Barcode Scanning (bundled model)" to "ML Kit terms of service (see notices)",
)

@Composable
private fun SwitchRow(title: String, subtitle: String?, checked: Boolean, onChange: (Boolean) -> Unit, tag: String) {
    Row(Modifier.fillMaxWidth().toggleable(checked, role = Role.Switch, onValueChange = onChange).padding(vertical = 4.dp).testTag("switch_$tag"), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}
