package com.twobits.pricedrop.ui.search

import com.twobits.pricedrop.data.model.WatchedProduct
import com.twobits.pricedrop.domain.product.Availability
import com.twobits.pricedrop.domain.product.ItemCondition
import com.twobits.pricedrop.domain.product.Merchant
import com.twobits.pricedrop.domain.product.Money
import com.twobits.pricedrop.domain.product.ProductOffer
import com.twobits.pricedrop.domain.product.ProviderRef
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant

class SiteGroupsTest {
    private fun offer(
        store: String,
        url: String,
        price: Double,
    ): ProductOffer {
        val money = Money((price * 100).toLong(), "USD")
        return ProductOffer(
            merchant = Merchant(store.lowercase(), store),
            itemPrice = money,
            totalPrice = money,
            availability = Availability.IN_STOCK,
            condition = ItemCondition.NEW,
            productUrl = url,
            observedAt = Instant.EPOCH,
            provider = ProviderRef("serper", "byok"),
        )
    }

    private val results =
        listOf(
            SearchResult(
                title = "Sony WH-1000XM6 Wireless Headphones",
                price = 329.99,
                source = "serper",
                url = "https://www.google.com/shopping/product/1",
                offers =
                    listOf(
                        offer("Best Buy", "https://www.bestbuy.com/site/sony/6505727.p?skuId=6505727", 329.99),
                        offer("Walmart", "https://www.walmart.com/ip/sony/123?athbdg=L1600", 331.0),
                        offer("Target", "https://www.google.com/url?q=x", 339.99),
                    ),
            ),
            SearchResult(title = "Sony WH-1000XM6 Silver", price = 334.0, source = "serper", url = "https://www.walmart.com/ip/sony-silver/456"),
            SearchResult(title = "Hard case for Sony WH-1000XM6", price = 24.99, source = "serper", url = "https://www.walmart.com/ip/case/789"),
            // The same Walmart page again, found by another search with its own tracking tag.
            SearchResult(title = "Sony WH-1000XM6 Wireless Headphones", price = 331.0, source = "serper", url = "https://www.walmart.com/ip/sony/123?athcpid=9"),
        )

    @Test
    fun `results are grouped by the site that sells each listing, each page once`() {
        val groups = siteGroups(results)

        assertEquals(listOf("walmart.com", "bestbuy.com", "Target"), groups.map { it.site })
        assertEquals(3, groups.first().listings.size)
        assertEquals(24.99, groups.first().from)
    }

    @Test
    fun `a store known only by name keeps its listing, with the page found later`() {
        val target = siteGroups(results).single { it.site == "Target" }.listings.single()

        assertEquals("", target.url)
    }

    @Test
    fun `the cheapest listing of the item itself starts ticked on each of the cheapest sites`() {
        val groups = siteGroups(results)
        val item = WatchedProduct(title = results.first().title)

        val ticked = defaultSiteTicks(groups, results, item)
        val tickedListings = groups.flatMap { it.listings }.filter { it.key in ticked }

        assertEquals(listOf("bestbuy.com", "walmart.com", "Target"), tickedListings.sortedBy { it.price }.map { it.site })
        assertEquals("3 listings at 3 sites", tickedSummary(groups, ticked))
    }
}
