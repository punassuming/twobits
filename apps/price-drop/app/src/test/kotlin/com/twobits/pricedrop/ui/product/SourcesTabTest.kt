package com.twobits.pricedrop.ui.product

import com.twobits.pricedrop.data.model.Offer
import com.twobits.pricedrop.data.model.SourceState
import com.twobits.pricedrop.data.model.WatchedProduct
import com.twobits.pricedrop.data.research.PAGE_SOURCE
import com.twobits.pricedrop.data.research.RESEARCH_SOURCE
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The item page's Sources tab and its "cheaper elsewhere" note (Dec 30 plan). */
class SourcesTabTest {
    private fun offer(
        url: String,
        price: Double,
        source: String = RESEARCH_SOURCE,
        state: String = SourceState.FOUND,
    ) = Offer(productId = 1, retailer = url.substringAfter("www.").substringBefore('/'), basePrice = price, effectivePrice = price, url = url, source = source, state = state)

    private val offers =
        listOf(
            offer("https://www.apple.com/p/1", 249.0, PAGE_SOURCE, SourceState.PINNED),
            offer("https://www.bestbuy.com/site/2", 199.99),
            offer("https://www.target.com/p/3", 189.0, state = SourceState.DISMISSED),
            offer("https://www.walmart.com/ip/4", 209.0, source = "serper", state = ""),
        )

    @Test
    fun `found sources are research finds and search offers, not pinned or dismissed pages`() {
        assertEquals(listOf("https://www.bestbuy.com/site/2", "https://www.walmart.com/ip/4"), foundSourceOffers(offers).map { it.url })
    }

    @Test
    fun `a found source cheaper than the price followed now is named, and a dismissed one never is`() {
        val product = WatchedProduct(title = "AirPods Pro 3", currentPrice = 249.0)

        assertEquals("https://www.bestbuy.com/site/2", cheaperElsewhere(product, offers)?.url)
        assertNull(cheaperElsewhere(product.copy(currentPrice = 199.99), offers))
        assertNull(cheaperElsewhere(product.copy(currentPrice = 0.0), offers))
    }

    @Test
    fun `a page the checks already read isn't offered again as found, even from a store search`() {
        val withRepeat = offers + offer("https://www.apple.com/p/1", 199.0, source = "rainforest", state = "")

        assertEquals(listOf("https://www.bestbuy.com/site/2", "https://www.walmart.com/ip/4"), foundSourceOffers(withRepeat).map { it.url })
        assertEquals("https://www.bestbuy.com/site/2", cheaperElsewhere(WatchedProduct(title = "AirPods", currentPrice = 249.0), withRepeat)?.url)
    }

    @Test
    fun `the Sources tab counts new finds`() {
        assertEquals("Sources", sourcesTabLabel(0))
        assertEquals("Sources · 2 new", sourcesTabLabel(2))
    }
}
