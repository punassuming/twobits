package com.shelfsnap.app.ui.itemdetail

import android.annotation.SuppressLint
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Language
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.shelfsnap.app.R
import com.shelfsnap.app.data.model.ResearchTab
import com.shelfsnap.app.data.model.ResearchTabState
import com.shelfsnap.app.data.remote.search.LISTING_EXTRACT_SCRIPT
import com.shelfsnap.app.data.remote.search.ListingPageData
import com.shelfsnap.app.data.remote.search.parseListingPage

/**
 * The research tray on the Market tab: the pages Deep research opened in the in-app browser. While
 * a run reads them it shows each page's state live; afterwards it stays with the result and says
 * how each page counted. Tapping a page opens it in [ResearchBrowserDialog].
 */
@Composable
internal fun ResearchTraySection(
    tabs: List<ResearchTab>,
    live: Boolean,
    onOpen: (ResearchTab) -> Unit,
    onDrop: (ResearchTab) -> Unit,
    onAdd: (ResearchTab) -> Unit,
) {
    if (tabs.isEmpty()) return
    var expanded by remember { mutableStateOf(live) }
    val open = live || expanded
    Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(enabled = !live) { expanded = !expanded },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Default.Language, contentDescription = null, modifier = Modifier.size(18.dp))
                Text(
                    text = if (live) stringResource(R.string.research_tray_live_title) else pluralStringResource(R.plurals.research_tray_title, tabs.size, tabs.size),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                if (live) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                } else {
                    Icon(Icons.Default.ExpandMore, contentDescription = null, modifier = Modifier.size(18.dp).rotate(if (open) 180f else 0f))
                }
            }
            if (open) {
                Text(
                    text = stringResource(if (live) R.string.research_tray_live_hint else R.string.research_tray_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                tabs.forEach { tab ->
                    ResearchTabRow(tab, canEdit = !live, onOpen = { onOpen(tab) }, onDrop = { onDrop(tab) }, onAdd = { onAdd(tab) })
                }
            }
        }
    }
}

@Composable
private fun ResearchTabRow(
    tab: ResearchTab,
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
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = listOf(tab.marketplace, tab.title.ifBlank { tab.url.substringAfter("://") }).joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = tabStateLabel(tab),
                style = MaterialTheme.typography.bodySmall,
                color = tabStateColor(tab.state),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (canEdit && (tab.state == ResearchTabState.USED || tab.state == ResearchTabState.ADDED)) {
            IconButton(onClick = onDrop) {
                Icon(Icons.Default.Close, contentDescription = stringResource(R.string.research_tab_drop), modifier = Modifier.size(18.dp))
            }
        } else if (canEdit && tab.canAdd) {
            IconButton(onClick = onAdd) {
                Icon(Icons.Default.Add, contentDescription = stringResource(R.string.research_tab_add), modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
private fun tabStateLabel(tab: ResearchTab): String =
    when (tab.state) {
        ResearchTabState.READING -> stringResource(R.string.research_tab_reading)
        ResearchTabState.PRICED -> stringResource(R.string.research_tab_priced, tab.price ?: 0.0)
        ResearchTabState.NO_PRICE -> stringResource(R.string.research_tab_no_price)
        ResearchTabState.NOT_USED -> stringResource(R.string.research_tab_not_used, tab.price ?: 0.0)
        ResearchTabState.NEEDS_YOU ->
            tab.note?.let { stringResource(R.string.research_tab_needs_you, it) } ?: stringResource(R.string.research_tab_needs_you_plain)
        ResearchTabState.GONE -> stringResource(R.string.research_tab_gone)
        ResearchTabState.USED ->
            if (tab.otherModel) {
                stringResource(R.string.research_tab_used_other_model, tab.price ?: 0.0)
            } else {
                stringResource(R.string.research_tab_used, tab.price ?: 0.0)
            }
        ResearchTabState.SET_ASIDE ->
            listOfNotNull(
                tab.note?.takeIf { it.isNotBlank() }?.let { stringResource(R.string.research_tab_set_aside, it) }
                    ?: stringResource(R.string.research_tab_set_aside_plain),
                tab.price?.let { stringResource(R.string.research_tab_price, it) },
            ).joinToString(" · ")
        ResearchTabState.ADDED -> stringResource(R.string.research_tab_added, tab.price ?: 0.0)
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
internal fun ResearchBrowserDialog(
    tab: ResearchTab,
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
                    TextButton(onClick = onDismiss) { Text(stringResource(R.string.research_browser_close)) }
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
                        text = stringResource(if (canUse) R.string.research_browser_hint else R.string.research_browser_wait),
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
                        Text(stringResource(if (reading) R.string.research_browser_reading else R.string.research_browser_use))
                    }
                }
            }
        }
    }
}
