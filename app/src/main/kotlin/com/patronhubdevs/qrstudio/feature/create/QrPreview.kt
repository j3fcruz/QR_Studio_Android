package com.patronhubdevs.qrstudio.feature.create

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Dangerous
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.patronhubdevs.qrstudio.qr.ReadabilityLevel
import com.patronhubdevs.qrstudio.qr.ReadabilityReport
import com.patronhubdevs.qrstudio.ui.components.SectionCard

internal fun readabilityTitle(level: ReadabilityLevel) = when (level) {
    ReadabilityLevel.VERIFIED -> "Passed our scan test"
    ReadabilityLevel.WARNING -> "Check the warnings before using this"
    ReadabilityLevel.FAILED -> "May not scan: change the design"
}

@Composable
fun QrPreviewCard(preview: PreviewState, rendering: Boolean, modifier: Modifier = Modifier) {
    SectionCard(modifier.fillMaxWidth().testTag("qr_preview")) {
        when (preview) {
            PreviewState.Idle -> Text("Your QR code appears here as soon as the form is complete.", style = MaterialTheme.typography.bodyMedium)
            is PreviewState.Incomplete -> Text(preview.reason, style = MaterialTheme.typography.bodyMedium)
            is PreviewState.Error -> Text(preview.message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            is PreviewState.Ready -> {
                val bitmap = remember(preview.image) {
                    Bitmap.createBitmap(preview.image.argb, preview.image.width, preview.image.height, Bitmap.Config.ARGB_8888).asImageBitmap()
                }
                Image(bitmap, contentDescription = "Preview of the generated QR code", filterQuality = FilterQuality.None,
                    modifier = Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(12.dp)))
                ReadabilityBadge(preview.report)
            }
        }
        if (rendering) LinearProgressIndicator(Modifier.fillMaxWidth())
    }
}

/** Status is conveyed by an icon AND words, never by colour alone. */
@Composable
fun ReadabilityBadge(report: ReadabilityReport, modifier: Modifier = Modifier) {
    val icon = when (report.level) {
        ReadabilityLevel.VERIFIED -> Icons.Rounded.CheckCircle
        ReadabilityLevel.WARNING -> Icons.Rounded.Warning
        ReadabilityLevel.FAILED -> Icons.Rounded.Dangerous
    }
    androidx.compose.foundation.layout.Column(modifier.testTag("readability_badge").semantics { liveRegion = LiveRegionMode.Polite }, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, tint = if (report.level == ReadabilityLevel.FAILED) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(8.dp))
            Text(readabilityTitle(report.level), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        }
        report.messages.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
        Text("Tested with one decoder (ZXing) on this device. Scan the result with the phones that matter before you print or publish it.",
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
