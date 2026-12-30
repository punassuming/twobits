package com.twobits.pricedrop.data.research

import com.twobits.agent.ModelAdapter
import com.twobits.agent.ModelConversation
import com.twobits.agent.ModelReply
import com.twobits.agent.ModelUsage
import com.twobits.agent.ToolCall
import com.twobits.agent.ToolChoice
import com.twobits.agent.ToolSpec
import com.twobits.core.pro.ExecutionMode
import com.twobits.pricedrop.data.model.WatchedProduct
import com.twobits.pricedrop.data.provider.AiFeature
import com.twobits.pricedrop.data.provider.PriceDropProvider
import com.twobits.pricedrop.data.provider.ProviderSettingsStore
import com.twobits.pricedrop.data.repository.ResearchCandidate
import com.twobits.pricedrop.data.repository.ResearchSeed
import com.twobits.pricedrop.data.repository.WatchlistRepository
import com.twobits.webresearch.ListingPageData
import com.twobits.webresearch.LoadedPage
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

/** PriceDrop's Deep research on the shared engine (Dec 30 plan, phase 2). */
class DeepResearchRunTest {
    private val product = WatchedProduct(id = 7, title = "Apple AirPods Pro 3")
    private val opened = CopyOnWriteArrayList<String>()

    private val prices =
        (1..9).associate { "https://www.store$it.example/p/$it" to 200.0 + it } +
            mapOf("https://www.store9.example/p/9" to 189.99)

    private val reader =
        object : PagePriceReader {
            override suspend fun read(
                url: String,
                onOpen: () -> Unit,
            ): LoadedPage {
                opened += url
                return LoadedPage(url, ListingPageData(title = "Apple AirPods Pro 3", price = prices[url], currency = "USD", text = "In stock"), 200, null, "")
            }
        }

    private fun agent(
        seed: ResearchSeed,
        model: ScriptModel,
    ): PriceResearchAgent {
        val repo = mockk<WatchlistRepository>(relaxed = true)
        coEvery { repo.researchSeed(any(), any()) } returns seed
        coEvery { repo.watchedPages(any()) } returns emptySet()
        val settings = mockk<ProviderSettingsStore>(relaxed = true)
        coEvery { settings.getMode(PriceDropProvider.OPENAI) } returns ExecutionMode.BYOK
        coEvery { settings.getKey(PriceDropProvider.OPENAI) } returns "sk-test"
        coEvery { settings.getFeatureModel(AiFeature.SEARCH) } returns "gpt-6-luna"
        return PriceResearchAgent(repo, reader, settings).also { it.adapterFactory = { _, _ -> model } }
    }

    private fun seedOf(count: Int) =
        ResearchSeed(
            candidates = (1..count).map { ResearchCandidate("https://www.store$it.example/p/$it", "Apple AirPods Pro 3", null) },
            searchAnswered = true,
            services = emptyList(),
        )

    @Test
    fun topPagesAreReadFirstAndMatchesMissingAPriceAreOpenedAfter() =
        runTest {
            // The AI sees the first 8 pages read, judges the 9th a match without opening it, and
            // the run opens it after: it's the cheapest, so it's the answer.
            val model =
                ScriptModel(
                    call("read_page", """{"id":"e1"}"""),
                    call("record_evidence", """{"verdicts":[{"id":"e1","verdict":"match"},{"id":"e9","verdict":"match"}]}"""),
                    call("finish", """{"matches":["e1"],"summary":"Two stores sell it."}"""),
                )

            val outcome = agent(seedOf(9), model).research(product)

            assertEquals((1..9).map { "https://www.store$it.example/p/$it" }.toSet(), opened.toSet())
            assertEquals("every page opens once", 9, opened.size)
            assertTrue("record_evidence" in model.tools)
            assertTrue(model.firstMessage.contains("page_read"))
            // Asked for a page read before it started, the AI gets the first read's details back.
            assertTrue(model.results.any { (call, out) -> call.name == "read_page" && out.contains("\"title\"") && out.contains("In stock") })
            assertEquals(189.99, outcome.best!!.price!!, 0.001)
            assertTrue(outcome.message.startsWith("Cheapest match: $189.99"))
        }

    @Test
    fun withEverySearchDownTheAiNeverRuns() =
        runTest {
            val model = ScriptModel()

            val outcome = agent(ResearchSeed(emptyList(), searchAnswered = false, services = emptyList()), model).research(product)

            assertEquals(0, model.turns)
            assertTrue(outcome.message.startsWith("No search answered"))
        }

    @Test
    fun whenTheAiStopsEarlyTheCheapestPageReadStandsIn() =
        runTest {
            // A model that never calls a tool: the run ends without an answer.
            val outcome = agent(seedOf(3), ScriptModel()).research(product)

            assertTrue(outcome.message, outcome.message.contains("The cheapest page it read for this product: $201.00"))
        }

    private fun call(
        name: String,
        args: String,
    ) = ModelReply("", listOf(ToolCall(name, name, args)), ModelUsage(1_000, 100))

    /** Replies from a script, then with no tool call; records what the run offered it. */
    class ScriptModel(
        vararg script: ModelReply,
    ) : ModelAdapter,
        ModelConversation {
        private val replies = ArrayDeque(script.toList())
        var tools: List<String> = emptyList()
        var firstMessage = ""
        var turns = 0

        override fun start(
            systemPrompt: String,
            userMessage: String,
            tools: List<ToolSpec>,
        ): ModelConversation {
            this.tools = tools.map { it.name }
            firstMessage = userMessage
            return this
        }

        override suspend fun next(choice: ToolChoice): ModelReply {
            turns++
            return replies.removeFirstOrNull() ?: ModelReply("", emptyList(), ModelUsage(100, 10))
        }

        val results = mutableListOf<Pair<ToolCall, String>>()

        override fun addToolResults(results: List<Pair<ToolCall, String>>) {
            this.results += results
        }

        override fun addUserNote(text: String) = Unit
    }
}
