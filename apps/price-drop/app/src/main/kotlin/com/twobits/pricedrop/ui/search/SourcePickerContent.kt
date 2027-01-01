package com.twobits.pricedrop.ui.search

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.twobits.pricedrop.data.research.conditionLabel
import com.twobits.webresearch.ResearchTabState

/**
 * The pick-and-pin screen (Dec 30 plan, section 2): a row for each place that sells the item, with
 * the price read from that seller's own page, filled in while the app's browser reads the pages.
 * Tick the rows to track; the top button tracks them all at once.
 */
@Composable
internal fun SourcePickerContent(
    pick: SourcePick,
    canTrackBySearch: Boolean,
    onToggle: (String) -> Unit,
    onTrack: () -> Unit,
    onTrackBySearch: () -> Unit,
) {
    var showSetAside by remember { mutableStateOf(false) }
    LazyColumn(
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        item(key = "head") {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(pick.item.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 3, overflow = TextOverflow.Ellipsis)
                Text(pickProgress(pick), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Button(onClick = onTrack, enabled = pick.ticked.isNotEmpty(), modifier = Modifier.fillMaxWidth()) {
                    Text(trackLabel(pick.ticked.size))
                }
                Text(
                    "Each check reads the pages you tick. The rest stay under Sources, to pin later.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        // Laid out like the research list (Rich, Dec 31): progress, then what's found, then what's
        // still reading; no empty header while the stores are searched.
        if (pick.reading) {
            item(key = "progress") {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(top = 8.dp)) {
                    if (pick.rows.isEmpty()) {
                        Text("Searching the stores for this item…", style = MaterialTheme.typography.bodyMedium)
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    } else {
                        LinearProgressIndicator(progress = { pick.readCount.toFloat() / pick.rows.size }, modifier = Modifier.fillMaxWidth())
                    }
                }
            }
        }
        val found = pick.sellers.filter { it.tab.price != null }
        val reading = pick.sellers.filter { it.tab.state == ResearchTabState.READING }
        val unpriced = pick.sellers.filter { it.tab.price == null && it.tab.state != ResearchTabState.READING }
        val used = pick.usedSellers.filter { it.tab.price != null }
        if (found.isNotEmpty()) {
            item(key = "found-head") {
                Text(if (used.isEmpty()) "Found · ${found.size}" else "New · ${found.size}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 8.dp))
            }
            items(found, key = { "row-${it.url}" }) { row ->
                PickRowItem(row = row, enabled = pick.canTick(row), onToggle = { onToggle(row.url) })
            }
        }
        // Used prices in their own group, unticked, and never the item's price (Dec 30 plan, section 2).
        if (used.isNotEmpty()) {
            item(key = "used-head") {
                Column(Modifier.padding(top = 8.dp)) {
                    Text("Used and refurbished · ${used.size}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    Text(
                        "Shown to compare. They don't set the item's price or its alerts.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(used, key = { "row-${it.url}" }) { row ->
                PickRowItem(row = row, enabled = pick.canTick(row), onToggle = { onToggle(row.url) })
            }
        }
        if (reading.isNotEmpty()) {
            item(key = "reading-head") {
                Text("Still reading", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
            }
            items(reading.take(MAX_READING_ROWS), key = { "row-${it.url}" }) { row ->
                PickRowItem(row = row, enabled = false, onToggle = {})
            }
            if (reading.size > MAX_READING_ROWS) {
                item(key = "reading-more") {
                    Text("${reading.size - MAX_READING_ROWS} more", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (found.isEmpty() && !pick.reading) {
            item(key = "none") {
                Text("No store page showed this item's price.", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 8.dp))
            }
        }
        if (unpriced.isNotEmpty()) {
            item(key = "unpriced") {
                Text(
                    "No price on ${if (unpriced.size == 1) "1 page" else "${unpriced.size} pages"}: " + unpriced.joinToString(", ") { it.tab.marketplace },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        }
        if (pick.setAside.isNotEmpty()) {
            item(key = "aside-head") {
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().clickable { showSetAside = !showSetAside }.padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Set aside (${pick.setAside.size})", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    Text(if (showSetAside) "Hide" else "Show", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                }
            }
            if (showSetAside) {
                items(pick.setAside, key = { "aside-${it.url}" }) { row ->
                    Text(
                        "${row.tab.marketplace}: ${row.tab.title.ifBlank { "untitled page" }} (${row.tab.note ?: "another product"})",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        pick.message?.let { message ->
            item(key = "message") {
                Text(message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 8.dp))
            }
        }
        if (canTrackBySearch) {
            item(key = "by-search") {
                TextButton(onClick = onTrackBySearch) { Text("Track by store search instead") }
            }
        }
    }
}

@Composable
private fun PickRowItem(
    row: PickRow,
    enabled: Boolean,
    onToggle: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onToggle),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Checkbox(checked = row.ticked, onCheckedChange = { onToggle() }, enabled = enabled)
        Column(Modifier.weight(1f)) {
            Text(row.tab.marketplace, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            pickRowDetail(row)?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        val price = row.tab.price
        Text(
            if (price != null) {
                "$%.2f".format(price)
            } else if (row.tab.state == ResearchTabState.READING) {
                "reading…"
            } else {
                "no price"
            },
            style = if (price != null) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodySmall,
            fontWeight = if (price != null) FontWeight.Bold else FontWeight.Normal,
            color = if (price != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Pages still being read are listed one by one; past this many the rest is a count. */
private const val MAX_READING_ROWS = 4

/** A row's second line: the page's title, or why it has no price, or the search card's lead while it reads. */
internal fun pickRowDetail(row: PickRow): String? =
    when (row.tab.state) {
        ResearchTabState.READING -> row.leadPrice?.let { "Search showed $%.2f, reading the page".format(it) }
        ResearchTabState.PRICED -> listOf(conditionLabel(row.tab.condition), row.tab.title).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { null }
        else -> row.tab.note ?: row.tab.title.ifBlank { null }
    }
