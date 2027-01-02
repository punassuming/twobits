package com.twobits.pricedrop.ui.product

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.patrykandpatrick.vico.compose.cartesian.CartesianChartHost
import com.patrykandpatrick.vico.compose.cartesian.layer.dashed
import com.patrykandpatrick.vico.compose.cartesian.layer.point
import com.patrykandpatrick.vico.compose.cartesian.layer.rememberLine
import com.patrykandpatrick.vico.compose.cartesian.layer.rememberLineCartesianLayer
import com.patrykandpatrick.vico.compose.cartesian.rememberCartesianChart
import com.patrykandpatrick.vico.compose.cartesian.rememberVicoScrollState
import com.patrykandpatrick.vico.compose.cartesian.rememberVicoZoomState
import com.patrykandpatrick.vico.compose.common.component.rememberShapeComponent
import com.patrykandpatrick.vico.compose.common.fill
import com.patrykandpatrick.vico.core.cartesian.Zoom
import com.patrykandpatrick.vico.core.cartesian.data.CartesianChartModelProducer
import com.patrykandpatrick.vico.core.cartesian.data.lineSeries
import com.patrykandpatrick.vico.core.cartesian.layer.LineCartesianLayer
import com.patrykandpatrick.vico.core.common.shape.CorneredShape
import com.twobits.design.components.AppLoadingState
import com.twobits.design.components.TwoBitsTopAppBar
import com.twobits.design.twoBitsContentWidth
import com.twobits.pricedrop.data.model.Activity
import com.twobits.pricedrop.data.model.ActivityType
import com.twobits.pricedrop.data.model.Coupon
import com.twobits.pricedrop.data.model.CouponState
import com.twobits.pricedrop.data.model.DiscountType
import com.twobits.pricedrop.data.model.Offer
import com.twobits.pricedrop.data.model.PriceEvent
import com.twobits.pricedrop.data.model.PriceObservationEntity
import com.twobits.pricedrop.data.model.SourceState
import com.twobits.pricedrop.data.model.WatchedProduct
import com.twobits.pricedrop.data.research.PAGE_MISSED
import com.twobits.pricedrop.data.research.PAGE_SOURCE
import com.twobits.pricedrop.data.research.RESEARCH_SOURCE
import com.twobits.pricedrop.data.research.conditionLabel
import com.twobits.pricedrop.domain.EffectivePrice
import com.twobits.pricedrop.domain.tracking.TrackedOffer
import com.twobits.pricedrop.ui.watch.ProductThumb
import com.twobits.webresearch.ResearchBrowserDialog
import com.twobits.webresearch.ResearchTab
import com.twobits.webresearch.ResearchTabState
import com.twobits.webresearch.ResearchTraySection
import com.twobits.webresearch.ResearchTrayText
import com.twobits.webresearch.isSecondHand
import com.twobits.webresearch.researchTabLabel
import kotlinx.coroutines.launch
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

private enum class ChartRange(
    val label: String,
    val millis: Long?,
) {
    WEEK("7D", TimeUnit.DAYS.toMillis(7)),
    MONTH("30D", TimeUnit.DAYS.toMillis(30)),
    QUARTER("90D", TimeUnit.DAYS.toMillis(90)),
    ALL("All", null),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProductDetailScreen(
    productId: Long,
    onNavigateBack: () -> Unit,
    viewModel: ProductDetailViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsState()
    LaunchedEffect(productId) { viewModel.load(productId) }

    val fmt = NumberFormat.getCurrencyInstance(Locale.US)
    var showTargetEditor by remember { mutableStateOf(false) }
    var showUsedTargetEditor by remember { mutableStateOf(false) }
    var showModelNumberEditor by remember { mutableStateOf(false) }
    var showCouponEditor by remember { mutableStateOf(false) }
    var openResearchTab by remember { mutableStateOf<ResearchTab?>(null) }
    var tab by remember { mutableStateOf(DetailTab.PRICE) }
    LaunchedEffect(tab) { viewModel.showingSources(productId, tab == DetailTab.SOURCES) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(uiState.refreshError) {
        val error = uiState.refreshError ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(error)
        viewModel.clearRefreshError()
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TwoBitsTopAppBar(
                title = uiState.product?.title ?: "Product",
                subtitle = uiState.product?.let { "Added ${addedDate(it.addedAt)}" },
                onNavigateBack = onNavigateBack,
                actions = {
                    IconButton(onClick = { viewModel.refresh(productId) }, enabled = !uiState.isRefreshing) {
                        if (uiState.isRefreshing) {
                            CircularProgressIndicator(modifier = Modifier.height(20.dp).padding(2.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Filled.Refresh, contentDescription = "Refresh")
                        }
                    }
                    IconButton(onClick = { showTargetEditor = true }) {
                        Icon(Icons.Filled.Edit, contentDescription = "Edit target")
                    }
                },
            )
        },
    ) { padding ->
        if (uiState.isLoading) {
            AppLoadingState(Modifier.padding(padding).fillMaxSize())
            return@Scaffold
        }
        val product = uiState.product ?: return@Scaffold
        val context = LocalContext.current
        val scope = rememberCoroutineScope()

        LazyColumn(
            modifier =
                Modifier
                    .padding(padding)
                    .fillMaxSize()
                    .wrapContentWidth(Alignment.CenterHorizontally)
                    .twoBitsContentWidth(),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                ProductHeaderCard(
                    product = product,
                    fmt = fmt,
                    onBuy = { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(product.productUrl))) },
                    onToggleActive = { viewModel.toggleActive(productId) },
                )
            }
            item {
                TabRow(selectedTabIndex = tab.ordinal) {
                    Tab(selected = tab == DetailTab.PRICE, onClick = { tab = DetailTab.PRICE }, text = { Text("Price") })
                    Tab(selected = tab == DetailTab.SOURCES, onClick = { tab = DetailTab.SOURCES }, text = { Text(sourcesTabLabel(uiState.newSources.size)) })
                }
            }
            if (tab == DetailTab.SOURCES) {
                item {
                    ResearchPricesSection(
                        uiState = uiState,
                        onResearch = { viewModel.research(productId) },
                        onAiReview = viewModel::setAiReview,
                        onOpen = { openResearchTab = it },
                        onWatch = { viewModel.watchPage(productId, it) },
                        onStopWatching = { url -> viewModel.stopWatchingPage(productId, url) },
                        onShareDetails = { shareResearchRun(context, viewModel, productId, scope) },
                    )
                }
                // Found sources: research finds and store-search offers, to pin or dismiss (Dec 30 plan).
                val found = foundSourceOffers(uiState.offers)
                if (found.isNotEmpty()) {
                    item { SectionHeader("Found") }
                    item {
                        Text(
                            "Not checked until you pin one. Dismissed pages aren't offered again.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    items(found.filter { !isSecondHand(it.condition) }, key = { "offer-${it.id}" }) { offer ->
                        FoundSourceRow(
                            offer = offer,
                            fmt = fmt,
                            isNew = offer.url in uiState.newSources,
                            canPin = offer.url.isNotBlank() && !uiState.isResearching,
                            onPin = { viewModel.pinSource(productId, offer) },
                            onDismiss = { viewModel.dismissSource(productId, offer.url) },
                        )
                    }
                    // Used prices in their own group, never the item's price (Dec 30 plan, section 4).
                    val used = found.filter { isSecondHand(it.condition) }.sortedBy { it.effectivePrice }
                    if (used.isNotEmpty()) {
                        item { SectionHeader("Used and refurbished") }
                        items(used, key = { "offer-${it.id}" }) { offer ->
                            FoundSourceRow(
                                offer = offer,
                                fmt = fmt,
                                isNew = offer.url in uiState.newSources,
                                canPin = offer.url.isNotBlank() && !uiState.isResearching,
                                onPin = { viewModel.pinSource(productId, offer) },
                                onDismiss = { viewModel.dismissSource(productId, offer.url) },
                            )
                        }
                    }
                }
                item { Spacer(Modifier.height(80.dp)) }
                return@LazyColumn
            }
            cheaperElsewhere(product, uiState.offers)?.let { offer ->
                item {
                    Card(
                        onClick = { tab = DetailTab.SOURCES },
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                    ) {
                        Text(
                            "Cheaper elsewhere: ${fmt.format(offer.effectivePrice)} at ${offer.retailer}, which you don't track yet. Pin it on the Sources tab.",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(12.dp),
                        )
                    }
                }
            }
            // A line per tracked store, not only the cheapest store's price (Rich, Dec 31).
            val trackedStores =
                uiState.offers
                    .filter { it.source == PAGE_SOURCE && it.state != SourceState.DISMISSED }
                    .map { storeKey(it.retailer) }
                    .toSet()
            // Research's lowest used price gets a line of its own next to the stores (Dec 30 plan).
            val chartStores = if (trackedStores.isEmpty()) trackedStores else trackedStores + USED_LINE_KEY
            val storeLineCount = storeTrends(uiState.storeHistory, preferredStores = chartStores).size
            val showHistory = uiState.priceHistory.size >= 2 || storeLineCount >= 2
            if (!showHistory && product.asin.isBlank()) {
                item {
                    Text(
                        "Price history starts when you added this item. PriceDrop has no earlier prices for stores other than Amazon.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (showHistory) {
                item {
                    PriceHistoryCard(
                        history = uiState.priceHistory,
                        storeHistory = uiState.storeHistory,
                        trackedStores = chartStores,
                        addedAt = product.addedAt,
                        hasOutsideHistorySource = product.asin.isNotBlank(),
                        targetPrice = product.targetPrice,
                        trackedLow = product.trackedLow.takeIf { it < Double.MAX_VALUE },
                        trackedAvg = product.trackedAvg.takeIf { it > 0.0 },
                        trackedHigh = product.trackedHigh.takeIf { it > 0.0 },
                        fmt = fmt,
                    )
                }
            }
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SectionHeader("Promotions")
                    TextButton(onClick = { showCouponEditor = true }) { Text("Add code") }
                }
            }
            if (uiState.coupons.isNotEmpty()) {
                items(uiState.coupons, key = { "coupon-${it.id}" }) { coupon ->
                    CouponCard(coupon = coupon)
                }
            }
            if (uiState.drops.isNotEmpty()) {
                item {
                    SectionHeader("Active drops")
                    uiState.drops.forEach { drop ->
                        Card(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(drop.type.replace('_', ' ').replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                                if (drop.newPrice != null) Text(fmt.format(drop.newPrice), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                if (drop.couponCode.isNotBlank()) Text("Code: ${drop.couponCode}", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                    TextButton(onClick = { viewModel.dismissAllDrops(productId) }) { Text("Dismiss all") }
                }
            }
            item {
                TrackingRulesCard(
                    product = product,
                    stores =
                        uiState.offers
                            .filter { it.state != SourceState.DISMISSED }
                            .map { it.retailer }
                            .distinctBy { TrackedOffer.storeKey(it) },
                    onEditTarget = { showTargetEditor = true },
                    onPinStore = { store -> viewModel.setPinnedStore(productId, store) },
                    onEditModelNumbers = { showModelNumberEditor = true },
                    trackedPages =
                        uiState.offers
                            .filter { it.source == PAGE_SOURCE && it.state != SourceState.DISMISSED }
                            .map { it.retailer }
                            .distinct(),
                )
            }
            item {
                UsedDealsCard(
                    product = product,
                    fmt = fmt,
                    onTurnOn = { showUsedTargetEditor = true },
                    onTurnOff = { viewModel.setUsedAlerts(productId, false, product.usedTargetPrice) },
                    onEditTarget = { showUsedTargetEditor = true },
                )
            }
            if (uiState.activity.isNotEmpty()) {
                item { SectionHeader("Activity") }
                items(uiState.activity, key = { "activity-${it.id}" }) { entry ->
                    ActivityRow(entry = entry)
                }
            }
            item { Spacer(Modifier.height(80.dp)) }
        }
    }

    openResearchTab?.let { tab ->
        ResearchBrowserDialog(
            tab = tab,
            text = PRICE_DROP_TRAY_TEXT,
            canUse = !uiState.isResearching,
            onDismiss = { openResearchTab = null },
            onUsePage = { url, data ->
                viewModel.watchOpenedPage(productId, url, data)
                openResearchTab = null
            },
        )
    }

    if (showUsedTargetEditor) {
        uiState.product?.let { item ->
            UsedTargetDialog(
                start = suggestedUsedTarget(item, uiState.offers),
                onSave = { target ->
                    viewModel.setUsedAlerts(productId, true, target)
                    showUsedTargetEditor = false
                },
                onDismiss = { showUsedTargetEditor = false },
            )
        }
    }
    if (showTargetEditor) {
        var input by remember { mutableStateOf(uiState.product?.targetPrice?.toString() ?: "") }
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showTargetEditor = false },
            title = { Text("Set target price") },
            text = {
                val suggestions = uiState.product?.let { targetSuggestions(it) }.orEmpty()
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    uiState.product?.currentPrice?.takeIf { it > 0.0 }?.let { now ->
                        Text("It's $%.2f now. You'll get an alert when it drops to your target.".format(now), style = MaterialTheme.typography.bodySmall)
                    }
                    OutlinedTextField(
                        value = input,
                        onValueChange = { input = it },
                        label = { Text("Target price") },
                        prefix = { Text("$") },
                        singleLine = true,
                        keyboardOptions =
                            androidx.compose.foundation.text
                                .KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    )
                    if (suggestions.isNotEmpty()) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                            suggestions.forEach { suggestion ->
                                // A dot decimal whatever the phone's language: Save reads it with toDoubleOrNull (Codex on #267).
                                val value = String.format(java.util.Locale.US, "%.2f", suggestion.price)
                                FilterChip(
                                    selected = input == value,
                                    onClick = { input = value },
                                    label = { Text("${suggestion.label} $%.2f".format(suggestion.price)) },
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                androidx.compose.material3.Button(onClick = {
                    viewModel.updateTargetPrice(productId, input.toDoubleOrNull())
                    showTargetEditor = false
                }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { showTargetEditor = false }) { Text("Cancel") }
            },
        )
    }
    if (showModelNumberEditor) {
        var input by remember {
            mutableStateOf(
                uiState.product
                    ?.equivalentPartNumbers
                    .orEmpty()
                    .replace(",", ", "),
            )
        }
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showModelNumberEditor = false },
            title = { Text("Same product, other model numbers") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Stores sometimes sell the same item under another model number, such as a retailer's own SKU. " +
                            "Offers with these numbers count as this item, and are marked as such.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    val own = listOfNotNull(uiState.product?.model?.takeIf { it.isNotBlank() }, uiState.product?.manufacturerPartNumber?.takeIf { it.isNotBlank() })
                    if (own.isNotEmpty()) {
                        Text("This product's own: ${own.distinct().joinToString(", ")}", style = MaterialTheme.typography.bodySmall)
                    }
                    OutlinedTextField(
                        value = input,
                        onValueChange = { input = it },
                        label = { Text("Model numbers, separated by commas") },
                        singleLine = true,
                    )
                    val listed = input.split(',').map { it.trim().uppercase() }.toSet()
                    val suggestions =
                        uiState.product
                            ?.let { product -> modelNumberSuggestions(product, uiState.researchTabs.filter { it.state != ResearchTabState.SET_ASIDE }.map { it.title }) }
                            .orEmpty()
                            .filter { it !in listed }
                    if (suggestions.isNotEmpty()) {
                        Text("Seen on pages found for this product: tap one to add it", style = MaterialTheme.typography.bodySmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                            suggestions.forEach { number ->
                                FilterChip(
                                    selected = false,
                                    onClick = { input = (input.split(',').map { it.trim() }.filter { it.isNotEmpty() } + number).joinToString(", ") },
                                    label = { Text(number) },
                                )
                            }
                        }
                    } else if (uiState.researchTabs.isEmpty()) {
                        Text("Run Research prices on other pages, and model numbers on the pages it finds show here.", style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                androidx.compose.material3.Button(onClick = {
                    viewModel.setEquivalentPartNumbers(productId, input.split(','))
                    showModelNumberEditor = false
                }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { showModelNumberEditor = false }) { Text("Cancel") }
            },
        )
    }
    if (showCouponEditor) {
        var code by remember { mutableStateOf("") }
        var description by remember { mutableStateOf("") }
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showCouponEditor = false },
            title = { Text("Add promotion code") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = code,
                        onValueChange = { code = it },
                        label = { Text("Code") },
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = description,
                        onValueChange = { description = it },
                        label = { Text("Description (optional)") },
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.addManualCoupon(productId, code, description)
                        showCouponEditor = false
                    },
                    enabled = code.isNotBlank(),
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { showCouponEditor = false }) { Text("Cancel") }
            },
        )
    }
}

/** Mock's header card: thumbnail and name, the price panel, then Buy now and the watch toggle. */
@Composable
private fun ProductHeaderCard(
    product: WatchedProduct,
    fmt: NumberFormat,
    onBuy: () -> Unit,
    onToggleActive: () -> Unit,
) {
    val primary = MaterialTheme.colorScheme.primary
    val target = product.targetPrice
    val currentPrice = product.currentPrice
    val isBelowTarget = target != null && currentPrice > 0 && currentPrice <= target
    val aboveTarget = target != null && currentPrice > 0 && currentPrice > target
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
                ProductThumb(product = product, size = 72.dp)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(product.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    val identity = listOf(product.brand, product.model).filter { it.isNotBlank() }.joinToString(" · ")
                    if (identity.isNotEmpty()) {
                        Text(identity, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = if (isBelowTarget) primary.copy(alpha = 0.07f) else MaterialTheme.colorScheme.surfaceVariant,
                border = if (isBelowTarget) BorderStroke(1.dp, primary.copy(alpha = 0.2f)) else null,
            ) {
                Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        if (currentPrice > 0) fmt.format(currentPrice) else "No price yet",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        color = if (isBelowTarget) primary else MaterialTheme.colorScheme.onSurface,
                    )
                    val extras = product.shipping + product.fees
                    if (extras > 0.0) {
                        val effective = EffectivePrice.compute(base = currentPrice, shipping = product.shipping, fees = product.fees)
                        Text(
                            "Effective ${fmt.format(effective)} incl. ${fmt.format(extras)} shipping & fees",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (target != null && currentPrice > 0) {
                        val diff = currentPrice - target
                        val verdict =
                            when {
                                diff > 0 -> "${fmt.format(diff)} above your target"
                                diff < 0 -> "${fmt.format(-diff)} below your target"
                                else -> "Right at your target"
                            }
                        Text(
                            verdict,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = if (isBelowTarget) primary else MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        if (target != null) PriceLabel("Target", fmt.format(target))
                        product.trackedLow.takeIf { it < Double.MAX_VALUE }?.let { PriceLabel("All-time low", fmt.format(it)) }
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (product.productUrl.isNotBlank()) {
                    if (aboveTarget) {
                        // Demoted while the price hasn't met the user's own target.
                        OutlinedButton(onClick = onBuy, modifier = Modifier.weight(1.4f)) { Text("Buy now", maxLines = 1) }
                    } else {
                        Button(onClick = onBuy, modifier = Modifier.weight(1.4f)) { Text("Buy now", maxLines = 1) }
                    }
                }
                OutlinedButton(
                    onClick = onToggleActive,
                    modifier = Modifier.weight(1f),
                    colors =
                        if (product.isActive) {
                            ButtonDefaults.outlinedButtonColors(containerColor = MaterialTheme.colorScheme.primaryContainer, contentColor = primary)
                        } else {
                            ButtonDefaults.outlinedButtonColors()
                        },
                    border = BorderStroke(1.dp, if (product.isActive) primary else MaterialTheme.colorScheme.outlineVariant),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Text(if (product.isActive) "Watching" else "Watch", maxLines = 1, softWrap = false)
                }
            }
        }
    }
}

private fun addedDate(timestamp: Long): String = SimpleDateFormat("MMM d, yyyy", Locale.US).format(Date(timestamp))

@Composable
private fun TrackingRulesCard(
    product: WatchedProduct,
    stores: List<String>,
    onEditTarget: () -> Unit,
    onPinStore: (String) -> Unit,
    onEditModelNumbers: () -> Unit,
    /** The stores of the pages an item tracked by its pages reads, for its "Stores tracked" line. */
    trackedPages: List<String> = emptyList(),
) {
    val fmt = NumberFormat.getCurrencyInstance(Locale.US)
    val alertLabel =
        when (product.alertType) {
            "below_target" -> "Below target price"
            "any_drop" -> "Any % drop"
            "coupon" -> "Coupon found"
            else -> product.alertType.replace('_', ' ')
        }
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        Column {
            Text(
                "Tracking rules",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 4.dp),
            )
            ListItem(
                headlineContent = { Text("Target price") },
                supportingContent = {
                    Text(product.targetPrice?.let { fmt.format(it) } ?: "Not set")
                },
                trailingContent = {
                    TextButton(onClick = onEditTarget) { Text("Edit") }
                },
            )
            HorizontalDivider()
            if (product.source == PAGE_SOURCE) {
                // An item tracked by its pages follows the cheapest of them; there's no store to pick,
                // so the store picker's "Picked on the next check" was wrong here (Rich, Dec 31).
                val pages =
                    trackedPages.ifEmpty {
                        product.retailers
                            .split(',')
                            .map { it.trim() }
                            .filter { it.isNotBlank() }
                            .distinct()
                    }
                ListItem(
                    headlineContent = { Text(if (pages.size == 1) "Store tracked" else "Stores tracked") },
                    supportingContent = {
                        Text(
                            when (pages.size) {
                                0 -> "The pages on the Sources tab"
                                1 -> pages.single()
                                else -> pages.joinToString(", ") + " · alerts follow the cheapest"
                            },
                        )
                    },
                )
            } else {
                TrackedStoreItem(pinnedStore = product.pinnedStore, stores = stores, onPinStore = onPinStore)
            }
            HorizontalDivider()
            ListItem(
                headlineContent = { Text("Also matches model numbers") },
                supportingContent = { Text(product.equivalentPartNumbers.replace(",", ", ").ifBlank { "None" }) },
                trailingContent = { TextButton(onClick = onEditModelNumbers) { Text("Edit") } },
            )
            HorizontalDivider()
            ListItem(
                headlineContent = { Text("Alert type") },
                supportingContent = { Text(alertLabel) },
            )
        }
    }
}

@Composable
private fun OfferRow(
    offer: Offer,
    fmt: NumberFormat,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    offer.seller.ifBlank { offer.retailer },
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                )
                val shippingLine =
                    when {
                        // Research read this from the store's own page; checks don't read it again.
                        offer.source == RESEARCH_SOURCE -> "Read on the store's page by research ${relativeTime(offer.lastCheckedAt)}"
                        !offer.shippingKnown -> "Shipping not shown, price excludes it"
                        offer.shipping > 0.0 -> "+ ${fmt.format(offer.shipping)} shipping"
                        else -> "Free shipping"
                    }
                Text(
                    shippingLine,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    fmt.format(offer.effectivePrice),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                )
                val availLabel =
                    when (offer.availability) {
                        "in_stock" -> "In stock"
                        "out_of_stock" -> "Out of stock"
                        else -> null
                    }
                if (availLabel != null) {
                    Text(
                        availLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                // An offer matched by a near model number or by title shows how sure the match is.
                if (offer.confidence in 1..99) {
                    Text(
                        "Match ${offer.confidence}%",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/** The item page's two tabs: its price, and the places that sell it (Dec 30 plan). */
private enum class DetailTab { PRICE, SOURCES }

/** "Sources", or "Sources · 2 new" while new finds wait. */
internal fun sourcesTabLabel(newCount: Int): String = if (newCount == 0) "Sources" else "Sources · $newCount new"

/** A found source with its price, a New mark when it arrived unseen, and Pin and Dismiss. */
@Composable
private fun FoundSourceRow(
    offer: Offer,
    fmt: NumberFormat,
    isNew: Boolean,
    canPin: Boolean,
    onPin: () -> Unit,
    onDismiss: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        OfferRow(offer = offer, fmt = fmt)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            conditionLabel(offer.condition).takeIf { it.isNotBlank() }?.let { label ->
                Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 4.dp))
            }
            if (isNew) {
                Text(
                    "New",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(start = 4.dp),
                )
            }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onDismiss) { Text("Dismiss") }
            TextButton(onClick = onPin, enabled = canPin) { Text("Pin") }
        }
    }
}

@Composable
private fun PriceLabel(
    label: String,
    value: String,
) {
    Column {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PriceHistoryCard(
    history: List<PriceEvent>,
    storeHistory: List<PriceObservationEntity>,
    trackedStores: Set<String>,
    addedAt: Long,
    hasOutsideHistorySource: Boolean,
    targetPrice: Double?,
    trackedLow: Double?,
    trackedAvg: Double?,
    trackedHigh: Double?,
    fmt: NumberFormat,
) {
    var range by remember { mutableStateOf(ChartRange.ALL) }
    val now = System.currentTimeMillis()
    val filtered =
        remember(history, range) {
            val cutoff = range.millis
            val subset = if (cutoff == null) history else history.filter { it.recordedAt >= now - cutoff }
            subset.ifEmpty { history }
        }
    val stores =
        remember(storeHistory, trackedStores, range) {
            val inRange = storeTrends(storeHistory, sinceMs = range.millis?.let { now - it }, preferredStores = trackedStores)
            inRange.takeIf { it.size >= 2 } ?: storeTrends(storeHistory, preferredStores = trackedStores)
        }

    Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Price history", style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ChartRange.entries.forEach { option ->
                    FilterChip(
                        selected = range == option,
                        onClick = { range = option },
                        label = { Text(option.label) },
                    )
                }
            }
            if (stores.size >= 2) {
                StoreTrendChart(stores = stores, targetPrice = targetPrice)
                StoreLegend(stores = stores, targetPrice = targetPrice, fmt = fmt)
                Text(
                    "One line per store you track. Low, Avg and High follow the cheapest store at each check.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                PriceHistoryChart(history = filtered, targetPrice = targetPrice)
                Text(
                    historyCaption(filtered, addedAt, hasOutsideHistorySource),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            MetricsRow(
                current = filtered.lastOrNull()?.price,
                low = trackedLow,
                avg = trackedAvg,
                high = trackedHigh,
                fmt = fmt,
            )
        }
    }
}

/** Says which part of the chart is PriceDrop's own checks and which is imported history. */
internal fun historyCaption(
    history: List<PriceEvent>,
    addedAt: Long,
    hasOutsideHistorySource: Boolean,
): String {
    val outside = history.count { !it.isLocal }
    val added =
        java.text.DateFormat
            .getDateInstance(java.text.DateFormat.MEDIUM)
            .format(java.util.Date(addedAt))
    return when {
        outside > 0 ->
            "Points before $added are Amazon's price history ($outside), not PriceDrop checks. Low, Avg and High use PriceDrop's own checks only."
        hasOutsideHistorySource -> "Every point is a PriceDrop check since $added."
        else -> "History starts when you added this item on $added."
    }
}

@Composable
private fun PriceHistoryChart(
    history: List<PriceEvent>,
    targetPrice: Double?,
) {
    val modelProducer = remember { CartesianChartModelProducer() }
    LaunchedEffect(history, targetPrice) {
        modelProducer.runTransaction {
            lineSeries {
                series(history.map { it.price })
                series(history.map { it.effectivePrice })
                if (targetPrice != null) series(history.map { targetPrice })
            }
        }
    }
    CartesianChartHost(
        chart = rememberCartesianChart(rememberLineCartesianLayer()),
        modelProducer = modelProducer,
        modifier = Modifier.fillMaxWidth().height(160.dp),
    )
}

/** Colours for the store lines, told apart by lightness as well as hue. */
@Composable
private fun storeColors(): List<Color> =
    listOf(
        MaterialTheme.colorScheme.primary,
        MaterialTheme.colorScheme.secondary,
        Color(0xFF89C7FF),
        MaterialTheme.colorScheme.tertiary,
        Color(0xFFC6A0F6),
    )

private const val MAX_DOTTED_CHECKS = 60

@Composable
private fun StoreTrendChart(
    stores: List<StoreTrend>,
    targetPrice: Double?,
) {
    val colors = storeColors()
    val targetColor = MaterialTheme.colorScheme.onSurfaceVariant
    val modelProducer = remember { CartesianChartModelProducer() }
    val chartSeries = remember(stores, targetPrice) { storeChartSeries(stores, targetPrice) }
    // A dot on every check crowds the line once there are dozens of them: keep only the line then,
    // except for a store with a single check, which has no line and would vanish (Codex on #288).
    val crowded = chartSeries.take(stores.size).sumOf { it.first.size } > MAX_DOTTED_CHECKS
    LaunchedEffect(chartSeries) {
        modelProducer.runTransaction {
            lineSeries { chartSeries.forEach { (x, y) -> series(x, y) } }
        }
    }
    val lines =
        stores.indices.map { i ->
            val color = colors[i % colors.size]
            LineCartesianLayer.rememberLine(
                fill = LineCartesianLayer.LineFill.single(fill(color)),
                areaFill = null,
                pointProvider =
                    if (!crowded || chartSeries[i].first.size == 1) {
                        LineCartesianLayer.PointProvider.single(
                            LineCartesianLayer.point(rememberShapeComponent(fill(color), CorneredShape.Pill), 6.dp),
                        )
                    } else {
                        null
                    },
            )
        } +
            listOfNotNull(
                targetPrice?.let {
                    LineCartesianLayer.rememberLine(
                        fill = LineCartesianLayer.LineFill.single(fill(targetColor)),
                        areaFill = null,
                        stroke = LineCartesianLayer.LineStroke.dashed(),
                    )
                },
            )
    CartesianChartHost(
        chart = rememberCartesianChart(rememberLineCartesianLayer(LineCartesianLayer.LineProvider.series(lines))),
        modelProducer = modelProducer,
        modifier = Modifier.fillMaxWidth().height(180.dp),
        // Hourly steps over weeks would scroll far past the screen: show the whole span at once.
        scrollState = rememberVicoScrollState(scrollEnabled = false),
        zoomState = rememberVicoZoomState(zoomEnabled = false, initialZoom = Zoom.Content, minZoom = Zoom.Content),
    )
}

@Composable
private fun StoreLegend(
    stores: List<StoreTrend>,
    targetPrice: Double?,
    fmt: NumberFormat,
) {
    val colors = storeColors()
    val lowest = stores.minOf { it.latest }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        stores.forEachIndexed { i, trend ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.size(10.dp).background(colors[i % colors.size], CircleShape))
                Text(trend.label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                Text(fmt.format(trend.latest), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                val gap = trend.latest - lowest
                Text(
                    if (gap < 0.005) "lowest" else "+${fmt.format(gap)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (gap < 0.005) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.width(64.dp),
                    textAlign = TextAlign.End,
                )
            }
        }
        if (targetPrice != null) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.size(width = 10.dp, height = 2.dp).background(MaterialTheme.colorScheme.onSurfaceVariant))
                Text("Your target", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                Text(fmt.format(targetPrice), style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.width(64.dp))
            }
        }
    }
}

@Composable
private fun MetricsRow(
    current: Double?,
    low: Double?,
    avg: Double?,
    high: Double?,
    fmt: NumberFormat,
) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Metric("Current", current?.let { fmt.format(it) })
        Metric("Low", low?.let { fmt.format(it) })
        Metric("Avg", avg?.let { fmt.format(it) })
        Metric("High", high?.let { fmt.format(it) })
    }
}

@Composable
private fun Metric(
    label: String,
    value: String?,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value ?: "—", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun CouponCard(coupon: Coupon) {
    val clipboard = LocalClipboardManager.current
    val state = CouponState.fromValue(coupon.state)
    val (stateLabel, stateColor) =
        when (state) {
            // Green (secondary) only for a verified-good code; untested stays neutral.
            CouponState.TESTED_VALID -> "Valid" to MaterialTheme.colorScheme.secondary

            CouponState.UNVERIFIED -> "Untested" to MaterialTheme.colorScheme.onSurfaceVariant

            CouponState.RESTRICTED -> "Restricted" to MaterialTheme.colorScheme.error

            CouponState.EXPIRED -> "Expired" to MaterialTheme.colorScheme.error
        }
    Card(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StateBadge(label = stateLabel, color = stateColor)
                Text(discountLabel(coupon), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            }
            if (coupon.description.isNotBlank()) {
                Text(coupon.description, style = MaterialTheme.typography.bodySmall)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (coupon.code.isNotBlank()) {
                    Text(coupon.code, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    IconButton(onClick = { clipboard.setText(AnnotatedString(coupon.code)) }) {
                        Icon(Icons.Filled.ContentCopy, contentDescription = "Copy code", modifier = Modifier.height(18.dp))
                    }
                } else {
                    Text(
                        coupon.applicability
                            .replace('_', ' ')
                            .lowercase()
                            .replaceFirstChar { it.uppercase() },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

private fun discountLabel(coupon: Coupon): String =
    when (DiscountType.fromValue(coupon.discountType)) {
        DiscountType.PERCENT -> "${coupon.discountValue.toInt()}% off"
        DiscountType.FIXED -> "\$${"%.2f".format(coupon.discountValue)} off"
        DiscountType.UNKNOWN -> "Coupon"
    }

@Composable
private fun StateBadge(
    label: String,
    color: Color,
) {
    Surface(shape = MaterialTheme.shapes.extraSmall, color = color.copy(alpha = 0.15f)) {
        Text(
            label,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
            style = MaterialTheme.typography.labelSmall,
            color = color,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

/**
 * The store whose price the chart and alerts follow. A different store being cheaper on one
 * check is not a price drop, so the series stays with one store unless the user picks "Any store".
 */
@Composable
private fun TrackedStoreItem(
    pinnedStore: String,
    stores: List<String>,
    onPinStore: (String) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val current =
        when (pinnedStore) {
            "" -> "Picked on the next check"
            TrackedOffer.ANY_STORE -> "Any store (cheapest)"
            else -> stores.firstOrNull { TrackedOffer.sameStore(it, pinnedStore) } ?: pinnedStore.replace('-', ' ')
        }
    ListItem(
        headlineContent = { Text("Store tracked") },
        supportingContent = { Text(current) },
        trailingContent = {
            Box {
                TextButton(onClick = { expanded = true }, enabled = stores.isNotEmpty()) { Text("Change") }
                DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                    stores.forEach { store ->
                        DropdownMenuItem(
                            text = { Text(store) },
                            onClick = {
                                expanded = false
                                onPinStore(TrackedOffer.storeKey(store))
                            },
                        )
                    }
                    DropdownMenuItem(
                        text = { Text("Any store (cheapest)") },
                        onClick = {
                            expanded = false
                            onPinStore(TrackedOffer.ANY_STORE)
                        },
                    )
                }
            }
        },
    )
}

@Composable
private fun ActivityRow(entry: Activity) {
    val label =
        when (ActivityType.fromValue(entry.type)) {
            ActivityType.ADDED -> "Added to watchlist"
            ActivityType.CHECKED -> "Price checked"
            ActivityType.DROPPED -> "Price dropped"
            ActivityType.COUPON_FOUND -> "Coupon found"
            ActivityType.ALERT_SENT -> "Alert sent"
            ActivityType.OPENED -> "Opened"
            ActivityType.CHECK_MISSED -> "No price this check"
            ActivityType.RESEARCHED -> "Research found prices"
        }
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            if (entry.detail.isNotBlank()) {
                Text(entry.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Text(relativeTime(entry.timestamp), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private fun relativeTime(timestamp: Long): String {
    val diff = System.currentTimeMillis() - timestamp
    return when {
        diff < TimeUnit.MINUTES.toMillis(1) -> "just now"
        diff < TimeUnit.HOURS.toMillis(1) -> "${TimeUnit.MILLISECONDS.toMinutes(diff)}m ago"
        diff < TimeUnit.DAYS.toMillis(1) -> "${TimeUnit.MILLISECONDS.toHours(diff)}h ago"
        else -> "${TimeUnit.MILLISECONDS.toDays(diff)}d ago"
    }
}

@Composable
private fun SectionHeader(title: String) {
    Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(bottom = 4.dp))
}

/** PriceDrop's words on the research tray and in its browser. */
private val PRICE_DROP_TRAY_TEXT =
    ResearchTrayText(
        liveTitle = "Research browser",
        liveHint = "PriceDrop is reading these pages now, the way your phone's browser would. Tap one to see it.",
        title = { count -> if (count == 1) "1 page read" else "$count pages read" },
        hint = "Tap + to watch a page's price: each check then reads that page. Tap a page to see it; one that needs you can be opened, signed in to and watched from there.",
        add = "Watch this price",
        drop = "Stop watching",
        use = "Watch this page",
        browserHint = "Sign in here if the site asks. Nothing changes until you tap Watch this page.",
        browserWait = "Pages can be watched once the research finishes.",
    )

/**
 * The pages each check reads, with each one's last price and a Remove button (Rich, Dec 29:
 * several links on one watch). The product's price follows the cheapest page that showed one.
 */
@Composable
private fun WatchedPagesList(
    pages: List<Offer>,
    legacyUrl: String?,
    followedUrl: String,
    onStopWatching: (String) -> Unit,
) {
    if (pages.isEmpty() && legacyUrl == null) return
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            if (pages.size > 1) "Each check reads these ${pages.size} pages and follows the cheapest." else "Each check reads this page.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val rows = pages.map { it.url to it } + listOfNotNull(legacyUrl?.let { it to null })
        rows.forEach { (url, offer) ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(
                        siteName(url) + if (url == followedUrl && rows.size > 1) " · cheapest" else "",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = if (url == followedUrl) FontWeight.SemiBold else FontWeight.Normal,
                    )
                    val priceLine =
                        when {
                            offer == null -> null
                            offer.availability == PAGE_MISSED -> "No price on the last check (was $%.2f)".format(offer.effectivePrice)
                            else -> "$%.2f · checked ${relativeTime(offer.lastCheckedAt)}".format(offer.effectivePrice)
                        }
                    priceLine?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                TextButton(onClick = { onStopWatching(url) }) { Text("Remove") }
            }
        }
    }
}

/**
 * Finds this product's price on other pages with the research browser (Rich, Dec 26): every store
 * page a search turns up is read on the phone, and any priced page can become the watch's page.
 */
@Composable
private fun ResearchPricesSection(
    uiState: ProductDetailUiState,
    onResearch: () -> Unit,
    onAiReview: (Boolean) -> Unit,
    onOpen: (ResearchTab) -> Unit,
    onWatch: (ResearchTab) -> Unit,
    onStopWatching: (String) -> Unit,
    onShareDetails: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // One button (Rich, Dec 31): whether the AI checks the pages is a switch beside it, with its cost.
        Button(onClick = onResearch, enabled = !uiState.isResearching, modifier = Modifier.fillMaxWidth()) {
            Text(if (uiState.isResearching) "Researching…" else "Research prices")
        }
        if (uiState.canDeepResearch) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Text("AI review", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                    Text(
                        "The AI searches the stores and checks each page is this item. About 1¢ of OpenAI credit a run, 6¢ at most, plus any searches it runs." +
                            uiState.lastAiCostUsd?.let { " Your last run cost ${costLabel(it)}." }.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = uiState.aiReview, onCheckedChange = onAiReview, enabled = !uiState.isResearching)
            }
        } else {
            Text(
                "Research reads every store page a search turns up. Add your OpenAI key in AI settings to have the AI check each page is this item.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        WatchedPagesList(
            pages = uiState.offers.filter { it.source == PAGE_SOURCE && it.url in uiState.watchedPages },
            legacyUrl = uiState.watchedPages.singleOrNull()?.takeIf { url -> uiState.offers.none { it.url == url && it.source == PAGE_SOURCE } },
            followedUrl = uiState.product?.productUrl.orEmpty(),
            onStopWatching = onStopWatching,
        )
        ResearchTraySection(
            tabs = uiState.researchTabs,
            live = uiState.isResearching,
            text = PRICE_DROP_TRAY_TEXT,
            onOpen = onOpen,
            onDrop = { tab -> if (tab.url in uiState.watchedPages) onStopWatching(tab.url) },
            onAdd = onWatch,
            label = { tab ->
                when (tab.state) {
                    ResearchTabState.ADDED -> "Watching · $%.2f".format(tab.price ?: 0.0)
                    ResearchTabState.NOT_USED -> "Check: ${tab.note ?: "not counted"} · $%.2f".format(tab.price ?: 0.0)
                    else -> researchTabLabel(tab)
                }
            },
        )
        uiState.researchMessage?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
        }
        // Every search, page read and decision of the last run, as a file to send (Rich, Dec 30).
        if (uiState.hasResearchRun && !uiState.isResearching) {
            TextButton(onClick = onShareDetails) { Text("Share research details") }
        }
    }
}

/** Shares the product's last research run as a JSON file, through the share sheet. */
private fun shareResearchRun(
    context: android.content.Context,
    viewModel: ProductDetailViewModel,
    productId: Long,
    scope: kotlinx.coroutines.CoroutineScope,
) {
    scope.launch {
        val file = viewModel.researchExport(productId, context.cacheDir) ?: return@launch
        val uri =
            androidx.core.content.FileProvider
                .getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent =
            Intent(Intent.ACTION_SEND).apply {
                type = "application/json"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, file.name)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        context.startActivity(Intent.createChooser(intent, "Share research details"))
    }
}
