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
}
