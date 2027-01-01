package com.twobits.pricedrop.ui.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.twobits.pricedrop.data.model.WatchedProduct
import com.twobits.pricedrop.data.remote.PriceDropApiClient
import com.twobits.pricedrop.data.repository.AddResult
import com.twobits.pricedrop.data.repository.SearchProblem
import com.twobits.pricedrop.data.repository.WatchlistRepository
import com.twobits.pricedrop.data.research.PAGE_SOURCE
import com.twobits.pricedrop.data.research.PagePriceReader
import com.twobits.pricedrop.data.research.isSearchEnginePage
import com.twobits.pricedrop.data.research.storePageUrl
import com.twobits.pricedrop.data.research.usdPrice
import com.twobits.pricedrop.domain.product.ProductIdentity
import com.twobits.pricedrop.domain.product.ProductOffer
import com.twobits.pricedrop.ui.product.researchTabFor
import com.twobits.pricedrop.ui.product.siteName
import com.twobits.pricedrop.ui.product.storeKey
import com.twobits.webresearch.ResearchTabState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface SearchUiState {
    data object Idle : SearchUiState

    data object Loading : SearchUiState

    data class Results(
        val items: List<SearchResult>,
        /** True when nothing matched closely and [items] are the nearest results instead. */
        val closeMatchesOnly: Boolean = false,
        /** The listings you ticked to track, by [SiteListing.key] (Rich, Dec 31: pick by site). */
        val ticked: Set<String> = emptySet(),
    ) : SearchUiState

    data class UrlConfirm(
        val url: String,
        val title: String,
        val price: Double?,
        /** True when the phone read the page itself: the watch then reads that page on each check. */
        val followsPage: Boolean = false,
    ) : SearchUiState

    data class Error(
        val message: String,
    ) : SearchUiState

    /**
     * The pick-and-pin screen (Dec 30 plan): every place that sells the item, read in the app's
     * browser, to tick and track. [result] is the search result it came from, null for a pasted link.
     */
    data class Picking(
        val pick: SourcePick,
        val result: SearchResult? = null,
    ) : SearchUiState
}

data class SearchResult(
    val title: String,
    val price: Double?,
    val source: String,
    val url: String,
    val canonicalProductId: String = "",
    val identity: ProductIdentity = ProductIdentity(),
    val imageUrl: String = "",
    val confidence: Int = 0,
    val offers: List<ProductOffer> = emptyList(),
)

@HiltViewModel
class SearchViewModel
    @Inject
    constructor(
        private val watchlistRepo: WatchlistRepository,
        private val api: PriceDropApiClient,
        private val pageReader: PagePriceReader,
    ) : ViewModel() {
        val query = MutableStateFlow("")
        val uiState: MutableStateFlow<SearchUiState> = MutableStateFlow(SearchUiState.Idle)

        fun onQueryChange(q: String) {
            query.value = q
        }

        private var searchJob: Job? = null

        fun search() {
            val q = query.value.trim()
            if (q.isBlank()) return
            searchJob?.cancel()
            uiState.value = SearchUiState.Loading
            // A link shared from another app often comes with its title in front ("Garmin fēnix
            // 8 Pro | Garmin https://…"), or without https://; either way it's a link, not a name.
            val url = productUrlIn(q)
            searchJob =
                if (url != null) {
                    viewModelScope.launch { readUrl(url) }
                } else {
                    viewModelScope.launch { searchByName(q) }
                }
        }

        /** Cancels an in-flight search or URL read and returns to the idle state. */
        fun cancelSearch() {
            searchJob?.cancel()
            searchJob = null
            uiState.value = SearchUiState.Idle
        }

        private suspend fun readUrl(url: String) {
            // The phone's own hidden browser first: it needs no key, reads sites cloud readers
            // can't, and makes the watch follow that page whatever site it is on (Rich, Dec 26).
            val page = runCatching { pageReader.read(url) }.getOrNull()
            currentCoroutineContext().ensureActive()
            val pageTitle =
                page
                    ?.data
                    ?.title
                    ?.substringBefore(" | ")
                    ?.trim()
                    ?.takeIf { it.isNotBlank() }
            val pagePrice = page?.usdPrice()
            if (pagePrice != null) {
                // The page you pasted starts ticked while research fills in the other stores.
                val item = WatchedProduct(title = pageTitle ?: siteName(url), productUrl = url, currentPrice = pagePrice)
                val tab = researchTabFor(url, page, setOf(url))
                startPick(SourcePick(item = item, pastedUrl = url, rows = listOf(PickRow(tab.copy(state = ResearchTabState.PRICED), ticked = true))), null)
                return
            }
            val pageContent = runCatching { api.readPage(url) }.getOrDefault("")
            currentCoroutineContext().ensureActive()
            val extracted =
                if (pageContent.isNotBlank()) {
                    runCatching { api.extractProductFromPage(pageContent, url) }.getOrNull()
                } else {
                    null
                }
            currentCoroutineContext().ensureActive()
            uiState.value =
                when {
                    extracted != null && extracted.first != PriceDropApiClient.URL_FALLBACK_TITLE ->
                        SearchUiState.UrlConfirm(url = url, title = extracted.first, price = extracted.second)

                    // The page opened on the phone but showed no price it could read: still
                    // trackable, and each check reads the page again (Rich: watch any page).
                    pageTitle != null && page.botCheck == null && !page.gone ->
                        SearchUiState.UrlConfirm(url = url, title = pageTitle, price = null, followsPage = true)

                    // Don't offer to track a nameless, priceless placeholder; say what went wrong.
                    page?.botCheck != null -> SearchUiState.Error(URL_BOT_CHECK_MESSAGE)
                    page?.gone == true -> SearchUiState.Error(URL_GONE_MESSAGE)
                    else -> SearchUiState.Error(URL_READ_FAILED_MESSAGE)
                }
        }

        private suspend fun searchByName(q: String) {
            val outcome = runCatching { watchlistRepo.searchProductsWithStatus(q) }
            currentCoroutineContext().ensureActive()
            outcome
                .onSuccess { found ->
                    val problem = found.problem
                    if (problem != null) {
                        uiState.value = SearchUiState.Error(messageFor(problem))
                        return@onSuccess
                    }
                    val hits = found.hits
                    val items =
                        hits.map {
                            SearchResult(
                                title = it.title,
                                price = it.price,
                                source = it.source,
                                url = it.url,
                                canonicalProductId = it.canonicalProductId,
                                identity = it.identity,
                                imageUrl = it.imageUrl,
                                confidence = it.confidence,
                                offers = it.offers,
                            )
                        }
                    val ticked = items.firstOrNull()?.let { defaultSiteTicks(siteGroups(items), items, itemFor(it)) }.orEmpty()
                    uiState.value = SearchUiState.Results(items = items, closeMatchesOnly = found.closeMatchesOnly, ticked = ticked)
                }.onFailure { e ->
                    uiState.value = SearchUiState.Error(e.message ?: "Search failed. Please try again.")
                }
        }

        /** Ticks or unticks a listing in the results grouped by site. */
        fun toggleListing(key: String) {
            uiState.update { state -> if (state is SearchUiState.Results) state.copy(ticked = if (key in state.ticked) state.ticked - key else state.ticked + key) else state }
        }

        /**
         * Opens the pick screen with the listings you ticked in the results, already ticked: it reads
         * their pages and the other stores' while you check what you'll track (Rich, Dec 31).
         */
        fun pickFromSites() {
            val results = uiState.value as? SearchUiState.Results ?: return
            val picked = siteGroups(results.items).flatMap { it.listings }.filter { it.key in results.ticked }
            val result = picked.firstOrNull()?.let { results.items.getOrNull(it.resultIndex) } ?: return
            val leads = picked.filter { it.url.isNotBlank() }.map { it.url to it.price }
            // A ticked store known only by name gets its page from the store search, ticked once read.
            val wanted = picked.filter { it.url.isBlank() }.map { storeKey(it.site) }.toSet()
            // The ticked pages are ticked on the pick screen once read, never before (Codex on #275).
            val start =
                withPages(SourcePick(item = itemFor(result), touched = true, wantedStores = wanted, wantedUrls = leads.map { it.first }.toSet()), leads, ::siteName)
            resultsBeforePick = results
            startPick(start, result)
        }

        private var pickJob: Job? = null
        private var resultsBeforePick: SearchUiState? = null

        /** Opens the pick-and-pin screen for a search result: its stores, then every store's page. */
        fun pick(result: SearchResult) {
            val item = itemFor(result)
            // The result's own page and its stores' pages, each with the search card's price as a lead.
            val leads =
                (listOf(storePageUrl(result.url) to result.price) + result.offers.map { storePageUrl(it.productUrl) to it.totalPrice.amountMinor / 100.0 })
                    .filter { it.first.startsWith("http") && !isSearchEnginePage(it.first) }
            resultsBeforePick = uiState.value
            startPick(withPages(SourcePick(item = item), leads, ::siteName), result)
        }

        private fun startPick(
            start: SourcePick,
            result: SearchResult?,
        ) {
            pickJob?.cancel()
            uiState.value = SearchUiState.Picking(start, result)
            pickJob =
                viewModelScope.launch {
                    coroutineScope {
                        // The search card's own stores are read while the store searches run.
                        start.rows.filter { it.tab.state == ResearchTabState.READING }.forEach { row -> launch { readRow(row.url, start.item) } }
                        val seed = runCatching { watchlistRepo.researchSeedFor(start.item) }.getOrNull()
                        currentCoroutineContext().ensureActive()
                        val pages =
                            seed
                                ?.candidates
                                .orEmpty()
                                .map { it.url.trim() to it.price }
                                .filter { it.first.isNotBlank() }
                        val before =
                            (uiState.value as? SearchUiState.Picking)
                                ?.pick
                                ?.rows
                                ?.map { it.url }
                                ?.toSet()
                                .orEmpty()
                        updatePick { withWantedStores(withPages(it, pages, ::siteName).copy(searching = false)) }
                        pages
                            .map { it.first }
                            .filterNot { it in before }
                            .distinct()
                            .forEach { url -> launch { readRow(url, start.item) } }
                    }
                    updatePick { it.copy(message = pickSummary(it)) }
                }
        }

        private suspend fun readRow(
            url: String,
            item: WatchedProduct,
        ) {
            val page = runCatching { pageReader.read(url) }.getOrNull()
            currentCoroutineContext().ensureActive()
            updatePick { pick -> withRead(pick, researchTabFor(url, page, setOfNotNull(pick.pastedUrl), item)) }
        }

        private fun updatePick(change: (SourcePick) -> SourcePick) {
            uiState.update { state -> if (state is SearchUiState.Picking) state.copy(pick = change(state.pick)) else state }
        }

        /** Ticks or unticks the row at [url]. */
        fun toggleSource(url: String) = updatePick { toggled(it, url) }

        /** Leaves the pick-and-pin screen for the results it came from, or the empty search. */
        fun closePick() {
            pickJob?.cancel()
            pickJob = null
            uiState.value = resultsBeforePick ?: SearchUiState.Idle
            resultsBeforePick = null
        }

        /**
         * Saves the item with the ticked rows pinned as its sources and the other priced pages as
         * found ones. Pages still being read are left for the item's own research.
         */
        fun trackPicked(
            targetPrice: Double?,
            alertType: String = "below_target",
            onAdded: (Long) -> Unit,
        ) {
            val pick = (uiState.value as? SearchUiState.Picking)?.pick ?: return
            val pinned = pinnedSources(pick)
            if (pinned.isEmpty()) return
            pickJob?.cancel()
            viewModelScope.launch {
                val item = pick.item.copy(targetPrice = targetPrice, alertType = alertType)
                when (val added = watchlistRepo.trackItem(item, pinned, foundSources(pick))) {
                    is AddResult.Added -> {
                        resultsBeforePick = null
                        onAdded(added.id)
                        // Amazon's earlier prices, as a search watch gets them (Codex on #273); not awaited.
                        launch { watchlistRepo.backfillHistoryIfNeeded(added.id, item.asin) }
                    }

                    AddResult.LimitReached -> uiState.value = SearchUiState.Error(LIMIT_MESSAGE)
                }
            }
        }

        private fun itemFor(result: SearchResult) =
            WatchedProduct(
                title = result.title,
                currentPrice = result.price ?: 0.0,
                brand = result.identity.brand.orEmpty(),
                model = result.identity.model.orEmpty(),
                manufacturerPartNumber = result.identity.manufacturerPartNumber.orEmpty(),
                gtin = result.identity.gtin.orEmpty(),
                upc = result.identity.upc.orEmpty(),
                ean = result.identity.ean.orEmpty(),
                asin = result.identity.asin.orEmpty(),
                imageUrl = result.imageUrl,
                productUrl = result.url,
                canonicalProductId = result.canonicalProductId,
                source = result.source,
                confidence = result.confidence,
            )

        /** Tracks a search result the older way, following store searches, when no page could be ticked. */
        fun addToWatchlist(
            result: SearchResult,
            targetPrice: Double?,
            alertType: String = "below_target",
            onAdded: (Long) -> Unit,
        ) {
            val product = itemFor(result).copy(targetPrice = targetPrice, alertType = alertType)
            pickJob?.cancel()
            viewModelScope.launch {
                when (val result0 = watchlistRepo.add(product)) {
                    is AddResult.Added -> {
                        watchlistRepo.recordDiscoveredOffers(
                            result0.id,
                            result.canonicalProductId,
                            result.offers,
                            result.confidence,
                        )
                        onAdded(result0.id)
                        // Fire-and-forget: don't gate onAdded on a slow history fetch.
                        launch { watchlistRepo.backfillHistoryIfNeeded(result0.id, product.asin) }
                    }

                    AddResult.LimitReached -> {
                        uiState.value = SearchUiState.Error(LIMIT_MESSAGE)
                    }
                }
            }
        }

        fun confirmUrl(
            url: String,
            title: String,
            price: Double?,
            targetPrice: Double?,
            alertType: String = "below_target",
            followsPage: Boolean = false,
            onAdded: (Long) -> Unit,
        ) {
            val product =
                WatchedProduct(
                    title = title,
                    currentPrice = price ?: 0.0,
                    targetPrice = targetPrice,
                    alertType = alertType,
                    productUrl = url,
                    source = if (followsPage) PAGE_SOURCE else "",
                )
            viewModelScope.launch {
                when (val result0 = watchlistRepo.add(product)) {
                    is AddResult.Added -> {
                        onAdded(result0.id)
                        // Fire-and-forget: don't gate onAdded on a slow history fetch.
                        launch { watchlistRepo.backfillHistoryIfNeeded(result0.id, product.asin) }
                    }

                    AddResult.LimitReached -> {
                        uiState.value = SearchUiState.Error(LIMIT_MESSAGE)
                    }
                }
            }
        }

        companion object {
            const val URL_READ_FAILED_MESSAGE =
                "Couldn't read that page. Try a different link, or search by product name."

            const val URL_BOT_CHECK_MESSAGE =
                "That site showed a robot check instead of the product, so PriceDrop couldn't read it. " +
                    "Try the product's page on another store, or search by name."

            const val URL_GONE_MESSAGE = "That page says the product is gone. Try a different link, or search by name."

            const val NO_SEARCH_SERVICE_MESSAGE =
                "Search by name needs a shopping search service. Add a Serper.dev or SearchAPI.io key " +
                    "in Settings › Services, or paste the product's link here instead."

            const val PRO_SEARCH_UNAVAILABLE_MESSAGE =
                "PriceDrop Pro's search service isn't available yet, so search by name can't run. " +
                    "Paste the product's link here instead, or add your own search key in Settings › Services."

            /** Keys saved but every one switched off: say which, so the fix is one switch away. */
            fun servicesOffMessage(names: List<String>): String {
                val one = names.size == 1
                val who = names.joinToString(" and ")
                return "$who ${if (one) "has a key saved but is" else "have keys saved but are"} switched off for search. " +
                    "Turn ${if (one) "it" else "one"} on in Settings › Services, or paste the product's link here instead."
            }

            /** What to tell you when a search by name couldn't run, as plainly as the cause allows. */
            fun messageFor(problem: SearchProblem): String =
                when (problem) {
                    SearchProblem.NoService -> NO_SEARCH_SERVICE_MESSAGE
                    is SearchProblem.ServicesOff -> servicesOffMessage(problem.names)
                    SearchProblem.ProUnavailable -> PRO_SEARCH_UNAVAILABLE_MESSAGE
                    is SearchProblem.ServicesFailed -> {
                        val said = problem.messages.take(2).joinToString(" · ")
                        "The search services didn't answer" + (if (said.isBlank()) "." else ": $said.") +
                            " Check your keys in Settings › Services, or paste the product's link instead."
                    }
                }

            private val URL_IN_TEXT = Regex("""https?://[^\s<>"']+""", RegexOption.IGNORE_CASE)

            // "www.example.com/p/123" or "example.com/item/123": a host with a dot, then a path.
            private val SCHEMELESS_URL = Regex("""^(?:www\.)?[a-z0-9-]+(?:\.[a-z0-9-]+)*\.[a-z]{2,}/\S*$""", RegexOption.IGNORE_CASE)

            /**
             * The product link in what was typed or pasted, or null when it's a name to search:
             * the first http(s) address anywhere in the text (shares put a title in front), or the
             * whole text when it is a bare address like www.example.com/p/123.
             */
            fun productUrlIn(text: String): String? {
                val trimmed = text.trim()
                URL_IN_TEXT.find(trimmed)?.let { match ->
                    return match.value.trimEnd('.', ',', ';', ')', ']', '!', '?')
                }
                if (' ' !in trimmed && SCHEMELESS_URL.matches(trimmed)) return "https://$trimmed"
                return null
            }

            /** What the pick-and-pin screen says once every page is read. */
            fun pickSummary(pick: SourcePick): String {
                val priced = pick.sellers.count { it.tab.price != null }
                val head =
                    when (priced) {
                        0 -> "No store page showed this product's price."
                        1 -> "1 store page showed this product's price."
                        else -> "$priced store pages showed this product's price."
                    }
                val aside = pick.setAside.size
                return if (aside == 0) head else "$head ${if (aside == 1) "1 page was" else "$aside pages were"} another product, set aside."
            }

            const val LIMIT_MESSAGE =
                "Free plan tracks up to 3 active products. Remove one or upgrade to " +
                    "PriceDrop Pro for unlimited tracking."
        }
    }
