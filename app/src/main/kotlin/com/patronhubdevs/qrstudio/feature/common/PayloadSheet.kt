@file:OptIn(ExperimentalLayoutApi::class)

package com.patronhubdevs.qrstudio.feature.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.FilledTonalButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.patronhubdevs.qrstudio.domain.payload.QrPayload
import com.patronhubdevs.qrstudio.domain.payload.WifiSecurity
import com.patronhubdevs.qrstudio.domain.security.UrlInspector
import com.patronhubdevs.qrstudio.ui.components.icon
import com.patronhubdevs.qrstudio.util.Clipboard

/** Shared by the scan-result sheet and the library detail sheet. Nothing here opens a link without an explicit tap. */
@Composable
fun PayloadSheetContent(
    payload: QrPayload,
    raw: String,
    formatLabel: String,
    reputation: ReputationController,
    modifier: Modifier = Modifier,
    extraActions: @Composable () -> Unit = {},
) {
    val context = LocalContext.current
    val inspection = remember(payload) { (payload as? QrPayload.Url)?.let { UrlInspector.inspect(it.url) } }
    val action = remember(payload, inspection) { PayloadActions.primaryFor(payload, inspection) }
    var confirmOpen by remember { mutableStateOf(false) }
    LaunchedEffect(raw) { reputation.reset() }

    Column(modifier.padding(horizontal = 20.dp).padding(bottom = 24.dp).verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(payload.type.icon(), contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(8.dp))
            Text("${payload.type.label} · $formatLabel", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        }
        PayloadDetails(payload, raw)
        if (inspection != null) {
            UrlSecurityCard(
                inspection,
                reputationState = reputation.state,
                reputationProvider = reputation.providerName.takeIf { reputation.available },
                onCheckReputation = if (reputation.available && inspection.canOpenInBrowser) reputation::requestCheck else null,
            )
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { Clipboard.copy(context, "QR content", raw) }, modifier = Modifier.testTag("action_copy")) {
                Icon(Icons.Rounded.ContentCopy, contentDescription = null); Spacer(Modifier.width(6.dp)); Text("Copy")
            }
            OutlinedButton(onClick = { Clipboard.shareText(context, raw) }, modifier = Modifier.testTag("action_share")) {
                Icon(Icons.Rounded.Share, contentDescription = null); Spacer(Modifier.width(6.dp)); Text("Share")
            }
            if (payload is QrPayload.Wifi && payload.security != WifiSecurity.NONE) {
                OutlinedButton(onClick = { Clipboard.copy(context, "Wi-Fi password", payload.password, sensitive = true) }) { Text("Copy password") }
            }
            if (action != null) {
                FilledTonalButton(onClick = {
                    if (PayloadActions.needsConfirmation(inspection)) confirmOpen = true
                    else IntentFactory.create(action.kind, payload)?.let { IntentFactory.launch(context, it) }
                }, modifier = Modifier.testTag("action_primary")) {
                    Icon(Icons.Rounded.OpenInNew, contentDescription = null); Spacer(Modifier.width(6.dp)); Text(action.label)
                }
            }
            extraActions()
        }
    }

    if (confirmOpen && action != null && inspection != null) {
        AlertDialog(
            onDismissRequest = { confirmOpen = false },
            title = { Text("Open this link anyway?") },
            text = { Text("The heuristic check flagged this link (${riskTitle(inspection.risk).lowercase()}). That is a hint, not proof, but review the warnings first. You will leave this app.") },
            confirmButton = {
                TextButton(onClick = { confirmOpen = false; IntentFactory.create(action.kind, payload)?.let { IntentFactory.launch(context, it) } }, modifier = Modifier.testTag("confirm_open")) { Text("Open anyway") }
            },
            dismissButton = { TextButton(onClick = { confirmOpen = false }) { Text("Cancel") } },
        )
    }
    if (reputation.confirming && payload is QrPayload.Url) {
        ReputationConfirmDialog(reputation.providerName, reputation.privacyNotice, onConfirm = { reputation.confirmAndCheck(payload.url) }, onDismiss = reputation::cancel)
    }
}
