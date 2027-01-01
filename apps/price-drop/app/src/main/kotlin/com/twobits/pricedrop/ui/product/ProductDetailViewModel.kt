package com.twobits.pricedrop.ui.product

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.twobits.pricedrop.data.model.Activity
import com.twobits.pricedrop.data.model.CONDITION_NEW
import com.twobits.pricedrop.data.model.Coupon
import com.twobits.pricedrop.data.model.Drop
import com.twobits.pricedrop.data.model.Offer
import com.twobits.pricedrop.data.model.PriceEvent
import com.twobits.pricedrop.data.model.PriceObservationEntity
import com.twobits.pricedrop.data.model.SourceState
import com.twobits.pricedrop.data.model.WatchedProduct
import com.twobits.pricedrop.data.repository.DropsRepository
import com.twobits.pricedrop.data.repository.PriceCheckProgressTracker
import com.twobits.pricedrop.data.repository.WatchlistRepository
import com.twobits.pricedrop.data.research.PAGE_SOURCE
import com.twobits.pricedrop.data.research.PagePriceReader
import com.twobits.pricedrop.data.research.PriceResearchAgent
import com.twobits.pricedrop.data.research.ResearchRunLog
import com.twobits.pricedrop.data.research.ResearchRunStore
import com.twobits.pricedrop.data.research.conditionOf
import com.twobits.pricedrop.data.research.pageVerdict
import com.twobits.pricedrop.data.research.storePageUrl
import com.twobits.pricedrop.data.research.usdPrice
import com.twobits.pricedrop.data.research.wordsOf
import com.twobits.pricedrop.data.settings.SettingsPrefs
import com.twobits.webresearch.ListingPageData
import com.twobits.webresearch.LoadedPage
import com.twobits.webresearch.ResearchTab
import com.twobits.webresearch.ResearchTabState
import com.twobits.webresearch.isSecondHand
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class ProductDetailUiState(
    val product: WatchedProduct? = null,
    val priceHistory: List<PriceEvent> = emptyList(),
    /** Every per-store reading, for a price line per tracked store (Rich, Dec 31). */
    val storeHistory: List<PriceObservationEntity> = emptyList(),
    val drops: List<Drop> = emptyList(),
    val coupons: List<Coupon> = emptyList(),
    val offers: List<Offer> = emptyList(),
    val activity: List<Activity> = emptyList(),
    val isRefreshing: Boolean = false,
    val isLoading: Boolean = true,
    val refreshError: String? = null,
    /** The research browser's pages for this product: live while it reads them, then kept. */
    val researchTabs: List<ResearchTab> = emptyList(),
    /** The pages this product's checks read (Rich, Dec 29: several links on one watch). */
    val watchedPages: Set<String> = emptySet(),
    val isResearching: Boolean = false,
    /** What the last research or watch action did, in a line. */
    val researchMessage: String? = null,
    /** True when Deep research can run: your own OpenAI key is set. */
    val canDeepResearch: Boolean = false,
    /** Research has the AI check each page, when it can (Rich, Dec 31: one button, on by default). */
    val aiReview: Boolean = true,
    /** What the last research with AI review cost, by the app's own prices; null before one ran. */
    val lastAiCostUsd: Double? = null,
    /** True when a research run is saved for this product, so its details can be shared. */
    val hasResearchRun: Boolean = false,
    /** Found sources you hadn't seen when they arrived on this screen: marked New until you leave. */
    val newSources: Set<String> = emptySet(),
)

/**
 * The sources found but not tracked: research finds and store-search offers you haven't dismissed,
 * leaving out any page the checks already read, which a store search can list too (Codex on #273).
 */
internal fun foundSourceOffers(offers: List<Offer>): List<Offer> {
    val pinned = offers.filter { it.source == PAGE_SOURCE }.map { storePageUrl(it.url).trim() }.toSet()
    return offers.filter {
        it.source != PAGE_SOURCE && it.state != SourceState.DISMISSED && it.effectivePrice > 0.0 && storePageUrl(it.url).trim() !in pinned
    }
}

/**
 * A found source cheaper than the price the item follows now, for the "cheaper elsewhere" note;
 * null when none is, by at least a cent.
 */
internal fun cheaperElsewhere(
    product: WatchedProduct,
    offers: List<Offer>,
): Offer? {
    if (product.currentPrice <= 0.0) return null
    return foundSourceOffers(offers)
        .filter { it.condition == CONDITION_NEW && it.url.isNotBlank() }
        .minByOrNull { it.effectivePrice }
        ?.takeIf { it.effectivePrice <= product.currentPrice - 0.01 }
}

/** A research tray row for a page the hidden browser read. */
internal fun researchTabFor(
    url: String,
    page: LoadedPage?,
    watchedUrls: Set<String>,
    product: WatchedProduct? = null,
): ResearchTab {
    if (page == null) return ResearchTab(url, siteName(url), state = ResearchTabState.NEEDS_YOU, note = "the page didn't open")
    val (state, note) = page.trayState
    val price = page.usdPrice()
    val watched = url in watchedUrls && price != null
    val title =
        page.data
            ?.title
            ?.substringBefore(" | ")
            ?.trim()
            .orEmpty()
    // A priced page that isn't this item is set aside, not offered or counted, judged by the page's
    // own codes first, then its title (Rich, Dec 31). It can still be added with +.
    val verdict = if (price != null && !watched && product != null) pageVerdict(title, page.data, product) else null
    val condition = conditionOf(url, page.data, title)
    if (verdict != null && !verdict.isProduct) {
        return ResearchTab(
            url,
            siteName(url),
            title = title,
            state = ResearchTabState.SET_ASIDE,
            price = price,
            note = verdict.reason,
            canAdd = true,
            category = page.data?.category,
            condition = condition,
        )
    }
    return ResearchTab(
        url = url,
        marketplace = siteName(url),
        title = title,
        category = page.data?.category,
        condition = condition,
        state =
            if (watched) {
                ResearchTabState.ADDED
            } else if (price == null && state == ResearchTabState.PRICED) {
                ResearchTabState.NO_PRICE
            } else {
                state
            },
        price = price,
        note = note,
        canAdd = price != null && !watched,
    )
}

/** Below this share of the middle price, a page's price is far enough off to check. */
private const val OUTLIER_SHARE = 0.4

/** It takes this many priced pages to know what the middle price is. */
private const val MIN_PRICES_FOR_OUTLIERS = 3

/**
 * Pages priced far below the others are held back for you to check rather than counted (Rich,
 * Dec 31): a part, a case or a listing for something else often costs a fraction of the item.
 * They stay under Found, marked, and + still adds one.
 */
internal fun flagPriceOutliers(tabs: List<ResearchTab>): List<ResearchTab> {
    // New and used prices are compared within their own group: a used price is lower by nature.
    val middles =
        tabs
            .filter { it.state == ResearchTabState.PRICED && it.price != null }
            .groupBy { isSecondHand(it.condition) }
            .mapValues { (_, group) -> group.mapNotNull { it.price }.sorted() }
            .filterValues { it.size >= MIN_PRICES_FOR_OUTLIERS }
            .mapValues { (_, prices) -> prices[prices.size / 2] }
    if (middles.isEmpty()) return tabs
    return tabs.map { tab ->
        val price = tab.price
        val middle = middles[isSecondHand(tab.condition)]
        if (tab.state == ResearchTabState.PRICED && price != null && middle != null && price < middle * OUTLIER_SHARE) {
            tab.copy(state = ResearchTabState.NOT_USED, note = "far below the other stores: check it's this item", canAdd = true)
        } else {
            tab
        }
    }
}

/**
 * Pages filed under another kind of product than the other stores file the item under are set
 * aside (Rich, Dec 31: tell an accessory by what it is): when more than half the priced pages'
 * categories share a word, a priced page whose category has none of those words ("Replacement
 * Ear Pads" among "Headphones") is held back with its reason. "Headphone Cases" shares one, so
 * only a wholly different kind goes; the other checks catch the rest.
 */
internal fun flagCategoryOutliers(tabs: List<ResearchTab>): List<ResearchTab> {
    fun words(category: String) = wordsOf(category).toSet()
    val priced = tabs.filter { it.state == ResearchTabState.PRICED && !it.category.isNullOrBlank() }
    // The words most stores' categories share ("headphone"), when more than half share one.
    val counts = priced.flatMap { words(it.category!!) }.groupingBy { it }.eachCount()
    val common = counts.filter { (_, n) -> n >= MIN_SAME_CATEGORY && n * 2 > priced.size }.keys
    if (common.isEmpty()) return tabs
    val usual = priced.first { tab -> words(tab.category!!).any { it in common } }.category
    return tabs.map { tab ->
        val category = tab.category
        if (tab.state == ResearchTabState.PRICED && !category.isNullOrBlank() && words(category).none { it in common }) {
            tab.copy(state = ResearchTabState.SET_ASIDE, note = "listed under $category, not $usual like the other stores", canAdd = true)
        } else {
            tab
        }
    }
}

/** It takes this many priced pages in one category to say what kind of product the item is. */
private const val MIN_SAME_CATEGORY = 2

/** A run's cost in cents, to a tenth of a cent below 10¢: "0.8¢", "2¢". */
internal fun costLabel(usd: Double): String {
    val cents = usd * 100
    return if (cents < 10) "%.1f¢".format(java.util.Locale.US, cents).replace(".0¢", "¢") else "${cents.toInt()}¢"
}

/** What the tray says while the app's browser reads pages it doesn't show. */
internal fun readingMessage(pages: Int): String = "Reading ${if (pages == 1) "1 page" else "$pages pages"} in the app's browser, out of sight. Tap a page to see it."

/**
 * What a research run found, in a line: pages with this product's price, and pages set aside as
 * another product, which aren't counted as prices.
 */
internal fun researchSummary(
    tabs: List<ResearchTab>,
    saved: Int = 0,
): String {
    val priced = tabs.count { it.price != null && it.state != ResearchTabState.SET_ASIDE }
    val used = tabs.count { it.price != null && it.state != ResearchTabState.SET_ASIDE && isSecondHand(it.condition) }
    val other = tabs.count { it.state == ResearchTabState.SET_ASIDE }
    val usedPart = if (used == 0) "" else ", $used of them used or refurbished"
    val head = "$priced of ${tabs.size} pages showed this product's price$usedPart."
    val withOther = if (other == 0) head else "$head ${if (other == 1) "1 page was" else "$other pages were"} another product."
    return withOther + savedLine(saved)
}

/** What a run saved, in a sentence after its summary; nothing when it saved nothing. */
internal fun savedLine(saved: Int): String =
    when (saved) {
        0 -> ""
        1 -> " Saved its price under Found sources."
        else -> " Saved $saved prices under Found sources."
    }

/** The pages a research run read a price for that may be saved: priced, about this product, not set aside. */
internal fun researchFinds(tabs: List<ResearchTab>): List<ResearchTab> = tabs.filter { it.state == ResearchTabState.PRICED && it.price != null }

/** [tab] once the watched pages are [watchedUrls]: each of those is watched, any other isn't. */
internal fun rewatched(
    tab: ResearchTab,
    watchedUrls: Set<String>,
): ResearchTab =
    when {
        tab.url in watchedUrls -> tab.copy(state = ResearchTabState.ADDED, canAdd = false)
        tab.state == ResearchTabState.ADDED -> tab.copy(state = ResearchTabState.PRICED, canAdd = tab.price != null)
        else -> tab
    }

/** "this page" or "these 3 pages", for the watch messages. */
internal fun pagesCount(n: Int): String = if (n == 1) "this page" else "these $n pages"

/** A page's site, as people say it: "bestbuy.com". */
internal fun siteName(url: String): String =
    runCatching {
        java.net
            .URI(url)
            .host
            ?.removePrefix("www.")
    }.getOrNull() ?: "Page"

@HiltViewModel
class ProductDetailViewModel
    @Inject
    constructor(
        private val watchlistRepo: WatchlistRepository,
        private val dropsRepo: DropsRepository,
        private val priceCheckProgressTracker: PriceCheckProgressTracker,
        private val pageReader: PagePriceReader,
        private val researchAgent: PriceResearchAgent,
        private val researchRuns: ResearchRunStore,
        private val dataStore: DataStore<Preferences>,
    ) : ViewModel() {
        private val _product = MutableStateFlow<WatchedProduct?>(null)
        val product: StateFlow<WatchedProduct?> = _product

        private val _uiState = MutableStateFlow(ProductDetailUiState())
        val uiState: StateFlow<ProductDetailUiState> = _uiState

        fun load(productId: Long) {
            viewModelScope.launch {
                dataStore.data.collect { prefs -> _uiState.update { it.copy(aiReview = prefs[SettingsPrefs.AI_REVIEW] ?: true) } }
            }
            viewModelScope.launch {
                val canRun = runCatching { researchAgent.canRun() }.getOrDefault(false)
                val hasRun = runCatching { researchRuns.hasRun(productId) }.getOrDefault(false)
                _uiState.update { it.copy(canDeepResearch = canRun, hasResearchRun = hasRun) }
            }
            viewModelScope.launch {
                val product = watchlistRepo.getById(productId)
                _product.value = product
                watchlistRepo.observePriceHistory(productId).collect { history ->
                    _uiState.value =
                        _uiState.value.copy(
                            product = product,
                            priceHistory = history,
                            isLoading = false,
                        )
                }
            }
            viewModelScope.launch {
                watchlistRepo.observeStoreHistory(productId).collect { rows ->
                    _uiState.update { it.copy(storeHistory = rows) }
                }
            }
            viewModelScope.launch {
                dropsRepo.observeDropsForProduct(productId).collect { drops ->
                    _uiState.value = _uiState.value.copy(drops = drops)
                }
            }
            viewModelScope.launch {
                watchlistRepo.observeCoupons(productId).collect { coupons ->
                    _uiState.value = _uiState.value.copy(coupons = coupons)
                }
            }
            viewModelScope.launch {
                watchlistRepo.observeOffers(productId).collect { offers ->
                    val watched = watchlistRepo.watchedPages(productId)
                    // New finds keep their mark while you're here, and lose it once the Sources tab
                    // has shown them, not merely because the item opened (Codex on #273).
                    val unseen = offers.filter { !it.seen && it.state == SourceState.FOUND }.map { it.url }
                    _uiState.update { it.copy(offers = offers, watchedPages = watched, newSources = it.newSources + unseen) }
                    if (unseen.isNotEmpty() && sourcesShown) runCatching { watchlistRepo.markSourcesSeen(productId) }
                }
            }
            viewModelScope.launch {
                watchlistRepo.observeActivity(productId).collect { activity ->
                    _uiState.value = _uiState.value.copy(activity = activity)
                }
            }
        }

        /** Pull the latest price, offers, and coupons from the Worker for this product. */
        fun refresh(productId: Long) {
            viewModelScope.launch {
                _uiState.value = _uiState.value.copy(isRefreshing = true, refreshError = null)
                try {
                    // launchRefresh(), not calling the repository directly: this coroutine is
                    // cancelled the moment the user backs out of the product, and awaiting a job
                    // that isn't its own child stops only the awaiting here — the refresh keeps
                    // running and the footer keeps tracking it either way. See the tracker's own
                    // doc comment.
                    val error =
                        priceCheckProgressTracker
                            .launchRefresh(productId, "Refreshing price…") { updateStep ->
                                val product = watchlistRepo.getById(productId)
                                runCatching {
                                    watchlistRepo.refreshPrice(productId, force = true)
                                    updateStep("Checking offers…")
                                    watchlistRepo.refreshOffers(productId)
                                    val query = product?.title.orEmpty().ifBlank { product?.brand.orEmpty() }
                                    if (query.isNotBlank()) {
                                        updateStep("Checking coupons…")
                                        watchlistRepo.fetchCoupons(productId, query)
                                    }
                                }.exceptionOrNull()?.let { it.message ?: "Refresh failed" }
                            }.await()
                    if (error != null) {
                        _uiState.value = _uiState.value.copy(refreshError = error)
                    }
                } finally {
                    // Unconditional, covering success, a caught failure, and the footer's new
                    // cancel action alike. Only resets this screen's own local flag now — the
                    // tracker resets its own state from inside launchRefresh()'s detached scope,
                    // independent of whether this coroutine is still around to reach here.
                    _uiState.value = _uiState.value.copy(isRefreshing = false)
                }
            }
        }

        fun setAiReview(on: Boolean) {
            viewModelScope.launch { dataStore.edit { it[SettingsPrefs.AI_REVIEW] = on } }
        }

        /**
         * The one Research button (Rich, Dec 31): with your OpenAI key and AI review on, the AI
         * searches the stores and checks each page is this item; otherwise every page a search
         * turns up is read and priced as it is.
         */
        fun research(productId: Long) {
            val state = _uiState.value
            if (state.canDeepResearch && state.aiReview) deepResearch(productId) else researchPrices(productId)
        }

        /**
         * Opens the pages that may show this product's price in the hidden browser and shows each
         * in the research tray, with the price it shows; any priced page can then be watched
         * (Rich, Dec 26).
         */
        fun researchPrices(productId: Long) {
            if (_uiState.value.isResearching) return
            viewModelScope.launch {
                _uiState.update { it.copy(isResearching = true, researchMessage = null, researchTabs = emptyList()) }
                val product = watchlistRepo.getById(productId)
                val log = product?.let { researchRuns.start("research", it) }
                try {
                    val urls = watchlistRepo.researchCandidates(productId, log).map { it.url }
                    if (urls.isEmpty()) {
                        val message = "No store pages turned up for this product yet."
                        _uiState.update { it.copy(researchMessage = message) }
                        log?.let { saveRun(productId, it, message, emptyList()) }
                        return@launch
                    }
                    // The browser reads out of sight; say so, since Rich saw no browser (Dec 29).
                    _uiState.update { state ->
                        state.copy(
                            researchTabs = urls.map { ResearchTab(it, siteName(it), state = ResearchTabState.READING) },
                            researchMessage = readingMessage(urls.size),
                        )
                    }
                    coroutineScope {
                        urls.forEach { url ->
                            launch {
                                val started = System.currentTimeMillis()
                                val page = runCatching { pageReader.read(url) }.getOrNull()
                                val tab = researchTabFor(url, page, _uiState.value.watchedPages, product ?: _uiState.value.product)
                                _uiState.update { state -> state.copy(researchTabs = state.researchTabs.map { if (it.url == url) tab else it }) }
                                log?.let { researchRuns.pageRead(it, url, started, System.currentTimeMillis(), page, tab) }
                            }
                        }
                    }
                    val tabs = flagPriceOutliers(flagCategoryOutliers(_uiState.value.researchTabs))
                    _uiState.update { it.copy(researchTabs = tabs) }
                    val saved = runCatching { watchlistRepo.recordResearchPrices(productId, researchFinds(tabs), log) }.getOrDefault(0)
                    val message = researchSummary(tabs, saved)
                    _uiState.update { it.copy(researchMessage = message) }
                    log?.let { saveRun(productId, it, message, tabs) }
                } finally {
                    _uiState.update { it.copy(isResearching = false) }
                }
            }
        }

        /**
         * Deep research: a model on your own OpenAI key searches the stores, opens pages in the
         * phone's hidden browser and judges which sell this same product (Rich, Dec 26).
         */
        fun deepResearch(productId: Long) {
            if (_uiState.value.isResearching) return
            viewModelScope.launch {
                val product = watchlistRepo.getById(productId) ?: return@launch
                _uiState.update {
                    it.copy(
                        isResearching = true,
                        researchMessage = "The AI searches the stores and checks each page in the app's browser, out of sight. Each page shows below as it's read.",
                        researchTabs = emptyList(),
                    )
                }
                val log = researchRuns.start("deep", product)
                try {
                    val outcome =
                        researchAgent.research(
                            product,
                            onPage = { tab ->
                                _uiState.update { state -> state.copy(researchTabs = state.researchTabs.filterNot { it.url == tab.url } + tab) }
                            },
                            log = log,
                            onPageRead = { read -> researchRuns.pageRead(log, read.url, read.startMs, read.endMs, read.page, read.tab) },
                        )
                    val saved = runCatching { watchlistRepo.recordResearchPrices(productId, outcome.matches, log) }.getOrDefault(0)
                    val cost = outcome.costUsd?.let { " AI review cost about ${costLabel(it)}." }.orEmpty()
                    val message = outcome.message + savedLine(saved) + cost
                    _uiState.update { it.copy(researchTabs = outcome.tabs, researchMessage = message, lastAiCostUsd = outcome.costUsd ?: it.lastAiCostUsd) }
                    saveRun(productId, log, message, outcome.tabs)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (
                    @Suppress("TooGenericExceptionCaught") e: Exception,
                ) {
                    val message = "Research with AI review failed: ${e.message ?: e.javaClass.simpleName}"
                    _uiState.update { it.copy(researchMessage = message) }
                    saveRun(productId, log, message, _uiState.value.researchTabs)
                } finally {
                    _uiState.update { it.copy(isResearching = false) }
                }
            }
        }

        /** Keeps [log] as the product's last run, for the export, once the run has ended. */
        private suspend fun saveRun(
            productId: Long,
            log: ResearchRunLog,
            message: String,
            tabs: List<ResearchTab>,
        ) {
            log.finish(message, tabs)
            runCatching { researchRuns.save(productId, log, message) }
            _uiState.update { it.copy(hasResearchRun = true) }
        }

        /** The product's last research run as a JSON file to share; null when there's none. */
        suspend fun researchExport(
            productId: Long,
            cacheDir: java.io.File,
        ): java.io.File? = researchRuns.exportFile(productId, cacheDir)

        /** Watches the page a research tray row shows, at its price. */
        fun watchPage(
            productId: Long,
            tab: ResearchTab,
        ) {
            val price = tab.price?.takeIf { tab.canAdd } ?: return
            watch(productId, tab.url, price, tab.condition ?: CONDITION_NEW)
        }

        /** Stops reading one watched page; with none left, checks search the stores again. */
        fun stopWatchingPage(
            productId: Long,
            url: String,
        ) {
            viewModelScope.launch {
                watchlistRepo.stopWatchingPage(productId, url)
                val updated = watchlistRepo.getById(productId)
                val watched = watchlistRepo.watchedPages(productId)
                _product.value = updated
                _uiState.update { state ->
                    state.copy(
                        product = updated,
                        watchedPages = watched,
                        researchTabs = state.researchTabs.map { tab -> rewatched(tab, watched) },
                        researchMessage =
                            if (watched.isEmpty()) {
                                "Checks search the stores for this product again."
                            } else {
                                "Stopped reading ${siteName(url)}. Checks read ${pagesCount(watched.size)}."
                            },
                    )
                }
            }
        }

        /** Watches the page you opened in the research browser, when it shows a price in dollars. */
        fun watchOpenedPage(
            productId: Long,
            url: String,
            data: ListingPageData?,
        ) {
            val price = data?.price?.takeIf { it > 0.0 && (data.currency == null || data.currency.equals("USD", ignoreCase = true)) }
            if (price == null) {
                _uiState.update { it.copy(researchMessage = "This page shows no price in US dollars to watch.") }
                return
            }
            watch(productId, url, price, conditionOf(url, data))
        }

        private fun watch(
            productId: Long,
            url: String,
            price: Double,
            condition: String = CONDITION_NEW,
        ) {
            viewModelScope.launch {
                watchlistRepo.watchPage(productId, url, price, condition)
                val updated = watchlistRepo.getById(productId)
                val watched = watchlistRepo.watchedPages(productId)
                _product.value = updated
                _uiState.update { state ->
                    state.copy(
                        product = updated,
                        watchedPages = watched,
                        researchTabs = state.researchTabs.map { tab -> rewatched(tab, watched) },
                        researchMessage =
                            "Watching ${siteName(url)} at $%.2f. Each check reads ${pagesCount(watched.size)} and follows the cheapest.".format(price),
                    )
                }
            }
        }

        private var sourcesShown = false

        /** Called as the Sources tab comes on or off screen: the new finds it shows are then seen. */
        fun showingSources(
            productId: Long,
            showing: Boolean,
        ) {
            sourcesShown = showing
            if (showing && _uiState.value.offers.any { !it.seen && it.state == SourceState.FOUND }) {
                viewModelScope.launch { runCatching { watchlistRepo.markSourcesSeen(productId) } }
            }
        }

        /** Pins a found source: each check reads its page from now on (Dec 30 plan). */
        fun pinSource(
            productId: Long,
            offer: Offer,
        ) {
            val url = storePageUrl(offer.url)
            watch(productId, url, offer.effectivePrice, offer.condition)
        }

        /** Hides a source and never offers it again for this product. */
        fun dismissSource(
            productId: Long,
            url: String,
        ) {
            viewModelScope.launch {
                runCatching { watchlistRepo.dismissSource(productId, storePageUrl(url)) }
                val watched = watchlistRepo.watchedPages(productId)
                val updated = watchlistRepo.getById(productId)
                _product.value = updated
                _uiState.update { state ->
                    state.copy(
                        product = updated,
                        watchedPages = watched,
                        researchTabs = state.researchTabs.filterNot { it.url == storePageUrl(url) },
                        researchMessage = "Dismissed ${siteName(url)}. Research won't offer it again for this product.",
                    )
                }
            }
        }

        fun clearRefreshError() {
            _uiState.value = _uiState.value.copy(refreshError = null)
        }

        fun addManualCoupon(
            productId: Long,
            code: String,
            description: String,
        ) {
            viewModelScope.launch { watchlistRepo.addManualCoupon(productId, code, description) }
        }

        /**
         * "Tell me about used deals" for this item, with the used price to be told about (Dec 30
         * decision: used prices alert only when you switch this on). The checks then search the used
         * marketplaces about once a day.
         */
        fun setUsedAlerts(
            productId: Long,
            on: Boolean,
            target: Double,
        ) {
            viewModelScope.launch {
                watchlistRepo.setUsedAlerts(productId, on, target)
                val updated = watchlistRepo.getById(productId)
                _product.value = updated
                _uiState.update { it.copy(product = updated) }
            }
        }

        fun updateTargetPrice(
            productId: Long,
            target: Double?,
        ) {
            viewModelScope.launch {
                val product = watchlistRepo.getById(productId) ?: return@launch
                watchlistRepo.update(product.copy(targetPrice = target))
            }
        }

        fun dismissAllDrops(productId: Long) {
            viewModelScope.launch { dropsRepo.dismissAllForProduct(productId) }
        }

        fun setPinnedStore(
            productId: Long,
            store: String,
        ) {
            viewModelScope.launch {
                watchlistRepo.setPinnedStore(productId, store)
                val updated = watchlistRepo.getById(productId)
                _product.value = updated
                _uiState.value = _uiState.value.copy(product = updated)
            }
        }

        fun setEquivalentPartNumbers(
            productId: Long,
            partNumbers: List<String>,
        ) {
            viewModelScope.launch {
                watchlistRepo.setEquivalentPartNumbers(productId, partNumbers)
                val updated = watchlistRepo.getById(productId)
                _product.value = updated
                _uiState.value = _uiState.value.copy(product = updated)
            }
        }

        fun toggleActive(productId: Long) {
            viewModelScope.launch {
                val product = watchlistRepo.getById(productId) ?: return@launch
                watchlistRepo.update(product.copy(isActive = !product.isActive))
            }
        }
    }
