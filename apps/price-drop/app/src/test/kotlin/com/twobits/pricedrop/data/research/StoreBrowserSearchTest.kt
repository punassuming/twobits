package com.twobits.pricedrop.data.research

import com.twobits.pricedrop.data.model.WatchedProduct
import com.twobits.webresearch.ListingPageData
import com.twobits.webresearch.LoadedPage
import com.twobits.webresearch.PageLink
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Dec 30 plan, section 3: each store's own search page, in the app's browser, before Google. */
class StoreBrowserSearchTest {
    private val product = WatchedProduct(title = "Apple AirPods Pro 3", model = "MFHP4LL/A")

    @Test
    fun aStoresSearchPageAddressCarriesTheWords() {
        val bestBuy = STORE_SITES.single { it.domain == "bestbuy.com" }
        val homeDepot = STORE_SITES.single { it.domain == "homedepot.com" }

        assertEquals("https://www.bestbuy.com/site/searchpage.jsp?st=Apple+AirPods+Pro+3", bestBuy.searchPageFor("Apple AirPods Pro 3"))
        assertEquals("https://www.homedepot.com/s/Apple%20AirPods%20Pro%203", homeDepot.searchPageFor("Apple AirPods Pro 3"))
        assertNull(bestBuy.searchPageFor(" "))
    }

    @Test
    fun aStoresSearchPageIsNeverTakenForAProductPage() {
        assertNull(storeProductPage("https://www.newegg.com/p/pl?d=airpods"))
        assertNull(storeProductPage("https://www.bestbuy.com/site/searchpage.jsp?st=airpods"))
        assertEquals("Newegg", storeProductPage("https://www.newegg.com/apple-airpods-pro-3/p/N82E16826")?.name)
    }

    @Test
    fun productLinksAboutTheProductAreKeptAndStoresThatFallShortGoToGoogle() =
        runTest {
            val bestBuy = "https://www.bestbuy.com/site/apple-airpods-pro-3/6376.p?skuId=6376&utm_source=x"
            val reader =
                object : PagePriceReader {
                    override suspend fun read(
                        url: String,
                        onOpen: () -> Unit,
                    ): LoadedPage? =
                        when {
                            "bestbuy.com" in url ->
                                LoadedPage(
                                    url,
                                    ListingPageData(
                                        title = "airpods pro 3 - Best Buy",
                                        text = "results",
                                        links =
                                            listOf(
                                                PageLink("https://www.bestbuy.com/site/headphones/abcat0204000.c", "Headphones and earbuds"),
                                                PageLink(bestBuy, "Apple - AirPods Pro 3, Wireless Active Noise Cancelling Earbuds"),
                                                PageLink("https://www.bestbuy.com/site/apple-airpods-pro-2/6447.p", "Apple - AirPods Pro 2"),
                                            ),
                                    ),
                                    200,
                                    null,
                                    "",
                                )

                            "amazon.com" in url -> LoadedPage(url, ListingPageData(text = "Enter the characters you see below"), 503, "enter the characters you see below", "")
                            else -> null
                        }
                }

            val result = StoreBrowserSearch(reader).search(product, STORE_SITES.filter { it.domain in setOf("bestbuy.com", "amazon.com", "target.com") })

            assertEquals(listOf("https://www.bestbuy.com/site/apple-airpods-pro-3/6376.p?skuId=6376"), result.pages.map { it.url })
            assertEquals("Best Buy", result.pages.single().store)
            assertEquals(setOf("amazon.com", "target.com"), result.needGoogle.map { it.domain }.toSet())
            // A page that showed a check is no answer.
            assertEquals(1, result.pagesOpened)
            val amazon = result.notes.single { "amazon.com" in it.query }
            assertTrue(amazon.problem!!.startsWith("the store showed a check"))
            // The AirPods Pro 2 link is another product, with its reason; menus aren't listed.
            assertEquals(
                listOf("another product"),
                result.notes
                    .single { "bestbuy.com" in it.query }
                    .leftOut
                    .map { it.second },
            )
        }
}
