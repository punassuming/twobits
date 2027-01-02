package com.twobits.pricedrop.ui.product

import com.twobits.pricedrop.data.model.PriceObservationEntity
import com.twobits.pricedrop.data.research.USED_LINE_MERCHANT

/** One store's prices over time, for a line of its own on the price chart (Rich, Dec 31). */
data class StoreTrend(
    val key: String,
    val label: String,
    val points: List<StorePoint>,
) {
    val latest: Double get() = points.last().price
}

data class StorePoint(
    val at: Long,
    val price: Double,
)

/**
 * The same store under the names different checks give it: "Best Buy", "bestbuy.com" and
 * "www.bestbuy.com" are one store.
 */
internal fun storeKey(merchant: String): String {
    val name =
        merchant
            .trim()
            .lowercase()
            .removePrefix("https://")
            .removePrefix("http://")
            .removePrefix("www.")
    val base = if (' ' !in name && '.' in name) name.substringBefore('/').substringBeforeLast('.') else name
    return base.filter { it.isLetterOrDigit() }
}

/** A name to show: the store's own name when a check gave one, else its web address without "www.". */
private fun storeLabel(merchants: List<String>): String {
    val named = merchants.lastOrNull { ' ' in it.trim() || '.' !in it }
    val raw = (named ?: merchants.last()).trim().removePrefix("www.")
    return raw.replaceFirstChar { it.uppercase() }
}

/** [USED_LINE_MERCHANT] as a store key. */
internal val USED_LINE_KEY: String = storeKey(USED_LINE_MERCHANT)

/** Two readings of one store this close together are one check. */
private const val SAME_CHECK_MS = 2 * 60 * 1000L

/**
 * A line for each store the item's checks have read, from the per-store observations.
 *
 * Readings of one store at one check are one point, at its lowest price. With [preferredStores]
 * (the stores you track), only those stores get a line; otherwise the stores read most often, at
 * most [maxStores]. Points before [sinceMs] are left out; a store with no point left has no line.
 */
internal fun storeTrends(
    observations: List<PriceObservationEntity>,
    sinceMs: Long? = null,
    preferredStores: Set<String> = emptySet(),
    maxStores: Int = 5,
): List<StoreTrend> {
    val byStore =
        observations
            .filter { it.totalPriceMinor > 0 && (sinceMs == null || it.observedAt >= sinceMs) }
            .groupBy { storeKey(it.merchantId) }
            .filterKeys { it.isNotBlank() }
    val picked =
        if (preferredStores.isNotEmpty()) {
            byStore.filterKeys { it in preferredStores }
        } else {
            byStore.entries
                .sortedByDescending { it.value.size }
                .take(maxStores)
                .associate { it.key to it.value }
        }
    return picked
        .map { (key, rows) ->
            val sorted = rows.sortedBy { it.observedAt }
            val points = mutableListOf<StorePoint>()
            sorted.forEach { row ->
                val price = row.totalPriceMinor / 100.0
                val last = points.lastOrNull()
                if (last != null && row.observedAt - last.at < SAME_CHECK_MS) {
                    if (price < last.price) points[points.lastIndex] = last.copy(price = price)
                } else {
                    points += StorePoint(row.observedAt, price)
                }
            }
            StoreTrend(key, storeLabel(sorted.map { it.merchantId }), points)
        }.filter { it.points.isNotEmpty() }
        .sortedBy { it.latest }
}

private const val HOUR_MS = 60 * 60 * 1000L

/**
 * A store's points as the chart's x and y: hours since [start] and prices, one point an hour (its lowest),
 * in time order. The chart library refuses an x with more than four decimal places, and days counted from
 * a check at any minute run past that, so PriceDrop crashed opening a product (Rich's log, Jan 2).
 */
internal fun StoreTrend.chartPoints(start: Long): Pair<List<Double>, List<Double>> {
    val byHour = sortedMapOf<Long, Double>()
    points.forEach { point ->
        val hour = Math.floorDiv(point.at - start, HOUR_MS)
        byHour[hour] = minOf(byHour[hour] ?: point.price, point.price)
    }
    return byHour.keys.map { it.toDouble() } to byHour.values.toList()
}

/** The last hour [stores] reach from [start], at least 1, so a target line always spans the chart. */
internal fun chartLastHour(
    stores: List<StoreTrend>,
    start: Long,
): Double = stores.maxOf { trend -> Math.floorDiv(trend.points.last().at - start, HOUR_MS) }.coerceAtLeast(1).toDouble()

/** Every line of the per-store chart as x and y: each store's, then the target price's across the whole span. */
internal fun storeChartSeries(
    stores: List<StoreTrend>,
    targetPrice: Double?,
): List<Pair<List<Double>, List<Double>>> {
    if (stores.isEmpty()) return emptyList()
    val start = stores.minOf { trend -> trend.points.first().at }
    val lines = stores.map { it.chartPoints(start) }
    val target = targetPrice?.let { listOf(0.0, chartLastHour(stores, start)) to listOf(it, it) }
    return lines + listOfNotNull(target)
}
