package com.twobits.pricedrop.domain.tracking

import com.twobits.pricedrop.domain.aggregation.OfferAggregator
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
     * Every offer for this watched item: the matched product's, plus those of any other product
     * the resolver also trusts as this item. A model number the user marked as the same product
     * comes back as its own product (its identifier differs), so without this its offers, maybe
     * the only one from the tracked store, would be dropped. Known delivered totals first.
     */
    fun offersFor(
        products: List<ResolvedProduct>,
        matched: ResolvedProduct,
    ): List<ProductOffer> {
        val trusted = products.filter { it !== matched && it.assessment.classification in TRUSTED_MATCHES }
        return OfferAggregator().deduplicate((listOf(matched) + trusted).flatMap { it.offers })
    }

    /**
     * The store a series follows when none is pinned yet: the store of the last recorded point
     * when it still has an offer, otherwise the store with the lowest delivered price today.
     */
    fun initialStore(
        offers: List<ProductOffer>,
        lastRecordedStore: String?,
    ): String? {
        val keys = offers.map { storeKey(it.merchant.name) }
        val last = lastRecordedStore?.takeIf { it.isNotBlank() }
        return keys.firstOrNull { last != null && sameStore(it, last) } ?: keys.firstOrNull()
    }

    /** The offer at [pinnedStore] (cheapest first when the pin is [ANY_STORE]), or null when that store has none. */
    fun offerFor(
        offers: List<ProductOffer>,
        pinnedStore: String,
    ): ProductOffer? =
        if (pinnedStore == ANY_STORE) {
            offers.firstOrNull()
        } else {
            offers.firstOrNull { sameStore(it.merchant.name, pinnedStore) }
        }

    /** Whether a price read from [host] (the legacy ASIN/UPC path) belongs to [pinnedStore]. */
    fun hostMatchesStore(
        host: String,
        pinnedStore: String,
    ): Boolean {
        if (pinnedStore.isBlank() || pinnedStore == ANY_STORE) return true
        return sameStore(host, pinnedStore)
    }

    /**
     * Whether a price change crosses from one store to another, so it can't be a drop: the
     * user switched the store the series follows, or the first pin picked a store other than
     * the last recorded one. The next check at the new store sets its own baseline. With
     * [ANY_STORE] the user asked for the cheapest store, so a cheaper store does count.
     */
    fun crossesStores(
        storeBefore: String?,
        storeAfter: String?,
        pinnedStore: String,
    ): Boolean {
        if (pinnedStore.isBlank() || pinnedStore == ANY_STORE) return false
        if (storeBefore.isNullOrBlank() || storeAfter.isNullOrBlank()) return false
        return !sameStore(storeBefore, storeAfter)
    }

    /** A stable key for a store name: "Best Buy" and "best-buy" are the same store. */
    fun storeKey(name: String): String = name.lowercase().replace(NON_ALNUM, "-").trim('-')

    /**
     * Whether two store names, keys or hosts are the same store, ignoring spacing, punctuation,
     * a leading "www" and a trailing domain ending: "Amazon", "amazon.com", "amazon-com" and
     * "www.amazon.com" are one store, as are "Best Buy", "best-buy" and "bestbuy.com". Older
     * points carry the host they were read from, newer ones the merchant name.
     */
    fun sameStore(
        a: String,
        b: String,
    ): Boolean {
        val left = compactStore(a)
        return left.isNotEmpty() && left == compactStore(b)
    }

    private fun compactStore(name: String): String {
        var key = storeKey(name)
        if (key.startsWith("www-")) key = key.removePrefix("www-")
        DOMAIN_ENDINGS.firstOrNull { key.endsWith("-$it") && key.length > it.length + 1 }?.let {
            key = key.removeSuffix("-$it")
        }
        return key.replace("-", "")
    }

    private val NON_ALNUM = Regex("[^a-z0-9]+")

    // Longest first, so "co-uk" wins over "uk".
    private val DOMAIN_ENDINGS = listOf("co-uk", "com-au", "com", "net", "org", "ca", "us", "uk")
}
