package com.twobits.given.ui.dropoff

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import com.twobits.design.TwoBitsSpacing
import com.twobits.given.data.GivenItem
import com.twobits.given.data.ReceiptFacts
import com.twobits.items.DonationCategory
import com.twobits.items.ItemCondition
import com.twobits.items.Money
import java.util.Locale

/** Edits one item: name, kind, condition, how many and the value of one. */
@Composable
internal fun ItemEditor(
    item: GivenItem,
    onSave: (GivenItem) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
    onChat: (() -> Unit)? = null,
) {
    var name by remember { mutableStateOf(item.name) }
    var category by remember { mutableStateOf(DonationCategory.fromWireId(item.category)) }
    var condition by remember { mutableStateOf(ItemCondition.fromWireId(item.condition) ?: ItemCondition.GOOD) }
    var quantity by remember { mutableStateOf(item.quantity.toString()) }
    var value by remember { mutableStateOf(String.format(Locale.US, "%.2f", item.valueEach)) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Item") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(TwoBitsSpacing.item)) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Name") }, singleLine = true)
                if (onChat != null) {
                    TextButton(onClick = onChat) { Text("Tell me more: say what you know and the details fill in") }
                }
                Text("Condition", style = MaterialTheme.typography.labelMedium)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(TwoBitsSpacing.half)) {
                    ItemCondition.entries.forEach { option ->
                        FilterChip(selected = condition == option, onClick = { condition = option }, label = { Text(option.label) })
                    }
                }
                Text("Kind", style = MaterialTheme.typography.labelMedium)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(TwoBitsSpacing.half)) {
                    DonationCategory.entries.forEach { option ->
                        FilterChip(selected = category == option, onClick = { category = option }, label = { Text(option.label) })
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(TwoBitsSpacing.item)) {
                    OutlinedTextField(
                        value = quantity,
                        onValueChange = { quantity = it.filter(Char::isDigit) },
                        label = { Text("How many") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = value,
                        onValueChange = { value = it },
                        label = { Text("Value of one") },
                        prefix = { Text("$") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f),
                    )
                }
                if (item.valueBasis.isNotBlank() || item.valueLow != null) {
                    Text(
                        "Estimate ${Money.range(item.valueLow, item.valueHigh)}: ${item.valueBasis}".trim(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (category.needsGoodCondition && !condition.goodUsedOrBetter) {
                    Text("This counts as $0: worn clothing and household goods don't count.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                onSave(
                    item.copy(
                        name = name.trim().ifBlank { item.name },
                        category = category.wireId,
                        condition = condition.wireId,
                        quantity = quantity.toIntOrNull()?.coerceAtLeast(1) ?: item.quantity,
                        valueEach = value.toDoubleOrNull()?.coerceAtLeast(0.0) ?: item.valueEach,
                    ),
                )
            }) { Text("Save") }
        },
        dismissButton = {
            Row {
                TextButton(onClick = onDelete) { Text("Remove") }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
}

/** The receipt as read (canvas "Match a receipt"): attach it, filling in what's blank. */
@Composable
internal fun ReceiptDialog(
    pending: PendingReceipt,
    onAttach: (Boolean) -> Unit,
    onDiscard: () -> Unit,
) {
    val facts: ReceiptFacts? = pending.facts
    AlertDialog(
        onDismissRequest = onDiscard,
        title = { Text("Receipt scanned") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(TwoBitsSpacing.half)) {
                if (facts == null) {
                    Text("The receipt couldn't be read, but the photo can still be kept with this drop-off.")
                } else {
                    Text("Charity: ${facts.charity.ifBlank { "not shown" }}")
                    Text("Date: ${facts.date?.toString() ?: "not shown"}")
                    if (facts.says.isNotBlank()) Text("Says: \"${facts.says}\"")
                    Text(
                        "Thrift receipts rarely list values, which is normal. Your item list and photos stay the record of what you gave.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        },
        confirmButton = { Button(onClick = { onAttach(facts != null) }) { Text("Attach receipt") } },
        dismissButton = { TextButton(onClick = onDiscard) { Text("Discard") } },
    )
}
