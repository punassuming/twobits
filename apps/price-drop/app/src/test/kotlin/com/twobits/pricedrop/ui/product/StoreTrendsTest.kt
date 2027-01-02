package com.twobits.pricedrop.ui.product

import com.twobits.pricedrop.data.model.PriceObservationEntity
import org.junit.Assert.assertEquals
import org.junit.Test

class StoreTrendsTest {
    private val day = 24 * 60 * 60 * 1000L

    private fun obs(
        merchant: String,
        price: Double,
        at: Long,
    ) = PriceObservationEntity(
        productId = 1,
        canonicalProductId = "c",
        merchantId = merchant,
        listingId = "$merchant-$at",
        itemPriceMinor = (price * 100).toLong(),
        totalPriceMinor = (price * 100).toLong(),
        currency = "USD",
        availability = "UNKNOWN",
        observedAt = at,
        provider = "page",
        provenance = "local_observation",
    )

    @Test
    fun `each tracked store gets its own line, cheapest first`() {
        val rows =
            listOf(
                obs("walmart.com", 339.0, 0),
                obs("Best Buy", 349.0, 0),
                obs("walmart.com", 331.0, day),
                obs("bestbuy.com", 329.99, day),
            )

        val trends = storeTrends(rows, preferredStores = setOf("walmart", "bestbuy"))

        assertEquals(listOf("bestbuy", "walmart"), trends.map { it.key })
        assertEquals(listOf(349.0, 329.99), trends[0].points.map { it.price })
        assertEquals("Best Buy", trends[0].label)
    }

    @Test
    fun `stores you don't track get no line`() {
        val rows = listOf(obs("walmart.com", 331.0, 0), obs("amazon.com", 348.0, 0), obs("target.com", 339.99, 0))

        assertEquals(listOf("walmart", "target"), storeTrends(rows, preferredStores = setOf("walmart", "target")).map { it.key })
    }

    @Test
    fun `two readings of a store at one check are one point at the lower price`() {
        val rows = listOf(obs("walmart.com", 331.0, 1_000), obs("Walmart", 329.0, 30_000))

        assertEquals(listOf(329.0), storeTrends(rows).single().points.map { it.price })
    }

    @Test
    fun `a range leaves out older points`() {
        val rows = listOf(obs("walmart.com", 399.0, 0), obs("walmart.com", 331.0, 10 * day))

        assertEquals(listOf(331.0), storeTrends(rows, sinceMs = 5 * day).single().points.map { it.price })
    }

    @Test
    fun `store names line up across checks`() {
        assertEquals("bestbuy", storeKey("Best Buy"))
        assertEquals("bestbuy", storeKey("www.bestbuy.com"))
        assertEquals("walmart", storeKey("https://walmart.com/ip/123"))
    }

    @Test
    fun `chart x values are whole hours the chart library accepts`() {
        val start = 1_767_312_491_123L // a check at an odd minute and millisecond
        val hour = 60 * 60 * 1000L
        val trend =
            StoreTrend(
                "walmart",
                "Walmart",
                listOf(
                    StorePoint(start, 339.0),
                    StorePoint(start + 37 * 60 * 1000 + 4_567, 335.0), // same hour, lower price wins
                    StorePoint(start + 3 * day + 5 * hour + 123, 331.0),
                ),
            )

        val (x, y) = trend.chartPoints(start)

        assertEquals(listOf(0.0, 77.0), x)
        assertEquals(listOf(335.0, 331.0), y)
        x.forEach { assertEquals(it, Math.rint(it), 0.0) }
        assertEquals(77.0, chartLastHour(listOf(trend), start), 0.0)
        assertEquals(1.0, chartLastHour(listOf(trend.copy(points = trend.points.take(1))), start), 0.0)
    }
}
