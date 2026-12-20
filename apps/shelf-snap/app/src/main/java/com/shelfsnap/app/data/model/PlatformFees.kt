package com.shelfsnap.app.data.model

import kotlin.math.max

/**
 * Rough selling fees per platform, so the Market tab can show what a sale nets. Estimates only:
 * shown labelled as such, before shipping, promotions and taxes.
 *
 * Sources, read Dec 20, 2026: eBay's selling fees help page (13.6% of the sale up to $7,500 and
 * 2.35% above, plus $0.30 per order up to $10 and $0.40 above, most categories without a Store);
 * Mercari's fee FAQ (flat 10% since Jan 6, 2025); Facebook Marketplace, OfferUp and Craigslist
 * charge nothing on local sales.
 */
object PlatformFees {
    /** What a sale at [price] nets on [platformKey], or null for a platform with no fee table. */
    fun netProceeds(
        platformKey: String,
        price: Double,
    ): Double? {
        if (!price.isFinite() || price <= 0.0) return null
        val fee =
            when (platformKey) {
                Platform.EBAY.key -> ebayFee(price)
                Platform.MERCARI.key -> price * MERCARI_RATE
                in LOCAL_PLATFORM_KEYS -> 0.0
                else -> return null
            }
        return max(0.0, price - fee)
    }

    private fun ebayFee(price: Double): Double {
        val tiered = minOf(price, EBAY_TIER_CAP) * EBAY_RATE + max(0.0, price - EBAY_TIER_CAP) * EBAY_ABOVE_CAP_RATE
        val perOrder = if (price <= EBAY_SMALL_ORDER) EBAY_SMALL_ORDER_FEE else EBAY_ORDER_FEE
        return tiered + perOrder
    }

    private const val EBAY_RATE = 0.136
    private const val EBAY_ABOVE_CAP_RATE = 0.0235
    private const val EBAY_TIER_CAP = 7_500.0
    private const val EBAY_SMALL_ORDER = 10.0
    private const val EBAY_SMALL_ORDER_FEE = 0.30
    private const val EBAY_ORDER_FEE = 0.40
    private const val MERCARI_RATE = 0.10
    private val LOCAL_PLATFORM_KEYS = setOf("fbmarket", "offerup", "craigslist")
}
