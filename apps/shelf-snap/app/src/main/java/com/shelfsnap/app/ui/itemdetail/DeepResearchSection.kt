package com.shelfsnap.app.ui.itemdetail

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.shelfsnap.app.R
import com.shelfsnap.app.data.model.ComparedEstimate
import com.shelfsnap.app.data.model.ComparedListing
import com.shelfsnap.app.data.model.ComparedValue
import com.shelfsnap.app.data.model.DeepResearchInfo
import com.shelfsnap.app.data.model.Platform
import com.shelfsnap.app.data.model.RejectedListing
import com.shelfsnap.app.data.remote.MIN_PICKER_MODELS
import com.shelfsnap.app.data.remote.agent.describe
import com.shelfsnap.app.data.remote.candidateModels

/**
 * "How I priced this": the Deep research agent's own summary, the steps it took, and the
 * listings it set aside with its reason, folded away by default. Prices above it are computed
 * by code from the listings it kept.
 */
@Composable
internal fun DeepResearchSection(
    info: DeepResearchInfo,
    /** The item's model, when it has one: then there's nothing to pick. */
    itemModel: String = "",
    /** Titles of the listings the price used, whose models are offered too. */
    compTitles: List<String> = emptyList(),
    canPick: Boolean = false,
    onPickModel: (String) -> Unit = {},
) {
    Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Default.Insights, contentDescription = null, modifier = Modifier.size(18.dp))
                Text(
                    text = stringResource(R.string.deep_research_how_priced),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            info.fallbackReason?.let { DeepResearchNote(it) }
            if (info.summary.isNotBlank()) {
                Text(info.summary, style = MaterialTheme.typography.bodyMedium)
            }
            info.tally?.takeIf { it.found > 0 }?.let { tally ->
                Text(
                    text = remember(tally) { tally.describe() },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            info.compared?.let { compared -> ComparedSection(compared, besideMatches = compTitles.isNotEmpty()) }
            info.variantRange?.let { range ->
                Text(
                    text = stringResource(R.string.deep_research_variant_range, range.count, range.low, range.high, range.median),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            info.missingDetail?.takeIf { it.isNotBlank() }?.let {
                DeepResearchNote(stringResource(R.string.deep_research_missing_detail, it))
            }
            if (itemModel.isBlank()) {
                val candidates = remember(info, compTitles) { candidateModels(info, compTitles) }
                if (candidates.size >= MIN_PICKER_MODELS) ModelPicker(candidates, enabled = canPick, onPick = onPickModel)
            }
            if (info.stoppedAtLimit) DeepResearchNote(stringResource(R.string.deep_research_stopped_at_limit))
            val unusable = info.unusableMatches.orEmpty()
            if (unusable.isNotEmpty()) {
                FoldedList(title = pluralStringResource(R.plurals.deep_research_unusable, unusable.size, unusable.size)) {
                    unusable.forEach { RejectedRow(it) }
                }
            }
            if (info.steps.isNotEmpty()) {
                FoldedList(title = stringResource(R.string.deep_research_steps, info.steps.size)) {
                    info.steps.forEachIndexed { index, step ->
                        Text(
                            text = "${index + 1}. $step",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            if (info.rejected.isNotEmpty()) {
                FoldedList(title = pluralStringResource(R.plurals.deep_research_set_aside, info.rejected.size, info.rejected.size)) {
                    info.rejected.forEach { RejectedRow(it) }
                }
            }
            if (info.toolCalls > 0 || info.costUsd > 0.0) {
                Text(
                    // toolCalls counts page reads too; the phone test showed "8 extra searches" for
                    // 4 searches and 4 page reads.
                    text =
                        (info.toolCalls - info.pageReads).coerceAtLeast(0).let { searches ->
                            stringResource(
                                R.string.deep_research_usage,
                                pluralStringResource(R.plurals.deep_research_searches, searches, searches),
                                pluralStringResource(R.plurals.deep_research_pages, info.pageReads, info.pageReads),
                                info.costUsd,
                            )
                        },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** "Which one is yours?": a tap saves that model on the item and researches again. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ModelPicker(
    candidates: List<String>,
    enabled: Boolean,
    onPick: (String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(R.string.deep_research_pick_model), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            candidates.forEach { model ->
                SuggestionChip(onClick = { onPick(model) }, label = { Text(model) }, enabled = enabled)
            }
        }
        Text(
            stringResource(R.string.deep_research_pick_model_hint),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun DeepResearchNote(text: String) {
    Text(text = text, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
}

@Composable
private fun FoldedList(
    title: String,
    content: @Composable () -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { expanded = !expanded }
                    .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.weight(1f),
            )
            Icon(
                Icons.Default.ExpandMore,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp).rotate(if (expanded) 180f else 0f),
            )
        }
        if (expanded) content()
    }
}

/**
 * The similar listings an estimate with no exact match came from, each with its price and how it
 * compares with this item, so the seller sees how the estimate was reached and which to doubt.
 */
@Composable
private fun ComparedSection(
    compared: ComparedEstimate,
    /** True when exact matches set the price: the similar listings are then a check on it. */
    besideMatches: Boolean = false,
) {
    val estimate = compared.estimate
    val low = compared.low
    val high = compared.high
    val count = compared.listings.size
    Text(
        text =
            when {
                estimate != null && low != null && high != null && besideMatches ->
                    pluralStringResource(R.plurals.deep_research_compared_beside_estimate, count, count, estimate, low, high)
                estimate != null && low != null && high != null ->
                    pluralStringResource(R.plurals.deep_research_compared_estimate, count, count, estimate, low, high)
                besideMatches -> pluralStringResource(R.plurals.deep_research_compared_beside, count, count)
                else -> pluralStringResource(R.plurals.deep_research_compared_no_estimate, count, count)
            },
        style = MaterialTheme.typography.bodyMedium,
        fontWeight = FontWeight.SemiBold,
    )
    FoldedList(title = pluralStringResource(R.plurals.deep_research_compared, compared.listings.size, compared.listings.size)) {
        compared.listings.forEach { ComparedRow(it) }
    }
}

@Composable
private fun ComparedRow(listing: ComparedListing) {
    val uriHandler = LocalUriHandler.current
    val platform = Platform.fromKey(listing.platformKey)?.displayName
    val value =
        when (listing.value) {
            ComparedValue.MORE -> stringResource(R.string.deep_research_compared_more)
            ComparedValue.SAME -> stringResource(R.string.deep_research_compared_same)
            ComparedValue.LESS -> stringResource(R.string.deep_research_compared_less)
        }
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .clickable(enabled = listing.url.isNotBlank()) { uriHandler.openUri(listing.url) }
                .padding(vertical = 4.dp),
    ) {
        Text(
            text = listOfNotNull(platform, "$%.2f".format(listing.price), listing.title).joinToString(" · "),
            style = MaterialTheme.typography.bodySmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = listOf(value, listing.difference).filter { it.isNotBlank() }.joinToString(": "),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun RejectedRow(listing: RejectedListing) {
    val uriHandler = LocalUriHandler.current
    val platform = listing.platformKey?.let { Platform.fromKey(it)?.displayName }
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .clickable(enabled = listing.url.isNotBlank()) { uriHandler.openUri(listing.url) }
                .padding(vertical = 4.dp),
    ) {
        Text(
            text = listOfNotNull(platform, listing.title).joinToString(" · "),
            style = MaterialTheme.typography.bodySmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        val reason = listing.reason.ifBlank { stringResource(R.string.deep_research_no_reason) }
        Text(
            text = if (listing.nearMatch) stringResource(R.string.deep_research_near_match, reason) else reason,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
