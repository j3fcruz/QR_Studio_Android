@file:OptIn(ExperimentalMaterial3Api::class)

package com.patronhubdevs.qrstudio.feature.scan

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.FlashOff
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.patronhubdevs.qrstudio.domain.privacy.SensitivityClassifier
import com.patronhubdevs.qrstudio.domain.scan.ScanMode
import com.patronhubdevs.qrstudio.domain.security.ReputationProvider
import com.patronhubdevs.qrstudio.feature.common.PayloadSheetContent
import com.patronhubdevs.qrstudio.feature.common.rememberReputationController
import com.patronhubdevs.qrstudio.ui.components.PermissionState
import com.patronhubdevs.qrstudio.util.findActivity

private fun hasCameraPermission(context: android.content.Context) =
    ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

@Composable
fun ScanRoute(vm: ScanViewModel, reputationProvider: ReputationProvider, onCreateFromItem: (String) -> Unit) {
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val snackbar = remember { SnackbarHostState() }
    val reputation = rememberReputationController(reputationProvider)

    // The CAMERA permission is requested only after the user taps the button below, never on launch.
    var granted by remember { mutableStateOf(hasCameraPermission(context)) }
    var requested by rememberSaveable { mutableStateOf(false) }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> granted = ok; requested = true }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { granted = hasCameraPermission(context) } // the user may change it in system settings
    val activity = context.findActivity()
    val shouldShowRationale = activity != null && ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.CAMERA)
    val permission = resolveCameraPermission(granted, requested, shouldShowRationale)

    val galleryLauncher = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> if (uri != null) vm.scanGallery(uri.toString()) }
    val pickImage = { galleryLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }

    LaunchedEffect(Unit) { vm.events.collect { if (it == ScanEvent.CODE_ACCEPTED) haptics.performHapticFeedback(HapticFeedbackType.LongPress) } }
    LaunchedEffect(state.message) { state.message?.let { snackbar.showSnackbar(it); vm.consumeMessage() } }

    Box(Modifier.fillMaxSize()) {
        if (permission == CameraPermissionState.GRANTED) {
            val animations = remember { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) != 0f }
            CameraScannerView(
                scanningEnabled = state.scanningEnabled, torchOn = state.torch, zoomLinear = state.zoom,
                onCodes = vm::onCodes, onCameraReady = vm::onCameraReady, onError = vm::onCameraError, modifier = Modifier.fillMaxSize(),
            )
            ViewfinderOverlay(active = state.scanningEnabled, animate = animations, modifier = Modifier.fillMaxSize())
            ModeChips(state.mode, vm::setMode, Modifier.align(Alignment.TopCenter).padding(top = 12.dp))
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (state.mode == ScanMode.CONTINUOUS && state.recent.isNotEmpty()) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.testTag("recent_scans")) {
                        items(state.recent) { r ->
                            AssistChip(onClick = { vm.open(r) }, label = { Text(SensitivityClassifier.safeTitle(r.code.raw, r.payload), maxLines = 1) })
                        }
                    }
                }
                if (state.galleryBusy) LinearProgressIndicator(Modifier.fillMaxWidth())
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    FilledTonalIconButton(onClick = pickImage, modifier = Modifier.testTag("gallery_button")) {
                        Icon(Icons.Rounded.PhotoLibrary, contentDescription = "Scan a code from a photo in your gallery")
                    }
                    Slider(
                        value = state.zoom, onValueChange = vm::setZoom, modifier = Modifier.weight(1f).padding(horizontal = 12.dp).testTag("zoom_slider"),
                        enabled = state.scanningEnabled,
                    )
                    if (state.hasFlash) {
                        FilledTonalIconButton(
                            onClick = vm::toggleTorch,
                            modifier = Modifier.testTag("torch_button").semantics { stateDescription = if (state.torch) "On" else "Off" },
                        ) {
                            Icon(if (state.torch) Icons.Rounded.FlashOn else Icons.Rounded.FlashOff, contentDescription = "Flashlight")
                        }
                    }
                }
            }
        } else {
            val canAsk = permission != CameraPermissionState.DENIED_PERMANENTLY
            PermissionState(
                icon = Icons.Rounded.CameraAlt,
                title = if (permission == CameraPermissionState.NEEDS_REQUEST) "Camera access" else "Camera permission is off",
                message = when (permission) {
                    CameraPermissionState.DENIED_PERMANENTLY -> "Camera access was denied, so Android will not ask again. You can allow it in the app settings, or scan a photo from your gallery instead."
                    CameraPermissionState.DENIED_CAN_ASK_AGAIN -> "QR Studio needs the camera only to read codes you point it at. Images are analysed on this device and never stored or sent anywhere."
                    else -> "QR Studio uses the camera only while this screen is open, to read codes on this device. Nothing is recorded or sent anywhere."
                },
                primaryLabel = if (canAsk) "Enable camera" else "Open app settings",
                onPrimary = {
                    if (canAsk) permissionLauncher.launch(Manifest.permission.CAMERA)
                    else context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                },
                secondaryLabel = "Scan from gallery instead",
                onSecondary = pickImage,
            )
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = 96.dp))
    }

    state.result?.let { r ->
        ModalBottomSheet(onDismissRequest = vm::dismissResult, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            PayloadSheetContent(
                payload = r.payload, raw = r.code.raw, formatLabel = r.code.format.label, reputation = reputation,
                modifier = Modifier.testTag("scan_result_sheet"),
                sensitive = r.sensitive,
                sensitiveNote = if (!r.sensitive) null else if (r.itemId == null) "This looks like ${r.sensitivity.describe()}. It has NOT been saved. You can save it encrypted on this device." else "Saved encrypted on this device (Android Keystore). It stays hidden unless you choose to show it.",
                extraActions = {
                    if (r.itemId == null) OutlinedButton(onClick = { vm.save(r) }, modifier = Modifier.testTag("action_save")) { Text(if (r.sensitive) "Save securely" else "Save") }
                    else {
                        OutlinedButton(onClick = {}, enabled = false) { Text(if (r.sensitive) "Saved (encrypted)" else "Saved to library") }
                        OutlinedButton(onClick = { vm.dismissResult(); onCreateFromItem(r.itemId) }) { Text("Create QR from this") }
                    }
                    OutlinedButton(onClick = vm::dismissResult, modifier = Modifier.testTag("action_scan_again")) { Text("Scan again") }
                },
            )
        }
    }
}

@Composable
private fun ModeChips(mode: ScanMode, onMode: (ScanMode) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.testTag("mode_chips"), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(selected = mode == ScanMode.SINGLE, onClick = { onMode(ScanMode.SINGLE) }, label = { Text("Single scan") })
        FilterChip(selected = mode == ScanMode.CONTINUOUS, onClick = { onMode(ScanMode.CONTINUOUS) }, label = { Text("Continuous") })
    }
}
