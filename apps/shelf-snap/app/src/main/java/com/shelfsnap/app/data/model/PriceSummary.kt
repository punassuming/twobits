package com.shelfsnap.app.data.model

/**
 * Median and middle-half range of a set of prices. The middle half (interquartile range) is
 * used once there are enough prices for quartiles to mean something; below that the range is
 * plain lowest to highest.
 */
data class RobustPriceStats(
    val median: Double,
    val low: Double,
    val high: Double,
    val count: Int,
    /** True when [low]..[high] is the middle half rather than the full spread. */
    val isMiddleHalf: Boolean,
) {
    companion object {
        fun of(prices: Collection<Double>): RobustPriceStats? {
            val sorted = prices.filter { it.isFinite() && it > 0.0 }.sorted()
            if (sorted.isEmpty()) return null
            val middleHalf = sorted.size >= MIN_PRICES_FOR_QUARTILES
            return RobustPriceStats(
                median = quantile(sorted, MEDIAN),
                low = if (middleHalf) quantile(sorted, LOWER_QUARTILE) else sorted.first(),
                high = if (middleHalf) quantile(sorted, UPPER_QUARTILE) else sorted.last(),
                count = sorted.size,
                isMiddleHalf = middleHalf,
            )
        }

        /** Linear-interpolated quantile of an already sorted, non-empty list. */
        internal fun quantile(
            sorted: List<Double>,
            q: Double,
        ): Double {
            val position = (sorted.size - 1) * q
            val lower = position.toInt()
            val upper = (lower + 1).coerceAtMost(sorted.lastIndex)
            return sorted[lower] + (sorted[upper] - sorted[lower]) * (position - lower)
        }

        private const val MEDIAN = 0.5
        private const val LOWER_QUARTILE = 0.25
        private const val UPPER_QUARTILE = 0.75
        private const val MIN_PRICES_FOR_QUARTILES = 4
    }
}

/** Whether a price figure comes from completed sales or from what sellers are asking. */
enum class PriceBasis { SOLD, ASKING }

/** The price of one condition band, shown as context next to the headline. */
data class BandPrice(
    val condition: Condition,
    val median: Double,
    val count: Int,
)

/**
 * The Market tab's headline price, worked out from the comps by code:
 *
 * - sold comps when there are any, otherwise asking prices ([basis] says which);
 * - priced from the item's own condition band when that band has [MIN_BAND_COMPS] comps,
 *   otherwise from every condition ([band] is null then);
 * - the other bands' medians as context.
 */
data class MarketPriceSummary(
    val stats: RobustPriceStats,
    val basis: PriceBasis,
    val band: Condition?,
    val otherBands: List<BandPrice>,
    /**
     * How fresh the comps behind [stats] are, epoch millis, if known: for sales, the newest known
     * sale date only (a sale with no date says nothing about when it happened); for asking
     * prices, when the newest listing was seen.
     */
    val newestAt: Long?,
) {
    companion object {
        const val MIN_BAND_COMPS = 3

        fun from(
            comps: List<MarketComp>,
            itemCondition: Condition?,
        ): MarketPriceSummary? {
            val sold = comps.filter { it.sold }
            val pool = sold.ifEmpty { comps }
            val basis = if (sold.isNotEmpty()) PriceBasis.SOLD else PriceBasis.ASKING
            val byBand = pool.groupBy { conditionBandOf(it.condition) }
            val ownBand = itemCondition?.let { byBand[it] }?.takeIf { it.size >= MIN_BAND_COMPS }
            val headlineComps = ownBand ?: pool
            val stats = RobustPriceStats.of(headlineComps.map { it.price }) ?: return null
            val headlineBand = itemCondition.takeIf { ownBand != null }
            val otherBands =
                Condition.entries
                    .filter { it != headlineBand }
                    .mapNotNull { band ->
                        byBand[band]?.let { bandComps ->
                            RobustPriceStats.of(bandComps.map { it.price })?.let { BandPrice(band, it.median, it.count) }
                        }
                    }
            return MarketPriceSummary(
                stats = stats,
                basis = basis,
                band = headlineBand,
                otherBands = otherBands,
                newestAt =
                    if (basis == PriceBasis.SOLD) {
                        headlineComps.mapNotNull { it.soldAtEpoch }.maxOrNull()
                    } else {
                        headlineComps.mapNotNull { it.observedAtEpoch }.maxOrNull()
                    },
            )
        }
    }
}

/**
 * Maps a listing's own condition words to the item condition scale, or null when they don't
 * say. Marketplaces use their own words ("Pre-owned", "Open box", "For parts or not working"),
 * so this matches loosely, checking the most specific words first.
 */
fun conditionBandOf(text: String?): Condition? {
    val t = text?.lowercase()?.trim().orEmpty()
    if (t.isEmpty()) return null
    return when {
        POOR_WORDS.any { it in t } -> Condition.POOR
        FAIR_WORDS.any { it in t } -> Condition.FAIR
        // "Renewed" contains "new" but is a refurbished item.
        REFURBISHED_WORDS.any { it in t } -> Condition.GOOD
        EXCELLENT_WORDS.any { it in t } -> Condition.EXCELLENT
        GOOD_WORDS.any { it in t } -> Condition.GOOD
        else -> null
    }
}

private val POOR_WORDS = listOf("for parts", "not working", "broken", "damaged", "poor", "salvage")
private val FAIR_WORDS = listOf("fair", "acceptable", "heavily used", "well used")
private val EXCELLENT_WORDS = listOf("new", "open box", "excellent", "mint", "unused", "sealed")
private val REFURBISHED_WORDS = listOf("refurbished", "renewed", "reconditioned")
private val GOOD_WORDS = listOf("good", "used", "pre-owned", "preowned")
