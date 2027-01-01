package com.twobits.webresearch

import android.annotation.SuppressLint
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.RemoveCircleOutline
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/** The words an app puts on its research tray and in-app browser. */
data class ResearchTrayText(
    val liveTitle: String,
    val liveHint: String,
    /** The tray's title after a run, given the number of pages. */
    val title: (Int) -> String,
    val hint: String,
    /** What the + on a page does, for screen readers, e.g. "Count in the price". */
    val add: String,
    /** What the × on a page does, for screen readers, e.g. "Drop from the price". */
    val drop: String,
    /** The browser's button, e.g. "Use this page". */
    val use: String,
    val browserHint: String,
    /** The browser's note while the button can't be used yet. */
    val browserWait: String,
)

/** How a page counts in the tray's groups (Rich, Dec 31: pending pages fold into what was found). */
enum class ResearchTabGroup { PENDING, FOUND, SECOND_HAND, NOT_THIS, UNREAD }

fun researchTabGroup(state: ResearchTabState): ResearchTabGroup =
    when (state) {
        ResearchTabState.READING -> ResearchTabGroup.PENDING
        ResearchTabState.PRICED, ResearchTabState.USED, ResearchTabState.ADDED, ResearchTabState.NOT_USED -> ResearchTabGroup.FOUND
        ResearchTabState.SET_ASIDE -> ResearchTabGroup.NOT_THIS
        ResearchTabState.NO_PRICE, ResearchTabState.NEEDS_YOU, ResearchTabState.GONE -> ResearchTabGroup.UNREAD
    }

/**
 * The tray group for [tab]: a find that's used, refurbished or open box goes in its own group, so
 * new and used prices are never mixed (Dec 30 plan: used prices in their own group).
 */
fun researchTabGroup(tab: ResearchTab): ResearchTabGroup {
    val group = researchTabGroup(tab.state)
    return if (group == ResearchTabGroup.FOUND && isSecondHand(tab.condition)) ResearchTabGroup.SECOND_HAND else group
}

/** Pages still being read are listed one by one; past this many the rest is a count. */
private const val MAX_PENDING_ROWS = 4

/**
 * The research tray: the pages a research run opened in the hidden browser.
 *
 * Laid out so it doesn't grow into one long list (Rich, Dec 31): while a run reads, a progress
 * bar and only the pages still being read show; each read page folds into Found, Not this item
 * or Couldn't read, shown one group at a time. Tapping a page opens it in [ResearchBrowserDialog].
 * [label] says how a page stands; an app gives its own words for the states only it uses.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ResearchTraySection(
    tabs: List<ResearchTab>,
    live: Boolean,
    text: ResearchTrayText,
    onOpen: (ResearchTab) -> Unit,
    onDrop: (ResearchTab) -> Unit,
    onAdd: (ResearchTab) -> Unit,
    label: @Composable (ResearchTab) -> String = { researchTabLabel(it) },
) {
    if (tabs.isEmpty()) return
    val byGroup = tabs.groupBy { researchTabGroup(it) }
    val pending = byGroup[ResearchTabGroup.PENDING].orEmpty()
    val done = tabs.size - pending.size
    val groups = listOf(ResearchTabGroup.FOUND, ResearchTabGroup.SECOND_HAND, ResearchTabGroup.NOT_THIS, ResearchTabGroup.UNREAD).filter { !byGroup[it].isNullOrEmpty() }
    var expanded by remember { mutableStateOf(true) }
    // While a run reads, its finds stay folded under their counts until you open a group.
    var picked by remember(live) { mutableStateOf(if (live) null else groups.firstOrNull()) }
    Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(enabled = !live) { expanded = !expanded },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Default.Language, contentDescription = null, modifier = Modifier.size(18.dp))
                Text(
                    text = if (live) stringResource(R.string.web_research_progress, done, tabs.size) else text.title(tabs.size),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                if (!live) {
                    Icon(Icons.Default.ExpandMore, contentDescription = null, modifier = Modifier.size(18.dp).rotate(if (expanded) 180f else 0f))
                }
            }
            if (live) {
                LinearProgressIndicator(progress = { done.toFloat() / tabs.size }, modifier = Modifier.fillMaxWidth())
            }
            TrayCounts(byGroup)
            if (!live && !expanded) return@Column
            Text(
                text = if (live) text.liveHint else text.hint,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (pending.isNotEmpty()) {
                Text(stringResource(R.string.web_research_still_reading), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                pending.take(MAX_PENDING_ROWS).forEach { tab ->
                    ResearchTabRow(tab, label(tab), text, canEdit = false, onOpen = { onOpen(tab) }, onDrop = {}, onAdd = {})
                }
                if (pending.size > MAX_PENDING_ROWS) {
                    Text(
                        stringResource(R.string.web_research_more, pending.size - MAX_PENDING_ROWS),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (groups.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                    groups.forEach { group ->
                        FilterChip(
                            selected = picked == group,
                            onClick = { picked = if (picked == group) null else group },
                            label = { Text(groupLabel(group, byGroup[group].orEmpty().size, splitByCondition = ResearchTabGroup.SECOND_HAND in byGroup)) },
                        )
                    }
                }
                picked?.let { group ->
                    byGroup[group].orEmpty().forEach { tab ->
                        ResearchTabRow(tab, label(tab), text, canEdit = !live, onOpen = { onOpen(tab) }, onDrop = { onDrop(tab) }, onAdd = { onAdd(tab) })
                    }
                }
            }
        }
    }
}

@Composable
private fun groupLabel(
    group: ResearchTabGroup,
    count: Int,
    splitByCondition: Boolean,
): String =
    when (group) {
        ResearchTabGroup.FOUND ->
            stringResource(if (splitByCondition) R.string.web_research_group_new else R.string.web_research_group_found, count)
        ResearchTabGroup.SECOND_HAND -> stringResource(R.string.web_research_group_used, count)
        ResearchTabGroup.NOT_THIS -> stringResource(R.string.web_research_group_not_this, count)
        ResearchTabGroup.UNREAD -> stringResource(R.string.web_research_group_unread, count)
        ResearchTabGroup.PENDING -> ""
    }

/** "4 found · 2 not this item · 1 couldn't read", leaving out the groups with none. */
@Composable
private fun TrayCounts(byGroup: Map<ResearchTabGroup, List<ResearchTab>>) {
    val found = byGroup[ResearchTabGroup.FOUND].orEmpty().size
    val secondHand = byGroup[ResearchTabGroup.SECOND_HAND].orEmpty().size
    val notThis = byGroup[ResearchTabGroup.NOT_THIS].orEmpty().size
    val unread = byGroup[ResearchTabGroup.UNREAD].orEmpty().size
    val parts =
        listOfNotNull(
            found.takeIf { it > 0 }?.let {
                stringResource(if (secondHand > 0) R.string.web_research_count_new else R.string.web_research_count_found, it)
            },
            secondHand.takeIf { it > 0 }?.let { stringResource(R.string.web_research_count_used, it) },
            notThis.takeIf { it > 0 }?.let { stringResource(R.string.web_research_count_not_this, it) },
            unread.takeIf { it > 0 }?.let { stringResource(R.string.web_research_count_unread, it) },
        )
    if (parts.isEmpty()) return
    Text(parts.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun ResearchTabRow(
    tab: ResearchTab,
    stateLabel: String,
    text: ResearchTrayText,
    canEdit: Boolean,
    onOpen: () -> Unit,
    onDrop: () -> Unit,
    onAdd: () -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .clickable(onClick = onOpen)
                .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        when (researchTabGroup(tab.state)) {
            ResearchTabGroup.PENDING -> CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
            ResearchTabGroup.FOUND, ResearchTabGroup.SECOND_HAND -> Icon(Icons.Default.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
            else -> Icon(Icons.Default.RemoveCircleOutline, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(
                text = listOf(tab.marketplace, tab.title.ifBlank { tab.url.substringAfter("://") }).joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = stateLabel,
                style = MaterialTheme.typography.bodySmall,
                color = tabStateColor(tab.state),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (canEdit && (tab.state == ResearchTabState.USED || tab.state == ResearchTabState.ADDED)) {
            IconButton(onClick = onDrop) {
                Icon(Icons.Default.Close, contentDescription = text.drop, modifier = Modifier.size(18.dp))
            }
        } else if (canEdit && tab.canAdd) {
            IconButton(onClick = onAdd) {
                Icon(Icons.Default.Add, contentDescription = text.add, modifier = Modifier.size(18.dp))
            }
        }
    }
}

/**
 * How a page stands, in the words every app uses. Apps that use the after-run states (used,
 * added, not used) pass their own label for those and fall back to this one.
 */
@Composable
fun researchTabLabel(tab: ResearchTab): String =
    when (tab.state) {
        ResearchTabState.READING -> stringResource(R.string.web_research_tab_reading)
        ResearchTabState.NO_PRICE -> stringResource(R.string.web_research_tab_no_price)
        ResearchTabState.NEEDS_YOU ->
            tab.note?.let { stringResource(R.string.web_research_tab_needs_you, it) } ?: stringResource(R.string.web_research_tab_needs_you_plain)
        ResearchTabState.GONE -> stringResource(R.string.web_research_tab_gone)
        ResearchTabState.SET_ASIDE ->
            listOfNotNull(
                tab.note?.takeIf { it.isNotBlank() }?.let { stringResource(R.string.web_research_tab_set_aside, it) }
                    ?: stringResource(R.string.web_research_tab_set_aside_plain),
                tab.price?.let { stringResource(R.string.web_research_tab_price, it) },
            ).joinToString(" · ")
        ResearchTabState.PRICED, ResearchTabState.NOT_USED, ResearchTabState.USED, ResearchTabState.ADDED ->
            stringResource(R.string.web_research_tab_priced, tab.price ?: 0.0)
    }

@Composable
private fun tabStateColor(state: ResearchTabState) =
    when (state) {
        ResearchTabState.USED, ResearchTabState.ADDED, ResearchTabState.PRICED -> MaterialTheme.colorScheme.primary
        ResearchTabState.NEEDS_YOU -> MaterialTheme.colorScheme.tertiary
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

/**
 * One tray page in the app's own browser, shown to you: you can scroll it, sign in if the site
 * asks, and tap Use this page to add the listing's price. It reads the page only when you tap.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun ResearchBrowserDialog(
    tab: ResearchTab,
    text: ResearchTrayText,
    /** False while a run is under way: its result, saved when it ends, would drop an added page. */
    canUse: Boolean,
    onDismiss: () -> Unit,
    onUsePage: (url: String, data: ListingPageData?) -> Unit,
) {
    var webView by remember { mutableStateOf<WebView?>(null) }
    var reading by remember { mutableStateOf(false) }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxSize()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = listOf(tab.marketplace, tab.title).filter { it.isNotBlank() }.joinToString(" · "),
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).padding(start = 8.dp),
                    )
                    TextButton(onClick = onDismiss) { Text(stringResource(R.string.web_research_browser_close)) }
                }
                HorizontalDivider()
                AndroidView(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    factory = { context ->
                        WebView(context).apply {
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.allowFileAccess = false
                            settings.allowContentAccess = false
                            webViewClient =
                                object : WebViewClient() {
                                    // Web pages only: no other apps or schemes.
                                    override fun shouldOverrideUrlLoading(
                                        view: WebView,
                                        request: WebResourceRequest,
                                    ): Boolean = request.url.scheme !in setOf("https", "http")

                                    // Android shut down the page process to free memory: close the
                                    // page rather than let the app close with it.
                                    override fun onRenderProcessGone(
                                        view: WebView,
                                        detail: RenderProcessGoneDetail,
                                    ): Boolean {
                                        webView = null
                                        onDismiss()
                                        return true
                                    }
                                }
                            loadUrl(tab.url)
                            webView = this
                        }
                    },
                    onRelease = { it.destroy() },
                )
                HorizontalDivider()
                Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = if (canUse) text.browserHint else text.browserWait,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Button(
                        onClick = {
                            val view = webView ?: return@Button
                            reading = true
                            view.evaluateJavascript(LISTING_EXTRACT_SCRIPT) { json ->
                                reading = false
                                val data = runCatching { parseListingPage(json.orEmpty()) }.getOrNull()
                                onUsePage(view.url ?: tab.url, data)
                            }
                        },
                        enabled = canUse && !reading,
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.extraSmall,
                    ) {
                        Text(if (reading) stringResource(R.string.web_research_browser_reading) else text.use)
                    }
                }
            }
        }
    }
}
