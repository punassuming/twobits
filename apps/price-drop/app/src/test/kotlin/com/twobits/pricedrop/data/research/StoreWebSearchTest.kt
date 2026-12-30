package com.twobits.pricedrop.data.research

import com.google.gson.Gson
import com.google.gson.JsonParser
import com.twobits.pricedrop.data.model.WatchedProduct
import com.twobits.pricedrop.data.provider.ProviderSettingsStore
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/** Rich, Dec 30: "PriceDrop needs to fan out, search in Google then open pages, like Shelf Snap". */
class StoreWebSearchTest {
    private val product = WatchedProduct(title = "Apple AirPods Pro 3", model = "MFHP4LL/A")

    @Test
    fun eachStoreGetsItsOwnSearchAndOneGeneralSearchFollows() {
        val queries = storeQueries(product)
        assertEquals(STORE_SITES.size + 1, queries.size)
        assertEquals("Apple AirPods Pro 3 MFHP4LL/A site:bestbuy.com", queries.single { it.first?.domain == "bestbuy.com" }.second)
        assertEquals("Apple AirPods Pro 3 MFHP4LL/A price", queries.last().second)
        // A model number the title already names isn't added twice.
        assertEquals("Sony WH-1000XM6", storeSearchWords(WatchedProduct(title = "Sony WH-1000XM6", model = "WH1000XM6")))
    }

    @Test
    fun onlyStoreProductPagesAboutTheProductAreKept() {
        val hits =
            listOf(
                WebHit("Apple - AirPods Pro 3, Wireless Earbuds - Best Buy", "https://www.bestbuy.com/site/apple-airpods-pro-3/6376563.p"),
                WebHit("Headphones & Earbuds - Best Buy", "https://www.bestbuy.com/category/headphones"),
                WebHit("RIDGID Pro Gear System Gen 2.0 Tool Box", "https://www.homedepot.com/p/ridgid-12345"),
                WebHit("Amazon.com: Apple AirPods Pro 3", "https://www.amazon.com/Apple-AirPods-Pro-3/dp/B0FQ1"),
                WebHit("AirPods Pro 3 review", "https://www.theverge.com/airpods-pro-3-review"),
            )
        val (kept, leftOut) = pickStorePages("q", hits, product, perQuery = 4)
        assertEquals(listOf("Best Buy", "Amazon"), kept.map { it.store })
        assertEquals("not a store's product page", leftOut.single { it.first.url.contains("category") }.second)
        assertEquals("another product", leftOut.single { it.first.url.contains("homedepot") }.second)
        assertNull(storeProductPage("https://www.target.com/s?searchTerm=airpods"))
        assertEquals("Target", storeProductPage("https://www.target.com/p/apple-airpods-pro-3/-/A-1")?.name)
    }

    @Test
    fun aServiceThatFailsHandsItsQueriesToTheNextAndIsSkippedAfter() =
        runTest {
            val calls = mutableListOf<String>()
            val searchApi =
                object : WebSearchService {
                    override val name = "SearchAPI"

                    override suspend fun search(
                        query: String,
                        num: Int,
                    ): List<WebHit> {
                        synchronized(calls) { calls += name }
                        throw IOException("HTTP 429")
                    }
                }
            val serper =
                object : WebSearchService {
                    override val name = "Serper"

                    override suspend fun search(
                        query: String,
                        num: Int,
                    ): List<WebHit> {
                        synchronized(calls) { calls += name }
                        return if ("site:bestbuy.com" in query) {
                            listOf(WebHit("Apple - AirPods Pro 3 - Best Buy", "https://www.bestbuy.com/site/apple-airpods-pro-3/6376563.p"))
                        } else {
                            emptyList()
                        }
                    }
                }
            val search = StoreWebSearch(OkHttpClient(), Gson(), mockk<ProviderSettingsStore>(relaxed = true))
            search.servicesOverride = listOf(searchApi, serper)

            val result = search.search(product)

            assertEquals(listOf("https://www.bestbuy.com/site/apple-airpods-pro-3/6376563.p"), result.pages.map { it.url })
            // SearchAPI's limit costs one try per query running when it failed, not one for every query.
            assertTrue(calls.count { it == "SearchAPI" } <= 4)
            assertEquals(STORE_SITES.size + 1, calls.count { it == "Serper" })
            assertTrue(result.notes.all { it.service == "Serper" })
        }

    @Test
    fun organicResultsAreReadFromEitherService() {
        val serper = JsonParser.parseString("""[{"title":"A","link":"https://a.test/p","snippet":"s"},{"title":"no link"}]""").asJsonArray
        assertEquals(listOf(WebHit("A", "https://a.test/p", "s")), hitsOf(serper))
        assertEquals(listOf(1, 3, 2, 4), interleave(listOf(listOf(1, 2), listOf(3, 4))))
    }
}
