package com.patronhubdevs.qrstudio.feature.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Dangerous
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.patronhubdevs.qrstudio.domain.shield.ThreatAssessment
import com.patronhubdevs.qrstudio.domain.shield.Verdict

/** Red = dangerous, amber = suspicious, indigo = blocked category (a content rule, not a threat), green = no known threat, gray = unknown. Every status also has an icon and a text label (never colour alone). */
@Composable
fun verdictColors(v: Verdict): Pair<Color, Color> {
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    return when (v) {
        Verdict.DANGEROUS -> if (dark) Color(0xFF5C1A17) to Color(0xFFFFDAD6) else Color(0xFFFFDAD6) to Color(0xFF410002)
        Verdict.SUSPICIOUS -> if (dark) Color(0xFF4F3500) to Color(0xFFFFDEA6) else Color(0xFFFFDEA6) to Color(0xFF3B2800)
        Verdict.NO_KNOWN_THREAT -> if (dark) Color(0xFF0F3D22) to Color(0xFFB7F2C8) else Color(0xFFB7F2C8) to Color(0xFF00210F)
        Verdict.CATEGORY_BLOCKED -> if (dark) Color(0xFF2E2B52) to Color(0xFFE3E0F7) else Color(0xFFE3E0F7) to Color(0xFF1D1B3A)
        Verdict.UNKNOWN -> if (dark) Color(0xFF3A3D41) to Color(0xFFE1E3E8) else Color(0xFFE1E3E8) to Color(0xFF1B1D20)
    }
}

fun Verdict.icon(): ImageVector = when (this) {
    Verdict.DANGEROUS -> Icons.Rounded.Dangerous
    Verdict.SUSPICIOUS -> Icons.Rounded.Warning
    Verdict.NO_KNOWN_THREAT -> Icons.Rounded.CheckCircle
    Verdict.CATEGORY_BLOCKED -> Icons.Rounded.Block
    Verdict.UNKNOWN -> Icons.Rounded.Search
}

@Composable
fun VerdictBadge(verdict: Verdict, modifier: Modifier = Modifier) {
    val (container, content) = verdictColors(verdict)
    Surface(color = container, contentColor = content, shape = RoundedCornerShape(50), modifier = modifier.semantics { contentDescription = "QR Shield: ${verdict.label}" }) {
        Row(Modifier.padding(horizontal = 10.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(verdict.icon(), contentDescription = null, modifier = Modifier.width(16.dp))
            Spacer(Modifier.width(6.dp))
            Text(verdict.label, style = MaterialTheme.typography.labelMedium)
        }
    }
}

/** Compact QR Shield result shown inside the scan and library sheets. Local checks only; the full report is one tap away. */
@Composable
fun ShieldSummary(assessment: ThreatAssessment, gate: LinkGate, onInspect: () -> Unit, modifier: Modifier = Modifier) {
    val (container, content) = verdictColors(assessment.verdict)
    Card(colors = CardDefaults.cardColors(containerColor = container, contentColor = content), modifier = modifier.fillMaxWidth().testTag("shield_summary")) {
        Column(Modifier.padding(12.dp), Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(assessment.verdict.icon(), contentDescription = null); Spacer(Modifier.width(8.dp))
                Text("QR Shield: ${assessment.verdict.label}", style = MaterialTheme.typography.titleSmall)
            }
            Text(assessment.headline, style = MaterialTheme.typography.bodySmall)
            when (gate) {
                LinkGate.BLOCKED -> Text(if (assessment.verdict == Verdict.CATEGORY_BLOCKED) "This link is blocked by your QR Shield category settings. It is a content category, not a reported threat." else "This link is blocked because a threat list confirms it is dangerous.", style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("shield_blocked"))
                LinkGate.OVERRIDABLE_BLOCK -> Text("Confirmed dangerous. You enabled opening such links in QR Shield settings; the open flow will warn you again.", style = MaterialTheme.typography.bodySmall)
                LinkGate.NEVER -> Text("This is not a web link, so it is never opened from a scan.", style = MaterialTheme.typography.bodySmall)
                LinkGate.OPEN_WITH_PERMISSION -> Unit
            }
            Text("Local checks only; nothing was sent.", style = MaterialTheme.typography.labelSmall)
            OutlinedButton(onClick = onInspect, modifier = Modifier.testTag("shield_inspect_more")) { Text("Open the full QR Shield report") }
        }
    }
}
