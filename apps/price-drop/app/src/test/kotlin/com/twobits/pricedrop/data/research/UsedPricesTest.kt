package com.twobits.pricedrop.data.research

import com.twobits.pricedrop.data.model.CONDITION_NEW
import com.twobits.pricedrop.data.model.CONDITION_OPEN_BOX
import com.twobits.pricedrop.data.model.CONDITION_REFURBISHED
import com.twobits.pricedrop.data.model.CONDITION_USED
import com.twobits.pricedrop.data.model.Offer
import com.twobits.pricedrop.data.model.SourceState
import com.twobits.pricedrop.data.model.WatchedProduct
import com.twobits.pricedrop.ui.product.flagPriceOutliers
import com.twobits.pricedrop.ui.product.researchSummary
import com.twobits.pricedrop.ui.product.suggestedUsedTarget
import com.twobits.pricedrop.ui.search.PickRow
import com.twobits.pricedrop.ui.search.SourcePick
import com.twobits.pricedrop.ui.search.defaultTicks
import com.twobits.pricedrop.ui.search.pinnedSources
import com.twobits.webresearch.ListingPageData
import com.twobits.webresearch.ResearchTab
import com.twobits.webresearch.ResearchTabState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Used prices for the same item, kept in their own group (Dec 30 plan, section 4). */
class UsedPricesTest {
    private val product = WatchedProduct(title = "AirPods Pro 3", brand = "Apple", model = "MFHP4LL/A", currentPrice = 249.0)

    @Test
    fun `a page's condition comes from its listing data, then its title, then the site`() {
        assertEquals(CONDITION_USED, conditionOf("https://www.bestbuy.com/site/x.p", ListingPageData(title = "AirPods Pro 3", condition = "Used")))
        assertEquals(CONDITION_NEW, conditionOf("https://www.ebay.com/itm/123", ListingPageData(title = "AirPods Pro 3", condition = "New")))
        assertEquals(CONDITION_REFURBISHED, conditionOf("https://www.amazon.com/dp/B0", null, "Apple AirPods Pro 3 (Renewed)"))
        assertEquals(CONDITION_OPEN_BOX, conditionOf("https://www.bestbuy.com/site/x.p", null, "AirPods Pro 3 - Open-Box Excellent"))
        assertEquals(CONDITION_USED, conditionOf("https://www.target.com/p/1", null, "Pre-owned AirPods Pro 3"))
        // A marketplace listing that says nothing counts as used; a store page as new.
        assertEquals(CONDITION_USED, conditionOf("https://www.mercari.com/us/item/m123/", null, "AirPods Pro 3"))
        assertEquals(CONDITION_NEW, conditionOf("https://www.target.com/p/1", null, "Apple AirPods Pro 3"))
    }

    @Test
    fun `used marketplaces are searched on their listing pages, with no general query`() {
        val queries = storeQueries(product, USED_SITES, general = false)
        assertEquals(USED_SITES.size, queries.size)
        assertTrue(queries.any { it.second.endsWith("site:ebay.com/itm") })
        assertTrue(queries.none { it.first == null })
        assertEquals("eBay", storeProductPage("https://www.ebay.com/itm/1234567890")?.name)
        assertEquals("Swappa", storeProductPage("https://swappa.com/listing/view/LAAA12345")?.name)
        assertEquals(null, storeProductPage("https://www.ebay.com/sch/i.html?_nkw=airpods"))
    }

    private fun page(
        url: String,
        price: Double,
        condition: String,
        state: String = SourceState.PINNED,
    ) = Offer(productId = 1, retailer = url, basePrice = price, effectivePrice = price, url = url, source = PAGE_SOURCE, state = state, condition = condition)

    @Test
    fun `a cheaper used page never sets the price of an item tracked new, but an item tracked only used follows it`() {
        val newPage = page("https://www.target.com/p/1", 199.99, CONDITION_NEW)
        val usedPage = page("https://www.ebay.com/itm/2", 149.0, CONDITION_USED)
        assertEquals(newPage.url, cheapestPage(listOf(newPage, usedPage))?.url)
        assertEquals(usedPage.url, cheapestPage(listOf(usedPage))?.url)
        // A new page that showed no price this time still keeps used pages out.
        assertEquals(null, cheapestPage(listOf(newPage.copy(availability = PAGE_MISSED), usedPage)))
    }

    private fun row(
        url: String,
        price: Double,
        condition: String?,
    ) = PickRow(ResearchTab(url, url.substringAfter("www.").substringBefore('/'), state = ResearchTabState.PRICED, price = price, condition = condition))

    @Test
    fun `used rows start unticked, group apart, and keep their condition when tracked`() {
        val pick =
            SourcePick(
                item = product,
                searching = false,
                rows =
                    listOf(
                        row("https://www.ebay.com/itm/1", 120.0, CONDITION_USED),
                        row("https://swappa.com/listing/view/2", 130.0, CONDITION_USED),
                        row("https://www.target.com/p/3", 199.99, CONDITION_NEW),
                        row("https://www.bestbuy.com/site/4.p", 209.99, CONDITION_NEW),
                    ),
            )
        assertEquals(setOf("https://www.target.com/p/3", "https://www.bestbuy.com/site/4.p"), defaultTicks(pick))
        assertEquals(listOf("https://www.ebay.com/itm/1", "https://swappa.com/listing/view/2"), pick.usedSellers.map { it.url })
        assertEquals(2, pick.sellers.size)
        val ticked = pick.copy(rows = pick.rows.map { it.copy(ticked = it.url.contains("ebay")) })
        assertEquals(CONDITION_USED, pinnedSources(ticked).single().condition)
    }

    private fun tab(
        price: Double,
        condition: String?,
    ) = ResearchTab("https://x.test/$price", "X", state = ResearchTabState.PRICED, price = price, condition = condition)

    @Test
    fun `outliers are judged within new and within used, so a fair used price isn't held back`() {
        val tabs = listOf(tab(199.0, "new"), tab(205.0, "new"), tab(210.0, "new"), tab(60.0, "used"), tab(55.0, "used"), tab(70.0, "used"), tab(20.0, "new"))
        val flagged = flagPriceOutliers(tabs).filter { it.state == ResearchTabState.NOT_USED }.map { it.price }
        assertEquals(listOf(20.0), flagged)
        assertEquals("7 of 7 pages showed this product's price, 3 of them used or refurbished.", researchSummary(tabs))
    }

    @Test
    fun `the used target starts just under the cheapest used price found, else at 70 percent of new`() {
        val used = page("https://www.ebay.com/itm/2", 149.5, CONDITION_USED, state = SourceState.FOUND)
        assertEquals(148.0, suggestedUsedTarget(product, listOf(used)), 0.001)
        assertEquals(174.0, suggestedUsedTarget(product, emptyList()), 0.001)
        assertEquals(120.0, suggestedUsedTarget(product.copy(usedTargetPrice = 120.0), listOf(used)), 0.001)
    }
}
