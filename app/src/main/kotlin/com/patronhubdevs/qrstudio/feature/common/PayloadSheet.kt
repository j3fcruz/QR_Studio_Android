@file:OptIn(ExperimentalLayoutApi::class)

package com.patronhubdevs.qrstudio.feature.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
    sensitive: Boolean = false,
    sensitiveNote: String? = null,
    extraActions: @Composable () -> Unit = {},
) {
    val context = LocalContext.current
    val inspection = remember(payload) { (payload as? QrPayload.Url)?.let { UrlInspector.inspect(it.url) } }
    val action = remember(payload, inspection) { PayloadActions.primaryFor(payload, inspection) }
    var openFlow by remember { mutableStateOf(false) }
    val bridge = LocalShieldBridge.current
    val shieldAssessment = remember(payload, bridge) { if (payload is QrPayload.Url) bridge?.quickAssess?.invoke(payload.url) else null }
    val gate = LinkOpenPolicy.gate(shieldAssessment, bridge?.allowOverrideDangerous == true)
    LaunchedEffect(raw) { reputation.reset() }

    Column(modifier.padding(horizontal = 20.dp).padding(bottom = 24.dp).verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(payload.type.icon(), contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(8.dp))
            Text("${payload.type.label} · $formatLabel", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        }
        if (sensitiveNote != null) {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer), modifier = Modifier.fillMaxWidth().testTag("sensitive_note")) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Lock, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(sensitiveNote, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        PayloadDetails(payload, raw, sensitive = sensitive)
        if (inspection != null) {
            UrlSecurityCard(
                inspection,
                reputationState = reputation.state,
                reputationProvider = reputation.providerName.takeIf { reputation.available },
                onCheckReputation = if (reputation.available && inspection.canOpenInBrowser) reputation::requestCheck else null,
            )
        }
        if (payload is QrPayload.Url && bridge != null && shieldAssessment != null) ShieldSummary(shieldAssessment, gate, onInspect = { bridge.inspect(payload.url) })
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { Clipboard.copy(context, "QR content", raw, sensitive = sensitive) }, modifier = Modifier.testTag("action_copy")) {
                Icon(Icons.Rounded.ContentCopy, contentDescription = null); Spacer(Modifier.width(6.dp)); Text("Copy")
            }
            OutlinedButton(onClick = { Clipboard.shareText(context, raw) }, modifier = Modifier.testTag("action_share")) {
                Icon(Icons.Rounded.Share, contentDescription = null); Spacer(Modifier.width(6.dp)); Text("Share")
            }
            if (payload is QrPayload.Wifi && payload.security != WifiSecurity.NONE) {
                OutlinedButton(onClick = { Clipboard.copy(context, "Wi-Fi password", payload.password, sensitive = true) }) { Text("Copy password") }
            }
            if (action != null && (action.kind != ActionKind.OPEN_LINK || gate == LinkGate.OPEN_WITH_PERMISSION || gate == LinkGate.OVERRIDABLE_BLOCK)) {
                FilledTonalButton(onClick = {
                    // Links always ask first; other actions only open another app with prefilled data.
                    if (LinkOpenPolicy.requiresPermission(action.kind)) openFlow = true
                    else IntentFactory.create(action.kind, payload)?.let { IntentFactory.launch(context, it) }
                }, modifier = Modifier.testTag("action_primary")) {
                    Icon(Icons.Rounded.OpenInNew, contentDescription = null); Spacer(Modifier.width(6.dp)); Text(action.label)
                }
            }
            extraActions()
        }
    }

    if (openFlow && action != null && inspection != null && payload is QrPayload.Url) {
        OpenLinkFlow(
            url = payload.url, inspection = inspection, reputation = reputation,
            onOpen = { openFlow = false; reputation.reset(); IntentFactory.create(action.kind, payload)?.let { IntentFactory.launch(context, it) } },
            onDismiss = { openFlow = false; reputation.reset() }, assessment = shieldAssessment,
        )
    }
    if (reputation.confirming && payload is QrPayload.Url) {
        ReputationConfirmDialog(reputation.providerName, reputation.privacyNotice, onConfirm = { reputation.confirmAndCheck(payload.url) }, onDismiss = reputation::cancel)
    }
}
