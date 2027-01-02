package com.twobits.given.ui.report

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.twobits.design.TwoBitsSpacing
import com.twobits.design.components.TwoBitsTopAppBar
import com.twobits.given.domain.NOT_TAX_ADVICE
import com.twobits.given.domain.RULES_2026
import com.twobits.given.ui.common.CheckRow
import com.twobits.given.ui.common.dayLabel
import com.twobits.items.Money

/** The year-end report (canvas "Year-end report"): drop-offs, totals, IRS checks, export. */
@Composable
fun ReportScreen(
    year: Int?,
    onBack: (() -> Unit)?,
    viewModel: ReportViewModel = hiltViewModel(),
) {
    // The Report tab passes no year and follows the year picked on the Year tab.
    val chosen by viewModel.chosenYear.collectAsStateWithLifecycle()
    val shown = year ?: chosen
    LaunchedEffect(shown) { viewModel.load(shown) }
    val report by viewModel.report.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val share: (java.io.File) -> Unit = { file ->
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent =
            Intent(Intent.ACTION_SEND)
                .setType(if (file.extension == "pdf") "application/pdf" else "text/csv")
                .putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(Intent.createChooser(intent, "Share the report"))
    }
    Scaffold(
        topBar = {
            TwoBitsTopAppBar(
                title = "Year-end report",
                onNavigateBack = onBack,
            )
        },
    ) { padding ->
        val current = report ?: return@Scaffold
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(horizontal = TwoBitsSpacing.screenH, vertical = TwoBitsSpacing.screenV),
            verticalArrangement = Arrangement.spacedBy(TwoBitsSpacing.row),
        ) {
            item {
                Text("Noncash donations, ${current.year}", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text("For your tax records", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            item { ReportRow("Charity · date", "Items", "Valued by", "Value", header = true) }
            items(current.lines.sortedBy { it.epochDay }, key = { it.id }) { line ->
                ReportRow("${line.charity.ifBlank { "No charity" }} · ${dayLabel(line.epochDay)}", "${line.itemCount}", line.valuedBy, Money.format(line.value))
            }
            item {
                HorizontalDivider()
                ReportRow("Total", "${current.itemCount}", "", Money.format(current.goodsTotal), header = true)
                if (current.cashTotal > 0.0) Text("Cash gifts logged: ${Money.format(current.cashTotal)}", style = MaterialTheme.typography.bodyMedium)
            }
            if (current.checks.isNotEmpty()) {
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(TwoBitsSpacing.item)) {
                            Text("What the IRS asks for", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            current.checks.forEach { CheckRow(it) }
                        }
                    }
                }
            }
            item {
                Text("$NOT_TAX_ADVICE $RULES_2026", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(TwoBitsSpacing.item)) {
                    Button(onClick = { viewModel.export(context, pdf = true, onReady = share) }, enabled = current.lines.isNotEmpty()) { Text("Export PDF") }
                    OutlinedButton(onClick = { viewModel.export(context, pdf = false, onReady = share) }, enabled = current.lines.isNotEmpty()) { Text("Export CSV") }
                }
                Text(
                    "The PDF includes each item's photo and the charity receipt. The CSV lists every item with its condition, value and how it was valued.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun ReportRow(
    first: String,
    second: String,
    third: String,
    fourth: String,
    header: Boolean = false,
) {
    val weight = if (header) FontWeight.SemiBold else FontWeight.Normal
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(TwoBitsSpacing.half)) {
        Text(first, fontWeight = weight, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(2.2f))
        Text(second, fontWeight = weight, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(0.6f))
        Text(third, fontWeight = weight, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1.2f))
        Text(fourth, fontWeight = weight, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(0.9f))
    }
}
