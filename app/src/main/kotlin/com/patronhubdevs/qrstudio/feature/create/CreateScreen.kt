@file:OptIn(ExperimentalLayoutApi::class)

package com.patronhubdevs.qrstudio.feature.create

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.patronhubdevs.qrstudio.domain.payload.PayloadType
import com.patronhubdevs.qrstudio.qr.QrStyle
import com.patronhubdevs.qrstudio.ui.components.icon

/** Everything the screen can ask for, so [CreateContent] stays stateless and testable. */
class CreateActions(
    val onType: (PayloadType) -> Unit,
    val onField: (String, String) -> Unit,
    val onStyle: ((QrStyle) -> QrStyle) -> Unit,
    val onPickLogo: () -> Unit,
    val onClearLogo: () -> Unit,
    val onLogoFraction: (Double) -> Unit,
    val onSave: () -> Unit,
    val onExportPng: (Int) -> Unit,
    val onExportSvg: () -> Unit,
    val onShare: () -> Unit,
)

@Composable
fun CreateRoute(vm: CreateViewModel, itemId: String?) {
    val state by vm.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(itemId) { vm.loadItem(itemId) }
    LaunchedEffect(state.message) { state.message?.let { snackbar.showSnackbar(it); vm.consumeMessage() } }
    val logoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> if (uri != null) vm.setLogo(uri.toString()) }
    val actions = remember(vm) {
        CreateActions(
            onType = vm::selectType, onField = vm::setField, onStyle = vm::setStyle,
            onPickLogo = { logoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
            onClearLogo = vm::clearLogo, onLogoFraction = vm::setLogoFraction, onSave = vm::save,
            onExportPng = vm::exportPng, onExportSvg = vm::exportSvg, onShare = vm::share,
        )
    }
    CreateContent(state, snackbar, actions)
}

private val PNG_SIZES = listOf(512, 1024, 2048)

@Composable
fun CreateContent(state: CreateUiState, snackbar: SnackbarHostState, actions: CreateActions, modifier: Modifier = Modifier) {
    var sizeIndex by rememberSaveable { mutableIntStateOf(1) }
    Box(modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize().testTag("create_list"), contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            item {
                Text(if (state.editingItemId != null) "Edit QR code" else "Create a QR code", style = MaterialTheme.typography.headlineSmall)
            }
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.testTag("type_chips")) {
                    items(PayloadType.values().toList()) { t ->
                        FilterChip(selected = t == state.type, onClick = { actions.onType(t) }, label = { Text(t.label) }, leadingIcon = { Icon(t.icon(), contentDescription = null) })
                    }
                }
            }
            item { PayloadForm(state.type, state.fields, state.fieldErrors, actions.onField) }
            item { QrPreviewCard(state.preview, state.rendering) }
            item {
                StyleEditor(state.style, actions.onStyle, actions.onPickLogo, actions.onClearLogo, actions.onLogoFraction)
            }
            item {
                androidx.compose.foundation.layout.Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text("PNG size", style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PNG_SIZES.forEachIndexed { i, px -> FilterChip(selected = i == sizeIndex, onClick = { sizeIndex = i }, label = { Text("$px px") }) }
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = actions.onSave, enabled = state.preview is PreviewState.Ready && !state.busy, modifier = Modifier.testTag("save_library")) {
                            Icon(Icons.Rounded.Save, contentDescription = null); Spacer(Modifier.width(6.dp)); Text(if (state.savedItemId != null) "Saved" else "Save to library")
                        }
                        OutlinedButton(onClick = { actions.onExportPng(PNG_SIZES[sizeIndex]) }, enabled = state.canExport && !state.busy, modifier = Modifier.testTag("export_png")) {
                            Icon(Icons.Rounded.Download, contentDescription = null); Spacer(Modifier.width(6.dp)); Text("Save PNG")
                        }
                        OutlinedButton(onClick = actions.onExportSvg, enabled = state.canExport && !state.busy, modifier = Modifier.testTag("export_svg")) { Text("Save SVG") }
                        OutlinedButton(onClick = actions.onShare, enabled = state.canExport && !state.busy, modifier = Modifier.testTag("share_png")) {
                            Icon(Icons.Rounded.Share, contentDescription = null); Spacer(Modifier.width(6.dp)); Text("Share")
                        }
                    }
                    if (state.preview is PreviewState.Ready && !state.canExport) {
                        Text("Exporting is disabled until the design passes the readability check.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                    Spacer(Modifier.height(72.dp))
                }
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(16.dp))
    }
}
