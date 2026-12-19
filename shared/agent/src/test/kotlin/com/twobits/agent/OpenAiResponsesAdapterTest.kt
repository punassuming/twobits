package com.twobits.agent

import com.google.gson.JsonParser
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class OpenAiResponsesAdapterTest {
    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun sendsToolsAndReplaysOutputItemsWithToolResults() =
        runTest {
            server.enqueue(MockResponse().setBody(FUNCTION_CALL_BODY))
            server.enqueue(MockResponse().setBody(TEXT_BODY))
            val adapter =
                OpenAiResponsesAdapter(
                    OpenAiResponsesConfig(
                        model = "gpt-6-luna",
                        authHeader = "Bearer test",
                        baseUrl = server.url("/").toString(),
                        extraHeaders = mapOf("X-TwoBits-Op" to "price-agent"),
                    ),
                )
            val tool = ToolSpec("web_search", "Search", Schema.obj(mapOf("query" to Schema.string("q")), listOf("query")))
            val conversation = adapter.start("sys", "user", listOf(tool))

            val first = conversation.next(ToolChoice.Auto)
            assertEquals(1, first.toolCalls.size)
            assertEquals("call_1", first.toolCalls[0].callId)
            assertEquals("web_search", first.toolCalls[0].name)
            assertEquals(1200, first.usage.inputTokens)

            val request1 = server.takeRequest()
            assertEquals("/v1/responses", request1.path)
            assertEquals("price-agent", request1.getHeader("X-TwoBits-Op"))
            val body1 = JsonParser.parseString(request1.body.readUtf8()).asJsonObject
            assertEquals("auto", body1.get("tool_choice").asString)
            assertEquals(false, body1.get("store").asBoolean)
            assertEquals(
                "web_search",
                body1
                    .getAsJsonArray("tools")[0]
                    .asJsonObject
                    .get("name")
                    .asString,
            )

            conversation.addToolResults(listOf(first.toolCalls[0] to """{"results":[]}"""))
            val second = conversation.next(ToolChoice.Only("finish"))
            assertEquals("Done", second.text)

            val body2 = JsonParser.parseString(server.takeRequest().body.readUtf8()).asJsonObject
            val types = body2.getAsJsonArray("input").map { it.asJsonObject.get("type")?.asString ?: "message" }
            assertEquals(listOf("message", "message", "reasoning", "function_call", "function_call_output"), types)
            assertEquals("finish", body2.getAsJsonObject("tool_choice").get("name").asString)
        }

    @Test
    fun httpErrorThrowsModelHttpException() =
        runTest {
            server.enqueue(MockResponse().setResponseCode(429).setBody("{}"))
            val adapter = OpenAiResponsesAdapter(OpenAiResponsesConfig("m", "Bearer x", server.url("/").toString()))
            try {
                adapter.start("s", "u", emptyList()).next(ToolChoice.Auto)
                fail("expected an exception")
            } catch (e: ModelHttpException) {
                assertEquals(429, e.code)
            }
        }

    @Test
    fun parsesTextOnlyReply() {
        val reply = parseResponsesReply(JsonParser.parseString(TEXT_BODY).asJsonObject)
        assertTrue(reply.toolCalls.isEmpty())
        assertEquals("Done", reply.text)
        assertEquals(40, reply.usage.outputTokens)
    }

    private companion object {
        const val FUNCTION_CALL_BODY = """
            {"output":[
              {"type":"reasoning","id":"rs_1","encrypted_content":"xyz","summary":[]},
              {"type":"function_call","id":"fc_1","call_id":"call_1","name":"web_search",
               "arguments":"{\"query\":\"instant pot\"}"}
            ],"usage":{"input_tokens":1200,"output_tokens":80}}
        """
        const val TEXT_BODY = """
            {"output":[{"type":"message","role":"assistant","content":[{"type":"output_text","text":"Done"}]}],
             "usage":{"input_tokens":900,"output_tokens":40}}
        """
    }
}
