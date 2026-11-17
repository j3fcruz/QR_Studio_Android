@file:OptIn(ExperimentalLayoutApi::class)

package com.patronhubdevs.qrstudio.feature.create

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.patronhubdevs.qrstudio.domain.payload.FieldKind
import com.patronhubdevs.qrstudio.domain.payload.FieldSpec
import com.patronhubdevs.qrstudio.domain.payload.PayloadSpec
import com.patronhubdevs.qrstudio.domain.payload.PayloadType

/** Renders the input fields for [type] straight from [PayloadSpec], so every payload type shares one validated form. */
@Composable
fun PayloadForm(type: PayloadType, values: Map<String, String>, errors: Map<String, String>, onChange: (key: String, value: String) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().testTag("payload_form"), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        for (spec in PayloadSpec.fields(type)) FieldInput(spec, values[spec.key].orEmpty(), errors[spec.key], onChange)
    }
}

@Composable
private fun FieldInput(spec: FieldSpec, value: String, error: String?, onChange: (String, String) -> Unit) {
    val label = if (spec.required) "${spec.label} *" else spec.label
    when (spec.kind) {
        FieldKind.BOOLEAN -> {
            val checked = value.equals("true", ignoreCase = true)
            Row(
                Modifier.fillMaxWidth().testTag("field_${spec.key}").toggleable(value = checked, role = Role.Switch, onValueChange = { onChange(spec.key, it.toString()) }).padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(spec.label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                Switch(checked = checked, onCheckedChange = null)
            }
        }
        FieldKind.CHOICE -> Column(Modifier.testTag("field_${spec.key}"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(spec.label, style = MaterialTheme.typography.labelLarge)
            val selected = value.ifBlank { spec.options.first().first }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                spec.options.forEach { (v, l) -> FilterChip(selected = selected == v, onClick = { onChange(spec.key, v) }, label = { Text(l) }) }
            }
        }
        else -> {
            var reveal by rememberSaveable(spec.key) { mutableStateOf(false) }
            val password = spec.kind == FieldKind.PASSWORD
            OutlinedTextField(
                value = value,
                onValueChange = { if (it.length <= spec.maxLength) onChange(spec.key, it) },
                label = { Text(label) },
                placeholder = if (spec.hint.isNotEmpty()) ({ Text(spec.hint) }) else null,
                isError = error != null,
                supportingText = (error ?: spec.hint.takeIf { spec.kind == FieldKind.DATETIME })?.let { { Text(it) } },
                singleLine = spec.kind != FieldKind.MULTILINE,
                minLines = if (spec.kind == FieldKind.MULTILINE) 3 else 1,
                visualTransformation = if (password && !reveal) PasswordVisualTransformation() else VisualTransformation.None,
                trailingIcon = if (password) ({
                    IconButton(onClick = { reveal = !reveal }) {
                        Icon(if (reveal) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility, contentDescription = if (reveal) "Hide password" else "Show password")
                    }
                }) else null,
                keyboardOptions = KeyboardOptions(keyboardType = when (spec.kind) {
                    FieldKind.EMAIL -> KeyboardType.Email
                    FieldKind.PHONE -> KeyboardType.Phone
                    FieldKind.URL -> KeyboardType.Uri
                    FieldKind.PASSWORD -> KeyboardType.Password
                    else -> KeyboardType.Text
                }),
                modifier = Modifier.fillMaxWidth().testTag("field_${spec.key}"),
            )
        }
    }
}
