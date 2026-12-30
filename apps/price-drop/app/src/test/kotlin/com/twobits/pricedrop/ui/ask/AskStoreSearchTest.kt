package com.twobits.pricedrop.ui.ask

import com.twobits.pricedrop.data.remote.model.SearchHit
import com.twobits.pricedrop.data.remote.storeSearchQuery
import com.twobits.pricedrop.data.repository.ProductSearchOutcome
import com.twobits.pricedrop.data.repository.SearchProblem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AskStoreSearchTest {
    @Test
    fun storeResultsListStorePagesAndLeaveOutGooglePages() {
        val outcome =
            ProductSearchOutcome(
                listOf(
                    SearchHit("Apple AirPods Pro 3", 249.0, "Best Buy", "https://www.bestbuy.com/site/1.p"),
                    SearchHit("AirPods Pro 3", 229.0, "Google", "https://www.google.com/shopping/product/9"),
                ),
            )

        val text = storeSearchResultText("AirPods Pro 3", outcome)

        assertTrue(text.contains("- Apple AirPods Pro 3 | Best Buy | $249.00 | https://www.bestbuy.com/site/1.p"))
        assertTrue(!text.contains("google.com"))
    }

    @Test
    fun noSearchServiceIsSaidPlainly() {
        assertEquals(
            "No store search is set up in Services, so nothing was searched.",
            storeSearchResultText("x", ProductSearchOutcome(emptyList(), problem = SearchProblem.NoService)),
        )
        assertEquals("AirPods Pro 3", storeSearchQuery("""{"query":" AirPods Pro 3 "}"""))
        assertEquals("", storeSearchQuery("not json"))
    }
}
