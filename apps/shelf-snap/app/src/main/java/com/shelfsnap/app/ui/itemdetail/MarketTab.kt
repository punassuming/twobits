package com.shelfsnap.app.ui.itemdetail

import android.content.Intent
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.shelfsnap.app.R
import com.shelfsnap.app.data.model.Condition
import com.shelfsnap.app.data.model.MarketComp
import com.shelfsnap.app.data.model.MarketPriceSummary
import com.shelfsnap.app.data.model.MarketQuery
import com.shelfsnap.app.data.model.MarketResearch
import com.shelfsnap.app.data.model.MarketResearchDebug
import com.shelfsnap.app.data.model.PageReadOutcome
import com.shelfsnap.app.data.model.Platform
import com.shelfsnap.app.data.model.PlatformFees
import com.shelfsnap.app.data.model.PriceBasis
import com.shelfsnap.app.data.remote.ConfidenceHint
import com.shelfsnap.app.data.remote.confidenceHint
import com.shelfsnap.app.data.remote.search.SearchProvider
import com.shelfsnap.app.data.remote.trayTabsFor
import com.shelfsnap.app.data.remote.usageLine
import com.shelfsnap.app.ui.components.PlatformBadge
import com.shelfsnap.app.ui.components.brandColor
import com.twobits.design.components.ErrorCard
import com.twobits.design.twoBitsContentWidth
import com.twobits.webresearch.ResearchBrowserDialog
import com.twobits.webresearch.ResearchTab
import com.twobits.webresearch.ResearchTabState
import com.twobits.webresearch.ResearchTraySection
import com.twobits.webresearch.ResearchTrayText
import com.twobits.webresearch.researchTabLabel
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

@Composable
fun MarketTab(
    uiState: ItemDetailUiState,
    viewModel: ItemDetailViewModel,
) {
    val research = uiState.item?.marketResearch ?: MarketResearch()
    val hasData = research.comps.isNotEmpty() || research.suggestedPrices.isNotEmpty()

    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .wrapContentWidth(Alignment.CenterHorizontally)
                .twoBitsContentWidth()
                .padding(horizontal = 12.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Research action / refresh
        Button(
            onClick = viewModel::researchPrice,
            modifier = Modifier.fillMaxWidth(),
            enabled = !uiState.isResearching,
            shape = MaterialTheme.shapes.extraSmall,
        ) {
            if (uiState.isResearching) {
                CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onPrimary,
                )
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.researching_price))
            } else {
                Icon(Icons.Default.AutoAwesome, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.research_price))
            }
        }
        // One button; whether the AI checks the listings is said plainly beside it (Rich, Dec 31).
        Text(
            text = stringResource(if (uiState.aiReview) R.string.ai_review_on else R.string.ai_review_off),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        if (research.retrievedAt > 0) {
            Text(
                text =
                    stringResource(
                        R.string.last_researched,
                        DateFormat
                            .getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
                            .format(Date(research.retrievedAt)),
                    ),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        if (!uiState.isResearching) {
            uiState.error?.let { ErrorCard(message = it) }
        }

        // The research tray: live while this item's run reads pages, then kept with the result.
        val session by viewModel.liveTray.collectAsState()
        val liveTabs = session?.takeIf { it.itemId == uiState.item?.id && uiState.isResearching }?.tabs.orEmpty()
        val savedTabs = remember(research) { trayTabsFor(research) }
        var openTab by remember { mutableStateOf<ResearchTab?>(null) }
        val trayText = researchTrayText()
        ResearchTraySection(
            tabs = if (uiState.isResearching) liveTabs else savedTabs,
            live = uiState.isResearching,
            text = trayText,
            label = { shelfSnapTabLabel(it) },
            onOpen = { openTab = it },
            onDrop = { viewModel.dropListing(it.url) },
            onAdd = { viewModel.addListing(it) },
        )
        uiState.trayMessage?.let { note ->
            Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
        }
        openTab?.let { tab ->
            ResearchBrowserDialog(
                tab = tab,
                text = trayText,
                canUse = !uiState.isResearching,
                onDismiss = { openTab = null },
                onUsePage = { url, data ->
                    viewModel.useListingPage(url, data)
                    openTab = null
                },
            )
        }

        if (hasData) {
            SearchStatusBanner(research)
            research.debug
                ?.queries
                ?.takeIf { it.isNotEmpty() }
                ?.let { QueriesExpander(it) }
        }

        if (!hasData) {
            // A run that found no matching listings still saved what it searched, what Deep
            // research rejected and what it cost. Show those instead of a blank screen, which
            // is all a phone test saw after a run that matched nothing.
            val ranResearch = research.retrievedAt > 0 || research.debug != null || research.deepResearch != null
            // Deep research can call a listing a match that code can't price (no price shown).
            // Say so, instead of "no listings match" next to a summary describing a match.
            val unusableMatches =
                research.deepResearch
                    ?.unusableMatches
                    .orEmpty()
                    .size
            Text(
                text =
                    when {
                        unusableMatches == 1 -> stringResource(R.string.match_without_price)
                        unusableMatches > 1 -> stringResource(R.string.matches_without_price, unusableMatches)
                        // An estimate from similar listings compared with the item (Rich, Jan 2).
                        research.deepResearch?.compared?.estimate != null -> stringResource(R.string.compared_estimate_only)
                        // Close variants with prices: say so, not "no listings match".
                        research.deepResearch?.variantRange != null -> stringResource(R.string.close_variants_only)
                        ranResearch -> stringResource(R.string.no_matching_listings)
                        else -> stringResource(R.string.no_market_research)
                    },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (ranResearch) {
                SearchStatusBanner(research)
                research.debug
                    ?.queries
                    ?.takeIf { it.isNotEmpty() }
                    ?.let { QueriesExpander(it) }
                research.deepResearch?.let {
                    DeepResearchSection(
                        info = it,
                        itemModel = uiState.item?.model.orEmpty(),
                        compTitles = research.comps.map { comp -> comp.title },
                        canPick = !uiState.isResearching,
                        onPickModel = viewModel::pickModel,
                    )
                }
                research.debug?.let { DebugInfoSection(research = research, debug = it, viewModel = viewModel) }
            }
            return@Column
        }

        val platformCount =
            research.comps
                .map { it.platformKey }
                .distinct()
                .size

        // Price summary
        Card(
            shape = MaterialTheme.shapes.large,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = stringResource(R.string.price_analysis),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text =
                        if (research.comps.isEmpty()) {
                            stringResource(R.string.price_analysis_no_comps)
                        } else {
                            pluralStringResource(
                                R.plurals.price_analysis_platforms,
                                platformCount,
                                platformCount,
                                pluralStringResource(R.plurals.price_analysis_listings, research.comps.size, research.comps.size),
                            )
                        },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                // With zero comps every number below comes from the model's own guess, so the
                // "sold"/"range" framing would be asserting market data that was never observed.
                val hasComps = research.comps.isNotEmpty()
                // Code works the headline out from the comps: the median of sold comps (asking
                // prices when nothing sold), from the item's own condition band when it has
                // enough comps. Research saved before comps carried a condition falls back to
                // every condition, and research with no comps to the stored figure.
                val summary =
                    remember(research.comps, uiState.item?.condition) {
                        MarketPriceSummary.from(research.comps, uiState.item?.condition)
                    }
                val headline = summary?.stats?.median ?: research.averageSoldPrice
                val listingPrices = research.comps.map { it.price }.filter { it > 0.0 }
                val plotLow = listingPrices.minOrNull() ?: research.lowPrice
                val plotHigh = listingPrices.maxOrNull() ?: research.highPrice
                if (headline > 0.0 || research.highPrice > 0.0) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StatTile(
                            modifier = Modifier.weight(1f),
                            value = "$" + "%.0f".format(headline),
                            label =
                                stringResource(
                                    headlinePriceLabel(
                                        hasComps = hasComps,
                                        hasSoldComps = summary?.basis == PriceBasis.SOLD,
                                        isMedian = summary != null,
                                    ),
                                ),
                            emphasize = true,
                        )
                        summary?.stats?.let { stats ->
                            StatTile(
                                modifier = Modifier.weight(1f),
                                value = "$" + "%.0f".format(stats.low) + "–$" + "%.0f".format(stats.high),
                                label = stringResource(if (stats.isMiddleHalf) R.string.typical_price_range else R.string.price_range),
                            )
                        }
                    }
                }
                summary?.let { PriceSummaryNotes(it, uiState.item?.condition) }
                if (hasComps && plotHigh > plotLow) {
                    // Every comp is plotted, so the bar spans all of them; the marker is the
                    // headline median, not the model's separate suggestedValue.
                    PriceRangeBar(
                        low = plotLow,
                        high = plotHigh,
                        compAverage = headline,
                        listingPrices = listingPrices,
                    )
                }
                if (research.soldDataUnavailable) {
                    Text(
                        text = stringResource(R.string.sold_data_needs_searchapi),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (research.confidencePercent > 0) {
                    Text(
                        text = stringResource(R.string.confidence_short, research.confidencePercent),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    // What would raise it, so a low figure says what to do (Rich's Dec 27 run: 37%).
                    confidenceHint(
                        research,
                        itemHasModel =
                            uiState.item
                                ?.model
                                .orEmpty()
                                .isNotBlank(),
                    )?.let { hint ->
                        Text(
                            text =
                                when (hint) {
                                    is ConfidenceHint.PickModel -> stringResource(R.string.confidence_hint_model)
                                    is ConfidenceHint.NoSoldPrices -> stringResource(R.string.confidence_hint_no_sold, hint.ceiling)
                                },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        // Per-platform suggested prices
        if (research.suggestedPrices.isNotEmpty()) {
            SectionTitle(
                title = stringResource(R.string.suggested_price_by_platform),
                subtitle =
                    stringResource(
                        if (research.deepResearch != null && research.deepResearch.fallbackReason == null) {
                            R.string.suggested_price_subtitle_deep
                        } else {
                            R.string.suggested_price_subtitle
                        },
                    ),
            )
            // The listings each platform's price comes from: its sold ones when it has any, as in
            // perPlatformPrices (Codex on #263).
            val countsByPlatform =
                research.comps
                    .groupBy { it.platformKey }
                    .mapValues { (_, list) -> list.count { it.sold }.takeIf { it > 0 } ?: list.size }
            research.suggestedPrices.entries
                .mapNotNull { (key, price) -> Platform.fromKey(key)?.let { it to price } }
                .forEach { (platform, price) ->
                    PlatformPriceRow(
                        platform = platform,
                        price = price,
                        listingCount = countsByPlatform[platform.key] ?: 0,
                        onApply = { viewModel.applySuggestedPrice(price) },
                    )
                }
        }

        // Comparable listings, filterable by platform
        if (research.comps.isNotEmpty()) {
            SectionTitle(title = stringResource(R.string.comparable_listings))
            var compFilter by remember(research) { mutableStateOf<String?>(null) }
            val platformKeys = research.comps.map { it.platformKey }.distinct()
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                FilterChip(
                    selected = compFilter == null,
                    onClick = { compFilter = null },
                    label = { Text(stringResource(R.string.filter_all, research.comps.size)) },
                )
                platformKeys.forEach { key ->
                    val platform = Platform.fromKey(key)
                    val count = research.comps.count { it.platformKey == key }
                    FilterChip(
                        selected = compFilter == key,
                        onClick = { compFilter = key },
                        label = { Text("${platform?.displayName ?: key} ($count)") },
                    )
                }
            }
            research.comps
                .filter { compFilter == null || it.platformKey == compFilter }
                .forEach { comp -> CompListingRow(comp = comp) }

            // Source attribution footer
            SourceAttributionRow(research)
        }

        // Tappable citations
        val linkCitations = research.citations.filter { it.url.isNotBlank() }
        if (linkCitations.isNotEmpty()) {
            val uriHandler = LocalUriHandler.current
            SectionTitle(title = stringResource(R.string.sources_section_title))
            linkCitations.forEach { citation ->
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { uriHandler.openUri(citation.url) }
                            .padding(horizontal = 4.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = citation.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f),
                    )
                    Icon(
                        Icons.Default.OpenInNew,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp),
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        } else {
            val sourceNames =
                research.comps
                    .mapNotNull { Platform.fromKey(it.platformKey)?.displayName }
                    .distinct()
                    .ifEmpty { research.citations.map { it.label } }
                    .joinToString(", ")
            if (sourceNames.isNotBlank()) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Icon(
                        Icons.Default.Info,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Column {
                        Text(
                            text = stringResource(R.string.sources_label, sourceNames),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        val date =
                            if (research.retrievedAt > 0) {
                                DateFormat.getDateInstance().format(Date(research.retrievedAt))
                            } else {
                                "—"
                            }
                        Text(
                            text = stringResource(R.string.sources_retrieved, date),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        research.deepResearch?.let {
            DeepResearchSection(
                info = it,
                itemModel = uiState.item?.model.orEmpty(),
                compTitles = research.comps.map { comp -> comp.title },
                canPick = !uiState.isResearching,
                onPickModel = viewModel::pickModel,
            )
        }

        research.debug?.let { DebugInfoSection(research = research, debug = it, viewModel = viewModel) }
    }
}

@Composable
private fun SourceAttributionRow(research: MarketResearch) {
    val platformNames = research.comps.mapNotNull { Platform.fromKey(it.platformKey)?.displayName }.distinct()
    val queryPlatforms =
        research.debug
            ?.queries
            ?.mapNotNull { q ->
                when {
                    "ebay.com" in q.query -> "eBay"
                    "mercari.com" in q.query -> "Mercari"
                    "offerup.com" in q.query -> "OfferUp"
                    "facebook.com" in q.query -> "FB Marketplace"
                    else -> null
                }
            }?.distinct() ?: emptyList()
    val sources = (platformNames + queryPlatforms).distinct().joinToString(", ")
    val providerNames = successfulProviderNames(research)
    if (sources.isBlank() && providerNames.isEmpty()) return
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(Icons.Default.Info, contentDescription = null, modifier = Modifier.size(12.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            text =
                buildString {
                    if (sources.isNotBlank()) append("Sources: $sources")
                    if (providerNames.isNotEmpty()) {
                        if (isNotEmpty()) append(" · ")
                        append("Retrieved via ${providerNames.joinToString(", ")}")
                    }
                },
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * Collapsed-by-default summary of the search queries that produced this research,
 * surfaced inline under the status banner so users can see what was actually searched.
 */
@Composable
private fun QueriesExpander(queries: List<MarketQuery>) {
    var expanded by remember { mutableStateOf(false) }
    Surface(shape = MaterialTheme.shapes.extraSmall, color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .clickable { expanded = !expanded }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    Icons.Default.Search,
                    contentDescription = null,
                    modifier = Modifier.size(15.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "${queries.size} search " + if (queries.size == 1) "query" else "queries",
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    Icons.Default.ExpandMore,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp).rotate(if (expanded) 180f else 0f),
                )
            }
            if (expanded) {
                Column(
                    modifier =
                        Modifier
                            .padding(horizontal = 12.dp)
                            .padding(bottom = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    queries.forEach { QueryRow(it) }
                }
            }
        }
    }
}

@Composable
private fun QueryRow(query: MarketQuery) {
    val failed = !query.error.isNullOrBlank()
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Surface(shape = RoundedCornerShape(4.dp), color = MaterialTheme.colorScheme.primaryContainer) {
                Text(
                    text = query.label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                )
            }
            Text(
                text =
                    when {
                        failed -> {
                            "Failed"
                        }

                        // Raw results came back but none resolved to a real marketplace
                        // posting — a classification/scoping gap, not "nothing found".
                        query.resultCount > 0 && query.legitResultCount == 0 -> {
                            "${query.resultCount} found, none recognized"
                        }

                        query.legitResultCount != query.resultCount -> {
                            "${query.legitResultCount}/${query.resultCount} recognized"
                        }

                        else -> {
                            "${query.resultCount} results"
                        }
                    },
                style = MaterialTheme.typography.labelSmall,
                color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            text = query.query,
            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        query.error?.takeIf { it.isNotBlank() }?.let { error ->
            Text(
                text = error,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
        query.pageNote?.takeIf { it.isNotBlank() }?.let { note ->
            Text(
                text = note,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        // A few of the links that weren't listings, so "none recognized" can be checked.
        query.unrecognizedUrls.orEmpty().forEach { url ->
            Text(
                text = "not a listing: $url",
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * One Jina Reader page-open attempt: which marketplace, whether it confirmed a real listing,
 * and — when it didn't — why. This is the "why am I not finding matches at X" answer: a run
 * that confirmed 0 pages for Mercari now shows *that specific candidate URL* got rejected for
 * being bot-blocked, too short, or an actual dead listing, instead of just an empty comps list.
 */
@Composable
private fun PageOutcomeRow(outcome: PageReadOutcome) {
    Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Icon(
            if (outcome.verified) Icons.Default.CheckCircle else Icons.Default.Warning,
            contentDescription = null,
            modifier = Modifier.size(14.dp).padding(top = 1.dp),
            tint = if (outcome.verified) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.tertiary,
        )
        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Surface(shape = RoundedCornerShape(4.dp), color = MaterialTheme.colorScheme.primaryContainer) {
                    Text(
                        text = outcome.marketplace,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                    )
                }
                Text(
                    text =
                        when {
                            // The in-app browser shows whether the page's own data gave a price,
                            // which is what the phone check is for.
                            outcome.verified && outcome.pagePrice != null -> "Verified · $${"%.2f".format(outcome.pagePrice)} from page data"
                            outcome.verified -> "Verified"
                            outcome.unreadable -> "Couldn't read"
                            else -> outcome.reason ?: "Not a live listing"
                        },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (outcome.verified) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.tertiary,
                )
            }
            Text(
                text = outcome.url,
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            // What the reader saw on this page: load time, HTTP status, timeout, listing data.
            outcome.detail?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/**
 * "Pages opened (8): 4 verified, 3 couldn't be read". A blocked or sign-in page is counted
 * apart from one that was read and found not to be a live listing.
 */
internal fun pageReadsHeader(outcomes: List<PageReadOutcome>): String {
    val verified = outcomes.count { it.verified }
    val unreadable = outcomes.count { !it.verified && it.unreadable }
    val other = outcomes.size - verified - unreadable
    val parts =
        listOfNotNull(
            "$verified verified",
            "$unreadable couldn't be read".takeIf { unreadable > 0 },
            "$other not live listings".takeIf { other > 0 },
        )
    return "Pages opened (${outcomes.size}): ${parts.joinToString(", ")}"
}

/**
 * Collapsed "Debug info" panel: timings, confidence factors, and the full query log —
 * the transparency surface from the Market research mockup.
 */
@Composable
private fun DebugInfoSection(
    research: MarketResearch,
    debug: MarketResearchDebug,
    viewModel: ItemDetailViewModel,
) {
    var expanded by remember { mutableStateOf(false) }
    val soldCount = research.comps.count { it.sold }
    val platformCount =
        research.comps
            .map { it.platformKey }
            .distinct()
            .size
    val variancePct =
        if (research.averageSoldPrice > 0 && research.highPrice > research.lowPrice) {
            ((research.highPrice - research.lowPrice) / research.averageSoldPrice * 100).toInt()
        } else {
            null
        }
    Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .clickable { expanded = !expanded }
                        .padding(horizontal = 14.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    Icons.Default.BugReport,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "Debug info",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    Icons.Default.ExpandMore,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp).rotate(if (expanded) 180f else 0f),
                )
            }
            if (expanded) {
                Column(
                    modifier =
                        Modifier
                            .padding(horizontal = 14.dp)
                            .padding(bottom = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        DebugSubheader("Timings")
                        TimingRow("Web search", debug.searchMs)
                        if (debug.pageOutcomes.isNotEmpty()) {
                            TimingRow("Opened ${debug.pageOutcomes.size} pages", debug.readMs)
                        } else if (debug.pagesRead > 0) {
                            TimingRow("Read ${debug.pagesRead} pages", debug.readMs)
                        }
                        TimingRow(if (research.deepResearch != null) "Deep research" else "AI synthesis", debug.synthesisMs)
                        TimingRow("Total", debug.totalMs, bold = true)
                    }
                    if (debug.totalApiCalls > 0) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            DebugSubheader("API calls")
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "Total calls",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    text = debug.totalApiCalls.toString(),
                                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                            val perService = debug.serviceUsage.orEmpty()
                            if (perService.isNotEmpty()) {
                                // Calls and tokens per service: what this run used, service by service.
                                perService.forEach { usage ->
                                    Text(
                                        text = usageLine(usage),
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            } else if (debug.servicesUsed.isNotEmpty()) {
                                Text(
                                    text = debug.servicesUsed.joinToString(" · "),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        DebugSubheader("Confidence factors")
                        if (soldCount > 0) {
                            FactorRow("Sold listings found", soldCount.toString(), good = soldCount >= 3)
                        } else {
                            // Without a sold-price source every comp is an asking price, so count
                            // matches rather than always showing "0 sold".
                            // Priced matches only: those set the price. Matches with no usable
                            // price get their own row, so "0" doesn't contradict "3 matches".
                            FactorRow("Priced matches", research.comps.size.toString(), good = research.comps.size >= 3)
                        }
                        val unpriced =
                            research.deepResearch
                                ?.unusableMatches
                                .orEmpty()
                                .size
                        if (unpriced > 0) {
                            FactorRow("Matches without a price", unpriced.toString(), good = false)
                        }
                        FactorRow("Platforms covered", platformCount.toString(), good = platformCount >= 2)
                        FactorRow("Pages read", debug.pagesRead.toString(), good = debug.pagesRead > 0)
                        if (variancePct != null) {
                            FactorRow("Price variance", "$variancePct%", good = variancePct <= 30)
                        }
                    }
                    if (debug.queries.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            DebugSubheader("Search queries")
                            debug.queries.forEach { QueryRow(it) }
                        }
                    }
                    if (debug.pageOutcomes.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            DebugSubheader(pageReadsHeader(debug.pageOutcomes))
                            debug.pageOutcomes.forEach { PageOutcomeRow(it) }
                        }
                    }
                    if (!debug.synthesisPrompt.isNullOrBlank()) {
                        SynthesisPromptExpander(debug.synthesisPrompt)
                    }
                    ResearchExportButton(viewModel)
                }
            }
        }
    }
}

/** Shelf Snap's words on the research tray and in its browser. */
@Composable
private fun researchTrayText(): ResearchTrayText {
    val resources = LocalContext.current.resources
    return ResearchTrayText(
        liveTitle = stringResource(R.string.research_tray_live_title),
        liveHint = stringResource(R.string.research_tray_live_hint),
        title = { count -> resources.getQuantityString(R.plurals.research_tray_title, count, count) },
        hint = stringResource(R.string.research_tray_hint),
        add = stringResource(R.string.research_tab_add),
        drop = stringResource(R.string.research_tab_drop),
        use = stringResource(R.string.research_browser_use),
        browserHint = stringResource(R.string.research_browser_hint),
        browserWait = stringResource(R.string.research_browser_wait),
    )
}

/** How a tray page stands after a Shelf Snap run: used in the price, added by you, or not used. */
@Composable
private fun shelfSnapTabLabel(tab: ResearchTab): String =
    when (tab.state) {
        ResearchTabState.NOT_USED -> stringResource(R.string.research_tab_not_used, tab.price ?: 0.0)
        ResearchTabState.USED ->
            if (tab.otherModel) {
                stringResource(R.string.research_tab_used_other_model, tab.price ?: 0.0)
            } else {
                stringResource(R.string.research_tab_used, tab.price ?: 0.0)
            }
        ResearchTabState.ADDED -> stringResource(R.string.research_tab_added, tab.price ?: 0.0)
        else -> researchTabLabel(tab)
    }

/**
 * Shares everything the run kept as one JSON file (Rich, Dec 26): kept at the foot of Debug info,
 * out of the way of the result.
 */
@Composable
private fun ResearchExportButton(viewModel: ItemDetailViewModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var failed by remember { mutableStateOf(false) }
    TextButton(
        onClick = {
            scope.launch {
                val file = viewModel.writeResearchExport(context.cacheDir)
                failed = file == null
                if (file != null) {
                    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                    val intent =
                        Intent(Intent.ACTION_SEND).apply {
                            type = "application/json"
                            putExtra(Intent.EXTRA_STREAM, uri)
                            putExtra(Intent.EXTRA_SUBJECT, file.name)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                    context.startActivity(Intent.createChooser(intent, context.getString(R.string.research_export_share)))
                }
            }
        },
    ) {
        Text(stringResource(if (failed) R.string.research_export_failed else R.string.research_export))
    }
}

@Composable
private fun SynthesisPromptExpander(prompt: String) {
    var expanded by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().clickable { expanded = !expanded },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = "SYNTHESIS PROMPT",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            Icon(
                Icons.Default.ExpandMore,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp).rotate(if (expanded) 180f else 0f),
            )
        }
        if (expanded) {
            Text(
                text = prompt,
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun DebugSubheader(text: String) {
    Text(
        text = text.uppercase(),
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun TimingRow(
    label: String,
    ms: Long,
    bold: Boolean = false,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal,
            color = if (bold) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = "${ms}ms",
            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
            fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal,
            color =
                when {
                    ms < 800 -> MaterialTheme.colorScheme.primary
                    ms > 1500 -> MaterialTheme.colorScheme.tertiary
                    else -> MaterialTheme.colorScheme.onSurface
                },
        )
    }
}

@Composable
private fun FactorRow(
    label: String,
    value: String,
    good: Boolean,
) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Icon(
            if (good) Icons.Default.CheckCircle else Icons.Default.Warning,
            contentDescription = null,
            modifier = Modifier.size(14.dp),
            tint = if (good) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.tertiary,
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

/**
 * One-line status above the price card answering "where did this estimate come from?":
 * live web results, a failed search, an empty search, or AI knowledge only.
 */
@Composable
private fun SearchStatusBanner(research: MarketResearch) {
    val providerNames = successfulProviderNames(research)
    val attemptedProviderNames = attemptedProviderNames(research)
    val providerLabel =
        providerNames
            .ifEmpty { attemptedProviderNames }
            .ifEmpty { listOf(SearchProvider.fromKey(research.searchProviderKey).displayName) }
            .joinToString(", ")
    val (icon, text, container, content) =
        when {
            research.searchResultCount > 0 && research.comps.isNotEmpty() -> {
                SearchStatusStyle(
                    icon = Icons.Default.Search,
                    text = stringResource(R.string.search_results_verified, research.searchResultCount, providerLabel),
                    container = MaterialTheme.colorScheme.primaryContainer,
                    content = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }

            research.searchResultCount > 0 -> {
                SearchStatusStyle(
                    icon = Icons.Default.Warning,
                    text = stringResource(R.string.search_results_no_comps, research.searchResultCount, providerLabel),
                    container = MaterialTheme.colorScheme.tertiaryContainer,
                    content = MaterialTheme.colorScheme.onTertiaryContainer,
                )
            }

            research.searchError != null -> {
                SearchStatusStyle(
                    icon = Icons.Default.Info,
                    text = stringResource(R.string.search_failed_ai_only, research.searchError),
                    container = MaterialTheme.colorScheme.errorContainer,
                    content = MaterialTheme.colorScheme.onErrorContainer,
                )
            }

            attemptedProviderNames.isEmpty() && SearchProvider.fromKey(research.searchProviderKey) == SearchProvider.NONE -> {
                SearchStatusStyle(
                    icon = Icons.Default.Info,
                    text =
                        "Prices estimated from AI training data. Enable Brave Search or Jina AI " +
                            "in Settings → Services for live market prices.",
                    container = MaterialTheme.colorScheme.surfaceVariant,
                    content = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            else -> {
                SearchStatusStyle(
                    icon = Icons.Default.Info,
                    text = stringResource(R.string.search_no_results_ai_only, providerLabel),
                    container = MaterialTheme.colorScheme.surfaceVariant,
                    content = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    Surface(shape = MaterialTheme.shapes.extraSmall, color = container) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp), tint = content)
            Text(text = text, style = MaterialTheme.typography.bodySmall, color = content)
        }
    }
}

private fun successfulProviderNames(research: MarketResearch): List<String> {
    val queries = research.debug?.queries
    if (queries != null) {
        return queries
            .filter { it.resultCount > 0 && it.error.isNullOrBlank() }
            .map { it.label }
            .distinct()
    }
    return SearchProvider
        .fromKey(research.searchProviderKey)
        .takeUnless { it == SearchProvider.NONE }
        ?.let { listOf(it.displayName) }
        .orEmpty()
}

private fun attemptedProviderNames(research: MarketResearch): List<String> =
    research.debug
        ?.queries
        ?.map { it.label }
        ?.distinct()
        .orEmpty()

private data class SearchStatusStyle(
    val icon: androidx.compose.ui.graphics.vector.ImageVector,
    val text: String,
    val container: androidx.compose.ui.graphics.Color,
    val content: androidx.compose.ui.graphics.Color,
)

/**
 * Position of the [value] marker on a low→high range, clamped to a visible margin so the
 * dot never sits flush against either end. Pure function, unit-tested.
 */
fun priceMarkerFraction(
    low: Double,
    high: Double,
    value: Double,
): Float {
    if (high <= low) return 0.5f
    val raw = ((value - low) / (high - low)).toFloat()
    return raw.coerceIn(0.03f, 0.97f)
}

/**
 * Gradient price range plotting every observed listing price as its own tick, with a distinct
 * ringed marker for their average.
 *
 * Showing only a single averaged marker hid how the comparables were actually distributed —
 * three listings clustered at $40 and one outlier at $300 rendered identically to four
 * listings evenly spread. Each real price is drawn so that spread is visible, and the average
 * is styled differently so it is never mistaken for an observed sale.
 *
 * [low]/[high]/[listingPrices] must come from the same set — callers should derive the bounds
 * from the exact prices being plotted rather than a separately-computed range, or a price
 * outside that range gets silently clamped to the chart's edge and misrepresented.
 */
@Composable
private fun PriceRangeBar(
    low: Double,
    high: Double,
    compAverage: Double,
    listingPrices: List<Double>,
) {
    val fraction = priceMarkerFraction(low, high, compAverage)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(modifier = Modifier.fillMaxWidth().height(14.dp)) {
            Box(
                modifier =
                    Modifier
                        .align(Alignment.CenterStart)
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(
                            Brush.horizontalGradient(
                                listOf(
                                    MaterialTheme.colorScheme.error.copy(alpha = 0.45f),
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.45f),
                                    MaterialTheme.colorScheme.secondary.copy(alpha = 0.45f),
                                ),
                            ),
                        ),
            )
            // Observed listing prices first, so the AI marker draws on top of any that collide.
            listingPrices.forEach { price ->
                val tickFraction = priceMarkerFraction(low, high, price)
                Row(modifier = Modifier.fillMaxWidth()) {
                    Spacer(Modifier.weight(tickFraction))
                    Box(
                        modifier =
                            Modifier
                                .width(3.dp)
                                .height(14.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(MaterialTheme.colorScheme.onSurface),
                    )
                    Spacer(Modifier.weight(1f - tickFraction))
                }
            }
            Row(modifier = Modifier.fillMaxWidth()) {
                Spacer(Modifier.weight(fraction))
                Box(
                    modifier =
                        Modifier
                            .size(14.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary)
                            .border(2.dp, MaterialTheme.colorScheme.onSurface, CircleShape),
                )
                Spacer(Modifier.weight(1f - fraction))
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "$" + "%.0f".format(low),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text =
                    stringResource(R.string.suggested).replaceFirstChar { it.uppercase() } +
                        ": $" + "%.0f".format(compAverage),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
            )
            Text(
                text = "$" + "%.0f".format(high),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        // Without this the vertical ticks read as decoration rather than as data points.
        Text(
            text = pluralStringResource(R.plurals.price_plot_legend, listingPrices.size, listingPrices.size),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun StatTile(
    modifier: Modifier = Modifier,
    value: String,
    label: String,
    emphasize: Boolean = false,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = if (emphasize) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SectionTitle(
    title: String,
    subtitle: String? = null,
) {
    Column {
        Text(text = title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        if (subtitle != null) {
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun PlatformPriceRow(
    platform: Platform,
    price: Double,
    listingCount: Int,
    onApply: () -> Unit,
) {
    Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            PlatformBadge(platform = platform)
            // The price column takes the room left, so Apply keeps its width: a wide fee line
            // squeezed it to one letter a line (Rich's Dec 27 run).
            Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                Text(
                    text = "$" + "%.2f".format(price),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = platform.brandColor(),
                )
                Text(
                    text =
                        if (listingCount > 0) {
                            stringResource(R.string.suggested) + " " + pluralStringResource(R.plurals.platform_price_count, listingCount, listingCount)
                        } else {
                            stringResource(R.string.suggested)
                        },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.End,
                )
                PlatformFees.netProceeds(platform.key, price)?.let { net ->
                    Text(
                        text =
                            if (net >= price) {
                                stringResource(R.string.net_proceeds_local)
                            } else {
                                stringResource(R.string.net_proceeds_estimate, net)
                            },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.End,
                    )
                }
            }
            TextButton(onClick = onApply) { Text(stringResource(R.string.apply_suggested_price), maxLines = 1, softWrap = false) }
        }
    }
}

@Composable
private fun CompListingRow(comp: MarketComp) {
    val platform = Platform.fromKey(comp.platformKey)
    val uriHandler = LocalUriHandler.current
    val hasLink = comp.sourceUrl.isNotBlank()
    Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .then(
                        if (hasLink) {
                            Modifier.clickable { uriHandler.openUri(comp.sourceUrl) }
                        } else {
                            Modifier
                        },
                    ).padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = comp.title,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                    maxLines = 2,
                )
                Text(
                    text = "$" + "%.2f".format(comp.price),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = if (comp.sold) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                )
                if (hasLink) {
                    Icon(
                        Icons.Default.OpenInNew,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (platform != null) PlatformBadge(platform = platform)
                val statusColor = if (comp.sold) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant
                Surface(shape = RoundedCornerShape(50), color = statusColor.copy(alpha = 0.14f)) {
                    Text(
                        text = if (comp.sold) stringResource(R.string.status_sold) else stringResource(R.string.status_listed),
                        style = MaterialTheme.typography.labelSmall,
                        color = statusColor,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
                Spacer(Modifier.weight(1f))
                if (comp.date.isNotBlank()) {
                    Text(
                        text = comp.date,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/**
 * Which name the headline price gets. With no sold comps the figure is built from asking prices,
 * so it must say so rather than borrow a sold-sounding label.
 */
@StringRes
internal fun headlinePriceLabel(
    hasComps: Boolean,
    hasSoldComps: Boolean,
    isMedian: Boolean,
): Int =
    when {
        !hasComps -> R.string.ai_estimate_label
        hasSoldComps && isMedian -> R.string.median_sold_price
        hasSoldComps -> R.string.avg_sold_price
        isMedian -> R.string.median_asking_price
        else -> R.string.avg_asking_price
    }

/** How the headline was worked out: what it rests on, how fresh, which condition, and the other bands. */
@Composable
private fun PriceSummaryNotes(
    summary: MarketPriceSummary,
    itemCondition: Condition?,
) {
    val count = summary.stats.count
    val basis =
        pluralStringResource(
            if (summary.basis == PriceBasis.SOLD) R.plurals.price_basis_sold else R.plurals.price_basis_asking,
            count,
            count,
        )
    val basisLine =
        when (val days = summary.newestAt?.let { daysAgo(it) }) {
            null -> basis
            0 -> stringResource(R.string.price_basis_newest_today, basis)
            else -> pluralStringResource(R.plurals.price_basis_newest_days, days, days, basis)
        }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(text = basisLine, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        val bandLine =
            when {
                summary.band != null -> stringResource(R.string.price_band_own, conditionLabel(summary.band))
                itemCondition != null && summary.otherBands.isNotEmpty() ->
                    stringResource(R.string.price_band_all, conditionLabel(itemCondition))
                else -> null
            }
        bandLine?.let {
            Text(text = it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        summary.otherBands.forEach { band ->
            Text(
                // "Not counted" only when the price used the item's own condition (Codex on #263).
                text =
                    pluralStringResource(
                        if (summary.band != null) R.plurals.price_band_other else R.plurals.price_band_other_counted,
                        band.count,
                        conditionLabel(band.condition),
                        band.median,
                        band.count,
                    ),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun conditionLabel(condition: Condition): String =
    stringResource(
        when (condition) {
            Condition.EXCELLENT -> R.string.condition_excellent
            Condition.GOOD -> R.string.condition_good
            Condition.FAIR -> R.string.condition_fair
            Condition.POOR -> R.string.condition_poor
        },
    )

/** Whole days between [epochMillis] and [now], never negative. */
internal fun daysAgo(
    epochMillis: Long,
    now: Long = System.currentTimeMillis(),
): Int = ((now - epochMillis).coerceAtLeast(0L) / MILLIS_PER_DAY).toInt()

private const val MILLIS_PER_DAY = 86_400_000L
