package com.twobits.agent

/** Median, low, high and mean of a set of prices. Code computes these, never the model. */
data class PriceStats(
    val median: Double,
    val low: Double,
    val high: Double,
    val mean: Double,
    val count: Int,
) {
    companion object {
        /** Stats over the finite, positive values of [prices], or null when none are left. */
        fun of(prices: Collection<Double>): PriceStats? {
            val clean = prices.filter { it.isFinite() && it > 0.0 }.sorted()
            if (clean.isEmpty()) return null
            val middle = clean.size / 2
            val median = if (clean.size % 2 == 1) clean[middle] else (clean[middle - 1] + clean[middle]) / 2
            return PriceStats(
                median = median,
                low = clean.first(),
                high = clean.last(),
                mean = clean.average(),
                count = clean.size,
            )
        }
    }
}
