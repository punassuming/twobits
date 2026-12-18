package com.twobits.billing

import com.twobits.core.pro.ProPricing

/** One subscription plan's price as Google Play reports it for this user's country. */
data class StorePrice(
    /** Play's own formatted price, e.g. "$3.99" or "4,49 €". Show it as is. */
    val formatted: String,
    val amountMicros: Long,
    /** ISO 4217 currency code, e.g. "USD". */
    val currencyCode: String,
)

/** The Pro plans' store prices; either side is null when that package isn't in the offering. */
data class StorePrices(
    val monthly: StorePrice?,
    val annual: StorePrice?,
)

/** Display prices from Play's own products, or null so the app falls back to its plan defaults. */
fun StorePrices.toProPricing(): ProPricing? =
    ProPricing.fromStore(
        monthlyFormatted = monthly?.formatted,
        monthlyMicros = monthly?.amountMicros,
        annualFormatted = annual?.formatted,
        annualMicros = annual?.amountMicros,
        currencyCode = annual?.currencyCode ?: monthly?.currencyCode,
    )
