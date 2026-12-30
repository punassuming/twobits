package com.twobits.pricedrop.ui.product

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.twobits.pricedrop.data.model.Activity
import com.twobits.pricedrop.data.model.Coupon
import com.twobits.pricedrop.data.model.Drop
import com.twobits.pricedrop.data.model.Offer
import com.twobits.pricedrop.data.model.PriceEvent
import com.twobits.pricedrop.data.model.WatchedProduct
import com.twobits.pricedrop.data.repository.DropsRepository
import com.twobits.pricedrop.data.repository.PriceCheckProgressTracker
import com.twobits.pricedrop.data.repository.WatchlistRepository
import com.twobits.pricedrop.data.research.PagePriceReader
import com.twobits.pricedrop.data.research.PriceResearchAgent
import com.twobits.pricedrop.data.research.titleIsAboutProduct
import com.twobits.pricedrop.data.research.usdPrice
import com.twobits.webresearch.ListingPageData
import com.twobits.webresearch.LoadedPage
import com.twobits.webresearch.ResearchTab
import com.twobits.webresearch.ResearchTabState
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
)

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
    // A priced page about another product is set aside, not offered or counted: Rich's AirPods
    // research offered three RIDGID tool-bag pages (Dec 29).
    if (price != null && !watched && product != null && !titleIsAboutProduct(title, product)) {
        return ResearchTab(url, siteName(url), title = title, state = ResearchTabState.SET_ASIDE, price = price, note = "another product")
    }
    return ResearchTab(
        url = url,
        marketplace = siteName(url),
        title = title,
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

/** What the tray says while the app's browser reads pages it doesn't show. */
internal fun readingMessage(pages: Int): String = "Reading ${if (pages == 1) "1 page" else "$pages pages"} in the app's browser, out of sight. Tap a page to see it."

/**
 * What a research run found, in a line: pages with this product's price, and pages set aside as
 * another product, which aren't counted as prices.
 */
internal fun researchSummary(tabs: List<ResearchTab>): String {
    val priced = tabs.count { it.price != null && it.state != ResearchTabState.SET_ASIDE }
    val other = tabs.count { it.state == ResearchTabState.SET_ASIDE }
    val head = "$priced of ${tabs.size} pages showed this product's price."
    return if (other == 0) head else "$head ${if (other == 1) "1 page was" else "$other pages were"} another product."
}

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
    ) : ViewModel() {
        private val _product = MutableStateFlow<WatchedProduct?>(null)
        val product: StateFlow<WatchedProduct?> = _product

        private val _uiState = MutableStateFlow(ProductDetailUiState())
        val uiState: StateFlow<ProductDetailUiState> = _uiState

        fun load(productId: Long) {
            viewModelScope.launch {
                val canRun = runCatching { researchAgent.canRun() }.getOrDefault(false)
                _uiState.update { it.copy(canDeepResearch = canRun) }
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
                    _uiState.update { it.copy(offers = offers, watchedPages = watched) }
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

        /**
         * Opens the pages that may show this product's price in the hidden browser and shows each
         * in the research tray, with the price it shows; any priced page can then be watched
         * (Rich, Dec 26).
         */
        fun researchPrices(productId: Long) {
            if (_uiState.value.isResearching) return
            viewModelScope.launch {
                _uiState.update { it.copy(isResearching = true, researchMessage = null, researchTabs = emptyList()) }
                try {
                    val urls = watchlistRepo.researchPages(productId)
                    if (urls.isEmpty()) {
                        _uiState.update { it.copy(researchMessage = "No store pages turned up for this product yet.") }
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
                                val page = runCatching { pageReader.read(url) }.getOrNull()
                                val tab = researchTabFor(url, page, _uiState.value.watchedPages, _uiState.value.product)
                                _uiState.update { state -> state.copy(researchTabs = state.researchTabs.map { if (it.url == url) tab else it }) }
                            }
                        }
                    }
                    val tabs = _uiState.value.researchTabs
                    _uiState.update { it.copy(researchMessage = researchSummary(tabs)) }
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
                        researchMessage = "Deep research searches the stores and reads pages in the app's browser, out of sight. Each page shows below as it's read.",
                        researchTabs = emptyList(),
                    )
                }
                try {
                    val outcome =
                        researchAgent.research(product, onPage = { tab ->
                            _uiState.update { state -> state.copy(researchTabs = state.researchTabs.filterNot { it.url == tab.url } + tab) }
                        })
                    _uiState.update { it.copy(researchTabs = outcome.tabs, researchMessage = outcome.message) }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (
                    @Suppress("TooGenericExceptionCaught") e: Exception,
                ) {
                    _uiState.update { it.copy(researchMessage = "Deep research failed: ${e.message ?: e.javaClass.simpleName}") }
                } finally {
                    _uiState.update { it.copy(isResearching = false) }
                }
            }
        }

        /** Watches the page a research tray row shows, at its price. */
        fun watchPage(
            productId: Long,
            tab: ResearchTab,
        ) {
            val price = tab.price?.takeIf { tab.canAdd } ?: return
            watch(productId, tab.url, price)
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
            watch(productId, url, price)
        }

        private fun watch(
            productId: Long,
            url: String,
            price: Double,
        ) {
            viewModelScope.launch {
                watchlistRepo.watchPage(productId, url, price)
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
