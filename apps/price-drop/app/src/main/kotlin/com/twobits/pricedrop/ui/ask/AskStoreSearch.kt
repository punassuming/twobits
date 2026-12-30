package com.twobits.pricedrop.ui.ask

import com.twobits.pricedrop.data.repository.ProductSearchOutcome
import com.twobits.pricedrop.data.repository.SearchProblem
import com.twobits.pricedrop.data.research.isSearchEnginePage
import com.twobits.pricedrop.data.research.storePageUrl

/**
 * What Ask's store search hands the model: one line per store offer (title, store, price, link),
 * from PriceDrop's own search, with search engines' own pages left out. Rich, Dec 29: Ask said it
 * couldn't look for prices though the app can search the stores.
 */
fun storeSearchResultText(
    query: String,
    outcome: ProductSearchOutcome,
): String {
    when (val problem = outcome.problem) {
        SearchProblem.NoService -> return "No store search is set up in Services, so nothing was searched."
        is SearchProblem.ServicesOff -> return "Store search is switched off in Services for ${problem.names.joinToString(", ")}."
        SearchProblem.ProUnavailable -> return "Store search through Pro isn't available right now."
        is SearchProblem.ServicesFailed -> return "Store search failed: ${problem.messages.joinToString("; ").ifBlank { "no reason given" }}."
        null -> Unit
    }
    val lines =
        outcome.hits
            .flatMap { hit ->
                val offers =
                    hit.offers.map { offer ->
                        Triple(offer.seller ?: hit.source, offer.totalPrice.amountMinor / CENTS, offer.productUrl)
                    }
                offers.ifEmpty { listOf(Triple(hit.source, hit.price, hit.url)) }.map { (store, price, url) -> StoreLine(hit.title, store, price, storePageUrl(url)) }
            }.filter { it.url.startsWith("http") && !isSearchEnginePage(it.url) }
            .distinctBy { it.url }
            .take(MAX_LINES)
    if (lines.isEmpty()) return "Searching the stores for \"$query\" found no store pages."
    val note = if (outcome.closeMatchesOnly) " Nothing matched closely; these are the nearest results." else ""
    return "Store search for \"$query\", just now.$note\n" +
        lines.joinToString("\n") { line ->
            val price = line.price?.let { "$%.2f".format(it) } ?: "price not shown"
            "- ${line.title} | ${line.store} | $price | ${line.url}"
        }
}

private data class StoreLine(
    val title: String,
    val store: String,
    val price: Double?,
    val url: String,
)

private const val MAX_LINES = 8
private const val CENTS = 100.0
