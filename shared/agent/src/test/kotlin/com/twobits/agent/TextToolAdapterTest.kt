package com.twobits.agent

import com.google.gson.JsonObject
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TextToolAdapterTest {
    private val known = setOf("update_item", "finish")

    @Test
    fun `a tool call is read out of code fences and stray words`() {
        val call = TextToolAdapter.parseCall("Sure!\n```json\n{\"tool\":\"update_item\",\"arguments\":{\"field\":\"year\",\"value\":\"2019 {model}\"}}\n```", known)!!
        assertEquals("update_item", call.first)
        assertEquals("""{"field":"year","value":"2019 {model}"}""", call.second)
        // "name" and arguments sent as a JSON string both work; an unknown tool doesn't.
        assertEquals("""{"reply":"ok"}""", TextToolAdapter.parseCall("""{"name":"finish","arguments":"{\"reply\":\"ok\"}"}""", known)!!.second)
        assertNull(TextToolAdapter.parseCall("""{"tool":"delete_everything","arguments":{}}""", known))
        assertNull(TextToolAdapter.parseCall("no json here", known))
    }

    @Test
    fun `the agent loop runs on a plain text model, tools first, then finish`() =
        runTest {
            val replies =
                ArrayDeque(
                    listOf(
                        """{"tool":"update_item","arguments":{"field":"year","value":"2019"}}""",
                        """Done. {"tool":"finish","arguments":{"reply":"Set the year to 2019."}}""",
                    ),
                )
            val prompts = mutableListOf<String>()
            val model =
                TextCompletion { system, conversation, _ ->
                    prompts += conversation
                    assertTrue(system.contains("update_item"))
                    replies.removeFirst()
                }
            var seen: JsonObject? = null
            val tool =
                object : AgentTool {
                    override val spec = ToolSpec("update_item", "Change a field", Schema.obj(mapOf("field" to Schema.string("key"), "value" to Schema.string("new value"))))

                    override suspend fun call(
                        args: JsonObject,
                        context: ToolContext,
                    ): ToolOutcome {
                        seen = args
                        return ToolOutcome.Ok(JsonObject().apply { addProperty("ok", true) }, "Changed ${args.get("field").asString}")
                    }
                }
            val request =
                AgentRunRequest(
                    systemPrompt = "You edit one item.",
                    userMessage = "It's the 2019 model.",
                    tools = listOf(tool),
                    finishSpec = ToolSpec("finish", "Reply", Schema.obj(mapOf("reply" to Schema.string("reply")))),
                    budget = AgentBudget(maxTurns = 4, maxToolCalls = 4, maxPageReads = 0, maxCostUsd = 1.0),
                    modelPrice = ModelPrice(0.1, 0.5),
                )
            val result = AgentHarness(TextToolAdapter(model)).run(request)
            assertEquals(StopReason.FINISHED, result.stopReason)
            assertEquals("2019", seen?.get("value")?.asString)
            assertEquals("Set the year to 2019.", result.finish?.get("reply")?.asString)
            assertTrue(prompts[1].contains("TOOL RESULT (update_item)"))
        }
}
