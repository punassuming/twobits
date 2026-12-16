package dev.scrybe.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Key
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import com.twobits.design.TwoBitsSpacing
import com.twobits.design.components.AiSectionCard
import com.twobits.design.components.ModelRadioList
import com.twobits.network.llm.CloudLlmModelOption
import com.twobits.network.llm.CloudLlmVendor
import java.util.Locale

/**
 * Picks the vendor and model that run text jobs on the user's own key. A job still only picks its
 * source (Pro, on-device or own key); this card decides which vendor "own key" means.
 */
@Composable
fun ByokVendorCard(
    state: ByokVendorUiState,
    onSelectVendor: (CloudLlmVendor) -> Unit,
    onSelectModel: (String) -> Unit,
    onDraftKeyChange: (String) -> Unit,
    onSaveKey: () -> Unit,
    onClearKey: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AiSectionCard(icon = Icons.Default.Key, title = "Your own key: text AI", modifier = modifier) {
        Text(
            "Used for titles, tags, transforms, insights and search when a job runs on your own key. " +
                "Transcription and speaker labels always use OpenAI or on-device models.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(TwoBitsChipSpacing)) {
            CloudLlmVendor.entries.forEach { vendor ->
                FilterChip(
                    selected = vendor == state.vendor,
                    onClick = { onSelectVendor(vendor) },
                    label = { Text(vendor.displayName) },
                )
            }
        }
        if (state.vendor == CloudLlmVendor.OPENAI) {
            Text(
                "Uses the OpenAI key in the credentials panel above.",
                style = MaterialTheme.typography.bodySmall,
            )
        } else {
            VendorKeyField(state, onDraftKeyChange, onSaveKey, onClearKey)
        }
        Text("Model", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        ModelRadioList(
            models = state.vendor.models,
            selected = state.vendor.modelOrDefault(state.modelApiName),
            onSelect = { onSelectModel(it.apiName) },
            name = { it.title },
            subtitle = { it.supportingText },
            costLabel = { it.costLabel() },
        )
    }
}

@Composable
private fun VendorKeyField(
    state: ByokVendorUiState,
    onDraftKeyChange: (String) -> Unit,
    onSaveKey: () -> Unit,
    onClearKey: () -> Unit,
) {
    val vendor = state.vendor
    OutlinedTextField(
        value = state.draftKey,
        onValueChange = onDraftKeyChange,
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        label = { Text("${vendor.displayName} API key") },
        placeholder = { if (state.hasSavedKey) Text("Saved key ending ${state.savedKey.takeLast(KEY_TAIL)}") },
        supportingText = { Text(state.message ?: "Create a key at ${vendor.keyConsoleHost}") },
        modifier = Modifier.fillMaxWidth(),
    )
    Row(horizontalArrangement = Arrangement.spacedBy(TwoBitsChipSpacing)) {
        TextButton(onClick = onSaveKey, enabled = state.draftKey.isNotBlank()) { Text("Save key") }
        if (state.hasSavedKey) TextButton(onClick = onClearKey) { Text("Remove key") }
    }
}

private fun CloudLlmModelOption.costLabel(): String = String.format(Locale.US, "$%.2f in · $%.2f out per 1M tokens", inputCostPerMillionUsd, outputCostPerMillionUsd)

private const val KEY_TAIL = 4
private val TwoBitsChipSpacing = TwoBitsSpacing.item
