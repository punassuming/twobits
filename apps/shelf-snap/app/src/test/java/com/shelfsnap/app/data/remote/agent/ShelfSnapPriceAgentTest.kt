package com.shelfsnap.app.data.remote.agent

import com.shelfsnap.app.data.model.Condition
import com.shelfsnap.app.data.model.Item
import com.shelfsnap.app.data.model.MarketQuery
import com.shelfsnap.app.data.model.MarketResearch
import com.shelfsnap.app.data.model.PageReadOutcome
import com.shelfsnap.app.data.remote.PriceResearchResult
import com.shelfsnap.app.data.remote.PriceResearchService
import com.shelfsnap.app.data.remote.SearchEvidence
import com.shelfsnap.app.data.remote.search.PageReaderResolver
import com.shelfsnap.app.data.remote.search.PageReaderService
import com.shelfsnap.app.data.remote.search.ReaderProvider
import com.shelfsnap.app.data.remote.search.SearchProvider
import com.shelfsnap.app.data.remote.search.WebSearchResolver
import com.shelfsnap.app.data.remote.search.WebSearchResult
import com.shelfsnap.app.data.remote.search.WebSearchService
import com.twobits.agent.ModelAdapter
import com.twobits.agent.ModelConversation
import com.twobits.agent.ModelReply
import com.twobits.agent.ModelUsage
import com.twobits.agent.ToolCall
import com.twobits.agent.ToolChoice
import com.twobits.agent.ToolSpec
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class ShelfSnapPriceAgentTest {
    private val item =
        Item(
            id = 1,
            title = "Instant Pot Duo 6 qt",
            brand = "Instant Pot",
            model = "Duo 6 qt",
            category = "Kitchen",
            condition = Condition.GOOD,
        )

    /** Today's seed: two clean sold comps, one lot, one parts listing. */
    private val seedResults =
        listOf(
            WebSearchResult("Instant Pot Duo 6qt", "https://www.ebay.com/itm/1", "", "ebay", 45.0, true, "Sold Nov 30"),
            WebSearchResult("Instant Pot Duo 6qt", "https://www.ebay.com/itm/2", "", "ebay", 52.0, true, "Sold Dec 4"),
            WebSearchResult("LOT 3 Instant Pot Duo", "https://www.ebay.com/itm/3", "", "ebay", 150.0, true, "Sold Dec 1"),
            WebSearchResult("Instant Pot Duo for parts", "https://www.ebay.com/itm/4", "", "ebay", 9.0, true, "Sold Dec 2"),
        )

    private val mercariService = FakeSearchService(SearchProvider.SEARCHAPI)
    private val priceService = mockk<PriceResearchService>()
    private val resolver = mockk<WebSearchResolver>()
    private val readers = mockk<PageReaderResolver>(relaxed = true)

    private fun agent(model: ModelAdapter): ShelfSnapPriceAgent {
        coEvery { priceService.gatherSeedEvidence(any(), any(), any(), any(), any(), any(), any(), any()) } returns
            SearchEvidence(results = seedResults, providerKey = "searchapi", soldCapable = true)
        every { resolver.resolve(SearchProvider.SEARCHAPI) } returns mercariService
        return ShelfSnapPriceAgent(mockk(relaxed = true), priceService, resolver, readers, mockk(relaxed = true)).also { it.adapterFactory = { model } }
    }

    private fun request() =
        DeepResearchRequest(
            item = item,
            model = "gpt-6-luna",
            openAiAuthHeader = "Bearer test",
            searchProviders = listOf(SearchProvider.SEARCHAPI to "key"),
        )

    @Test
    fun rejectsLotsAndPartsSearchesAgainAndPricesFromMatches() =
        runTest {
            val model =
                Script(
                    call(
                        "record_evidence",
                        """{"verdicts":[{"id":"e1","verdict":"match","note":"same"},{"id":"e2","verdict":"match","note":"same"},""" +
                            """{"id":"e3","verdict":"reject","note":"lot of 3"},{"id":"e4","verdict":"reject","note":"parts only"}]}""",
                    ),
                    call("marketplace_search", """{"platform":"mercari","query":"Instant Pot Duo 6 qt"}"""),
                    call("finish", """{"matches":["e1","e2","e5"],"summary":"Two eBay sales and a Mercari sale agree.","confidence":70}"""),
                )

            val result = agent(model).research(request())

            assertEquals(null, result.error)
            val research = result.research
            assertEquals(3, research.comps.size)
            // Median of the three sold comps (45, 50, 52), not today's average that a lot would drag up.
            assertEquals(50.0, research.averageSoldPrice, 0.001)
            assertEquals(listOf("lot of 3", "parts only"), research.deepResearch!!.rejected.map { it.reason })
            assertEquals("Instant Pot Duo 6 qt site:mercari.com/us/item", mercariService.queries.single())
            // Steps name the marketplace and leave out the site: filter and evidence ids.
            assertTrue(research.deepResearch!!.steps.any { it.startsWith("Searched Mercari for \"Instant Pot Duo 6 qt\"") })
            assertTrue(research.deepResearch!!.steps.none { it.contains("site:") })
            assertTrue(
                research.deepResearch!!
                    .steps
                    .first()
                    .startsWith("Ran the standard"),
            )
            assertNotNull(research.debug)
            // Calls and tokens per service, for the Market tab's Debug info and the debug log.
            val usage = research.debug!!.serviceUsage!!.associateBy { it.name }
            assertEquals(3, usage.getValue("OpenAI (Deep research)").calls)
            assertEquals(6_000, usage.getValue("OpenAI (Deep research)").inputTokens)
            assertEquals(450, usage.getValue("OpenAI (Deep research)").outputTokens)
            assertEquals(1, usage.getValue("SearchAPI.io").calls)
            assertEquals(4, research.debug!!.totalApiCalls)
        }

    @Test
    fun ebayFollowUpsAreRefusedAndEbayResultsAreDropped() =
        runTest {
            mercariService.extra =
                listOf(WebSearchResult("Duo on eBay", "https://www.ebay.com/itm/99", "", null, 48.0, true))
            val model =
                Script(
                    call("web_search", """{"query":"instant pot duo ebay sold"}"""),
                    call("web_search", """{"query":"instant pot duo 6 qt price"}"""),
                    call("finish", """{"matches":["e1"],"summary":"ok","confidence":40}"""),
                )

            val result = agent(model).research(request())

            assertEquals(listOf("instant pot duo 6 qt price"), mercariService.queries)
            assertTrue(model.outputs[0].contains("not available"))
            // The Mercari result becomes e5; the eBay result never gets an id (it would be e6).
            assertTrue(model.outputs[1].contains("\"e5\""))
            assertFalse(model.outputs[1].contains("\"e6\""))
            assertEquals(1, result.research.comps.size)
        }

    @Test
    fun aBlockedMatchKeepsItsPriceButAGoneOneIsSetAside() =
        runTest {
            // Codex on #265: a bot check on the page says nothing against the search result's price.
            val model = Script(call("finish", """{"matches":["e1","e2"],"summary":"ok","confidence":50}"""))
            val agent = agent(model)
            val reads =
                listOf(
                    PageReadOutcome("eBay", "https://www.ebay.com/itm/1", verified = false, reason = "bot check", unreadable = true),
                    PageReadOutcome("eBay", "https://www.ebay.com/itm/2", verified = false, reason = "the site says the listing is gone (sold or removed)"),
                )
            coEvery { priceService.gatherSeedEvidence(any(), any(), any(), any(), any(), any(), any(), any()) } returns
                SearchEvidence(results = seedResults, providerKey = "searchapi", soldCapable = true, pageOutcomes = reads)

            val result = agent.research(request().copy(readerProvider = ReaderProvider.IN_APP, readerKey = "in-app"))

            val urls = result.research.comps.map { it.sourceUrl }
            assertTrue(urls.contains("https://www.ebay.com/itm/1"))
            assertFalse(urls.contains("https://www.ebay.com/itm/2"))
            assertEquals(
                1,
                result.research.deepResearch!!
                    .tally!!
                    .gone,
            )
        }

    @Test
    fun aListingTheSeedAlreadyReadIsNotOpenedAgainAndKeepsItsPagePrice() =
        runTest {
            // Rich's Dec 29 run opened an eBay and a Poshmark page twice: the seed had read them.
            val unpriced = WebSearchResult("Instant Pot Duo 6qt", "https://www.mercari.com/us/item/m7", "", "mercari", null, false)
            val pageReader = mockk<PageReaderService>(relaxed = true)
            every { readers.resolve(any()) } returns pageReader
            val model = Script(call("finish", """{"matches":["e1","e5"],"summary":"ok","confidence":50}"""))
            val agent = agent(model)
            coEvery { priceService.gatherSeedEvidence(any(), any(), any(), any(), any(), any(), any(), any()) } returns
                SearchEvidence(
                    results = seedResults + unpriced,
                    providerKey = "searchapi",
                    pageOutcomes = listOf(PageReadOutcome("Mercari", "https://www.mercari.com/us/item/m7", verified = true, pagePrice = 31.0)),
                )

            val result = agent.research(request().copy(readerProvider = ReaderProvider.IN_APP, readerKey = "in-app"))

            coVerify(exactly = 0) { pageReader.read("https://www.mercari.com/us/item/m7", any(), any()) }
            val comp = result.research.comps.single { it.sourceUrl == "https://www.mercari.com/us/item/m7" }
            assertEquals(31.0, comp.price, 0.001)
        }

    @Test
    fun aSeedReadThatLeftNoPriceCanBeReadAgain() =
        runTest {
            // Codex on #268: the seed keeps page text for a few reads only, so a live read with no
            // price kept must not block the page from being read again.
            val unpriced = WebSearchResult("Instant Pot Duo 6qt", "https://www.mercari.com/us/item/m8", "", "mercari", null, false)
            val pageReader = mockk<PageReaderService>(relaxed = true)
            coEvery { pageReader.read(any(), any(), any()) } returns "Instant Pot Duo 6qt  Price: \$33.00  Buy now"
            every { readers.resolve(any()) } returns pageReader
            val model = Script(call("finish", """{"matches":["e1","e5"],"summary":"ok","confidence":50}"""))
            val agent = agent(model)
            coEvery { priceService.gatherSeedEvidence(any(), any(), any(), any(), any(), any(), any(), any()) } returns
                SearchEvidence(
                    results = seedResults + unpriced,
                    providerKey = "searchapi",
                    pageOutcomes = listOf(PageReadOutcome("Mercari", "https://www.mercari.com/us/item/m8", verified = true)),
                )
            every { priceService.confirmedListingRejectionReason(any()) } returns null

            agent.research(request().copy(readerProvider = ReaderProvider.IN_APP, readerKey = "in-app"))

            coVerify(exactly = 1) { pageReader.read("https://www.mercari.com/us/item/m8", any(), any()) }
        }

    @Test
    fun theSameListingWithADifferentTrackingTagCountsOnce() =
        runTest {
            // Google tags each search's link with its own srsltid; the Dec 29 run counted a
            // Poshmark listing twice because of it.
            mercariService.extra =
                listOf(WebSearchResult("Instant Pot Duo 6 Qt", "https://www.mercari.com/us/item/m1?srsltid=AY6E96abc", "", "mercari", 50.0, true))
            val model =
                Script(
                    call("marketplace_search", """{"platform":"mercari","query":"Instant Pot Duo 6 qt"}"""),
                    call("finish", """{"matches":["e1","e2","e5"],"summary":"ok","confidence":60}"""),
                )

            val result = agent(model).research(request())

            assertTrue(model.outputs[0].contains("\"e5\""))
            assertFalse(model.outputs[0].contains("\"e6\""))
            assertEquals(3, result.research.comps.size)
            assertEquals(1, result.research.comps.count { it.sourceUrl.startsWith("https://www.mercari.com/us/item/m1") })
        }

    @Test
    fun modelFailureFallsBackToTheStandardEstimate() =
        runTest {
            val model = Script(failAtEnd = true)
            coEvery {
                priceService.synthesizeFromEvidence(any(), any(), any(), any(), any(), any(), any(), any(), any())
            } returns PriceResearchResult(research = MarketResearch(averageSoldPrice = 51.0), suggestedValue = 51.0)

            val result = agent(model).research(request())

            coVerify(exactly = 1) { priceService.synthesizeFromEvidence(any(), any(), any(), any(), any(), any(), any(), any(), any()) }
            assertEquals(51.0, result.research.averageSoldPrice, 0.001)
            assertNotNull(result.research.deepResearch!!.fallbackReason)
        }

    @Test
    fun searchThatNeverAnsweredSkipsTheAgent() =
        runTest {
            val model = Script(call("web_search", """{"query":"instant pot"}"""))
            val down =
                SearchEvidence(
                    providerKey = "serper",
                    error = "Serper.dev didn't answer all 2 searches in time.",
                    downProviderKeys = setOf("serper"),
                    queries =
                        listOf(
                            MarketQuery(label = "Serper.dev", query = "a", resultCount = 0, error = "timeout"),
                            MarketQuery(label = "Serper.dev", query = "b", resultCount = 0, error = "timeout"),
                        ),
                )
            val agent = agent(model)
            coEvery { priceService.gatherSeedEvidence(any(), any(), any(), any(), any(), any(), any(), any()) } returns down
            coEvery {
                priceService.synthesizeFromEvidence(any(), any(), any(), any(), any(), any(), any(), any(), any())
            } returns PriceResearchResult(research = MarketResearch(averageSoldPrice = 40.0, searchError = down.error), suggestedValue = 40.0)

            val result = agent.research(request())

            // The model never ran: its searches would have failed the same way.
            assertTrue(model.outputs.isEmpty())
            assertEquals(down.error, result.research.searchError)
            assertEquals(0, result.research.deepResearch!!.modelTurns)
            assertTrue(
                result.research.deepResearch!!
                    .fallbackReason!!
                    .contains("No search answered"),
            )
            assertTrue(
                result.research.deepResearch!!
                    .steps
                    .first()
                    .contains("none got an answer"),
            )
        }

    @Test
    fun agentSearchesMoveOnWhenAProviderFails() =
        runTest {
            val serper = FakeSearchService(SearchProvider.SERPER).apply { failure = IOException("timeout") }
            every { resolver.resolve(SearchProvider.SERPER) } returns serper
            val model =
                Script(
                    call("marketplace_search", """{"platform":"mercari","query":"Instant Pot Duo 6 qt"}"""),
                    call("web_search", """{"query":"instant pot duo 6 qt price"}"""),
                    call("finish", """{"matches":["e1"],"summary":"ok","confidence":40}"""),
                )

            agent(model).research(request().copy(searchProviders = listOf(SearchProvider.SERPER to "k1", SearchProvider.SEARCHAPI to "k2")))

            // Serper failed once; that search and the next went to SearchAPI.
            assertEquals(1, serper.queries.size)
            assertEquals(2, mercariService.queries.size)
            assertTrue(model.outputs.none { it.contains("\"error\"") })
        }

    @Test
    fun onlyAnsweredSeedSearchesAreCharged() {
        // Codex on #265: a first round that failed and a retry that answered aren't both billed.
        val failed = List(6) { MarketQuery(label = "SearchAPI.io", query = "q$it", error = "timeout") }
        val answered = List(3) { MarketQuery(label = "SearchAPI.io", query = "q$it", resultCount = 8) }
        val serper = MarketQuery(label = "Serper.dev", query = "s", resultCount = 8)
        val request = request().copy(searchProviders = listOf(SearchProvider.SEARCHAPI to "k", SearchProvider.SERPER to "k"), readerProvider = ReaderProvider.IN_APP)

        assertEquals(0.013, seedCostUsd(SearchEvidence(queries = failed + answered + serper), request), 1e-9)
    }

    @Test
    fun proRunGrantParsing() {
        assertEquals("tok", parseProRunGrant(200, """{"run_token":"tok","remaining":29}""").token)
        assertEquals(29, parseProRunGrant(200, """{"run_token":"tok","remaining":29}""").remaining)
        assertEquals(null, parseProRunGrant(429, """{"error":"limit"}""").token)
        assertNotNull(parseProRunGrant(404, "").refusal)
    }

    private fun call(
        name: String,
        args: String,
    ) = ModelReply("", listOf(ToolCall("c-$name-${args.hashCode()}", name, args)), ModelUsage(2_000, 150))
}

private class Script(
    vararg replies: ModelReply,
    private val failAtEnd: Boolean = false,
) : ModelAdapter,
    ModelConversation {
    private val queue = ArrayDeque(replies.toList())
    val outputs = mutableListOf<String>()

    override fun start(
        systemPrompt: String,
        userMessage: String,
        tools: List<ToolSpec>,
    ): ModelConversation = this

    override suspend fun next(choice: ToolChoice): ModelReply {
        if (queue.isEmpty() && failAtEnd) throw IOException("model down")
        return queue.removeFirstOrNull() ?: ModelReply("", emptyList())
    }

    override fun addToolResults(results: List<Pair<ToolCall, String>>) {
        results.forEach { outputs.add(it.second) }
    }

    override fun addUserNote(text: String) = Unit
}

private class FakeSearchService(
    override val provider: SearchProvider,
) : WebSearchService {
    val queries = mutableListOf<String>()
    var extra: List<WebSearchResult> = emptyList()
    var failure: IOException? = null

    override suspend fun search(
        query: String,
        apiKey: String,
        limit: Int,
    ): List<WebSearchResult> {
        queries.add(query)
        failure?.let { throw it }
        return listOf(
            WebSearchResult("Instant Pot Duo 6 Qt", "https://www.mercari.com/us/item/m1", "Sold", "mercari", 50.0, true, "Sold Dec 3"),
        ) + extra
    }
}
