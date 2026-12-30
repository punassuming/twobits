package com.twobits.agent

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger

class AgentHarnessTest {
    private val price = ModelPrice(inputPerMillion = 0.10, outputPerMillion = 0.50)
    private val finishSpec =
        ToolSpec(
            "finish",
            "Final answer",
            Schema.obj(mapOf("matches" to Schema.array(Schema.string("id"), "ids"))),
        )

    @Test
    fun runsToolsRecordsVerdictsAndFinishes() =
        runTest {
            val evidence = EvidenceStore()
            evidence.add(NewEvidence("seed", "Instant Pot Duo 6 qt", "https://m.example/1", "mercari", 40.0, true))
            evidence.add(NewEvidence("seed", "Instant Pot lot of 3", "https://m.example/2", "mercari", 90.0, true))
            val search = FakeSearchTool()
            val model =
                ScriptedModel(
                    reply(call("search", """{"query":"instant pot duo 6qt"}""")),
                    reply(
                        call(
                            "record_evidence",
                            """{"verdicts":[{"id":"e1","verdict":"match","note":"same"},""" +
                                """{"id":"e2","verdict":"reject","note":"lot of 3"},""" +
                                """{"id":"e3","verdict":"match","note":"same"}]}""",
                        ),
                    ),
                    reply(call("finish", """{"matches":["e1","e2","e3","e99"]}""")),
                )

            val result = AgentHarness(model).run(request(listOf(search), evidence))

            assertEquals(StopReason.FINISHED, result.stopReason)
            assertEquals(3, result.modelTurns)
            assertEquals(1, result.toolCalls)
            val cited = result.finish!!.getAsJsonArray("matches").map { it.asString }
            val matches = result.evidence.validMatches(cited).map { it.id }
            assertEquals(listOf("e1", "e3"), matches)
            assertEquals("lot of 3", result.evidence.verdict("e2")?.note)
            assertTrue(result.trace.any { it.kind == StepKind.VERDICT && it.label.contains("2 match") })
        }

    @Test
    fun aRunThatJudgesNoEvidenceIsNotOfferedThePriceTool() =
        runTest {
            // Scrybe's Ask was offered record_evidence, a price tool it had no use for (Dec 30).
            val model =
                ScriptedModel(
                    reply(call("record_evidence", """{"verdicts":[{"id":"e1","verdict":"match"}]}""")),
                    reply(call("finish", """{"matches":[]}""")),
                )
            val evidence = EvidenceStore().apply { add(NewEvidence("seed", "A", "https://a.example/1", "a", 1.0)) }

            AgentHarness(model).run(request(listOf(FakeSearchTool()), evidence).copy(judgesEvidence = false))

            assertEquals(listOf("search", "finish"), model.tools.map { it.name })
            assertTrue(
                model.toolResults
                    .first()
                    .single()
                    .second
                    .contains("Unknown tool record_evidence"),
            )
            assertNull(evidence.verdict("e1"))
        }

    @Test
    fun totalsTokensAndToolCallsAndReportsEachCall() =
        runTest {
            val model =
                ScriptedModel(
                    reply(call("search", """{"query":"a"}""", "1"), call("search", """{"query":"b"}""", "2")),
                    reply(call("finish", "{}")),
                )
            val events = mutableListOf<AgentEvent>()

            val result = AgentHarness(model).run(request(listOf(FakeSearchTool())), onEvent = { synchronized(events) { events.add(it) } })

            assertEquals(2_000, result.inputTokens)
            assertEquals(200, result.outputTokens)
            assertEquals(mapOf("search" to 2), result.toolCallsByName)
            val modelCalls = events.filterIsInstance<AgentEvent.ModelCall>()
            assertEquals(listOf(1, 2), modelCalls.map { it.turn })
            assertEquals(listOf("search", "search"), modelCalls.first().toolNames)
            assertEquals(2, events.filterIsInstance<AgentEvent.ToolRun>().count { !it.failed })
        }

    @Test
    fun forcesFinishWhenTurnCapIsReached() =
        runTest {
            val model = ScriptedModel(*Array(10) { reply(call("search", """{"query":"q$it"}""")) })
            model.finishWhenForced = true
            val budget = AgentBudget(maxTurns = 3, maxToolCalls = 50)

            val result = AgentHarness(model).run(request(listOf(FakeSearchTool()), budget = budget))

            assertEquals(StopReason.FINISHED_AT_LIMIT, result.stopReason)
            assertEquals(3, result.modelTurns)
            assertEquals(ToolChoice.Only("finish"), model.choices.last())
            assertTrue(result.trace.any { it.kind == StepKind.LIMIT })
        }

    @Test
    fun reportsNoFinishWhenForcedTurnIgnoresFinish() =
        runTest {
            val model = ScriptedModel(*Array(5) { reply(call("search", """{"query":"q"}""")) })
            val result = AgentHarness(model).run(request(listOf(FakeSearchTool()), budget = AgentBudget(maxTurns = 2)))
            assertEquals(StopReason.NO_FINISH, result.stopReason)
            assertNull(result.finish)
        }

    @Test
    fun toolCallCapSkipsExtraCallsAndAnswersEveryCallId() =
        runTest {
            val calls = (1..5).map { call("search", """{"query":"q$it"}""", id = "c$it") }
            val model = ScriptedModel(reply(*calls.toTypedArray()), reply(call("finish", "{}")))
            val search = FakeSearchTool()

            val result = AgentHarness(model).run(request(listOf(search), budget = AgentBudget(maxToolCalls = 3)))

            assertEquals(3, search.calls.get())
            assertEquals(3, result.toolCalls)
            val answered = model.toolResults.flatten()
            assertEquals(5, answered.size)
            assertEquals(2, answered.count { it.second.contains("Tool call limit") })
            assertEquals(StopReason.FINISHED_AT_LIMIT, result.stopReason)
        }

    @Test
    fun pageReadCapAppliesOnlyToPageReadTools() =
        runTest {
            val reader = FakeSearchTool(name = "read_page", pageRead = true)
            val calls = (1..3).map { call("read_page", """{"id":"e$it"}""", id = "r$it") }
            val model = ScriptedModel(reply(*calls.toTypedArray()), reply(call("finish", "{}")))

            val result = AgentHarness(model).run(request(listOf(reader), budget = AgentBudget(maxPageReads = 2)))

            assertEquals(2, reader.calls.get())
            assertEquals(2, result.pageReads)
        }

    @Test
    fun providerTurnsOffAfterTwoFailures() =
        runTest {
            val failing = FakeSearchTool(fail = true)
            val model =
                ScriptedModel(
                    reply(call("search", """{"query":"a"}""", "1"), call("search", """{"query":"b"}""", "2")),
                    reply(call("search", """{"query":"c"}""", "3")),
                    reply(call("finish", "{}")),
                )

            AgentHarness(model).run(request(listOf(failing)))

            assertEquals(2, failing.calls.get())
            assertTrue(
                model.toolResults[1]
                    .single()
                    .second
                    .contains("turned off"),
            )
            assertTrue(model.toolResults[0].all { it.second.contains("\"retryable\":true") })
        }

    @Test
    fun turnedOffMessageNamesToolsThatStillWorkAndRepeatedRefusalsEndTheRun() =
        runTest {
            val failing = FakeSearchTool(fail = true)
            val reader = FakeSearchTool(name = "read_page", pageRead = true, provider = "reader")
            val model =
                ScriptedModel(
                    reply(call("search", """{"query":"a"}""", "1"), call("search", """{"query":"b"}""", "2")),
                    reply(call("search", """{"query":"c"}""", "3")),
                    reply(call("search", """{"query":"d"}""", "4")),
                    reply(call("search", """{"query":"e"}""", "5")),
                )
            model.finishWhenForced = true

            val result = AgentHarness(model).run(request(listOf(failing, reader)))

            val refusal = model.toolResults[1].single().second
            assertTrue(refusal.contains("read_page"))
            assertTrue(refusal.contains("finish"))
            // Two turns of refused calls, then the run is told to finish instead of a third.
            assertEquals(3, model.toolResults.size)
            assertEquals(StopReason.FINISHED_AT_LIMIT, result.stopReason)
            assertTrue(result.trace.any { it.label.contains("failed twice") })
        }

    @Test
    fun modelErrorEndsRunWithModelErrorReason() =
        runTest {
            val model = ScriptedModel(reply(call("search", """{"query":"a"}""")))
            model.failAfterScript = true
            val result = AgentHarness(model).run(request(listOf(FakeSearchTool())))
            assertEquals(StopReason.MODEL_ERROR, result.stopReason)
            assertTrue(result.error is IOException)
            assertFalse(result.finished)
        }

    @Test
    fun costCapForcesFinish() =
        runTest {
            val pricey = FakeSearchTool(cost = 0.05)
            val model = ScriptedModel(reply(call("search", """{"query":"a"}""")), reply(call("search", """{"query":"b"}""")))
            model.finishWhenForced = true

            val result = AgentHarness(model).run(request(listOf(pricey), budget = AgentBudget(maxCostUsd = 0.04)))

            assertEquals(1, pricey.calls.get())
            assertEquals(StopReason.FINISHED_AT_LIMIT, result.stopReason)
            assertTrue(result.costUsd >= 0.05)
        }

    @Test
    fun seedCostAndTraceCountTowardTheRun() =
        runTest {
            val model = ScriptedModel(reply(call("finish", "{}")))
            val seed = listOf(TraceStep(StepKind.SEED, "Ran 6 searches", costUsd = 0.02))
            val result = AgentHarness(model).run(request(emptyList(), seedTrace = seed, seedCost = 0.02))
            assertEquals("Ran 6 searches", result.trace.first().label)
            assertTrue(result.costUsd >= 0.02)
        }

    @Test
    fun twoTextOnlyTurnsForceFinish() =
        runTest {
            val model = ScriptedModel(reply(), reply())
            model.finishWhenForced = true
            val result = AgentHarness(model).run(request(emptyList()))
            assertEquals(StopReason.FINISHED_AT_LIMIT, result.stopReason)
            assertEquals(3, result.modelTurns)
        }

    @Test
    fun unknownToolAndBadArgumentsComeBackAsErrors() =
        runTest {
            val model =
                ScriptedModel(
                    reply(call("delete_everything", "{}", "1"), call("search", "not json", "2")),
                    reply(call("finish", "{}")),
                )
            AgentHarness(model).run(request(listOf(FakeSearchTool())))
            val outputs = model.toolResults.single().map { it.second }
            assertTrue(outputs[0].contains("Unknown tool"))
            assertTrue(outputs[1].contains("not a JSON object"))
        }

    @Test
    fun priceStatsUseMedianOfCleanValues() {
        val stats = PriceStats.of(listOf(10.0, 30.0, 20.0, 100.0, -1.0, Double.NaN))!!
        assertEquals(25.0, stats.median, 0.001)
        assertEquals(10.0, stats.low, 0.001)
        assertEquals(100.0, stats.high, 0.001)
        assertEquals(4, stats.count)
        assertNull(PriceStats.of(emptyList()))
    }

    @Test
    fun textMentionsPriceMatchesDollarAmountsOnly() {
        assertTrue(textMentionsPrice("Asking \$1,045.50 obo", 1045.5))
        assertTrue(textMentionsPrice("Sold for US \$45", 45.0))
        assertFalse(textMentionsPrice("Model 45 in box", 45.0))
        assertFalse(textMentionsPrice("\$46", 45.0))
        assertEquals(listOf(12.0, 3.5), dollarAmounts("\$12 plus \$3.50 shipping"))
    }

    @Test
    fun promptEvidenceShowsAmountsFromTextBeyondTheSnippetCut() {
        // A read page's price sits past the 200 characters of snippet the model sees.
        val store = EvidenceStore()
        val page = "Sony remote. " + "Details. ".repeat(40) + "Price \$14.99"
        store.add(NewEvidence("seed", "Sony RMT-TX100U", "https://www.mercari.com/us/item/m1", "mercari", snippet = page))
        store.add(NewEvidence("seed", "Priced remote", "https://www.mercari.com/us/item/m2", "mercari", price = 20.0, snippet = "\$20"))

        val json = compactEvidenceJson(store.all())

        val first = json[0].asJsonObject
        assertFalse(first.get("snippet").asString.contains("14.99"))
        assertEquals(14.99, first.getAsJsonArray("dollar_amounts_in_text")[0].asDouble, 0.001)
        // A record with a price field doesn't need the list.
        assertFalse(json[1].asJsonObject.has("dollar_amounts_in_text"))
    }

    @Test
    fun statedPriceIsRecordedWithTheVerdict() =
        runTest {
            val evidence = EvidenceStore()
            evidence.add(NewEvidence("seed", "Duo", "https://o.example/1", "offerup", snippet = "\$38"))
            val model =
                ScriptedModel(
                    reply(call("record_evidence", """{"verdicts":[{"id":"e1","verdict":"match","note":"same","price":38}]}""")),
                    reply(call("finish", "{}")),
                )
            AgentHarness(model).run(request(emptyList(), evidence))
            assertEquals(38.0, evidence.verdict("e1")?.statedPrice!!, 0.001)
        }

    @Test
    fun anIdJudgedTwiceInOneCallCountsOnce() =
        runTest {
            val evidence = EvidenceStore()
            evidence.add(NewEvidence("seed", "Duo", "https://o.example/1", "offerup"))
            evidence.add(NewEvidence("seed", "Duo 8qt", "https://o.example/2", "offerup"))
            val model =
                ScriptedModel(
                    reply(
                        call(
                            "record_evidence",
                            """{"verdicts":[{"id":"e1","verdict":"reject","note":"x"},{"id":"e2","verdict":"near_match","note":"8qt"},""" +
                                """{"id":"e1","verdict":"near_match","note":"close"}]}""",
                        ),
                    ),
                    reply(call("finish", "{}")),
                )
            val result = AgentHarness(model).run(request(emptyList(), evidence))
            assertTrue(result.trace.any { it.label == "Checked 2 results: 2 near match" })
            assertEquals(Verdict.NEAR_MATCH, evidence.verdict("e1")?.verdict)
        }

    @Test
    fun skippedCallsCostNothingAndDontTurnTheProviderOff() =
        runTest {
            val evidence = EvidenceStore()
            var real = 0
            val reader =
                object : AgentTool {
                    override val spec = ToolSpec("read_page", "read", JsonObject())
                    override val providerKey = "reader"
                    override val costUsd = 0.01
                    override val countsAsPageRead = true

                    override suspend fun call(
                        args: JsonObject,
                        context: ToolContext,
                    ): ToolOutcome =
                        if (args.get("id")?.asString == "skip") {
                            ToolOutcome.Skipped("no page")
                        } else {
                            real++
                            ToolOutcome.Ok(JsonObject(), "Read it")
                        }
                }
            val model =
                ScriptedModel(
                    reply(call("read_page", """{"id":"skip"}""", "a")),
                    reply(call("read_page", """{"id":"skip"}""", "b")),
                    reply(call("read_page", """{"id":"skip"}""", "c")),
                    reply(call("read_page", """{"id":"ok"}""", "d")),
                    reply(call("finish", "{}")),
                )
            // One page read allowed: three skipped calls must not use it up.
            val result = AgentHarness(model).run(request(listOf(reader), evidence, AgentBudget(maxPageReads = 1)))
            assertEquals(1, real)
            assertEquals(1, result.pageReads)
            assertEquals(1, result.toolCalls)
        }

    @Test
    fun aListingJudgedAgainLaterIsNotCountedTwice() =
        runTest {
            val evidence = EvidenceStore()
            evidence.add(NewEvidence("seed", "Duo", "https://o.example/1", "offerup"))
            evidence.add(NewEvidence("seed", "Duo 8qt", "https://o.example/2", "offerup"))
            val model =
                ScriptedModel(
                    reply(call("record_evidence", """{"verdicts":[{"id":"e1","verdict":"near_match","note":"x"}]}""", "a")),
                    reply(
                        call(
                            "record_evidence",
                            """{"verdicts":[{"id":"e1","verdict":"near_match","note":"again"},{"id":"e2","verdict":"reject","note":"8qt"}]}""",
                            "b",
                        ),
                    ),
                    reply(call("record_evidence", """{"verdicts":[{"id":"e2","verdict":"reject","note":"again"}]}""", "c")),
                    reply(call("finish", "{}")),
                )
            val result = AgentHarness(model).run(request(emptyList(), evidence))
            val labels = result.trace.map { it.label }
            assertTrue(labels.contains("Checked 1 result: 1 near match"))
            assertTrue(labels.contains("Checked 1 result: 1 reject"))
            assertTrue(labels.contains("Rechecked 1 result"))
        }

    @Test
    fun verdictsSentWithFinishAreStillRecorded() =
        runTest {
            val evidence = EvidenceStore()
            evidence.add(NewEvidence("seed", "Duo", "https://o.example/1", "offerup", snippet = "\$38"))
            val model =
                ScriptedModel(
                    reply(
                        call("record_evidence", """{"verdicts":[{"id":"e1","verdict":"match","note":"same","price":38}]}""", "v"),
                        call("finish", """{"matches":["e1"]}""", "f"),
                    ),
                )
            val result = AgentHarness(model).run(request(emptyList(), evidence))
            assertEquals(StopReason.FINISHED, result.stopReason)
            assertEquals(Verdict.MATCH, evidence.verdict("e1")?.verdict)
            assertEquals(38.0, evidence.verdict("e1")?.statedPrice!!, 0.001)
        }

    private fun request(
        tools: List<AgentTool>,
        evidence: EvidenceStore = EvidenceStore(),
        budget: AgentBudget = AgentBudget(),
        seedTrace: List<TraceStep> = emptyList(),
        seedCost: Double = 0.0,
    ) = AgentRunRequest(
        systemPrompt = "system",
        userMessage = "user",
        tools = tools,
        finishSpec = finishSpec,
        budget = budget,
        modelPrice = price,
        evidence = evidence,
        seedTrace = seedTrace,
        seedCostUsd = seedCost,
        judgesEvidence = true,
    )

    private fun call(
        name: String,
        args: String,
        id: String = name,
    ) = ToolCall(id, name, args)

    private fun reply(vararg calls: ToolCall) = ModelReply("", calls.toList(), ModelUsage(1_000, 100))
}

/** A model that replies from a script and records what the harness sent it. */
internal class ScriptedModel(
    vararg script: ModelReply,
) : ModelAdapter,
    ModelConversation {
    private val replies = ArrayDeque(script.toList())
    val choices = mutableListOf<ToolChoice>()
    val toolResults = mutableListOf<List<Pair<ToolCall, String>>>()
    var finishWhenForced = false
    var failAfterScript = false
    var tools: List<ToolSpec> = emptyList()

    override fun start(
        systemPrompt: String,
        userMessage: String,
        tools: List<ToolSpec>,
    ): ModelConversation {
        this.tools = tools
        return this
    }

    override suspend fun next(choice: ToolChoice): ModelReply {
        choices.add(choice)
        if (choice is ToolChoice.Only && finishWhenForced) {
            return ModelReply("", listOf(ToolCall("f", choice.name, "{}")), ModelUsage(500, 50))
        }
        if (replies.isEmpty() && failAfterScript) throw IOException("boom")
        return replies.removeFirstOrNull() ?: ModelReply("", emptyList())
    }

    override fun addToolResults(results: List<Pair<ToolCall, String>>) {
        toolResults.add(results)
    }

    override fun addUserNote(text: String) = Unit
}

/** A search tool that adds one result per call, or fails. */
internal class FakeSearchTool(
    name: String = "search",
    private val fail: Boolean = false,
    private val pageRead: Boolean = false,
    private val cost: Double = 0.001,
    provider: String = "fake",
) : AgentTool {
    val calls = AtomicInteger(0)
    override val spec = ToolSpec(name, "fake", Schema.obj(mapOf("query" to Schema.string("q"))))
    override val providerKey = provider
    override val costUsd get() = cost
    override val countsAsPageRead get() = pageRead

    override suspend fun call(
        args: JsonObject,
        context: ToolContext,
    ): ToolOutcome {
        val n = calls.incrementAndGet()
        delay(1)
        if (fail) return ToolOutcome.Failed("upstream 503", retryable = true)
        val record = context.evidence.add(NewEvidence(spec.name, "Result $n", "https://r.example/$n", "mercari", 41.0, true))
        return ToolOutcome.Ok(JsonArray().apply { add(compactEvidenceJson(listOf(record))) }, "Found 1")
    }
}
