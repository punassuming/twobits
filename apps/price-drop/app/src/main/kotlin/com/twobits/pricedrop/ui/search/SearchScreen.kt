package com.twobits.pricedrop.ui.search

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SearchOff
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.twobits.design.TwoBitsSpacing
import com.twobits.design.components.AppEmptyState
import com.twobits.design.components.AppLoadingState
import com.twobits.design.components.ErrorCard
import com.twobits.design.components.TwoBitsSearchField
import com.twobits.design.components.TwoBitsTopAppBar
import com.twobits.design.twoBitsContentWidth
import com.twobits.pricedrop.data.model.WatchedProduct
import java.text.NumberFormat
import java.util.Locale

private data class AlertOption(
    val label: String,
    val value: String,
)

private val ALERT_OPTIONS =
    listOf(
        AlertOption("Below target price", "below_target"),
        AlertOption("Any % drop", "any_drop"),
        AlertOption("Coupon found", "coupon"),
    )

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(
    onNavigateBack: () -> Unit,
    onNavigateToProduct: (Long) -> Unit,
    viewModel: SearchViewModel = hiltViewModel(),
) {
    val query by viewModel.query.collectAsState()
    val uiState by viewModel.uiState.collectAsState()
    val fmt = NumberFormat.getCurrencyInstance(Locale.US)

    Scaffold(
        topBar = {
            val picking = uiState is SearchUiState.Picking
            TwoBitsTopAppBar(
                title = if (picking) "Pick sources" else "Search",
                onNavigateBack = if (picking) viewModel::closePick else onNavigateBack,
            )
        },
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .fillMaxSize()
                .wrapContentWidth(Alignment.CenterHorizontally)
                .twoBitsContentWidth(),
        ) {
            TwoBitsSearchField(
                query = query,
                onQueryChange = viewModel::onQueryChange,
                placeholder = "Product name or paste URL…",
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                onSearch = { viewModel.search() },
            )
            when (val state = uiState) {
                is SearchUiState.Idle -> {
                    AppEmptyState(
                        icon = Icons.Filled.Search,
                        title = "Find a product to watch",
                        subtitle = "Search by name, brand, or paste a product URL",
                    )
                }

                is SearchUiState.Loading -> {
                    AppLoadingState(onCancel = viewModel::cancelSearch)
                }

                is SearchUiState.Results -> {
                    if (state.items.isEmpty()) {
                        AppEmptyState(
                            icon = Icons.Filled.SearchOff,
                            title = "No results",
                            subtitle = "Try a different name, or paste the product's URL",
                        )
                    } else {
                        SiteResults(
                            state = state,
                            closeMatchesNote =
                                if (state.closeMatchesOnly) {
                                    "Nothing matched \"${query.trim()}\" exactly. These are the closest results."
                                } else {
                                    null
                                },
                            fmt = fmt,
                            onToggle = viewModel::toggleListing,
                            onNext = viewModel::pickFromSites,
                        )
                    }
                }

                is SearchUiState.UrlConfirm -> {
                    var showConfirm by remember { mutableStateOf(true) }
                    if (showConfirm) {
                        TargetPriceDialog(
                            title = state.title,
                            currentPrice = state.price,
                            note = if (state.price == null) "No price on this page yet. Each check reads the page again." else null,
                            // Back to the empty search screen rather than a blank one.
                            onDismiss = {
                                showConfirm = false
                                viewModel.cancelSearch()
                            },
                            onConfirm = { target, alertType ->
                                viewModel.confirmUrl(state.url, state.title, state.price, target, alertType, state.followsPage) { id ->
                                    onNavigateToProduct(id)
                                }
                            },
                        )
                    }
                }

                is SearchUiState.Picking -> {
                    BackHandler(onBack = viewModel::closePick)
                    var confirm by remember { mutableStateOf<PickConfirm?>(null) }
                    SourcePickerContent(
                        pick = state.pick,
                        canTrackBySearch = state.result != null,
                        onToggle = viewModel::toggleSource,
                        onTrack = { confirm = PickConfirm.PICKED },
                        onTrackBySearch = { confirm = PickConfirm.BY_SEARCH },
                    )
                    confirm?.let { which ->
                        val cheapest =
                            state.pick.ticked
                                .mapNotNull { it.tab.price }
                                .minOrNull()
                        TargetPriceDialog(
                            title = state.pick.item.title,
                            currentPrice = if (which == PickConfirm.PICKED) cheapest else state.result?.price,
                            note =
                                if (which == PickConfirm.PICKED) {
                                    "Each check reads these pages. PriceDrop also looks for other stores and shows them under Sources as New; it never adds one without you."
                                } else {
                                    "Each check searches the stores for this product instead of reading pages."
                                },
                            pages = if (which == PickConfirm.PICKED) state.pick.ticked.map { it.tab.marketplace to it.tab.price } else emptyList(),
                            onDismiss = { confirm = null },
                            onConfirm = { target, alertType ->
                                confirm = null
                                val open = { id: Long -> onNavigateToProduct(id) }
                                if (which == PickConfirm.PICKED) {
                                    viewModel.trackPicked(target, alertType, open)
                                } else {
                                    state.result?.let { viewModel.addToWatchlist(it, target, alertType, open) }
                                }
                            },
                        )
                    }
                }

                is SearchUiState.Error -> {
                    ErrorCard(
                        message = state.message,
                        modifier = Modifier.padding(horizontal = TwoBitsSpacing.screenH, vertical = TwoBitsSpacing.item),
                        actionLabel = "Retry",
                        onAction = viewModel::search,
                    )
                }
            }
        }
    }
}

/**
 * Search results grouped by the site that sells each listing (Rich, Dec 31), each site's
 * listings under it with a tick, and the count you've ticked beside Next.
 */
@Composable
private fun SiteResults(
    state: SearchUiState.Results,
    closeMatchesNote: String?,
    fmt: NumberFormat,
    onToggle: (String) -> Unit,
    onNext: () -> Unit,
) {
    val groups = remember(state.items) { siteGroups(state.items) }
    val item =
        remember(state.items) {
            state.items.firstOrNull()?.let { WatchedProduct(title = it.title, model = it.identity.model.orEmpty(), manufacturerPartNumber = it.identity.manufacturerPartNumber.orEmpty()) }
        }
    var open by remember(groups) { mutableStateOf(groups.take(2).map { it.site }.toSet()) }
    Column(Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item(key = "summary") {
                Text(
                    closeMatchesNote ?: "${if (groups.size == 1) "1 site has" else "${groups.size} sites have"} it. Tick the listings to track.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
            items(groups, key = { it.site }) { group ->
                val expanded = group.site in open
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                ) {
                    ListItem(
                        modifier = Modifier.clickable { open = if (expanded) open - group.site else open + group.site },
                        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                        headlineContent = { Text(group.site, fontWeight = FontWeight.SemiBold) },
                        supportingContent = {
                            val ticked = group.listings.count { it.key in state.ticked }
                            Text(
                                (if (group.listings.size == 1) "1 listing" else "${group.listings.size} listings") +
                                    if (ticked > 0) " · $ticked ticked" else "",
                            )
                        },
                        trailingContent = {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                group.from?.let { Text("from ${fmt.format(it)}", style = MaterialTheme.typography.titleSmall) }
                                Icon(
                                    if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                                    contentDescription = if (expanded) "Hide ${group.site}'s listings" else "Show ${group.site}'s listings",
                                )
                            }
                        },
                    )
                    if (expanded) {
                        group.listings.forEach { listing ->
                            val theItem = item != null && isTheItem(listing, state.items, item)
                            Row(
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .toggleable(value = listing.key in state.ticked, role = Role.Checkbox, onValueChange = { onToggle(listing.key) })
                                        .padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Checkbox(checked = listing.key in state.ticked, onCheckedChange = null)
                                Column(Modifier.weight(1f)) {
                                    Text(listing.title, style = MaterialTheme.typography.bodyMedium, maxLines = 2)
                                    Text(
                                        when {
                                            theItem -> "This item"
                                            else -> "Another product or version"
                                        } + if (listing.url.isBlank()) " · page found when you track it" else "",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (theItem) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                listing.price?.let { Text(fmt.format(it), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold) }
                            }
                        }
                    }
                }
            }
        }
        Surface(tonalElevation = 2.dp) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    if (state.ticked.isEmpty()) "Tick a listing to track" else tickedSummary(groups, state.ticked),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
                Button(onClick = onNext, enabled = state.ticked.isNotEmpty()) { Text("Next") }
            }
        }
    }
}

/** Which way the pick-and-pin screen is about to track the item. */
private enum class PickConfirm { PICKED, BY_SEARCH }

@Composable
private fun TargetPriceDialog(
    title: String,
    currentPrice: Double?,
    note: String? = null,
    /** The pages you'll track, by site and price, so you see what you've signed up for (Rich, Dec 31). */
    pages: List<Pair<String, Double?>> = emptyList(),
    onDismiss: () -> Unit,
    onConfirm: (Double?, String) -> Unit,
) {
    var targetInput by remember { mutableStateOf("") }
    var selectedAlertType by remember { mutableStateOf(ALERT_OPTIONS.first()) }
    val fmt = NumberFormat.getCurrencyInstance(Locale.US)
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (pages.isEmpty()) "Watch this product?" else "What you'll track") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(title, style = MaterialTheme.typography.bodyMedium)
                pages.forEach { (site, price) ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(site, style = MaterialTheme.typography.bodyMedium)
                        Text(price?.let { fmt.format(it) } ?: "price on the next check", style = MaterialTheme.typography.bodyMedium)
                    }
                }
                if (currentPrice != null) {
                    Text(
                        "Current price: ${fmt.format(currentPrice)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (note != null) {
                    Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                OutlinedTextField(
                    value = targetInput,
                    onValueChange = { targetInput = it },
                    label = { Text("Target price (optional)") },
                    prefix = { Text("$") },
                    singleLine = true,
                    keyboardOptions =
                        KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal),
                )
                Text(
                    "Alert me when:",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Column(modifier = Modifier.selectableGroup()) {
                    ALERT_OPTIONS.forEach { option ->
                        Row(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .selectable(
                                        selected = selectedAlertType == option,
                                        onClick = { selectedAlertType = option },
                                        role = Role.RadioButton,
                                    ).padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            RadioButton(selected = selectedAlertType == option, onClick = null)
                            Text(option.label, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val target = targetInput.toDoubleOrNull()
                    onConfirm(target, selectedAlertType.value)
                },
            ) { Text("Watch") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}
