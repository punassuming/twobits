package com.twobits.pricedrop.data.research

import com.twobits.pricedrop.data.model.WatchedProduct
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchResultPagesTest {
    private val airpods = WatchedProduct(title = "Airpod Pro Gen 3")

    @Test
    fun googlePagesAreSearchEnginePagesAndRedirectsAreUnwrapped() {
        assertTrue(isSearchEnginePage("https://www.google.com/shopping/product/123"))
        assertTrue(isSearchEnginePage("https://www.google.co.uk/search?q=airpods"))
        assertFalse(isSearchEnginePage("https://www.bestbuy.com/site/123.p"))
        assertEquals("https://www.target.com/p/a-1", storePageUrl("https://www.google.com/url?q=https%3A%2F%2Fwww.target.com%2Fp%2Fa-1&sa=U"))
        assertEquals("https://www.google.com/shopping/product/123", storePageUrl("https://www.google.com/shopping/product/123"))
    }

    @Test
    fun aPageTitleMustBeAboutTheProduct() {
        assertTrue(titleIsAboutProduct("Apple AirPods Pro 3 Wireless Earbuds", airpods))
        assertTrue(titleIsAboutProduct("AirPod pros gen 3", airpods))
        assertFalse(titleIsAboutProduct("RIDGID Pro Gear System 22 in. Tool Bag", airpods))
        assertFalse(titleIsAboutProduct("Apple AirPods Pro 2", airpods))
        // Codex on #267: an ordinal generation counts, and a year isn't a generation.
        assertTrue(titleIsAboutProduct("Apple AirPods Pro (3rd Generation) 2025", airpods))
        assertFalse(titleIsAboutProduct("Apple AirPods Pro (2nd Generation) 2025", airpods))
        assertTrue(titleIsAboutProduct("", airpods))
        // Codex on #267: the same model number written without its dash.
        assertTrue(titleIsAboutProduct("Sony WH1000XM5 Wireless Noise Cancelling Headphones", WatchedProduct(title = "Sony WH-1000XM5")))
        assertTrue(titleIsAboutProduct("Sony WH1000XM5", WatchedProduct(title = "Headphones", model = "WH-1000XM5")))
    }
}
