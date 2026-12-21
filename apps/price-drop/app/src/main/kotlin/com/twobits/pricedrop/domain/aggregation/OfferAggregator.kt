package com.twobits.pricedrop.domain.aggregation

import com.twobits.pricedrop.domain.product.ProductOffer
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class OfferAggregator
    @Inject
    constructor() {
        fun deduplicate(offers: List<ProductOffer>): List<ProductOffer> =
            offers
                .groupBy { offer ->
                    listOf(
                        offer.merchant.id,
                        offer.listingId.orEmpty(),
                        offer.productUrl.substringBefore('?'),
                    ).joinToString("|")
                }.values
                // Offers with a known delivered total first, both when picking one copy of a
                // listing and when sorting; one whose shipping is unknown only looks cheaper
                // because its shipping was left out.
                .map { duplicates -> duplicates.minWith(KNOWN_SHIPPING_FIRST) }
                .sortedWith(KNOWN_SHIPPING_FIRST)
    }

private val KNOWN_SHIPPING_FIRST =
    compareBy<ProductOffer> { it.shippingPrice == null }.thenBy { it.totalPrice.amountMinor }
