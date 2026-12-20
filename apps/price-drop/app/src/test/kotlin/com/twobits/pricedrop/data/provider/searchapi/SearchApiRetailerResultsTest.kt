package com.twobits.pricedrop.data.provider.searchapi

import com.google.gson.JsonParser
import com.twobits.pricedrop.data.provider.contracts.RetailerEngine
import com.twobits.pricedrop.data.repository.retailerEnginesFor
import com.twobits.pricedrop.domain.tracking.TrackedOffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchApiRetailerResultsTest {
    @Test
    fun `store engine result becomes the store's own offer with its model number`() {
        val root =
            JsonParser
                .parseString(
                    """
                    {"organic_results": [
                      {"title": "WD Red Plus 4TB NAS Internal Hard Drive", "extracted_price": 194.99,
                       "link": "https://www.bestbuy.com/site/6447384.p", "model_number": "WD40EFZZ-SPCPAN0",
                       "seller": {"id": "bby", "name": "Best Buy"}},
                      {"title": "No price here", "link": "https://www.bestbuy.com/site/1.p"}
                    ]}
                    """.trimIndent(),
                ).asJsonObject

        val candidates = parseRetailerResults(root, RetailerEngine.BEST_BUY, "searchapi-retail", limit = 10)

        assertEquals(2, candidates.size)
        val offer = candidates.first().offer!!
        assertEquals("Best Buy", offer.merchant.name)
        assertEquals(19_499L, offer.totalPrice.amountMinor)
        assertEquals("WD40EFZZ-SPCPAN0", candidates.first().identity.manufacturerPartNumber)
        assertEquals(null, candidates[1].offer)
    }

    @Test
    fun `price check asks only the tracked store's engine`() {
        assertEquals(setOf(RetailerEngine.BEST_BUY), retailerEnginesFor("best-buy"))
        assertEquals(setOf(RetailerEngine.HOME_DEPOT), retailerEnginesFor("the-home-depot"))
        assertTrue(retailerEnginesFor("newegg").isEmpty())
        assertEquals(RetailerEngine.entries.toSet(), retailerEnginesFor(""))
        assertEquals(RetailerEngine.entries.toSet(), retailerEnginesFor(TrackedOffer.ANY_STORE))
    }
}
