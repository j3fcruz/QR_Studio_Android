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
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.patronhubdevs.qrstudio.BuildConfig
import com.patronhubdevs.qrstudio.domain.crypto.BackupCrypto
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
    /** Called with the chosen password, or null when the user explicitly chose an UNENCRYPTED export. */
    val onPrepareExport: (CharArray?) -> Unit,
    val onRestore: () -> Unit,
    val onClearHistory: (Boolean) -> Unit,
    val onRestoreMode: (RestoreMode, CharArray?) -> Unit,
    val onCancelRestore: () -> Unit,
    val onOpenAbout: () -> Unit = {},
)

@Composable
fun SettingsRoute(vm: SettingsViewModel, onlineAvailable: Boolean, onOpenAbout: () -> Unit = {}) {
    val state by vm.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(state.message) { state.message?.let { snackbar.showSnackbar(it); vm.consumeMessage() } }
    // Storage Access Framework: the user picks the file, so no storage permission is needed.
    val exportJsonLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri -> if (uri != null) vm.exportBackup(uri.toString()) else vm.cancelExport() }
    val exportEncryptedLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri -> if (uri != null) vm.exportBackup(uri.toString()) else vm.cancelExport() }
    val restoreLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) vm.chooseRestoreFile(uri.toString()) }
    val actions = remember(vm) {
        SettingsActions(
            vm::setTheme, vm::setDynamicColor, vm::setAutoSaveScans, vm::setVibrate, vm::setDefaultScanMode, vm::setDefaultErrorCorrection,
            onPrepareExport = { password ->
                vm.prepareExport(password)
                val now = System.currentTimeMillis()
                if (password != null) exportEncryptedLauncher.launch(FileNames.withTimestamp("qrstudio-backup", now, "qsbak"))
                else exportJsonLauncher.launch(FileNames.withTimestamp("qrstudio-backup", now, "json"))
            },
            onRestore = { restoreLauncher.launch(arrayOf("application/json", "text/plain", "application/octet-stream", "*/*")) },
            onClearHistory = vm::clearScanHistory, onRestoreMode = { mode, pw -> vm.restore(mode, pw) }, onCancelRestore = vm::cancelRestore,
            onOpenAbout = onOpenAbout,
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
    var exportDialog by remember { mutableStateOf(false) }
    var restorePassword by remember { mutableStateOf("") }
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
            SwitchRow("Save ordinary scans to library", "Ordinary scans are recorded on this device. Sensitive ones (Wi-Fi passwords, one-time-password codes, payment requests, links with tokens) are never saved unless you tap Save securely, and are then stored encrypted.", s.autoSaveScans, actions.onAutoSave, "autosave")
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
            if (onlineAvailable) Text("Online link checks, their keys and the threat list are configured in the Shield tab, under Security settings.", style = MaterialTheme.typography.bodySmall)
        }

        SectionCard {
            Text("Data", style = MaterialTheme.typography.titleMedium)
            Text("Encrypted backups (recommended) use a password you choose (AES-256-GCM): without it nobody can open the file, including us. An unencrypted backup is NOT protected and leaves sensitive items out.", style = MaterialTheme.typography.bodySmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { exportDialog = true }, enabled = !state.busy, modifier = Modifier.testTag("backup_export")) { Text("Export backup") }
                OutlinedButton(onClick = actions.onRestore, enabled = !state.busy, modifier = Modifier.testTag("backup_restore")) { Text("Restore backup") }
                OutlinedButton(onClick = { confirmClear = true }, enabled = !state.busy, modifier = Modifier.testTag("clear_history")) { Text("Clear scan history") }
            }
        }

        SectionCard {
            Text("About", style = MaterialTheme.typography.titleMedium)
            Text("PatronHubDevs QR Studio ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.bodyMedium)
            OutlinedButton(onClick = actions.onOpenAbout, modifier = Modifier.testTag("open_about")) { Text("About QR Studio") }
            TextButton(onClick = { licenses = true }) { Text("Open-source licences") }
        }
    }

    if (state.pendingRestore != null) {
        AlertDialog(
            onDismissRequest = { restorePassword = ""; actions.onCancelRestore() }, title = { Text("Restore backup") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Merge adds items that are not already here and never overwrites existing ones. Replace deletes everything currently in your library first. The file is checked completely before anything changes.")
                    if (state.pendingRestoreEncrypted) {
                        Text("This backup is password-protected.")
                        OutlinedTextField(
                            value = restorePassword, onValueChange = { restorePassword = it }, label = { Text("Backup password") }, singleLine = true,
                            visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                            modifier = Modifier.fillMaxWidth().testTag("restore_password"),
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { val pw = restorePassword.takeIf { state.pendingRestoreEncrypted }?.toCharArray(); restorePassword = ""; actions.onRestoreMode(RestoreMode.MERGE, pw) },
                    enabled = !state.pendingRestoreEncrypted || restorePassword.isNotEmpty(), modifier = Modifier.testTag("restore_merge"),
                ) { Text("Merge") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { confirmReplace = true }, enabled = !state.pendingRestoreEncrypted || restorePassword.isNotEmpty()) { Text("Replace…") }
                    TextButton(onClick = { restorePassword = ""; actions.onCancelRestore() }) { Text("Cancel") }
                }
            },
        )
    }
    if (confirmReplace) {
        AlertDialog(
            onDismissRequest = { confirmReplace = false }, title = { Text("Replace your whole library?") }, text = { Text("Everything currently stored is deleted and replaced by the backup. This cannot be undone.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmReplace = false
                    val pw = restorePassword.takeIf { state.pendingRestoreEncrypted }?.toCharArray(); restorePassword = ""
                    actions.onRestoreMode(RestoreMode.REPLACE, pw)
                }) { Text("Replace") }
            },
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
    if (exportDialog) ExportBackupDialog(
        onEncrypted = { pw -> exportDialog = false; actions.onPrepareExport(pw) },
        onUnencrypted = { exportDialog = false; actions.onPrepareExport(null) },
        onDismiss = { exportDialog = false },
    )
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

@Composable
private fun ExportBackupDialog(onEncrypted: (CharArray) -> Unit, onUnencrypted: () -> Unit, onDismiss: () -> Unit) {
    var pw by remember { mutableStateOf("") }
    var pw2 by remember { mutableStateOf("") }
    val problem = if (pw.isEmpty()) null else BackupCrypto.passwordProblem(pw.toCharArray())
    val mismatch = pw2.isNotEmpty() && pw != pw2
    AlertDialog(
        onDismissRequest = onDismiss, title = { Text("Export backup") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Protect the backup with a password (AES-256-GCM, key derived with PBKDF2-SHA256). If you forget it, nobody can recover the file.")
                OutlinedTextField(
                    pw, { pw = it }, label = { Text("Password (at least ${BackupCrypto.MIN_PASSWORD_LENGTH} characters)") }, singleLine = true, isError = problem != null,
                    supportingText = problem?.let { { Text(it) } }, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth().testTag("export_password"),
                )
                OutlinedTextField(
                    pw2, { pw2 = it }, label = { Text("Repeat password") }, singleLine = true, isError = mismatch,
                    supportingText = if (mismatch) ({ Text("The passwords do not match.") }) else null, visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = Modifier.fillMaxWidth().testTag("export_password_repeat"),
                )
                Text("Without a password the file is NOT protected and sensitive items are left out.", style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            TextButton(onClick = { onEncrypted(pw.toCharArray()) }, enabled = pw.isNotEmpty() && problem == null && pw == pw2, modifier = Modifier.testTag("export_encrypted")) { Text("Export encrypted") }
        },
        dismissButton = {
            Row {
                TextButton(onClick = onUnencrypted, modifier = Modifier.testTag("export_unencrypted")) { Text("Export WITHOUT encryption") }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
}
