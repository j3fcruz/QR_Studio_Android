@file:OptIn(ExperimentalLayoutApi::class)

package com.patronhubdevs.qrstudio.feature.create

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.patronhubdevs.qrstudio.domain.payload.ErrorCorrectionLevel
import com.patronhubdevs.qrstudio.qr.CornerStyle
import com.patronhubdevs.qrstudio.qr.DotStyle
import com.patronhubdevs.qrstudio.qr.QrStyle
import com.patronhubdevs.qrstudio.qr.StyleCodec
import com.patronhubdevs.qrstudio.ui.components.SectionCard

private class Swatch(val name: String, val argb: Int)

private val FOREGROUNDS = listOf(
    Swatch("Black", 0xFF000000.toInt()), Swatch("Navy", 0xFF0B3D91.toInt()), Swatch("Indigo", 0xFF2F3FA8.toInt()), Swatch("Teal", 0xFF006A6A.toInt()),
    Swatch("Green", 0xFF1B5E20.toInt()), Swatch("Maroon", 0xFF7B1E1E.toInt()), Swatch("Purple", 0xFF5E2B97.toInt()), Swatch("Slate", 0xFF37474F.toInt()),
)
private val BACKGROUNDS = listOf(
    Swatch("White", 0xFFFFFFFF.toInt()), Swatch("Cream", 0xFFFFF4D6.toInt()), Swatch("Light blue", 0xFFE3F2FD.toInt()), Swatch("Mint", 0xFFE8F5E9.toInt()),
    Swatch("Light gray", 0xFFF5F5F5.toInt()), Swatch("Pale yellow", 0xFFFFFDE7.toInt()),
)

@Composable
fun StyleEditor(
    style: QrStyle,
    onStyle: ((QrStyle) -> QrStyle) -> Unit,
    onPickLogo: () -> Unit,
    onClearLogo: () -> Unit,
    onLogoFraction: (Double) -> Unit,
    modifier: Modifier = Modifier,
) {
    SectionCard(modifier.fillMaxWidth().testTag("style_editor")) {
        Text("Style", style = MaterialTheme.typography.titleMedium)
        Text("Decorative choices can make a code harder to scan. The result is tested automatically before you can export it.", style = MaterialTheme.typography.bodySmall)
        ColorPicker("Code colour", style.foreground, FOREGROUNDS) { c -> onStyle { it.copy(foreground = c) } }
        ColorPicker("Background colour", style.background, BACKGROUNDS) { c -> onStyle { it.copy(background = c) } }
        ChipGroup("Dot style", DotStyle.values().toList(), style.dots, { it.name.lowercase().replaceFirstChar(Char::uppercase) }) { d -> onStyle { it.copy(dots = d) } }
        ChipGroup("Corner style", CornerStyle.values().toList(), style.corners, { it.name.lowercase().replaceFirstChar(Char::uppercase) }) { c -> onStyle { it.copy(corners = c) } }
        ChipGroup("Error correction", ErrorCorrectionLevel.values().toList(), style.errorCorrection, { "${it.name} · ${it.recoveryPercent}%" }) { e -> onStyle { it.copy(errorCorrection = e) } }
        Text("Higher error correction survives more damage or a logo, but makes the code denser.", style = MaterialTheme.typography.bodySmall)
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Centre logo", style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onPickLogo, modifier = Modifier.testTag("pick_logo")) { Text(if (style.logo == null) "Choose logo" else "Change logo") }
                if (style.logo != null) OutlinedButton(onClick = onClearLogo, modifier = Modifier.testTag("clear_logo")) { Text("Remove") }
            }
            style.logo?.let { logo ->
                Text("Logo size ${(logo.sizeFraction * 100).toInt()}%", style = MaterialTheme.typography.bodySmall)
                Slider(
                    value = logo.sizeFraction.toFloat(), onValueChange = { onLogoFraction(it.toDouble()) },
                    valueRange = CreateViewModel.MIN_LOGO_FRACTION.toFloat()..CreateViewModel.MAX_LOGO_FRACTION.toFloat(), modifier = Modifier.testTag("logo_size"),
                )
            }
        }
    }
}

@Composable
private fun ColorPicker(label: String, selected: Int, swatches: List<Swatch>, onSelect: (Int) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            swatches.forEach { sw ->
                val isSelected = sw.argb == selected
                Row(
                    Modifier.size(44.dp).clip(CircleShape).background(Color(sw.argb))
                        .border(BorderStroke(if (isSelected) 3.dp else 1.dp, if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline), CircleShape)
                        .selectable(selected = isSelected, role = Role.RadioButton, onClick = { onSelect(sw.argb) })
                        .semantics { contentDescription = "$label ${sw.name}" },
                ) {}
            }
        }
        var hex by remember(selected) { mutableStateOf(StyleCodec.hex(selected).takeLast(6)) }
        OutlinedTextField(
            value = hex,
            onValueChange = { raw ->
                hex = raw.filter { it.isLetterOrDigit() }.take(6).uppercase()
                if (hex.length == 6) StyleCodec.parseColor(hex)?.let(onSelect)
            },
            label = { Text("Custom hex (RRGGBB)") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun <T> ChipGroup(label: String, options: List<T>, selected: T, text: (T) -> String, onSelect: (T) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEach { o -> FilterChip(selected = o == selected, onClick = { onSelect(o) }, label = { Text(text(o)) }) }
        }
    }
}
