package com.shelfsnap.app.data.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class MarketPriceSummaryTest {
    @Test
    fun `one low outlier moves the headline less than five percent`() {
        val sales = listOf(95.0, 100.0, 105.0, 110.0, 115.0, 120.0)
        val clean = RobustPriceStats.of(sales)!!.median
        val withOutlier = RobustPriceStats.of(sales + 29.99)!!.median

        assertTrue(abs(withOutlier - clean) / clean < 0.05)
    }

    @Test
    fun `range is the middle half once there are four prices`() {
        val stats = RobustPriceStats.of(listOf(10.0, 20.0, 30.0, 40.0, 1000.0))!!

        assertEquals(30.0, stats.median, 0.001)
        assertEquals(20.0, stats.low, 0.001)
        assertEquals(40.0, stats.high, 0.001)
        assertTrue(stats.isMiddleHalf)
    }

    @Test
    fun `range is lowest to highest with fewer than four prices`() {
        val stats = RobustPriceStats.of(listOf(50.0, 70.0))!!

        assertEquals(60.0, stats.median, 0.001)
        assertEquals(50.0, stats.low, 0.001)
        assertEquals(70.0, stats.high, 0.001)
        assertFalse(stats.isMiddleHalf)
    }

    @Test
    fun `no usable prices gives no stats`() {
        assertNull(RobustPriceStats.of(listOf(0.0, Double.NaN)))
    }

    @Test
    fun `headline uses only the item's own condition band when it has enough comps`() {
        val comps =
            listOf(
                comp(200.0, "Brand New"),
                comp(210.0, "New"),
                comp(205.0, "Open box"),
                comp(110.0, "Pre-owned"),
                comp(100.0, "Used"),
                comp(120.0, "Pre-owned - Good"),
                comp(30.0, "For parts or not working"),
            )

        val summary = MarketPriceSummary.from(comps, Condition.GOOD)!!

        assertEquals(Condition.GOOD, summary.band)
        assertEquals(110.0, summary.stats.median, 0.001)
        assertEquals(3, summary.stats.count)
        assertEquals(listOf(Condition.EXCELLENT, Condition.POOR), summary.otherBands.map { it.condition })
        assertEquals(205.0, summary.otherBands.first().median, 0.001)
    }

    @Test
    fun `too few comps in the item's band falls back to every condition`() {
        val comps = listOf(comp(200.0, "New"), comp(110.0, "Used"), comp(120.0, null))

        val summary = MarketPriceSummary.from(comps, Condition.GOOD)!!

        assertNull(summary.band)
        assertEquals(120.0, summary.stats.median, 0.001)
    }

    @Test
    fun `sold comps win over asking prices and set the basis`() {
        val comps =
            listOf(
                comp(100.0, "Used", sold = true, soldAt = 1_000L),
                comp(300.0, "Used"),
                comp(110.0, "Used", sold = true, soldAt = 5_000L),
            )

        val summary = MarketPriceSummary.from(comps, Condition.GOOD)!!

        assertEquals(PriceBasis.SOLD, summary.basis)
        assertEquals(105.0, summary.stats.median, 0.001)
        assertEquals(5_000L, summary.newestAt)
    }

    @Test
    fun `asking prices only are marked as asking`() {
        val summary = MarketPriceSummary.from(listOf(comp(100.0, null), comp(120.0, null)), Condition.GOOD)!!

        assertEquals(PriceBasis.ASKING, summary.basis)
    }

    @Test
    fun `listing condition words map to the item scale`() {
        assertEquals(Condition.EXCELLENT, conditionBandOf("Brand New"))
        assertEquals(Condition.EXCELLENT, conditionBandOf("Used - Like New"))
        assertEquals(Condition.GOOD, conditionBandOf("Pre-owned"))
        assertEquals(Condition.GOOD, conditionBandOf("Renewed"))
        assertEquals(Condition.GOOD, conditionBandOf("Certified - Refurbished"))
        assertEquals(Condition.FAIR, conditionBandOf("Acceptable"))
        assertEquals(Condition.POOR, conditionBandOf("For parts or not working"))
        assertNull(conditionBandOf("See description"))
        assertNull(conditionBandOf(null))
    }

    @Test
    fun `an undated sale does not make sold prices look fresh`() {
        val comps =
            listOf(
                comp(100.0, "Used", sold = true, soldAt = 1_000L, observedAt = 9_000L),
                comp(110.0, "Used", sold = true, observedAt = 9_000L),
            )

        assertEquals(1_000L, MarketPriceSummary.from(comps, Condition.GOOD)!!.newestAt)
        assertNull(MarketPriceSummary.from(listOf(comp(100.0, "Used", sold = true, observedAt = 9_000L)), Condition.GOOD)!!.newestAt)
    }

    @Test
    fun `asking prices are as fresh as the newest listing seen`() {
        val comps = listOf(comp(100.0, null, observedAt = 2_000L), comp(120.0, null, observedAt = 7_000L))

        assertEquals(7_000L, MarketPriceSummary.from(comps, Condition.GOOD)!!.newestAt)
    }

    private fun comp(
        price: Double,
        condition: String?,
        sold: Boolean = false,
        soldAt: Long? = null,
        observedAt: Long? = null,
    ) = MarketComp(
        platformKey = "ebay",
        title = "Sony WH-1000XM4",
        price = price,
        sold = sold,
        date = "",
        sourceUrl = "https://www.ebay.com/itm/$price-$condition",
        condition = condition,
        soldAtEpoch = soldAt,
        observedAtEpoch = observedAt,
    )
}
