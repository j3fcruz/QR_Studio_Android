package com.patronhubdevs.qrstudio.feature.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Dangerous
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.patronhubdevs.qrstudio.domain.security.ReputationResult
import com.patronhubdevs.qrstudio.domain.security.RiskLevel
import com.patronhubdevs.qrstudio.domain.security.Severity
import com.patronhubdevs.qrstudio.domain.security.UrlInspection
import java.text.DateFormat
import java.util.Date

internal fun riskTitle(r: RiskLevel) = when (r) {
    RiskLevel.NO_HEURISTIC_FLAGS -> "No heuristic warnings"
    RiskLevel.CAUTION -> "Caution"
    RiskLevel.HIGH_RISK -> "High risk"
}

/**
 * Presents the URL inspector's findings. Wording is deliberate: "No heuristic warnings" is never "Safe", and the
 * disclaimer is always visible so heuristics cannot be mistaken for verified threat intelligence.
 */
@Composable
fun UrlSecurityCard(
    inspection: UrlInspection,
    modifier: Modifier = Modifier,
    reputationState: ReputationUiState = ReputationUiState.Idle,
    reputationProvider: String? = null,
    onCheckReputation: (() -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    val (container, icon) = when (inspection.risk) {
        RiskLevel.NO_HEURISTIC_FLAGS -> scheme.secondaryContainer to Icons.Rounded.CheckCircle
        RiskLevel.CAUTION -> scheme.tertiaryContainer to Icons.Rounded.Warning
        RiskLevel.HIGH_RISK -> scheme.errorContainer to Icons.Rounded.Dangerous
    }
    Card(modifier.fillMaxWidth().testTag("url_security_card"), colors = CardDefaults.cardColors(containerColor = container)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Heuristic check: ${riskTitle(inspection.risk)}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            }
            if (inspection.asciiHost.isNotEmpty()) {
                Text("Destination host: ${inspection.displayHost}", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                if (inspection.displayHost != inspection.asciiHost) Text("Actual network name: ${inspection.asciiHost}", style = MaterialTheme.typography.bodySmall)
            }
            inspection.findings.forEach { f ->
                val (fIcon, label) = severityVisual(f.severity)
                Row(Modifier.semantics { contentDescription = "$label: ${f.message}" }, verticalAlignment = Alignment.Top) {
                    Icon(fIcon, contentDescription = null, modifier = Modifier.size(18.dp).padding(top = 2.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(f.message, style = MaterialTheme.typography.bodySmall)
                }
            }
            Text(UrlInspection.DISCLAIMER, style = MaterialTheme.typography.labelSmall, modifier = Modifier.testTag("heuristic_disclaimer"))
            if (onCheckReputation != null) ReputationSection(reputationState, reputationProvider.orEmpty(), onCheckReputation)
        }
    }
}

private fun severityVisual(s: Severity): Pair<ImageVector, String> = when (s) {
    Severity.INFO -> Icons.Rounded.Info to "Note"
    Severity.WARNING -> Icons.Rounded.Warning to "Warning"
    Severity.DANGER -> Icons.Rounded.Dangerous to "Danger"
}

@Composable
private fun ReputationSection(state: ReputationUiState, providerName: String, onCheck: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Third-party reputation (separate from the heuristics above)", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
        when (state) {
            ReputationUiState.Idle -> OutlinedButton(onClick = onCheck, modifier = Modifier.testTag("reputation_check")) { Text("Check with $providerName (sends this link)") }
            ReputationUiState.Checking -> Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp); Spacer(Modifier.width(8.dp)); Text("Checking with $providerName…")
            }
            is ReputationUiState.Done -> Text(describe(state.result), style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("reputation_result"), color = reputationColor(state.result))
        }
    }
}

@Composable
private fun reputationColor(r: ReputationResult): Color = if (r is ReputationResult.Checked && r.flagged) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface

internal fun describe(r: ReputationResult): String = when (r) {
    is ReputationResult.Checked -> {
        val time = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(r.checkedAtEpochMs))
        if (r.flagged) "${r.provider} reports this link as unsafe (${r.threatTypes.joinToString().lowercase().replace('_', ' ')}), checked at $time. Do not open it."
        else "${r.provider} has no unsafe listing for this exact link (checked at $time). That is not a guarantee: new threats take time to be listed."
    }
    is ReputationResult.Unavailable -> r.reason
    is ReputationResult.Failed -> "The check failed: ${r.message}"
}
