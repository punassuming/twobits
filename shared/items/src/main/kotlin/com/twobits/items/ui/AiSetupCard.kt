package com.twobits.items.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.twobits.items.AiSetup
import com.twobits.network.llm.CloudKeyFormat
import com.twobits.network.llm.CloudLlmVendor

/**
 * The bring-your-own-key card the new apps share: pick OpenAI, Anthropic or Gemini, a model with
 * its price, and paste a key. A key saved in another TwoBits app is picked up without pasting.
 */
@Composable
fun AiSetupCard(
    setup: AiSetup,
    onVendor: (CloudLlmVendor) -> Unit,
    onModel: (String) -> Unit,
    onSaveKey: (String) -> Unit,
    onClearKey: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var key by remember(setup.vendor) { mutableStateOf("") }
    Card(modifier = modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("AI", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(
                "Photos are read with your own key. You pay the AI company directly, usually a fraction of a cent a photo.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CloudLlmVendor.entries.forEach { vendor ->
                    FilterChip(selected = setup.vendor == vendor, onClick = { onVendor(vendor) }, label = { Text(vendor.displayName) })
                }
            }
            setup.vendor.models.forEach { option ->
                Row(
                    Modifier.fillMaxWidth().selectable(selected = setup.model == option.apiName, onClick = { onModel(option.apiName) }),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = setup.model == option.apiName, onClick = { onModel(option.apiName) })
                    Column(Modifier.weight(1f)) {
                        Text(option.title, style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "${option.supportingText} · $%.2f in, $%.2f out per million tokens".format(option.inputCostPerMillionUsd, option.outputCostPerMillionUsd),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            if (setup.hasKey) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${setup.vendor.displayName} key saved", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    TextButton(onClick = onClearKey) { Text("Remove") }
                }
            } else {
                OutlinedTextField(
                    value = key,
                    onValueChange = { key = it },
                    label = { Text("${setup.vendor.displayName} API key") },
                    supportingText = { Text("Create one at ${setup.vendor.keyConsoleHost}") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                )
                Button(onClick = { onSaveKey(key) }, enabled = CloudKeyFormat.looksValid(setup.vendor, key.trim())) { Text("Save key") }
            }
        }
    }
}
