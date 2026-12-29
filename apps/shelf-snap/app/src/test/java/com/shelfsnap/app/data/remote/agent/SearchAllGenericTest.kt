package com.shelfsnap.app.data.remote.agent

import com.google.gson.JsonObject
import com.shelfsnap.app.data.remote.search.PageReaderService
import com.shelfsnap.app.data.remote.search.ReaderProvider
import com.shelfsnap.app.data.remote.search.WebSearchResult
import com.shelfsnap.app.data.remote.search.readerOpensPage
import com.twobits.agent.EvidenceStore
import com.twobits.agent.ToolContext
import com.twobits.agent.ToolOutcome
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.Collections

class SearchAllGenericTest {
    private class FakeBackend(
        override val providerKey: String,
        private val fail: Boolean = false,
        override val costUsd: Double = 0.001,
        private val results: (String) -> List<WebSearchResult> = { emptyList() },
    ) : AgentSearchBackend {
        val queries: MutableList<String> = Collections.synchronizedList(mutableListOf())
        override val label = providerKey
        override val honorsSiteFilter = true

        override suspend fun search(query: String): List<WebSearchResult> {
            queries.add(query)
            if (fail) throw IOException("$providerKey down")
            return results(query)
        }
    }

    private fun listing(
        id: String,
        site: String = "mercari.com/us/item",
    ) = WebSearchResult(title = "Sony RMF-TX520U $id", url = "https://www.$site/m$id/", snippet = "Sony voice remote")

    @Test
    fun searchAllRunsTheSpecificAndGenericWordsOnEveryMarketplace() {
        val backend =
            FakeBackend("serper") { query ->
                val site = query.substringAfter("site:")
                if (query.startsWith("Sony RMF")) listOf(listing("10", site)) else listOf(listing("10", site), listing("11", site))
            }
        val context = ToolContext(EvidenceStore())
        val args =
            JsonObject().apply {
                addProperty("query", "Sony RMF-TX520U")
                addProperty("generic_query", "Sony voice remote")
            }

        val outcome = runBlocking { SearchAllMarketplacesTool(backend).call(args, context) }

        assertTrue(outcome is ToolOutcome.Ok)
        assertEquals(AGENT_MARKETPLACES.size * 2, backend.queries.size)
        assertTrue(backend.queries.any { it == "Sony voice remote site:offerup.com/item" })
        val searches = (outcome as ToolOutcome.Ok).result.asJsonObject.getAsJsonArray("searches")
        // Each marketplace lists its listings once, from both searches.
        searches.forEach { assertEquals(2, it.asJsonObject.getAsJsonArray("results").size()) }
    }

    @Test
    fun aCloudReaderNeverOpensPoshmarkEtsyOrSwappaPages() {
        val reader =
            object : PageReaderService {
                override suspend fun read(
                    pageUrl: String,
                    apiKey: String,
                    maxChars: Int,
                ): String? = throw AssertionError("opened $pageUrl")
            }
        val evidence = EvidenceStore()
        val record =
            evidence.add(
                WebSearchResult(title = "Sony Walkman WM-FX301", url = "https://www.etsy.com/listing/1865915630/sony", snippet = "$45").toEvidence("seed"),
            )
        // A cloud reader never opens Poshmark, Etsy or Swappa pages.
        val tool = ReadPageTool(reader = reader, readerKey = "key", readerLabel = "Jina AI Reader", rejectionReason = { null })

        val outcome = runBlocking { tool.call(JsonObject().apply { addProperty("id", record.id) }, ToolContext(evidence)) }

        assertTrue(outcome is ToolOutcome.Skipped)
    }

    @Test
    fun theInAppBrowserOpensEtsyPoshmarkAndSwappaPages() {
        // Rich, Dec 26: "Expect that all phone browsers should work".
        val opened = mutableListOf<String>()
        val reader =
            object : PageReaderService {
                override suspend fun read(
                    pageUrl: String,
                    apiKey: String,
                    maxChars: Int,
                ): String = "Title: Sony Walkman WM-FX301\nPrice: \$45.00 (from the page's listing data)".also { opened.add(pageUrl) }
            }
        val evidence = EvidenceStore()
        val record =
            evidence.add(
                WebSearchResult(title = "Sony Walkman WM-FX301", url = "https://www.etsy.com/listing/1865915630/sony", snippet = "$45").toEvidence("seed"),
            )
        val tool = ReadPageTool(reader = reader, readerKey = "in-app-browser", readerLabel = "In-app browser", rejectionReason = { null }, inAppBrowser = true)

        val outcome = runBlocking { tool.call(JsonObject().apply { addProperty("id", record.id) }, ToolContext(evidence)) }

        assertTrue(outcome is ToolOutcome.Ok)
        assertEquals(listOf("https://www.etsy.com/listing/1865915630/sony"), opened)
        assertTrue(readerOpensPage(ReaderProvider.IN_APP, "https://poshmark.com/listing/Sony-remote-123", "poshmark"))
        assertFalse(readerOpensPage(ReaderProvider.JINA, "https://poshmark.com/listing/Sony-remote-123", "poshmark"))
    }

    @Test
    fun aGenericQueryKeepsItsItemWordsEvenWhenTheSpecificOneHasThem() {
        // Codex on #256: "Sony voice remote" was dropped beside "Sony RMF-TX520U voice remote".
        val backend = FakeBackend("serper")
        val args =
            JsonObject().apply {
                addProperty("query", "Sony RMF-TX520U voice remote")
                addProperty("generic_query", "Sony voice remote")
            }
        runBlocking { SearchAllMarketplacesTool(backend, brand = "Sony").call(args, ToolContext(EvidenceStore())) }
        assertTrue(backend.queries.any { it.startsWith("Sony voice remote site:") })
    }

    @Test
    fun aBrandAndBroadCategoryIsNotAGenericSearch() {
        // Rich, Dec 25: "Sony electric is way too generic".
        val backend = FakeBackend("serper")
        val args =
            JsonObject().apply {
                addProperty("query", "Sony RMF-TX520U")
                addProperty("generic_query", "Sony electronics")
            }
        runBlocking { SearchAllMarketplacesTool(backend, brand = "Sony").call(args, ToolContext(EvidenceStore())) }
        assertEquals(AGENT_MARKETPLACES.size, backend.queries.size)
        assertTrue(backend.queries.none { it.contains("electronics") })
    }

    @Test
    fun aPricierSearchServiceRunsOnlyWhatTheCallMaySpend() {
        // SearchAPI at $0.004 a search with $0.03 a call: the 7 specific searches, no generic ones.
        val backend =
            object : AgentSearchBackend {
                val queries: MutableList<String> = Collections.synchronizedList(mutableListOf())
                override val providerKey = "searchapi"
                override val label = "SearchAPI"
                override val costUsd = 0.004
                override val honorsSiteFilter = true

                override suspend fun search(query: String): List<WebSearchResult> {
                    queries.add(query)
                    return emptyList()
                }
            }
        val tool = SearchAllMarketplacesTool(backend, brand = "Sony", maxCallUsd = 0.03)
        val args =
            JsonObject().apply {
                addProperty("query", "Sony RMF-TX520U")
                addProperty("generic_query", "Sony voice remote")
            }
        runBlocking { tool.call(args, ToolContext(EvidenceStore())) }
        assertEquals(7, backend.queries.size)
        assertTrue(backend.queries.all { it.startsWith("Sony RMF-TX520U site:") })
        assertEquals(0.028, tool.costUsd, 1e-9)
    }

    @Test
    fun movingToAPricierServiceStaysWithinTheCallsAllowance() {
        // Codex on #265: 14 searches planned at Serper's $0.001 must not all replay at $0.004.
        val serper = FakeBackend("serper", fail = true)
        val searchapi = FakeBackend("searchapi", costUsd = 0.004)
        val tool = SearchAllMarketplacesTool(FailoverSearchBackend(listOf(serper, searchapi)), brand = "Sony", maxCallUsd = 0.03)
        val args =
            JsonObject().apply {
                addProperty("query", "Sony RMF-TX520U")
                addProperty("generic_query", "Sony voice remote")
            }

        runBlocking { tool.call(args, ToolContext(EvidenceStore())) }

        assertTrue(serper.queries.isNotEmpty())
        assertTrue(searchapi.queries.isNotEmpty())
        assertTrue(searchapi.queries.size < AGENT_MARKETPLACES.size * 2)
        assertTrue(tool.costUsd <= 0.03 + 1e-9)
    }

    @Test
    fun lateLinkResolutionReachesTheProviderThatReturnedTheLinks() =
        runBlocking {
            // Codex on #265: a fresh failover backend starts at SearchAPI, which can't resolve links.
            val searchapi = FakeBackend("searchapi")
            val serper =
                object : AgentSearchBackend {
                    override val providerKey = "serper"
                    override val label = "Serper"
                    override val costUsd = 0.001
                    override val honorsSiteFilter = true

                    override suspend fun search(query: String): List<WebSearchResult> = emptyList()

                    override suspend fun resolveLater(links: List<String>): Map<String, String> = links.associateWith { "https://sfbay.craigslist.org/d/x/1.html" }
                }

            val resolved = FailoverSearchBackend(listOf(searchapi, serper)).resolveLater(listOf("https://www.google.com/goto?url=abc"))

            assertEquals("https://sfbay.craigslist.org/d/x/1.html", resolved["https://www.google.com/goto?url=abc"])
        }

    @Test
    fun aCallIsChargedForTheSearchesItRan() {
        // Codex on #256: with no generic query a call runs 7 searches, so it costs 7, not 14.
        val backend = FakeBackend("serper")
        val tool = SearchAllMarketplacesTool(backend, brand = "Sony")
        runBlocking { tool.call(JsonObject().apply { addProperty("query", "Sony RMF-TX520U") }, ToolContext(EvidenceStore())) }
        assertEquals(7, backend.queries.size)
        assertEquals(0.007, tool.costUsd, 1e-9)
        runBlocking {
            tool.call(
                JsonObject().apply {
                    addProperty("query", "Sony RMF-TX520U")
                    addProperty("generic_query", "Sony voice remote")
                },
                ToolContext(EvidenceStore()),
            )
        }
        assertEquals(0.014, tool.costUsd, 1e-9)
        // A call that runs nothing costs nothing.
        runBlocking { tool.call(JsonObject(), ToolContext(EvidenceStore())) }
        assertEquals(0.0, tool.costUsd, 1e-9)
    }
}
