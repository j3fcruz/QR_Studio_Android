package com.patronhubdevs.qrstudio.feature.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.patronhubdevs.qrstudio.domain.security.ReputationResult
import com.patronhubdevs.qrstudio.domain.security.UrlInspection
import com.patronhubdevs.qrstudio.domain.shield.ThreatAssessment

private enum class OpenStage { ASK, WARN }

/**
 * Two explicit steps before a scanned link is opened; nothing is ever opened without the final tap:
 *  1. ASK:  "Open this link?" with the address. Cancelling, tapping outside or pressing back opens nothing.
 *  2. WARN: the warning and recommendation from [LinkOpenPolicy]. The safer button ("Don't open") is the prominent default and the
 *     button that opens the link is the secondary one, labelled according to the risk.
 * Where online checks exist, the recommended step is to check the link first; that sends the link to a third party, so it is only
 * started by the user and goes through its own consent dialog.
 */
@Composable
fun OpenLinkFlow(url: String, inspection: UrlInspection, reputation: ReputationController, onOpen: () -> Unit, onDismiss: () -> Unit, assessment: ThreatAssessment? = null) {
    var stage by rememberSaveable { mutableStateOf(OpenStage.ASK) }
    when (stage) {
        OpenStage.ASK -> AlertDialog(
            onDismissRequest = onDismiss,
            modifier = Modifier.testTag("open_link_ask"),
            title = { Text("Open this link?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("This code contains a link. Do you want to open it in your browser?")
                    if (inspection.displayHost.isNotEmpty()) Text(inspection.displayHost, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    SelectionContainer { Text(url, style = MaterialTheme.typography.bodySmall) }
                }
            },
            confirmButton = { TextButton(onClick = { stage = OpenStage.WARN }, modifier = Modifier.testTag("open_link_continue")) { Text("Continue") } },
            dismissButton = { TextButton(onClick = onDismiss, modifier = Modifier.testTag("open_link_cancel")) { Text("Don't open") } },
        )
        OpenStage.WARN -> {
            val result = (reputation.state as? ReputationUiState.Done)?.result
            val w = LinkOpenPolicy.warning(inspection, reputation.available, result, assessment)
            AlertDialog(
                onDismissRequest = onDismiss,
                modifier = Modifier.testTag("open_link_warn"),
                title = { Text("Before you open it") },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState()).semantics { liveRegion = LiveRegionMode.Polite }, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(w.headline, style = MaterialTheme.typography.titleSmall, color = if (w.severe) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface, modifier = Modifier.testTag("open_link_headline"))
                        w.reasons.forEach { Text("•  $it", style = MaterialTheme.typography.bodyMedium) }
                        Text(w.generalWarning, style = MaterialTheme.typography.bodyMedium)
                        when (val s = reputation.state) {
                            ReputationUiState.Checking -> Text("Checking the link…", style = MaterialTheme.typography.bodyMedium)
                            is ReputationUiState.Done -> Text(describe(s.result), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("open_link_check_result"))
                            ReputationUiState.Idle -> Unit
                        }
                        Text(w.recommendationText, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, modifier = Modifier.testTag("open_link_recommendation"))
                        if (w.recommendation == LinkRecommendation.CHECK_ONLINE_FIRST && reputation.state == ReputationUiState.Idle) {
                            OutlinedButton(onClick = reputation::requestCheck, modifier = Modifier.fillMaxWidth().padding(top = 4.dp).testTag("open_link_check_first")) {
                                Text("Check the link first (recommended)")
                            }
                        }
                    }
                },
                // The safe choice is the prominent default; opening is the quieter, explicitly labelled option.
                confirmButton = { Button(onClick = onDismiss, modifier = Modifier.testTag("open_link_cancel")) { Text("Don't open") } },
                dismissButton = {
                    if (w.openAllowed) TextButton(onClick = onOpen, modifier = Modifier.testTag("open_link_confirm")) {
                        Text(w.openLabel, color = if (w.severe) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
                    }
                },
            )
        }
    }
}
