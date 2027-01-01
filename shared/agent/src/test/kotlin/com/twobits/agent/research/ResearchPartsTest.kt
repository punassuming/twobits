package com.twobits.agent.research

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.twobits.agent.AgentEvent
import com.twobits.agent.AgentRunRequest
import com.twobits.agent.AgentRunResult
import com.twobits.agent.EvidenceStore
import com.twobits.agent.ModelAdapter
import com.twobits.agent.ModelConversation
import com.twobits.agent.ModelPrice
import com.twobits.agent.ModelReply
import com.twobits.agent.ModelUsage
import com.twobits.agent.NewEvidence
import com.twobits.agent.Schema
import com.twobits.agent.StopReason
import com.twobits.agent.ToolCall
import com.twobits.agent.ToolChoice
import com.twobits.agent.ToolSpec
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ResearchPartsTest {
    @Test
    fun trackingTagsComeOffAndTheRestStays() {
        assertEquals("https://m.example/item/1?size=6", stripTrackingParams("https://m.example/item/1?srsltid=AbC&size=6&utm_source=x"))
        assertEquals("https://m.example/item/1#top", stripTrackingParams("https://m.example/item/1?gclid=1#top"))
        assertEquals("https://m.example/item/1?id=2", stripTrackingParams("https://m.example/item/1?id=2"))
    }

    @Test
    fun storeTagsComeOffSoOneListingFromTwoSearchesIsOnePage() {
        val a = stripTrackingParams("https://www.walmart.com/ip/Sony-WH-1000XM6/123456?athbdg=L1600&classType=REGULAR")
        val b = stripTrackingParams("https://www.walmart.com/ip/Sony-WH-1000XM6/123456?classType=REGULAR&athcpid=99&from=/search")
        assertEquals("https://www.walmart.com/ip/Sony-WH-1000XM6/123456?classType=REGULAR", a)
        assertEquals(a, b)
    }

    @Test
    fun theTallyCountsEachServiceInTheOrderItWasFirstUsed() {
        val tally =
            ServiceTally().apply {
                add("OpenAI", inputTokens = 100, outputTokens = 10)
                add("Serper", calls = 2, failed = 1)
                add("OpenAI", inputTokens = 50, outputTokens = 5)
                add("Nothing", calls = 0)
            }

        assertEquals(
            listOf(ServiceCount("OpenAI", 2, 0, 150, 15), ServiceCount("Serper", 2, 1)),
            tally.list(),
        )
    }

    @Test
    fun logLinesCanLeaveOutTheToolsOwnWords() {
        val event = AgentEvent.ToolRun("search_transcripts", null, "Searched for my dentist", 0.0, 12, failed = false, message = "3 passages")

        val withText = event.toRunLogLine("ask-agent")
        val withoutText = event.toRunLogLine("ask-agent", withText = false)

        assertEquals("ask-agent-search_transcripts", withText.op)
        assertEquals("Searched for my dentist", withText.summary)
        assertEquals("search_transcripts", withoutText.summary)
        assertNull(withoutText.detail)
        val turn = AgentEvent.ModelCall(2, ModelUsage(1_000, 50), 0.0, 900, listOf("finish")).toRunLogLine("price-agent")
        assertEquals("turn 2 · 1000 tokens in, 50 out · tools: finish", turn.summary)
        assertTrue(turn.modelCall)
    }

    @Test
    fun codeReadsCountInTheRunAndAddTheirMatches() {
        val run = runWith(JsonParser.parseString("""{"matches":["e1"],"summary":"s"}""").asJsonObject)

        val after = run.withCodeReads(reads = 3, costPerRead = 0.001, nowMatched = listOf("e1", "e4"))

        assertEquals(listOf("e1", "e4"), after.citedMatchIds())
        assertEquals(5, after.toolCalls)
        assertEquals(4, after.pageReads)
        assertEquals(0.013, after.costUsd, 1e-9)
        assertEquals(4, after.toolCallsByName["read_page"])
    }

    @Test
    fun whenSearchIsDownTheModelNeverRunsAndTheFallbackAnswers() =
        runTest {
            val model = CountingModel()
            val steps = Steps(searchDown = true)

            val answer = DeepResearchEngine(model).run(steps)

            assertEquals("fallback without a run", answer)
            assertEquals(0, model.turns)
            assertEquals(listOf("seed", "evidence", "fallback", "complete"), steps.calls)
        }

    @Test
    fun aRunThatFinishesIsFilledInThenAnswered() =
        runTest {
            val model = CountingModel(finish = true)
            val steps = Steps(searchDown = false)

            val answer = DeepResearchEngine(model).run(steps)

            assertEquals("result with 1 code read", answer)
            assertEquals(listOf("seed", "evidence", "read first", "before", "request", "after", "result", "complete"), steps.calls)
        }

    @Test
    fun aRunThatStopsEarlyFallsBackWithoutFillingIn() =
        runTest {
            val steps = Steps(searchDown = false)

            val answer = DeepResearchEngine(CountingModel(finish = false)).run(steps)

            assertEquals("fallback after a run", answer)
            assertFalse("after" in steps.calls)
        }

    private class Steps(
        private val searchDown: Boolean,
    ) : DeepResearchSteps<String, String> {
        val calls = mutableListOf<String>()

        override suspend fun seed(): String = "seed".also { calls += it }

        override fun startEvidence(
            seed: String,
            evidence: EvidenceStore,
        ) {
            calls += "evidence"
            evidence.add(NewEvidence("seed", "A", "https://a.example/1", "a", 1.0))
        }

        override fun searchIsDown(seed: String) = searchDown

        override suspend fun readBeforeModel(
            seed: String,
            evidence: EvidenceStore,
        ) {
            calls += "read first"
        }

        override fun beforeModel(seed: String) {
            calls += "before"
        }

        override fun modelRequest(
            seed: String,
            evidence: EvidenceStore,
        ): AgentRunRequest {
            calls += "request"
            return AgentRunRequest(
                systemPrompt = "s",
                userMessage = "u",
                tools = emptyList(),
                finishSpec = ToolSpec("finish", "f", Schema.obj(mapOf())),
                modelPrice = ModelPrice(0.1, 0.5),
                evidence = evidence,
            )
        }

        override suspend fun afterFinish(
            seed: String,
            run: AgentRunResult,
        ): AgentRunResult {
            calls += "after"
            return run.withCodeReads(1, 0.0)
        }

        override fun result(
            seed: String,
            run: AgentRunResult,
        ): String {
            calls += "result"
            return "result with ${run.pageReads} code read"
        }

        override suspend fun fallback(
            seed: String,
            run: AgentRunResult?,
        ): String {
            calls += "fallback"
            return if (run == null) "fallback without a run" else "fallback after a run"
        }

        override fun complete(
            answer: String,
            seed: String,
            run: AgentRunResult?,
        ): String {
            calls += "complete"
            return answer
        }
    }

    /** Finishes on its first turn, or never calls a tool so the run stops without an answer. */
    private class CountingModel(
        private val finish: Boolean = true,
    ) : ModelAdapter,
        ModelConversation {
        var turns = 0

        override fun start(
            systemPrompt: String,
            userMessage: String,
            tools: List<ToolSpec>,
        ): ModelConversation = this

        override suspend fun next(choice: ToolChoice): ModelReply {
            turns++
            return if (finish || choice is ToolChoice.Only) {
                if (finish) ModelReply("", listOf(ToolCall("f", "finish", "{}")), ModelUsage(10, 1)) else ModelReply("", emptyList())
            } else {
                ModelReply("", emptyList())
            }
        }

        override fun addToolResults(results: List<Pair<ToolCall, String>>) = Unit

        override fun addUserNote(text: String) = Unit
    }

    private fun runWith(finish: JsonObject) =
        AgentRunResult(
            stopReason = StopReason.FINISHED,
            finish = finish,
            evidence = EvidenceStore(),
            trace = emptyList(),
            costUsd = 0.01,
            modelTurns = 1,
            toolCalls = 2,
            pageReads = 1,
            durationMs = 10,
            toolCallsByName = mapOf("read_page" to 1),
        )
}
