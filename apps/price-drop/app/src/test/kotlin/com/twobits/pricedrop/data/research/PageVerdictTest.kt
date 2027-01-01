package com.twobits.pricedrop.data.research

import com.twobits.pricedrop.data.model.WatchedProduct
import com.twobits.pricedrop.ui.product.costLabel
import com.twobits.pricedrop.ui.product.flagCategoryOutliers
import com.twobits.pricedrop.ui.product.flagPriceOutliers
import com.twobits.webresearch.ListingPageData
import com.twobits.webresearch.ResearchTab
import com.twobits.webresearch.ResearchTabState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PageVerdictTest {
    private val headphones = WatchedProduct(title = "Sony WH-1000XM6", model = "WH-1000XM6", upc = "027242934507")

    @Test
    fun `a page with the item's barcode is the item, whatever its title says`() {
        val verdict = pageVerdict("Noise cancelling headphones", ListingPageData(gtin = "0027242934507"), headphones)

        assertTrue(verdict.isProduct)
    }

    @Test
    fun `a page with another barcode is set aside as another product or version`() {
        val verdict = pageVerdict("Sony WH-1000XM6 Silver", ListingPageData(gtin = "027242934514"), headphones)

        assertFalse(verdict.isProduct)
    }

    @Test
    fun `a differing barcode rules a page out even when its model matches`() {
        // A colour or size of one model has its own barcode (Codex on #275).
        val verdict = pageVerdict("Sony WH-1000XM6 Silver", ListingPageData(gtin = "027242934514", model = "WH-1000XM6"), headphones)

        assertFalse(verdict.isProduct)
    }

    @Test
    fun `a page whose part number differs is another product`() {
        val verdict = pageVerdict("Sony WH-1000XM5 Wireless Headphones", ListingPageData(mpn = "WH1000XM5/B"), WatchedProduct(title = "Sony WH-1000XM6", model = "WH-1000XM6"))

        assertFalse(verdict.isProduct)
        assertTrue(verdict.reason!!.contains("WH1000XM5/B"))
    }

    @Test
    fun `a page made for the item is set aside without any list of accessory words`() {
        val verdict = pageVerdict("Hard Travel Case for Sony WH-1000XM6 Headphones", null, WatchedProduct(title = "Sony WH-1000XM6 Headphones"))

        assertFalse(verdict.isProduct)
        assertEquals("made for this item, not the item itself", verdict.reason)
    }

    @Test
    fun `the item for something else is still the item`() {
        assertTrue(pageVerdict("Sony WH-1000XM6 Wireless Headphones for Travel", null, WatchedProduct(title = "Sony WH-1000XM6 Headphones")).isProduct)
    }

    @Test
    fun `tracking an accessory matches the accessory, not the item it's for`() {
        val case = WatchedProduct(title = "Hard case for Sony WH-1000XM6")

        assertTrue(pageVerdict("Hard Travel Case for Sony WH-1000XM6", null, case).isProduct)
    }

    @Test
    fun `a page priced far below the others is held back to check`() {
        fun tab(
            site: String,
            price: Double,
        ) = ResearchTab("https://$site/p", site, state = ResearchTabState.PRICED, price = price)
        val tabs = listOf(tab("bestbuy.com", 329.99), tab("walmart.com", 331.0), tab("target.com", 339.99), tab("amazon.com", 24.99))

        val flagged = flagPriceOutliers(tabs)

        assertEquals(ResearchTabState.NOT_USED, flagged.single { it.marketplace == "amazon.com" }.state)
        assertEquals(3, flagged.count { it.state == ResearchTabState.PRICED })
    }

    @Test
    fun `a page filed under a wholly different kind of product is set aside`() {
        fun tab(
            site: String,
            category: String?,
        ) = ResearchTab("https://$site/p", site, state = ResearchTabState.PRICED, price = 300.0, category = category)
        val tabs = listOf(tab("bestbuy.com", "Headphones"), tab("walmart.com", "Over-Ear Headphones"), tab("target.com", "Headphones"), tab("ebay.com", "Replacement Ear Pads"))

        val flagged = flagCategoryOutliers(tabs)

        assertEquals(ResearchTabState.SET_ASIDE, flagged.single { it.marketplace == "ebay.com" }.state)
        assertEquals(3, flagged.count { it.state == ResearchTabState.PRICED })
    }

    @Test
    fun `a run's cost reads in cents`() {
        assertEquals("0.8¢", costLabel(0.0083))
        assertEquals("2¢", costLabel(0.02))
        assertEquals("12¢", costLabel(0.125))
    }
}
