package com.twobits.pricedrop.data.research

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.twobits.agent.AgentRunResult
import com.twobits.agent.EvidenceStore
import com.twobits.agent.NewEvidence
import com.twobits.agent.StopReason
import com.twobits.agent.ToolContext
import com.twobits.agent.ToolOutcome
import com.twobits.agent.Verdict
import com.twobits.pricedrop.data.model.WatchedProduct
import com.twobits.webresearch.ListingPageData
import com.twobits.webresearch.LoadedPage
import com.twobits.webresearch.ResearchTab
import com.twobits.webresearch.ResearchTabState
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PriceResearchAgentTest {
    private val product = WatchedProduct(title = "Sony WH-1000XM6")

    @Test
    fun theCheapestMatchWithAPagePriceIsTheBestAndOnlyPagePricesCount() {
        val store = EvidenceStore()
        store.add(NewEvidence("seed", "Sony WH-1000XM6 Black", "https://www.bestbuy.com/p/1", "bestbuy.com", 399.0))
        store.add(NewEvidence("seed", "Sony WH-1000XM6", "https://www.target.com/p/2", "target.com", 349.0))
        store.add(NewEvidence("seed", "Sony WH-1000XM5 refurbished", "https://www.ebay.com/itm/3", "ebay.com", 199.0))
        store.add(NewEvidence("seed", "Sony WH-1000XM6 (snippet only)", "https://shop.example/4", "shop.example", 150.0))
        store.setVerdict("e3", Verdict.REJECT, "refurbished, older model")
        store.setVerdict("e4", Verdict.MATCH, "same model")
        val reads =
            mapOf(
                "https://www.bestbuy.com/p/1" to ResearchTab("https://www.bestbuy.com/p/1", "bestbuy.com", state = ResearchTabState.PRICED, price = 379.99),
                "https://www.target.com/p/2" to ResearchTab("https://www.target.com/p/2", "target.com", state = ResearchTabState.PRICED, price = 359.0),
            )
        val outcome = outcomeOf(run(store, listOf("e1", "e2", "e4")), reads, product)

        // The page's own price, not the search result's; the snippet-only match has no price.
        assertEquals("target.com", outcome.best!!.marketplace)
        assertEquals(359.0, outcome.best!!.price!!, 0.001)
        assertTrue(outcome.message.startsWith("Cheapest match: $359.00 at target.com."))
        val byUrl = outcome.tabs.associateBy { it.url }
        assertNull(byUrl.getValue("https://shop.example/4").price)
        assertEquals(ResearchTabState.SET_ASIDE, byUrl.getValue("https://www.ebay.com/itm/3").state)
        assertTrue(byUrl.getValue("https://www.target.com/p/2").canAdd)
        // Matches first, cheapest first.
        assertEquals("https://www.target.com/p/2", outcome.tabs.first().url)
        // Every match with a page price can be saved, cheapest first; the snippet-only one can't.
        assertEquals(listOf("https://www.target.com/p/2", "https://www.bestbuy.com/p/1"), outcome.matches.map { it.url })
    }

    @Test
    fun aCitedListingTheModelRejectedIsNotTheCheapestMatch() {
        // Codex on #260: citing a rejected id must not undo the verdict.
        val store = EvidenceStore()
        store.add(NewEvidence("seed", "Sony WH-1000XM6", "https://www.target.com/p/2", "target.com", 349.0))
        store.add(NewEvidence("seed", "Sony WH-1000XM6 ear pads", "https://shop.example/5", "shop.example", 29.0))
        store.setVerdict("e2", Verdict.REJECT, "ear pads only")
        val reads =
            mapOf(
                "https://www.target.com/p/2" to ResearchTab("https://www.target.com/p/2", "target.com", state = ResearchTabState.PRICED, price = 359.0),
                "https://shop.example/5" to ResearchTab("https://shop.example/5", "shop.example", state = ResearchTabState.PRICED, price = 29.0),
            )
        val outcome = outcomeOf(run(store, listOf("e1", "e2")), reads, product)

        assertEquals("target.com", outcome.best!!.marketplace)
        assertEquals(ResearchTabState.SET_ASIDE, outcome.tabs.single { it.url == "https://shop.example/5" }.state)
    }

    @Test
    fun theWatchedPageShowsAsWatched() {
        val store = EvidenceStore()
        store.add(NewEvidence("seed", "Sony WH-1000XM6", "https://www.target.com/p/2", "target.com", 349.0))
        val reads = mapOf("https://www.target.com/p/2" to ResearchTab("https://www.target.com/p/2", "target.com", state = ResearchTabState.PRICED, price = 359.0))
        val watched = product.copy(source = PAGE_SOURCE, productUrl = "https://www.target.com/p/2")
        val tab = outcomeOf(run(store, listOf("e1")), reads, watched).tabs.single()
        assertEquals(ResearchTabState.ADDED, tab.state)
        assertTrue(!tab.canAdd)
    }

    @Test
    fun readingAPageTakesItsPriceFromThePageItself() =
        runTest {
            val store = EvidenceStore()
            store.add(NewEvidence("seed", "Sony WH-1000XM6", "https://www.target.com/p/2", "target.com", 349.0))
            val opened = mutableListOf<ResearchTab>()
            val reader =
                object : PagePriceReader {
                    override suspend fun read(
                        url: String,
                        onOpen: () -> Unit,
                    ): LoadedPage = LoadedPage(url, ListingPageData(title = "Sony WH-1000XM6 | Target", price = 359.0, currency = "USD", text = "In stock"), 200, null, "")
                }
            val outcome = ReadStorePageTool(reader) { opened += it }.call(JsonObject().apply { addProperty("id", "e1") }, ToolContext(store))

            assertTrue(outcome is ToolOutcome.Ok)
            assertEquals(359.0, store.get("e1")!!.price!!, 0.001)
            assertTrue(store.get("e1")!!.pageVerified)
            assertEquals("Sony WH-1000XM6", opened.single().title)
        }

    private fun run(
        store: EvidenceStore,
        matches: List<String>,
    ) = AgentRunResult(
        stopReason = StopReason.FINISHED,
        finish =
            JsonObject().apply {
                add("matches", JsonArray().apply { matches.forEach { add(it) } })
                addProperty("summary", "Two stores sell it new.")
            },
        evidence = store,
        trace = emptyList(),
        costUsd = 0.01,
        modelTurns = 3,
        toolCalls = 4,
        pageReads = 2,
        durationMs = 1_000L,
    )
}
