package com.shelfsnap.app.ui.itemdetail

import com.shelfsnap.app.R
import org.junit.Assert.assertEquals
import org.junit.Test

/** The headline must only say "sold" when sold comps back it. */
class HeadlinePriceLabelTest {
    @Test
    fun `no comps reads as an AI estimate`() {
        assertEquals(R.string.ai_estimate_label, headlinePriceLabel(hasComps = false, hasSoldComps = false, isMedian = false))
    }

    @Test
    fun `asking prices only are labelled as asking prices`() {
        assertEquals(R.string.avg_asking_price, headlinePriceLabel(hasComps = true, hasSoldComps = false, isMedian = false))
        assertEquals(R.string.median_asking_price, headlinePriceLabel(hasComps = true, hasSoldComps = false, isMedian = true))
    }

    @Test
    fun `sold comps keep the sold labels`() {
        assertEquals(R.string.avg_sold_price, headlinePriceLabel(hasComps = true, hasSoldComps = true, isMedian = false))
        assertEquals(R.string.median_sold_price, headlinePriceLabel(hasComps = true, hasSoldComps = true, isMedian = true))
    }
}
