package com.twobits.appkit.value

import com.twobits.agent.research.stripTrackingParams
import com.twobits.webresearch.HiddenPageLoader
import com.twobits.webresearch.LoadedPage
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.Serializable
import java.net.URI
import java.net.URLEncoder

/** A marketplace the apps read listings from, on its own search page in the hidden browser. */
data class Market(
    val name: String,
    val domain: String,
    /** The search page, with {q} for the words. */
    val searchUrl: String,
    /** A listing page's path starts with one of these. */
    val listingPaths: List<String>,
    /** The search page lists sold listings, not ones for sale. */
    val sold: Boolean = false,
) {
    fun searchPageFor(words: String): String = searchUrl.replace("{q}", URLEncoder.encode(words.trim(), Charsets.UTF_8.name()))

    fun isListing(url: String): Boolean {
        val uri = runCatching { URI(url) }.getOrNull() ?: return false
        val host = uri.host?.lowercase() ?: return false
        val path = uri.path.orEmpty()
        return (host == domain || host.endsWith(".$domain")) && listingPaths.any { path.startsWith(it) }
    }

    companion object {
        val EBAY_SOLD = Market("eBay sold", "ebay.com", "https://www.ebay.com/sch/i.html?_nkw={q}&LH_Sold=1&LH_Complete=1", listOf("/itm/"), sold = true)
        val EBAY = Market("eBay", "ebay.com", "https://www.ebay.com/sch/i.html?_nkw={q}", listOf("/itm/"))
        val MERCARI = Market("Mercari", "mercari.com", "https://www.mercari.com/search/?keyword={q}", listOf("/us/item/"))
        val ETSY = Market("Etsy", "etsy.com", "https://www.etsy.com/search?q={q}", listOf("/listing/"))

        /** Sold listings first, since they show what things really went for. */
        val DEFAULT = listOf(EBAY_SOLD, EBAY, MERCARI)
    }
}

/** One listing read off its own page. */
@Serializable
data class MarketListing(
    val url: String,
    val market: String,
    val title: String,
    val price: Double,
    val condition: String? = null,
    val sold: Boolean = false,
)

/** What a search turned up: the listings with prices, and a note for each market. */
data class ListingSearch(
    val listings: List<MarketListing>,
    val notes: List<String>,
)

/**
 * Finds listings for an item on marketplaces' own search pages, then opens each listing to read
 * its price, condition and whether it sold, the way the phone's browser would. Only reads: no
 * sign-in, and a page behind a check or sign-in is noted and skipped.
 */
class MarketListings(
    private val loader: HiddenPageLoader,
) {
    suspend fun search(
        words: String,
        markets: List<Market> = Market.DEFAULT,
        perMarket: Int = PER_MARKET,
    ): ListingSearch =
        coroutineScope {
            val results = markets.map { market -> async { searchMarket(market, words, perMarket) } }.awaitAll()
            ListingSearch(results.flatMap { it.first }.distinctBy { it.url }, results.map { it.second })
        }

    private suspend fun searchMarket(
        market: Market,
        words: String,
        perMarket: Int,
    ): Pair<List<MarketListing>, String> {
        val page = runCatching { loader.load(market.searchPageFor(words)) }.getOrNull()
        problem(page)?.let { return emptyList<MarketListing>() to "${market.name}: $it" }
        val links =
            page
                ?.data
                ?.links
                .orEmpty()
                .map { it.copy(url = stripTrackingParams(it.url)) }
                .filter { market.isListing(it.url) && it.text.isNotBlank() }
                .distinctBy { it.url }
                // A search page also lists ads and placeholders ("Shop on eBay"); a listing whose
                // words share none with the search isn't worth one of the few page reads.
                .filter { sharesWord(it.text, words) }
                .take(perMarket)
        if (links.isEmpty()) return emptyList<MarketListing>() to "${market.name}: no listings for these words"
        val listings =
            coroutineScope {
                links
                    .map { link ->
                        async {
                            val listing = runCatching { loader.load(link.url) }.getOrNull()
                            val data = listing?.data
                            val price = data?.price
                            // Prices are compared and shown in US dollars; a listing priced in another
                            // currency would skew the value, so it is left out rather than converted.
                            if (problem(listing) != null || price == null || price <= 0 || !isUsd(data.currency)) {
                                null
                            } else {
                                MarketListing(
                                    url = link.url,
                                    market = market.name.removeSuffix(" sold"),
                                    title = data.title?.takeIf { it.isNotBlank() } ?: link.text,
                                    price = price,
                                    condition = data.condition,
                                    sold = market.sold || data.availability == "sold",
                                )
                            }
                        }
                    }.awaitAll()
                    .filterNotNull()
            }
        return listings to "${market.name}: read ${listings.size} of ${links.size} listings"
    }

    private fun problem(page: LoadedPage?): String? =
        when {
            page == null -> "the page didn't open"
            page.botCheck != null -> "the site showed a check"
            (page.httpStatus ?: 0) >= HTTP_ERROR -> "the site answered HTTP ${page.httpStatus}"
            page.data == null -> "the page showed nothing readable"
            else -> null
        }

    companion object {
        const val PER_MARKET = 5

        /** True when [label] has a word of [words], or [words] has none to compare; case and punctuation don't count. */
        fun sharesWord(
            label: String,
            words: String,
        ): Boolean {
            val wanted = wordsOf(words)
            return wanted.isEmpty() || wordsOf(label).any { it in wanted }
        }

        private fun wordsOf(text: String): Set<String> =
            text
                .lowercase()
                .split(Regex("[^\\p{L}\\p{N}]+"))
                .filter { it.length >= 2 && it !in FILLER }
                .toSet()

        private val FILLER = setOf("the", "and", "for", "with", "of", "in", "on", "a", "an", "to", "by", "new", "used")

        /** True for a price in US dollars, or one whose page names no currency (the US sites searched). */
        fun isUsd(currency: String?): Boolean = currency.isNullOrBlank() || currency.trim().equals("USD", ignoreCase = true)

        private const val HTTP_ERROR = 400
    }
}
