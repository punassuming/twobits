package com.shelfsnap.app.data.remote

import com.shelfsnap.app.data.model.MarketComp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ConfidenceCapTest {
    @Test
    fun `comps never raise the model's confidence`() {
        val comps = (1..5).map { comp(it, sold = true) }

        assertTrue(confidenceFromComps(comps, modelConfidence = 20) <= 20)
    }

    @Test
    fun `thin asking-only evidence caps a confident model`() {
        val capped = confidenceFromComps(listOf(comp(1, sold = false)), modelConfidence = 90)

        assertEquals(35, capped)
    }

    @Test
    fun `no comps caps at the AI-only limit`() {
        assertEquals(MAX_AI_ONLY_CONFIDENCE_PERCENT, confidenceFromComps(emptyList(), modelConfidence = 80))
    }

    private fun comp(
        n: Int,
        sold: Boolean,
    ) = MarketComp(platformKey = "ebay", title = "Item $n", price = 100.0 + n, sold = sold, date = "", sourceUrl = "u$n")
}
