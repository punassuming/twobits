package com.twobits.pricedrop.ui.search

import com.twobits.pricedrop.data.model.WatchedProduct
import com.twobits.pricedrop.data.research.isSearchEnginePage
import com.twobits.pricedrop.data.research.storePageUrl
import com.twobits.pricedrop.data.research.titleIsAboutProduct
import com.twobits.pricedrop.ui.product.siteName

/**
 * One listing in search results: a result's own store page or one of its stores' offers. [url] is
 * blank when the search gave only a link to its own page, so the store is known but not the page.
 */
data class SiteListing(
    val key: String,
    val site: String,
    val title: String,
    val price: Double?,
    val url: String,
    /** The search result it came from, by its place in the results. */
    val resultIndex: Int,
)

/** The listings one site has in the search results, cheapest first (Rich, Dec 31). */
data class SiteGroup(
    val site: String,
    val listings: List<SiteListing>,
) {
    val from: Double? get() = listings.mapNotNull { it.price }.minOrNull()
}

/**
 * Search results grouped by the site that sells each listing, so you can see what you'd sign up
 * for (Rich, Dec 31: Serper gave titles and prices but not which sites). A result's own page and
 * each of its offers is a listing; the same page found twice is one. Sites with more listings come
 * first, then the cheaper ones.
 */
internal fun siteGroups(results: List<SearchResult>): List<SiteGroup> {
    val listings = mutableListOf<SiteListing>()
    val seen = mutableSetOf<String>()
    results.forEachIndexed { index, result ->
        fun add(
            rawUrl: String,
            merchant: String?,
            price: Double?,
        ) {
            val url = storePageUrl(rawUrl).takeIf { it.startsWith("http") && !isSearchEnginePage(it) }.orEmpty()
            val site = if (url.isNotBlank()) siteName(url) else merchant?.trim()?.takeIf { it.isNotBlank() } ?: return
            val key = url.ifBlank { "$site|${result.title}|$price" }
            if (!seen.add(key)) return
            listings += SiteListing(key, site, result.title, price, url, index)
        }
        add(result.url, null, result.price)
        result.offers.forEach { offer -> add(offer.productUrl, offer.merchant.name, offer.totalPrice.amountMinor / 100.0) }
    }
    return listings
        .groupBy { it.site.lowercase().removePrefix("www.") }
        .map { (_, rows) -> SiteGroup(rows.first().site, rows.sortedBy { it.price ?: Double.MAX_VALUE }) }
        .sortedWith(compareByDescending<SiteGroup> { it.listings.size }.thenBy { it.from ?: Double.MAX_VALUE })
}

/** Whether a listing is the item the results are mostly about: the first result's product. */
internal fun isTheItem(
    listing: SiteListing,
    results: List<SearchResult>,
    item: WatchedProduct,
): Boolean {
    val first = results.firstOrNull() ?: return false
    val result = results.getOrNull(listing.resultIndex) ?: return false
    if (first.canonicalProductId.isNotBlank() && result.canonicalProductId == first.canonicalProductId) return true
    return titleIsAboutProduct(listing.title, item)
}

/**
 * The listings that start ticked: on the three cheapest sites, the cheapest listing of the item
 * itself, one per site, as on the pick screen (Dec 30 decision).
 */
internal fun defaultSiteTicks(
    groups: List<SiteGroup>,
    results: List<SearchResult>,
    item: WatchedProduct,
): Set<String> =
    groups
        .mapNotNull { group -> group.listings.firstOrNull { it.price != null && isTheItem(it, results, item) } }
        .sortedBy { it.price }
        .take(DEFAULT_TICKS)
        .map { it.key }
        .toSet()

/** "3 listings at 2 sites". */
internal fun tickedSummary(
    groups: List<SiteGroup>,
    ticked: Set<String>,
): String {
    val picked = groups.flatMap { it.listings }.filter { it.key in ticked }
    val sites = picked.map { it.site }.distinct().size
    val listings = if (picked.size == 1) "1 listing" else "${picked.size} listings"
    return if (sites == 1) "$listings at 1 site" else "$listings at $sites sites"
}
