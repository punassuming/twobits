package com.twobits.pricedrop.data.research

import com.twobits.pricedrop.data.model.Offer
import com.twobits.pricedrop.data.model.WatchedProduct
import com.twobits.webresearch.isSecondHand

/**
 * The pages a product's checks read (Rich, Dec 29: several links on one watch). Each page is kept
 * as one of the product's offers with [PAGE_SOURCE] as its source, so no table changes. A watch
 * made before this kept its one page only as the product's link, so that link counts when no page
 * offers exist yet.
 */
internal fun watchedPageUrls(
    product: WatchedProduct?,
    offers: List<Offer>,
): Set<String> {
    if (product?.source != PAGE_SOURCE) return emptySet()
    val pages = offers.filter { it.source == PAGE_SOURCE && it.url.isNotBlank() }.map { it.url }.toSet()
    return pages.ifEmpty { setOfNotNull(product.productUrl.takeIf { it.isNotBlank() }) }
}

/**
 * The cheapest page that showed a price on its last read, which the product's price follows. Only
 * new pages count while any new page is tracked, so a used listing never sets the price of an item
 * you also track new (Dec 30 decision); an item you track only used follows its used pages.
 */
internal fun cheapestPage(pages: List<Offer>): Offer? {
    val priced = pages.filter { it.effectivePrice > 0.0 && it.availability != PAGE_MISSED }
    val newPages = pages.filter { !isSecondHand(it.condition) }
    val pool = if (newPages.isNotEmpty()) priced.filter { !isSecondHand(it.condition) } else priced
    return pool.minByOrNull { it.effectivePrice }
}

/** A page offer's availability when its last read showed no price; its old price stays for reference. */
internal const val PAGE_MISSED = "no_price"
