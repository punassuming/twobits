package com.shelfsnap.app.data.remote.agent

import com.twobits.agent.Evidence
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchAllResultTest {
    private fun records(
        market: String,
        count: Int,
    ): List<Evidence> =
        (1..count).map { i ->
            Evidence(
                id = "$market$i",
                source = "search_all_marketplaces",
                title = "Sony RMF-TX520U voice remote control, tested and working, $market listing $i of many",
                url = "https://example.com/$market/$i",
                platform = market,
                snippet = "Sony voice remote RMF-TX520U. ".repeat(20),
            )
        }

    @Test
    fun aFullResultFitsAndEveryMarketplaceStillShows() {
        val byMarketplace = listOf("mercari", "offerup", "fbmarket", "craigslist").associateWith { records(it, 8) }
        val result = searchAllResult("Sony RMF-TX520U", byMarketplace)
        assertTrue(result.toString().length <= 7_500)
        val searches = result.getAsJsonArray("searches")
        assertEquals(4, searches.size())
        searches.forEach { assertTrue(it.asJsonObject.getAsJsonArray("results").size() > 0) }
        assertEquals(
            "craigslist",
            searches
                .last()
                .asJsonObject
                .get("marketplace")
                .asString,
        )
    }

    @Test
    fun aSmallResultKeepsFullSnippets() {
        val result = searchAllResult("Sony", mapOf("mercari" to records("mercari", 2)))
        val first =
            result
                .getAsJsonArray("searches")[0]
                .asJsonObject
                .getAsJsonArray("results")[0]
                .asJsonObject
        assertEquals(200, first.get("snippet").asString.length)
    }
}
