package com.twobits.pricedrop.ui.product

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.twobits.pricedrop.data.model.Offer
import com.twobits.pricedrop.data.model.SourceState
import com.twobits.pricedrop.data.model.WatchedProduct
import com.twobits.webresearch.isSecondHand
import java.util.Locale
import kotlin.math.floor

/** Share of the new price a used target starts at when no used price has been seen yet. */
private const val USED_TARGET_SHARE = 0.7

/**
 * The used target the dialog starts at: the one you set, else just under the cheapest used price
 * research found, else 70% of the new price; 0 when there's nothing to go on.
 */
internal fun suggestedUsedTarget(
    product: WatchedProduct,
    offers: List<Offer>,
): Double {
    if (product.usedTargetPrice > 0.0) return product.usedTargetPrice
    val lowestUsed =
        offers
            .filter { isSecondHand(it.condition) && it.state != SourceState.DISMISSED && it.effectivePrice > 0.0 }
            .minOfOrNull { it.effectivePrice }
    val base = lowestUsed?.let { it - 1.0 } ?: (product.currentPrice * USED_TARGET_SHARE)
    return if (base > 0.0) floor(base) else 0.0
}

/**
 * "Tell me about used deals" (Dec 30 decision): off by default; on, the checks search the used
 * marketplaces about once a day and alert when a used listing is at or under its own target.
 */
@Composable
internal fun UsedDealsCard(
    product: WatchedProduct,
    fmt: java.text.NumberFormat,
    onTurnOn: () -> Unit,
    onTurnOff: () -> Unit,
    onEditTarget: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Tell me about used deals", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text(
                        if (product.usedAlerts && product.usedTargetPrice > 0.0) {
                            "Used listings at or under ${fmt.format(product.usedTargetPrice)}. Checked about once a day."
                        } else {
                            "Used prices never change this item's price or its other alerts."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = product.usedAlerts, onCheckedChange = { on -> if (on) onTurnOn() else onTurnOff() })
            }
            if (product.usedAlerts) {
                TextButton(onClick = onEditTarget) { Text("Change used target") }
            }
        }
    }
}

/** Sets the used target; saving turns used deal alerts on. */
@Composable
internal fun UsedTargetDialog(
    start: Double,
    onSave: (Double) -> Unit,
    onDismiss: () -> Unit,
) {
    var input by remember { mutableStateOf(if (start > 0.0) String.format(Locale.US, "%.2f", start) else "") }
    val value = input.toDoubleOrNull()?.takeIf { it > 0.0 }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Used target price") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "You'll get an alert when a used, refurbished or open box listing for this item is at or under this price.",
                    style = MaterialTheme.typography.bodySmall,
                )
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    label = { Text("Used target") },
                    prefix = { Text("$") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
            }
        },
        confirmButton = { Button(onClick = { value?.let(onSave) }, enabled = value != null) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
