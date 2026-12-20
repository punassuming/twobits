package com.twobits.pricedrop.domain.tracking

import com.twobits.pricedrop.domain.product.MatchClassification
import com.twobits.pricedrop.domain.product.ProductOffer
import com.twobits.pricedrop.domain.product.ResolvedProduct

/**
 * Rules for turning one price check into one point on a watched item's price series.
 *
 * A point must be this item's price, at the store the series follows. Anything else (another
 * product that ranked first, or the same product at a different store that happened to be
 * cheapest today) would read as a price move and could fire a false drop alert.
 */
object TrackedOffer {
    /** Stored as the pinned store when the user wants the cheapest store, whichever it is. */
    const val ANY_STORE = "*"

    private val TRUSTED_MATCHES = setOf(MatchClassification.EXACT, MatchClassification.HIGH_CONFIDENCE)

    /**
     * The discovered product that is this watched item: the one with its canonical id, or else
     * one the resolver matched to the item's stored identity with high confidence. Null when
     * none is; the caller records a missed check rather than another product's price.
     *
     * The canonical id alone is not enough: it is a hash of whichever identifier or title the
     * provider sent, so a reworded title gives the same product a new id.
     */
    fun matchWatchedProduct(
        products: List<ResolvedProduct>,
        canonicalProductId: String,
    ): ResolvedProduct? =
        products.firstOrNull { canonicalProductId.isNotBlank() && it.canonicalProductId == canonicalProductId }
            ?: products.firstOrNull { it.assessment.classification in TRUSTED_MATCHES }

    /**
     * The store a series follows when none is pinned yet: the store of the last recorded point
     * when it still has an offer, otherwise the store with the lowest delivered price today.
     */
    fun initialStore(
        offers: List<ProductOffer>,
        lastRecordedStore: String?,
    ): String? {
        val keys = offers.map { storeKey(it.merchant.name) }
        val last = lastRecordedStore?.let(::storeKey)
        return last?.takeIf { it in keys } ?: keys.firstOrNull()
    }

    /** The offer at [pinnedStore] (cheapest first when the pin is [ANY_STORE]), or null when that store has none. */
    fun offerFor(
        offers: List<ProductOffer>,
        pinnedStore: String,
    ): ProductOffer? =
        if (pinnedStore == ANY_STORE) {
            offers.firstOrNull()
        } else {
            offers.firstOrNull { storeKey(it.merchant.name) == pinnedStore }
        }

    /** Whether a price read from [host] (the legacy ASIN/UPC path) belongs to [pinnedStore]. */
    fun hostMatchesStore(
        host: String,
        pinnedStore: String,
    ): Boolean {
        if (pinnedStore.isBlank() || pinnedStore == ANY_STORE) return true
        val label = host.removePrefix("www.").substringBeforeLast('.')
        return storeKey(label) == pinnedStore
    }

    /** A stable key for a store name: "Best Buy" and "best-buy" are the same store. */
    fun storeKey(name: String): String = name.lowercase().replace(NON_ALNUM, "-").trim('-')

    private val NON_ALNUM = Regex("[^a-z0-9]+")
}
