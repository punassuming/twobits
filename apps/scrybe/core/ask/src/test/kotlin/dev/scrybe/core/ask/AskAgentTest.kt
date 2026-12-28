package dev.scrybe.core.ask

import com.google.gson.JsonParser
import com.twobits.agent.ChatTurn
import com.twobits.agent.ModelAdapter
import com.twobits.agent.ModelConversation
import com.twobits.agent.ModelHttpException
import com.twobits.agent.ModelPrice
import com.twobits.agent.ModelReply
import com.twobits.agent.ModelUsage
import com.twobits.agent.StopReason
import com.twobits.agent.ToolCall
import com.twobits.agent.ToolChoice
import com.twobits.agent.ToolSpec
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneOffset

class AskAgentTest {
    private val price = ModelPrice(inputPerMillion = 0.10, outputPerMillion = 0.50)
    private val now = Instant.parse("2026-12-26T12:00:00Z")
    private val dec3 = Instant.parse("2026-12-03T15:00:00Z").toEpochMilli()
    private val dec10 = Instant.parse("2026-12-10T09:00:00Z").toEpochMilli()

    private val library =
        FakeLibrary(
            recordings =
                listOf(
                    AskRecording("rec-b", "Venue call", dec10, 20 * 60_000L, listOf("wedding"), listOf("Dana"), 1, true),
                    AskRecording("rec-a", "Planning meeting", dec3, 45 * 60_000L, emptyList(), emptyList(), 0, true),
                ),
            transcripts =
                mapOf(
                    "rec-a" to
                        listOf(
                            AskPassage("rec-a", 0, "We looked at three venues and the budget.", 0L),
                            AskPassage("rec-a", 1, "Dana said the barn is too far for guests.", 300_000L),
                        ),
                    "rec-b" to
                        listOf(
                            AskPassage("rec-b", 0, "We decided on the lakeside hall for June.", 60_000L),
                            AskPassage("rec-b", 1, "Deposit is due next Friday.", 420_000L),
                        ),
                ),
            tasks = listOf(AskTask("t1", "rec-b", "Pay the hall deposit", "Rich", "next Friday", false)),
        )

    private fun request(question: String = "Which venue did we pick?") = AskRequest(question, library, price, maxCostUsd = 0.05, zone = ZoneOffset.UTC, now = now)

    @Test
    fun answersWithNumberedCitationsFromToolResults() =
        runTest {
            val model =
                ScriptedModel(
                    reply(call("search_transcripts", """{"query":"venue decision"}""")),
                    reply(
                        call(
                            "finish",
                            """{"answer":"You picked the lakeside hall for June [e1]. The barn was ruled out as too far [e3, e99].","found":true}""",
                        ),
                    ),
                )

            val result = AskAgent().ask(request(), model)

            val answer = assertNotNullAnswer(result)
            assertEquals("You picked the lakeside hall for June [1]. The barn was ruled out as too far [2].", answer.text)
            assertEquals(listOf("rec-b", "rec-a"), answer.citations.map { it.recordingId })
            assertEquals(60_000L, answer.citations[0].startMs)
            assertEquals("Venue call", answer.citations[0].recordingTitle)
            assertTrue(answer.found)
            assertEquals(StopReason.FINISHED, result.stopReason)
        }

    @Test
    fun searchResultsUseShortRefsDatesAndParts() =
        runTest {
            val model =
                ScriptedModel(
                    reply(call("search_transcripts", """{"query":"venue"}""")),
                    reply(call("finish", """{"answer":"Done.","found":true}""")),
                )

            AskAgent().ask(request(), model)

            val first = JsonParser.parseString(model.toolResults.single()).asJsonObject
            assertEquals("meaning", first.get("method").asString)
            val passage = first.getAsJsonArray("passages")[0].asJsonObject
            assertEquals("e1", passage.get("id").asString)
            assertEquals("r1", passage.get("recording").asString)
            assertEquals("2026-12-10 Thu", passage.get("date").asString)
            assertEquals(1, passage.get("part").asInt)
            assertEquals("about 1:00", passage.get("at").asString)
        }

    @Test
    fun readTranscriptFollowsRefsAndReusesEvidenceIds() =
        runTest {
            val model =
                ScriptedModel(
                    reply(call("search_transcripts", """{"query":"venue"}""")),
                    reply(call("read_transcript", """{"recording":"r1","part":1}""")),
                    reply(call("read_transcript", """{"recording":"r9"}""")),
                    reply(call("finish", """{"answer":"Deposit due next Friday [e2].","found":true}""")),
                )

            val result = AskAgent().ask(request(), model)

            val read = JsonParser.parseString(model.toolResults[1]).asJsonObject
            assertEquals(2, read.get("total_parts").asInt)
            val ids = read.getAsJsonArray("parts").map { it.asJsonObject.get("id").asString }
            // The search already handed out ids for both parts, so reading them keeps those ids.
            assertEquals(listOf("e1", "e2"), ids)
            assertTrue(model.toolResults[2].contains("Unknown recording ref r9"))
            assertEquals("Deposit is due next Friday.", assertNotNullAnswer(result).citations.single().quote)
        }

    @Test
    fun listsRecordingsByDateAndTasksAsCitableEvidence() =
        runTest {
            val model =
                ScriptedModel(
                    reply(call("list_recordings", """{"from_date":"2026-12-01","to_date":"2026-12-05"}""")),
                    reply(call("list_tasks", "{}")),
                    reply(call("list_recordings", """{"from_date":"December 1"}""")),
                    reply(call("finish", """{"answer":"You recorded the planning meeting [e1]. Pay the hall deposit [e2].","found":true}""")),
                )

            val result = AskAgent().ask(request("What do I owe?"), model)

            val listed = JsonParser.parseString(model.toolResults[0]).asJsonObject
            assertEquals(1, listed.get("matched").asInt)
            val recording = listed.getAsJsonArray("recordings")[0].asJsonObject
            assertEquals("Planning meeting", recording.get("title").asString)
            assertEquals("e1", recording.get("id").asString)
            val tasks = JsonParser.parseString(model.toolResults[1]).asJsonObject.getAsJsonArray("tasks")
            assertEquals("Rich", tasks[0].asJsonObject.get("assignee").asString)
            assertTrue(model.toolResults[2].contains("YYYY-MM-DD"))
            val citations = assertNotNullAnswer(result).citations
            assertEquals(listOf("rec-a", "rec-b"), citations.map { it.recordingId })
            assertFalse(citations[0].isTask)
            assertNull(citations[0].startMs)
            assertTrue(citations[1].isTask)
        }

    @Test
    fun searchShortensLongPassagesButReadingReturnsThemWhole() =
        runTest {
            val long = "word ".repeat(240).trim()
            val longLibrary =
                FakeLibrary(
                    recordings = listOf(AskRecording("rec-l", "Long talk", dec3, 60_000L, emptyList(), emptyList(), 0, true)),
                    transcripts = mapOf("rec-l" to listOf(AskPassage("rec-l", 0, long, 0L))),
                    tasks = emptyList(),
                )
            val model =
                ScriptedModel(
                    reply(call("search_transcripts", """{"query":"word"}""")),
                    reply(call("read_transcript", """{"recording":"r1"}""")),
                    reply(call("finish", """{"answer":"x","found":true}""")),
                )

            AskAgent().ask(AskRequest("q", longLibrary, price, 0.05, ZoneOffset.UTC, now), model)

            val searched =
                JsonParser
                    .parseString(model.toolResults[0])
                    .asJsonObject
                    .getAsJsonArray("passages")[0]
                    .asJsonObject
            assertTrue(searched.get("text").asString.length < long.length)
            assertTrue(searched.has("cut"))
            val read =
                JsonParser
                    .parseString(model.toolResults[1])
                    .asJsonObject
                    .getAsJsonArray("parts")[0]
                    .asJsonObject
            assertEquals(long, read.get("text").asString)
        }

    @Test
    fun keepsNotFoundAnswers() =
        runTest {
            val model = ScriptedModel(reply(call("finish", """{"answer":"Nothing in your recordings mentions a caterer.","found":false}""")))

            val answer = assertNotNullAnswer(AskAgent().ask(request("Who is the caterer?"), model))

            assertFalse(answer.found)
            assertTrue(answer.citations.isEmpty())
        }

    @Test
    fun reportsModelErrorsInPlainWords() =
        runTest {
            val model = FailingModel(ModelHttpException(401, "bad key"))

            val result = AskAgent().ask(request(), model)

            assertNull(result.answer)
            assertEquals(StopReason.MODEL_ERROR, result.stopReason)
            assertEquals("Your OpenAI key was refused. Check it in Settings, under AI.", result.error)
        }

    @Test
    fun offersOnlyAskToolsAndFinish() =
        runTest {
            val model = ScriptedModel(reply(call("finish", """{"answer":"x","found":true}""")))

            AskAgent().ask(request(), model)

            val names = model.tools.map { it.name }
            assertTrue(names.containsAll(listOf("search_transcripts", "read_transcript", "list_recordings", "list_tasks", "finish")))
            assertTrue(model.systemPrompt.contains("Saturday, 26 December 2026"))
        }

    @Test
    fun earlierTurnsGoBeforeTheNewQuestion() =
        runTest {
            val model = ScriptedModel(reply(call("finish", """{"answer":"x","found":true}""")))
            val history =
                listOf(
                    ChatTurn(ChatTurn.Role.USER, "Which venue did we pick?"),
                    ChatTurn(ChatTurn.Role.ASSISTANT, "The lakeside hall [1]."),
                )

            AskAgent().ask(request("Who's paying the deposit for it?").copy(history = history), model)

            val sent = model.userMessage
            assertTrue(sent.contains("Which venue did we pick?"))
            assertTrue(sent.contains("The lakeside hall"))
            assertTrue(sent.indexOf("Who's paying the deposit for it?") > sent.indexOf("The lakeside hall"))
        }

    @Test
    fun aNewConversationSendsOnlyTheQuestion() =
        runTest {
            val model = ScriptedModel(reply(call("finish", """{"answer":"x","found":true}""")))

            AskAgent().ask(request("Which venue did we pick?"), model)

            assertEquals("Which venue did we pick?", model.userMessage)
        }

    @Test
    fun createTaskAddsATaskAndListsItOnTheResult() =
        runTest {
            val model =
                ScriptedModel(
                    reply(call("list_recordings", "{}")),
                    reply(call("create_task", """{"recording":"r1","task":"Book the caterer","assignee":"Dana","due":"Monday"}""")),
                    reply(call("finish", """{"answer":"I added a task to book the caterer.","found":true}""")),
                )

            val result = AskAgent().ask(request("Add a task to book the caterer"), model)

            val added = result.addedTasks.single()
            assertEquals("Book the caterer", added.text)
            assertEquals("Dana", added.assignee)
            assertEquals(library.added.single().text, "Book the caterer")
            assertTrue(model.tools.any { it.name == "create_task" })
        }

    @Test
    fun createTaskRefusesADuplicateOfAnOpenTask() =
        runTest {
            val model =
                ScriptedModel(
                    reply(call("list_tasks", "{}")),
                    reply(call("create_task", """{"recording":"r1","task":"pay the hall deposit"}""")),
                    reply(call("finish", """{"answer":"That task is already there.","found":true}""")),
                )

            val result = AskAgent().ask(request("Add a task to pay the deposit"), model)

            assertTrue(result.addedTasks.isEmpty())
            assertTrue(library.added.isEmpty())
        }

    @Test
    fun twoIdenticalCreateTaskCallsOnOneTurnAddOneTask() =
        runTest {
            val model =
                ScriptedModel(
                    reply(call("list_recordings", "{}")),
                    reply(
                        call("create_task", """{"recording":"r1","task":"Book the caterer"}"""),
                        call("create_task", """{"recording":"r1","task":"Book the caterer"}"""),
                    ),
                    reply(call("finish", """{"answer":"I added a task to book the caterer.","found":true}""")),
                )

            val result = AskAgent().ask(request("Add a task to book the caterer"), model)

            assertEquals(1, library.added.size)
            assertEquals(1, result.addedTasks.size)
        }

    @Test
    fun resolveCitationsDropsUnknownGroupsAndKeepsNumbering() {
        val known = mapOf("e2" to citation("a"), "e5" to citation("b"))

        val answer = AskAgent.resolveCitations("One [e2]. Two [e7]. Three [e5, e2].", found = true) { known[it] }

        assertEquals("One [1]. Two. Three [2][1].", answer.text)
        assertEquals(listOf("a", "b"), answer.citations.map { it.recordingId })
    }

    private fun citation(id: String) = AskCitation(id, id, 0L, null, "quote")

    private fun assertNotNullAnswer(result: AskResult): AskAnswer {
        assertNotNull("expected an answer, got ${result.error}", result.answer)
        return result.answer!!
    }

    private fun reply(vararg calls: ToolCall) = ModelReply("", calls.toList(), ModelUsage(1_000, 100))

    private var callCounter = 0

    private fun call(
        name: String,
        arguments: String,
    ) = ToolCall("c${++callCounter}", name, arguments)
}

private class FakeLibrary(
    private val recordings: List<AskRecording>,
    private val transcripts: Map<String, List<AskPassage>>,
    private val tasks: List<AskTask>,
) : AskLibrary {
    override suspend fun recordings() = recordings

    override suspend fun searchPassages(
        query: String,
        limit: Int,
    ): PassageSearchResult {
        // Newest recording's passages first, like a vector search that liked them best.
        val all = recordings.flatMap { transcripts[it.id].orEmpty() }
        return PassageSearchResult(all.take(limit), PassageSearchMethod.MEANING)
    }

    override suspend fun transcript(recordingId: String) = transcripts[recordingId].orEmpty()

    override suspend fun tasks() = tasks + added

    val added = mutableListOf<AskTask>()

    override suspend fun addTask(
        recordingId: String,
        text: String,
        assignee: String?,
        dueLabel: String?,
    ): AskTask {
        // Like a database write, so calls running side by side interleave here.
        delay(10)
        return AskTask("new-${added.size + 1}", recordingId, text, assignee, dueLabel, false).also { added += it }
    }
}

/** Plays back scripted turns and records what the harness sent. */
private class ScriptedModel(
    vararg replies: ModelReply,
) : ModelAdapter {
    private val queue = ArrayDeque(replies.toList())
    val toolResults = mutableListOf<String>()
    var tools: List<ToolSpec> = emptyList()
    var systemPrompt = ""
    var userMessage = ""

    override fun start(
        systemPrompt: String,
        userMessage: String,
        tools: List<ToolSpec>,
    ): ModelConversation {
        this.tools = tools
        this.systemPrompt = systemPrompt
        this.userMessage = userMessage
        return object : ModelConversation {
            override suspend fun next(choice: ToolChoice): ModelReply = queue.removeFirstOrNull() ?: ModelReply("", emptyList())

            override fun addToolResults(results: List<Pair<ToolCall, String>>) {
                results.forEach { toolResults += it.second }
            }

            override fun addUserNote(text: String) = Unit
        }
    }
}

private class FailingModel(
    private val error: Exception,
) : ModelAdapter {
    override fun start(
        systemPrompt: String,
        userMessage: String,
        tools: List<ToolSpec>,
    ): ModelConversation =
        object : ModelConversation {
            override suspend fun next(choice: ToolChoice): ModelReply = throw error

            override fun addToolResults(results: List<Pair<ToolCall, String>>) = Unit

            override fun addUserNote(text: String) = Unit
        }
}
