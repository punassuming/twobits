package com.twobits.pricedrop.data.research

import com.twobits.agent.research.stripTrackingParams
import com.twobits.pricedrop.data.model.WatchedProduct
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import javax.inject.Inject
import javax.inject.Singleton

/** What the stores' own search pages gave: product pages to read, a note per store, and stores that need Google. */
internal data class StoreBrowserResult(
    val pages: List<StorePageHit>,
    val notes: List<StoreQueryNote>,
    /** Stores whose search page didn't open, showed a check, or listed no page for this product. */
    val needGoogle: List<StoreSite>,
    /** Search pages that showed the store's results, with no check or error in the way. */
    val pagesOpened: Int,
)

/**
 * Searches each store on its own search page, in the app's hidden browser, the way you would on
 * the phone (Dec 30 plan, section 3): no search service key or quota needed. The product links a
 * search page lists that are about this product are kept, at most [PER_STORE] a store.
 */
@Singleton
class StoreBrowserSearch
    @Inject
    constructor(
        private val reader: PagePriceReader,
    ) {
        internal suspend fun search(
            product: WatchedProduct,
            sites: List<StoreSite> = STORE_SITES,
        ): StoreBrowserResult {
            val words = storeSearchWords(product)
            val runs =
                coroutineScope {
                    sites
                        .mapNotNull { site -> site.searchPageFor(words)?.let { site to it } }
                        // The browser opens 5 pages at once; the rest wait their turn.
                        .map { (site, url) -> async { site to searchStore(site, url, product) } }
                        .awaitAll()
                }
            val needGoogle =
                sites.filter { site ->
                    val note = runs.firstOrNull { it.first == site }?.second
                    note == null || note.kept.isEmpty()
                }
            return StoreBrowserResult(
                pages = interleave(runs.map { it.second.kept }).distinctBy { it.url },
                notes = runs.map { it.second },
                needGoogle = needGoogle,
                pagesOpened = runs.count { it.second.service != null },
            )
        }

        private suspend fun searchStore(
            site: StoreSite,
            url: String,
            product: WatchedProduct,
        ): StoreQueryNote {
            val page = runCatching { reader.read(url) }.getOrNull()
            val problem =
                when {
                    page == null -> "the store's search page didn't open"
                    page.botCheck != null -> "the store showed a check: ${page.botCheck}"
                    (page.httpStatus ?: 0) >= HTTP_ERROR -> "the store's search page answered HTTP ${page.httpStatus}"
                    page.data == null -> "the store's search page showed nothing readable"
                    else -> null
                }
            if (problem != null) return StoreQueryNote(url, null, 0, emptyList(), emptyList(), problem)
            val links = page?.data?.links.orEmpty()
            val hits = links.map { WebHit(title = it.text, url = stripTrackingParams(it.url)) }
            val (kept, leftOut) = pickStorePages(url, hits, product, PER_STORE)
            // A search page lists many links (menus, filters, ads); the note keeps the first few.
            val shown = leftOut.filter { (_, why) -> why != NOT_A_PRODUCT_PAGE }.take(MAX_LEFT_OUT_SHOWN)
            return StoreQueryNote(
                query = url,
                service = BROWSER,
                results = links.size,
                kept = kept.map { it.copy(store = site.name) },
                leftOut = shown,
                problem = if (kept.isEmpty()) "no product page on it was about this product" else null,
            )
        }

        internal companion object {
            const val BROWSER = "In-app browser"
            const val PER_STORE = 2
            const val MAX_LEFT_OUT_SHOWN = 12
            const val HTTP_ERROR = 400
            const val NOT_A_PRODUCT_PAGE = "not a store's product page"
        }
    }
