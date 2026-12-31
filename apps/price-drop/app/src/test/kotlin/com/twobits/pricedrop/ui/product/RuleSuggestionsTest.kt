package com.twobits.pricedrop.ui.product

import com.twobits.pricedrop.data.model.WatchedProduct
import com.twobits.webresearch.ListingPageData
import com.twobits.webresearch.LoadedPage
import com.twobits.webresearch.ResearchTabState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RuleSuggestionsTest {
    @Test
    fun targetSuggestionsComeFromTheCurrentAndLowestPrice() {
        val product = WatchedProduct(title = "AirPods Pro 3", currentPrice = 249.0, trackedLow = 199.0)

        assertEquals(listOf(236.55, 224.1, 199.0), targetSuggestions(product).map { it.price })
        assertTrue(targetSuggestions(WatchedProduct(title = "No price yet")).isEmpty())
    }

    @Test
    fun modelNumbersAreSuggestedFromPageTitlesButNotSizesOrTheProductsOwn() {
        val product = WatchedProduct(title = "AirPods Pro 3", model = "MFHP4LL/A")
        val titles =
            listOf(
                "Apple AirPods Pro 3 MFHP4LL/A USB-C 2025",
                "AirPods Pro 3 A3063 Wireless Earbuds 128GB",
                "Apple AirPods Pro 3rd Gen A3063",
            )

        assertEquals(listOf("A3063"), modelNumberSuggestions(product, titles))
    }

    @Test
    fun aPricedPageAboutAnotherProductIsSetAsideAndNotCounted() {
        val product = WatchedProduct(title = "Airpod Pro Gen 3")
        val ridgid = LoadedPage("https://www.homedepot.com/p/1", ListingPageData(title = "RIDGID Pro Gear System Tool Bag", price = 119.0, currency = "USD"), null, null, "")
        val apple = LoadedPage("https://www.apple.com/p/2", ListingPageData(title = "AirPods Pro 3", price = 249.0, currency = "USD"), null, null, "")

        val tabs = listOf(researchTabFor(ridgid.url, ridgid, emptySet(), product), researchTabFor(apple.url, apple, emptySet(), product))

        assertEquals(ResearchTabState.SET_ASIDE, tabs[0].state)
        // Set aside, but + can still add it, as "It is" on the research page (Rich, Dec 31).
        assertEquals(true, tabs[0].canAdd)
        assertEquals(ResearchTabState.PRICED, tabs[1].state)
        assertEquals("1 of 2 pages showed this product's price. 1 page was another product.", researchSummary(tabs))
        assertEquals(
            "1 of 2 pages showed this product's price. 1 page was another product. Saved its price under Found sources.",
            researchSummary(tabs, saved = 1),
        )
        // Only priced pages about this product are saved, never one set aside.
        assertEquals(listOf(apple.url), researchFinds(tabs).map { it.url })
    }

    @Test
    fun aPageForAnApprovedEquivalentModelIsNotSetAside() {
        // Codex on #267.
        val drive = WatchedProduct(title = "Western Digital WD40EFPX", equivalentPartNumbers = "WD40EFZZ")
        val page = LoadedPage("https://www.bestbuy.com/p/1", ListingPageData(title = "WD Red Plus WD40EFZZ", price = 99.0, currency = "USD"), null, null, "")

        assertEquals(ResearchTabState.PRICED, researchTabFor(page.url, page, emptySet(), drive).state)
    }
}
