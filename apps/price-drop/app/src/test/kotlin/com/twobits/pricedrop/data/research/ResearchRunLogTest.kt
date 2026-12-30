package com.twobits.pricedrop.data.research

import com.google.gson.JsonParser
import com.twobits.pricedrop.data.model.WatchedProduct
import com.twobits.webresearch.ListingPageData
import com.twobits.webresearch.LoadedPage
import com.twobits.webresearch.PriceSource
import com.twobits.webresearch.ResearchTab
import com.twobits.webresearch.ResearchTabState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Rich, Dec 30: "We need better diagnostic monitoring". One run's export holds every step. */
class ResearchRunLogTest {
    @Test
    fun theExportHoldsEachSearchPageAndSaveOfTheRun() {
        var now = 1_000L
        val log = ResearchRunLog("research", WatchedProduct(id = 7, title = "Airpod Pro Gen 3"), clock = { now })
        log.candidate("https://www.bestbuy.com/site/1", "search", "Apple - AirPods Pro 3", 199.99)
        log.search(
            ResearchSearchNote(
                by = "research",
                query = "Airpod Pro Gen 3",
                services = listOf(ResearchSearchNote.Service("serper", "SUCCESS", 12, 840, null)),
                results =
                    listOf(
                        ResearchSearchNote.Result("Apple - AirPods Pro 3", "https://www.bestbuy.com/site/1", 199.99, "HIGH_CONFIDENCE", kept = true, why = null),
                        ResearchSearchNote.Result("RIDGID Pro Gear System", "https://www.homedepot.com/p/2", 119.0, "POSSIBLE_VARIANT", kept = false, why = "not about this product"),
                    ),
            ),
        )
        val page =
            LoadedPage(
                url = "https://www.bestbuy.com/site/1",
                data = ListingPageData(title = "Apple - AirPods Pro 3", price = 199.99, currency = "USD", priceFrom = PriceSource.SHOWN),
                httpStatus = 200,
                botCheck = null,
                diagnosis = "3.1 s · HTTP 200 · price \$199.99 from the price shown on the page",
            )
        val tab = ResearchTab(page.url, "bestbuy.com", title = "Apple - AirPods Pro 3", state = ResearchTabState.PRICED, price = 199.99, canAdd = true)
        log.page(page.url, 1_200L, 4_300L, page, tab)
        log.saved(page.url, 199.99, "Other sellers")
        now = 9_000L
        log.finish("1 of 1 pages showed this product's price. Saved its price under Other sellers.", listOf(tab))

        val json = JsonParser.parseString(log.toJson()).asJsonObject
        assertEquals("research", json.get("kind").asString)
        assertEquals("Airpod Pro Gen 3", json.getAsJsonObject("product").get("title").asString)
        assertEquals(
            "search",
            json
                .getAsJsonArray("candidates")[0]
                .asJsonObject
                .get("from")
                .asString,
        )
        val results = json.getAsJsonArray("searches")[0].asJsonObject.getAsJsonArray("results")
        assertEquals("not about this product", results[1].asJsonObject.get("why").asString)
        val read = json.getAsJsonArray("pages")[0].asJsonObject
        assertEquals(3_100L, read.get("ms").asLong)
        assertEquals(PriceSource.SHOWN, read.get("priceFrom").asString)
        assertTrue(read.get("reader").asString.contains("HTTP 200"))
        assertEquals(
            199.99,
            json
                .getAsJsonArray("saved")[0]
                .asJsonObject
                .get("price")
                .asDouble,
            0.001,
        )
        assertEquals(8_000L, json.getAsJsonObject("result").get("ms").asLong)
        assertFalse(json.has("agent"))
        assertTrue(log.summary().contains("1 read, 1 with a price, 1 saved"))
    }

    @Test
    fun aPageThatNeverOpenedSaysSo() {
        val log = ResearchRunLog("deep", WatchedProduct(title = "Remote"), clock = { 0L })
        log.page("https://shop.example/1", 0L, 15_000L, null, ResearchTab("https://shop.example/1", "shop.example", state = ResearchTabState.NEEDS_YOU, note = "the page didn't open"))

        val read =
            JsonParser
                .parseString(log.toJson())
                .asJsonObject
                .getAsJsonArray("pages")[0]
                .asJsonObject
        assertEquals("the page didn't open", read.get("reader").asString)
        assertEquals("NEEDS_YOU", read.get("state").asString)
    }
}
