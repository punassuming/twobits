package com.shelfsnap.app.data.remote

import com.shelfsnap.app.data.model.DeepResearchInfo
import com.shelfsnap.app.data.model.MarketComp
import com.shelfsnap.app.data.model.MarketResearch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ConfidenceHintTest {
    private val asking =
        listOf(
            MarketComp("ebay", "Sony RMF-TX810U", 15.39, sold = false, date = "Active", sourceUrl = "https://www.ebay.com/itm/1", otherModel = true),
            MarketComp("mercari", "Sony RMF-TX500U", 25.15, sold = false, date = "Active", sourceUrl = "https://www.mercari.com/us/item/m1", otherModel = true),
        )

    @Test
    fun withNoModelSavedPickingOneIsWhatRaisesIt() {
        // Rich's Dec 27 run: 37% with other models in the price and nothing saying why.
        val research = MarketResearch(comps = asking, confidencePercent = 37, deepResearch = DeepResearchInfo())
        assertEquals(ConfidenceHint.PickModel, confidenceHint(research, itemHasModel = false))
    }

    @Test
    fun withOneModelThereIsNothingToPickSoTheCapIsExplained() {
        // Codex on #263: the picker needs two models.
        val one = asking.take(1)
        val research = MarketResearch(comps = one, confidencePercent = 30, deepResearch = DeepResearchInfo())
        assertEquals(ConfidenceHint.NoSoldPrices(35), confidenceHint(research, itemHasModel = false))
    }

    @Test
    fun askingPricesOnlySayWhatCapsIt() {
        val comps = asking.map { it.copy(otherModel = null) }
        val research = MarketResearch(comps = comps, confidencePercent = 40)
        assertEquals(ConfidenceHint.NoSoldPrices(40), confidenceHint(research, itemHasModel = true))
    }

    @Test
    fun highConfidenceNeedsNoHint() {
        val research = MarketResearch(comps = asking.map { it.copy(sold = true) }, confidencePercent = 75)
        assertNull(confidenceHint(research, itemHasModel = true))
    }
}
