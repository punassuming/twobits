package com.twobits.given.ui.year

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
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
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.twobits.given.domain.DropOffLine
import com.twobits.given.domain.RULES_2026
import com.twobits.given.ui.common.CheckRow
import com.twobits.given.ui.common.dayLabel
import com.twobits.items.Money
import java.time.LocalDate

/** Given's home: the year's total, the IRS checks and the drop-offs (canvas "Given this year"). */
@Composable
fun YearScreen(
    onOpenDropOff: (Long) -> Unit,
    onOpenReport: (Int) -> Unit,
    onOpenSettings: () -> Unit,
    onDeclutter: () -> Unit,
    onMatchReceipt: () -> Unit,
    viewModel: YearViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var addingCash by remember { mutableStateOf(false) }
    val report = state.report
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Given") },
                actions = {
                    IconButton(onClick = onMatchReceipt) { Icon(Icons.Default.DocumentScanner, contentDescription = "Match a receipt") }
                    IconButton(onClick = onDeclutter) { Icon(Icons.Default.Checklist, contentDescription = "Declutter") }
                    IconButton(onClick = { onOpenReport(state.year) }) { Icon(Icons.AutoMirrored.Filled.ReceiptLong, contentDescription = "Year-end report") }
                    IconButton(onClick = onOpenSettings) { Icon(Icons.Default.Settings, contentDescription = "Settings") }
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { viewModel.newDropOff(onOpenDropOff) },
                icon = { Icon(Icons.Default.Add, contentDescription = null) },
                text = { Text("Log a drop-off") },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = viewModel::previousYear) { Icon(Icons.Default.ChevronLeft, contentDescription = "Previous year") }
                    Text("${state.year}", style = MaterialTheme.typography.titleMedium)
                    IconButton(onClick = viewModel::nextYear, enabled = state.year < LocalDate.now().year) {
                        Icon(Icons.Default.ChevronRight, contentDescription = "Next year")
                    }
                }
            }
            item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Donated goods, ${state.year}", style = MaterialTheme.typography.labelLarge)
                        Text(Money.format(report.goodsTotal), style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
                        Text(
                            "${report.itemCount} items · ${report.lines.size} drop-offs · ${report.charityCount} charities",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Text("Estimate · every value is one you confirm", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
            if (report.checks.isNotEmpty()) {
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("IRS checks", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            report.checks.forEach { CheckRow(it) }
                        }
                    }
                }
            }
            item { Text("Drop-offs", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold) }
            if (report.lines.isEmpty()) {
                item {
                    Text(
                        "Nothing logged for ${state.year} yet. Log a drop-off when you give: photos of the items, the charity and its receipt.\n\n$RULES_2026",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(report.lines, key = { it.id }) { line -> DropOffRow(line) { onOpenDropOff(line.id) } }
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (report.cashTotal > 0.0) "Cash gifts: ${Money.format(report.cashTotal)}" else "Cash gifts: none logged",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { addingCash = true }) { Text("Add cash gift") }
                }
            }
            item { Spacer(Modifier.height(72.dp)) }
        }
    }
    if (addingCash) {
        CashGiftDialog(onSave = { charity, amount ->
            viewModel.addCashGift(charity, amount)
            addingCash = false
        }, onDismiss = { addingCash = false })
    }
}

@Composable
private fun DropOffRow(
    line: DropOffLine,
    onClick: () -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth().clickable(onClick = onClick), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(line.charity.ifBlank { "Charity not set" }, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                Text(
                    "${dayLabel(line.epochDay)} · ${line.itemCount} items · ${if (line.hasReceipt) "receipt saved" else "no receipt"}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(Money.format(line.value), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun CashGiftDialog(
    onSave: (String, Double) -> Unit,
    onDismiss: () -> Unit,
) {
    var charity by remember { mutableStateOf("") }
    var amount by remember { mutableStateOf("") }
    val value = amount.toDoubleOrNull()?.takeIf { it > 0.0 }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Cash gift") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = charity, onValueChange = { charity = it }, label = { Text("Charity") }, singleLine = true)
                OutlinedTextField(
                    value = amount,
                    onValueChange = { amount = it },
                    label = { Text("Amount") },
                    prefix = { Text("$") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
                Text("Keep the bank record or the charity's receipt for every cash gift.", style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { Button(onClick = { value?.let { onSave(charity, it) } }, enabled = value != null && charity.isNotBlank()) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
