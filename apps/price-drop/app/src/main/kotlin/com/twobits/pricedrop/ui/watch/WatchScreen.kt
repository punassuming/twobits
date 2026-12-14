package com.twobits.pricedrop.ui.watch

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ConfirmationNumber
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.South
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import com.twobits.design.components.AppChipRow
import com.twobits.design.components.AppEmptyState
import com.twobits.design.components.showUndoSnackbar
import com.twobits.design.twoBitsContentWidth
import com.twobits.pricedrop.data.model.WatchedProduct
import java.text.NumberFormat
import java.util.Locale
import java.util.concurrent.TimeUnit

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WatchScreen(
    onNavigateToProduct: (Long) -> Unit,
    onNavigateToDrops: () -> Unit,
    onNavigateToSearch: () -> Unit,
    onNavigateToBarcode: () -> Unit,
    onNavigateToAsk: () -> Unit,
    onNavigateToSettings: () -> Unit,
    viewModel: WatchViewModel = hiltViewModel(),
) {
    val watchlist by viewModel.watchlist.collectAsState()
    val totalCount by viewModel.totalCount.collectAsState()
    val dropCount by viewModel.activeDropCount.collectAsState()
    val filter by viewModel.activeFilter.collectAsState()
    val refreshingId by viewModel.refreshingId.collectAsState()
    val belowTargetCount by viewModel.belowTargetCount.collectAsState()
    val couponCount by viewModel.couponCount.collectAsState()
    val couponCodes by viewModel.couponCodes.collectAsState()
    val userMessage by viewModel.userMessage.collectAsState()
    var showAddSheet by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(userMessage) {
        val message = userMessage ?: return@LaunchedEffect
        when (message) {
            is WatchMessage.Removed -> {
                val undo =
                    snackbarHostState.showUndoSnackbar(
                        message = "Removed “${message.product.title.ellipsize(MAX_SNACKBAR_TITLE_CHARS)}”",
                    )
                if (undo) viewModel.undoRemove(message.product)
            }

            is WatchMessage.RefreshFailed -> {
                val result =
                    snackbarHostState.showSnackbar(
                        message = "Couldn't check prices. Check your connection and try again.",
                        actionLabel = "Retry",
                        duration = SnackbarDuration.Long,
                    )
                if (result == SnackbarResult.ActionPerformed) viewModel.refreshItem(message.productId, force = true)
            }
        }
        viewModel.messageShown(message)
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("PriceDrop", fontWeight = FontWeight.SemiBold)
                        if (totalCount > 0) {
                            Text(
                                "$totalCount tracked · $belowTargetCount below target",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                },
                actions = {
                    IconButton(onClick = onNavigateToDrops) {
                        BadgedBox(badge = { if (dropCount > 0) Badge { Text("$dropCount") } }) {
                            Icon(Icons.Filled.Notifications, contentDescription = "Drops")
                        }
                    }
                    IconButton(onClick = onNavigateToSettings) {
                        Icon(Icons.Filled.Settings, contentDescription = "Settings")
                    }
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { showAddSheet = true },
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                text = { Text("Add or ask") },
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
            if (belowTargetCount > 0) {
                BelowTargetStrip(count = belowTargetCount, onClick = onNavigateToDrops)
            }
            if (totalCount > 0) {
                val filters = listOf("All", "Below target", "Coupons", "Needs check", "Paused")
                val counts = mapOf("Below target" to belowTargetCount, "Coupons" to couponCount)
                AppChipRow(verticalPadding = 8.dp) {
                    filters.forEach { chip ->
                        val count = counts[chip] ?: 0
                        FilterChip(
                            selected = filter == chip,
                            onClick = { viewModel.setFilter(chip) },
                            label = { Text(if (count > 0) "$chip $count" else chip) },
                        )
                    }
                }
            }
            if (watchlist.isEmpty()) {
                if (totalCount == 0) {
                    AppEmptyState(
                        icon = Icons.Filled.Bookmark,
                        title = "Watch your first product",
                        subtitle =
                            "Search by name or URL, scan a barcode, or ask AI — " +
                                "PriceDrop alerts you when the price falls.",
                        primaryActionLabel = "Add your first product",
                        onPrimaryAction = { showAddSheet = true },
                    )
                } else {
                    AppEmptyState(
                        icon = Icons.Filled.Search,
                        title = "No products match this filter",
                        primaryActionLabel = "Show all",
                        onPrimaryAction = { viewModel.setFilter("All") },
                    )
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(watchlist, key = { it.id }) { product ->
                        WatchCard(
                            product = product,
                            couponCode = couponCodes[product.id],
                            isRefreshing = refreshingId == product.id,
                            onClick = { onNavigateToProduct(product.id) },
                            onRemove = { viewModel.removeItem(product.id) },
                            onPause = { viewModel.pauseItem(product.id) },
                            onResume = { viewModel.resumeItem(product.id) },
                            onRefresh = { viewModel.refreshItem(product.id) },
                        )
                    }
                }
            }
        }
    }

    if (showAddSheet) {
        AddOrAskSheet(
            onDismiss = { showAddSheet = false },
            onSearch = {
                showAddSheet = false
                onNavigateToSearch()
            },
            onBarcode = {
                showAddSheet = false
                onNavigateToBarcode()
            },
            onAsk = {
                showAddSheet = false
                onNavigateToAsk()
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WatchCard(
    product: WatchedProduct,
    couponCode: String?,
    isRefreshing: Boolean,
    onClick: () -> Unit,
    onRemove: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onRefresh: () -> Unit,
) {
    val fmt = NumberFormat.getCurrencyInstance(Locale.US)
    val context = LocalContext.current
    val pctChange =
        if (product.trackedHigh > 0 && product.currentPrice > 0) {
            ((product.currentPrice - product.trackedHigh) / product.trackedHigh * 100).toInt()
        } else {
            0
        }
    val isBelowTarget = product.isBelowTarget()
    val primary = MaterialTheme.colorScheme.primary
    var menuExpanded by remember { mutableStateOf(false) }

    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        border = BorderStroke(1.5.dp, if (isBelowTarget) primary.copy(alpha = 0.27f) else Color.Transparent),
    ) {
        Column(Modifier.padding(start = 14.dp, end = 4.dp, top = 12.dp, bottom = 12.dp)) {
            if (isBelowTarget) {
                val savings = product.targetPrice!! - product.currentPrice
                BelowTargetBanner(
                    text = "Below target · save ${fmt.format(savings)}",
                    modifier = Modifier.padding(end = 10.dp, bottom = 10.dp),
                )
            }
            Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ProductThumb(product = product, size = 56.dp)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        product.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val subtitle = listOf(product.brand, product.retailerName()).filter { it.isNotBlank() }.joinToString(" · ")
                    if (subtitle.isNotEmpty()) {
                        Text(
                            subtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 3.dp),
                        verticalAlignment = Alignment.Bottom,
                    ) {
                        Text(
                            if (product.currentPrice > 0) fmt.format(product.currentPrice) else "—",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = if (isBelowTarget) primary else MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            softWrap = false,
                        )
                        if (product.targetPrice != null) {
                            Text(
                                "target ${fmt.format(product.targetPrice)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.End,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f).padding(start = 6.dp, bottom = 3.dp),
                            )
                        }
                    }
                    FlowRow(
                        modifier = Modifier.padding(top = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (pctChange < 0) PriceMovement(pctChange)
                        if (couponCode != null) CouponBadge(couponCode)
                        if (product.source.isNotBlank()) SourceBadge(sourceLabel(product.source))
                        if (!product.isActive) PlainBadge("Paused")
                    }
                    if (product.lastCheckedAt == 0L || isRefreshing) {
                        LastCheckedRow(product = product, isRefreshing = isRefreshing, onRefresh = onRefresh)
                    }
                }
                Box {
                    IconButton(onClick = { menuExpanded = true }, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Filled.MoreVert, contentDescription = "More options", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    WatchCardMenu(
                        expanded = menuExpanded,
                        product = product,
                        isRefreshing = isRefreshing,
                        onDismiss = { menuExpanded = false },
                        onRefresh = onRefresh,
                        onPause = onPause,
                        onResume = onResume,
                        onOpenRetailer = { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(product.productUrl))) },
                        onRemove = onRemove,
                    )
                }
            }
        }
    }
}

@Composable
private fun WatchCardMenu(
    expanded: Boolean,
    product: WatchedProduct,
    isRefreshing: Boolean,
    onDismiss: () -> Unit,
    onRefresh: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onOpenRetailer: () -> Unit,
    onRemove: () -> Unit,
) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        DropdownMenuItem(
            text = { Text("Refresh now") },
            leadingIcon = {
                if (isRefreshing) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                } else {
                    Icon(Icons.Filled.Refresh, contentDescription = null)
                }
            },
            onClick = {
                onDismiss()
                onRefresh()
            },
        )
        if (product.isActive) {
            DropdownMenuItem(
                text = { Text("Pause tracking") },
                leadingIcon = { Icon(Icons.Filled.Pause, contentDescription = null) },
                onClick = {
                    onDismiss()
                    onPause()
                },
            )
        } else {
            DropdownMenuItem(
                text = { Text("Resume tracking") },
                leadingIcon = { Icon(Icons.Filled.PlayArrow, contentDescription = null) },
                onClick = {
                    onDismiss()
                    onResume()
                },
            )
        }
        if (product.productUrl.isNotBlank()) {
            DropdownMenuItem(
                text = { Text("Open retailer") },
                leadingIcon = { Icon(Icons.Filled.OpenInBrowser, contentDescription = null) },
                onClick = {
                    onDismiss()
                    onOpenRetailer()
                },
            )
        }
        DropdownMenuItem(
            text = { Text("Remove") },
            leadingIcon = { Icon(Icons.Filled.Close, contentDescription = null) },
            onClick = {
                onDismiss()
                onRemove()
            },
        )
    }
}

/** Primary-tinted strip at the top of a below-target card. */
@Composable
private fun BelowTargetBanner(
    text: String,
    modifier: Modifier = Modifier,
) {
    val primary = MaterialTheme.colorScheme.primary
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(8.dp),
        color = primary.copy(alpha = 0.09f),
        contentColor = primary,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(Icons.Filled.South, contentDescription = null, modifier = Modifier.size(13.dp))
            Text(text, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
        }
    }
}

/**
 * Square initial tile standing in for a product photo (the app loads no remote images). Its tint
 * is picked from the category so the same kind of product keeps the same colour.
 */
@Composable
internal fun ProductThumb(
    product: WatchedProduct,
    size: Dp,
) {
    val scheme = MaterialTheme.colorScheme
    val palette = listOf(scheme.primary, scheme.secondary, scheme.tertiary, scheme.onSurfaceVariant)
    val key = product.category.ifBlank { product.brand }.lowercase()
    val tint = palette[Math.floorMod(key.hashCode(), palette.size)]
    val initial = (product.brand.ifBlank { product.title }).trim().firstOrNull()?.uppercaseChar() ?: 'P'
    Box(
        modifier =
            Modifier
                .size(size)
                .clip(RoundedCornerShape(12.dp))
                .background(tint.copy(alpha = 0.16f))
                .border(1.dp, tint.copy(alpha = 0.2f), RoundedCornerShape(12.dp)),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            initial.toString(),
            color = tint,
            fontWeight = FontWeight.Bold,
            fontSize = (size.value * 0.4f).sp,
        )
    }
}

@Composable
private fun PriceMovement(pct: Int) {
    val color = MaterialTheme.colorScheme.secondary
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        Icon(Icons.Filled.South, contentDescription = null, tint = color, modifier = Modifier.size(12.dp))
        Text(
            "${-pct}% vs high",
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            color = color,
        )
    }
}

@Composable
private fun CouponBadge(code: String) {
    val color = MaterialTheme.colorScheme.secondary
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = color.copy(alpha = 0.09f),
        contentColor = color,
        border = BorderStroke(1.dp, color.copy(alpha = 0.2f)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(Icons.Filled.ConfirmationNumber, contentDescription = null, modifier = Modifier.size(11.dp))
            Text(code, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun SourceBadge(label: String) {
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Icon(Icons.Filled.Storefront, contentDescription = null, modifier = Modifier.size(11.dp))
            Text(label, style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun PlainBadge(label: String) {
    Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** Seller, else the first listed retailer, else the product link's host. */
private fun WatchedProduct.retailerName(): String =
    seller
        .ifBlank {
            retailers
                .split(',')
                .firstOrNull()
                ?.trim()
                .orEmpty()
        }.ifBlank {
            runCatching {
                Uri
                    .parse(productUrl)
                    .host
                    .orEmpty()
                    .removePrefix("www.")
            }.getOrDefault("")
        }

/** Short, readable name for where the current price came from. */
internal fun sourceLabel(source: String): String =
    when (source.lowercase()) {
        "rainforest", "amazon", "amazon_api" -> "Amazon API"
        "manual" -> "Manual"
        "pro" -> "TwoBits"
        "serpapi", "searchapi", "serper", "brave", "web" -> "Web search"
        "ai", "openai" -> "AI"
        else -> source.replaceFirstChar { it.uppercase() }
    }

/** "N items below target price" strip under the top bar; opens Drops. */
@Composable
private fun BelowTargetStrip(
    count: Int,
    onClick: () -> Unit,
) {
    val primary = MaterialTheme.colorScheme.primary
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 4.dp),
        shape = RoundedCornerShape(12.dp),
        color = primary.copy(alpha = 0.09f),
        contentColor = primary,
        border = BorderStroke(1.dp, primary.copy(alpha = 0.2f)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(Icons.Filled.LocalFireDepartment, contentDescription = null, modifier = Modifier.size(16.dp))
            Text(
                if (count == 1) "1 item below target price" else "$count items below target price",
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.weight(1f),
            )
            Icon(Icons.Filled.ChevronRight, contentDescription = null, modifier = Modifier.size(16.dp))
        }
    }
}

private const val MAX_SNACKBAR_TITLE_CHARS = 40

private fun String.ellipsize(maxChars: Int): String = if (length <= maxChars) this else take(maxChars - 1).trimEnd() + "…"

@Composable
private fun LastCheckedRow(
    product: WatchedProduct,
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
) {
    val now = System.currentTimeMillis()
    val lastCheckedLabel =
        when {
            product.lastCheckedAt == 0L -> {
                "Not checked yet — tap to check now"
            }

            else -> {
                val diffMs = now - product.lastCheckedAt
                val relative =
                    when {
                        diffMs < TimeUnit.MINUTES.toMillis(2) -> "just now"
                        diffMs < TimeUnit.HOURS.toMillis(1) -> "${TimeUnit.MILLISECONDS.toMinutes(diffMs)}m ago"
                        diffMs < TimeUnit.DAYS.toMillis(1) -> "${TimeUnit.MILLISECONDS.toHours(diffMs)}h ago"
                        else -> "${TimeUnit.MILLISECONDS.toDays(diffMs)}d ago"
                    }
                "Last checked $relative"
            }
        }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (isRefreshing) {
            CircularProgressIndicator(modifier = Modifier.size(12.dp), strokeWidth = 1.5.dp)
        } else {
            IconButton(onClick = onRefresh, modifier = Modifier.size(20.dp)) {
                Icon(Icons.Filled.Refresh, contentDescription = "Refresh", modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Text(
            lastCheckedLabel,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddOrAskSheet(
    onDismiss: () -> Unit,
    onSearch: () -> Unit,
    onBarcode: () -> Unit,
    onAsk: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier.padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                "Add or ask",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 8.dp),
            )
            Spacer(Modifier.height(8.dp))
            listOf(
                Triple(Icons.Filled.Search, "Search by name or URL", onSearch),
                Triple(Icons.Filled.QrCodeScanner, "Scan barcode", onBarcode),
                Triple(Icons.Filled.AutoAwesome, "Ask AI", onAsk),
            ).forEach { (icon, label, action) ->
                ListItem(
                    leadingContent = { Icon(icon, contentDescription = null) },
                    headlineContent = { Text(label) },
                    modifier = Modifier.clickable { action() },
                )
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}
