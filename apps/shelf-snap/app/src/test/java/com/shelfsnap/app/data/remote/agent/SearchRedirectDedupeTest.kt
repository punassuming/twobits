package com.shelfsnap.app.data.remote.agent

import com.google.gson.JsonObject
import com.shelfsnap.app.data.remote.search.WebSearchResult
import com.twobits.agent.EvidenceStore
import com.twobits.agent.NewEvidence
import com.twobits.agent.ToolContext
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class SearchRedirectDedupeTest {
    private class OneResult(
        private val result: WebSearchResult,
    ) : AgentSearchBackend {
        override val providerKey = "serper"
        override val label = "Serper"
        override val costUsd = 0.001
        override val honorsSiteFilter = true

        override suspend fun search(query: String): List<WebSearchResult> = listOf(result)
    }

    private val goto = "https://www.google.com/goto?url=CAESabc"

    private suspend fun searchCraigslist(
        store: EvidenceStore,
        snippet: String,
    ) {
        val result = WebSearchResult("Sony voice remote RMF-TX520U", goto, snippet, platformKey = "craigslist")
        WebSearchTool(OneResult(result)).call(JsonObject().apply { addProperty("query", "site:craigslist.org sony remote") }, ToolContext(store))
    }

    @Test
    fun theSameListingComingBackAsARedirectReusesItsRecord() =
        runTest {
            val store = EvidenceStore()
            store.add(NewEvidence("seed", "Sony voice remote RMF-TX520U", "https://phoenix.craigslist.org/view/d/sony/1", "craigslist", snippet = "Works great, pickup only. \$14"))
            searchCraigslist(store, "Works great, pickup only. \$14")
            assertEquals(1, store.all().size)
        }

    @Test
    fun anotherSellersListingWithTheSameTitleIsKept() =
        runTest {
            val store = EvidenceStore()
            // Same title on another marketplace, and on the same one with different text.
            store.add(NewEvidence("seed", "Sony voice remote RMF-TX520U", "https://www.mercari.com/us/item/m1/", "mercari", snippet = "Works great, pickup only. \$14"))
            store.add(NewEvidence("seed", "Sony voice remote RMF-TX520U", "https://phoenix.craigslist.org/view/d/sony/2", "craigslist", snippet = "Like new in box. \$25"))
            searchCraigslist(store, "Works great, pickup only. \$14")
            assertEquals(3, store.all().size)
        }
}
