package com.twobits.pricedrop.ui.product

import com.twobits.pricedrop.data.model.WatchedProduct

/** A suggested target price: its label on the chip and the price it fills in. */
data class TargetSuggestion(
    val label: String,
    val price: Double,
)

/**
 * Target prices to offer in Set target price: 5% and 10% under the price now, and the lowest
 * price seen when that's lower still. Empty when there's no price yet (Rich, Dec 29: the dialog
 * gave no suggestion).
 */
fun targetSuggestions(product: WatchedProduct): List<TargetSuggestion> {
    val now = product.currentPrice.takeIf { it > 0.0 } ?: return emptyList()
    val low = product.trackedLow.takeIf { it > 0.0 && it < Double.MAX_VALUE && it < now }
    return listOfNotNull(
        TargetSuggestion("5% under", roundCents(now * FIVE_PERCENT_UNDER)),
        TargetSuggestion("10% under", roundCents(now * TEN_PERCENT_UNDER)),
        low?.let { TargetSuggestion("Lowest seen", roundCents(it)) },
    ).distinctBy { it.price }
}

/**
 * Model numbers to offer in "Same product, other model numbers": numbers in the titles of pages
 * found for this product that aren't the product's own or already listed, most frequent first.
 * A model number has letters and digits, like MTJV3AM/A or A3063, and isn't a size or capacity.
 */
fun modelNumberSuggestions(
    product: WatchedProduct,
    titles: List<String>,
): List<String> {
    val known =
        (listOf(product.model, product.manufacturerPartNumber) + product.equivalentPartNumbers.split(','))
            .map { normalize(it) }
            .filter { it.isNotEmpty() }
            .toSet()
    return titles
        .flatMap { title -> MODEL_TOKEN.findAll(title).map { it.value.trimEnd('-', '/') }.toList() }
        .filter { looksLikeModelNumber(it) && normalize(it) !in known }
        .groupingBy { it.uppercase() }
        .eachCount()
        .entries
        .sortedByDescending { it.value }
        .map { it.key }
        .take(MAX_MODEL_SUGGESTIONS)
}

internal fun looksLikeModelNumber(token: String): Boolean =
    token.length in MIN_MODEL_CHARS..MAX_MODEL_CHARS &&
        token.any { it.isLetter() } &&
        token.count { it.isDigit() } >= 2 &&
        !SIZE_OR_COUNT.matches(token)

private fun normalize(text: String): String = text.uppercase().replace(Regex("[^A-Z0-9]"), "")

private fun roundCents(value: Double): Double = Math.round(value * CENTS) / CENTS

private val MODEL_TOKEN = Regex("""\b[A-Za-z0-9][A-Za-z0-9/-]{3,15}\b""")
private val SIZE_OR_COUNT =
    Regex("""(?i)\d+(\.\d+)?(gb|tb|mb|mm|cm|in|inch|hz|khz|mhz|ghz|w|mah|v|oz|lb|lbs|ft|pk|pack|pcs|ct|k|p|st|nd|rd|th|gen)""")
private const val FIVE_PERCENT_UNDER = 0.95
private const val TEN_PERCENT_UNDER = 0.90
private const val CENTS = 100.0
private const val MAX_MODEL_SUGGESTIONS = 5
private const val MIN_MODEL_CHARS = 4
private const val MAX_MODEL_CHARS = 16
