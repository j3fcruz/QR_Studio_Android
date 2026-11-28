package com.patronhubdevs.qrstudio.feature.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.patronhubdevs.qrstudio.domain.payload.FieldKind
import com.patronhubdevs.qrstudio.domain.payload.PayloadFactory
import com.patronhubdevs.qrstudio.domain.payload.PayloadSpec
import com.patronhubdevs.qrstudio.domain.payload.QrPayload
import com.patronhubdevs.qrstudio.domain.privacy.SensitivityClassifier

/** Human-readable view of a recognised payload. Secrets (Wi-Fi passwords) are masked until the user asks to see them. */
@Composable
fun PayloadDetails(payload: QrPayload, raw: String, modifier: Modifier = Modifier, sensitive: Boolean = false) {
    var revealSecret by rememberSaveable(raw) { mutableStateOf(false) }
    var showRaw by rememberSaveable(raw) { mutableStateOf(false) }
    // Secrets are masked on screen until the user asks to see them.
    val shown: (String) -> String = { if (sensitive && !revealSecret) SensitivityClassifier.redact(it) else it }
    Column(modifier.fillMaxWidth().testTag("payload_details"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (sensitive && payload !is QrPayload.Wifi) {
            TextButton(onClick = { revealSecret = !revealSecret }, modifier = Modifier.testTag("reveal_sensitive")) { Text(if (revealSecret) "Hide sensitive values" else "Show sensitive values") }
        }
        when (payload) {
            is QrPayload.Malformed -> {
                Text("This looks like a ${payload.claimedType.label} code, but it is not valid: ${payload.reason}", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                SelectionContainer { Text(shown(raw), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall) }
            }
            is QrPayload.Text -> SelectionContainer { Text(shown(payload.text), style = MaterialTheme.typography.bodyLarge) }
            else -> {
                val values = PayloadFactory.fieldsOf(payload)
                for (spec in PayloadSpec.fields(payload.type)) {
                    var v = values[spec.key].orEmpty()
                    if (v.isBlank() || (spec.kind == FieldKind.BOOLEAN && v != "true")) continue
                    if (spec.kind == FieldKind.BOOLEAN) v = "Yes"
                    if (spec.kind == FieldKind.CHOICE) v = spec.options.firstOrNull { it.first == v }?.second ?: v
                    if (payload is QrPayload.Url) v = shown(v)
                    Column {
                        Text(spec.label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (spec.kind == FieldKind.PASSWORD) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                SelectionContainer {
                                    Text(if (revealSecret) v else "•".repeat(minOf(v.length, 12)), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.testTag("secret_value"))
                                }
                                IconButton(onClick = { revealSecret = !revealSecret }) {
                                    Icon(if (revealSecret) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility, contentDescription = if (revealSecret) "Hide password" else "Show password")
                                }
                            }
                        } else SelectionContainer { Text(v, style = MaterialTheme.typography.bodyLarge) }
                    }
                }
                TextButton(onClick = { showRaw = !showRaw }) { Text(if (showRaw) "Hide raw content" else "Show raw content") }
                if (showRaw) SelectionContainer { Text(shown(raw), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("raw_content")) }
            }
        }
    }
}
