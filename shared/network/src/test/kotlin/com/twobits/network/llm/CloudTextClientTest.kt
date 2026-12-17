package com.twobits.network.llm

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class CloudTextClientTest {
    private lateinit var server: MockWebServer
    private lateinit var client: CloudTextClient

    @Before
    fun setUp() {
        server = MockWebServer().apply { start() }
        val base = server.url("/").toString()
        client = CloudTextClient(OkHttpClient(), CloudLlmVendor.entries.associateWith { base })
    }

    @After
    fun tearDown() = server.shutdown()

    private val request =
        CloudTextRequest(
            instructions = "Summarize.",
            userText = "Notes from the call",
            jpegImages = listOf(byteArrayOf(1, 2, 3)),
            maxOutputTokens = 400,
        )

    private fun RecordedRequest.json(): JsonObject = Json.parseToJsonElement(body.readUtf8()).jsonObject

    private fun JsonObject.str(key: String) = getValue(key).jsonPrimitive.content

    @Test
    fun `OpenAI goes to the Responses API with the key as a bearer token`() =
        runBlocking {
            server.enqueue(MockResponse().setBody("""{"model":"gpt-6-luna","output_text":"Done","usage":{"input_tokens":12,"output_tokens":3}}"""))

            val result = client.generate(CloudLlmVendor.OPENAI, "sk-test", "gpt-6-luna", request)

            val sent = server.takeRequest()
            assertEquals("/v1/responses", sent.path)
            assertEquals("Bearer sk-test", sent.getHeader("Authorization"))
            val body = sent.json()
            assertEquals("Summarize.", body.str("instructions"))
            assertEquals("low", body.getValue("reasoning").jsonObject.str("effort"))
            assertEquals(400 + CloudTextClient.REASONING_HEADROOM, body.str("max_output_tokens").toInt())
            val content =
                body
                    .getValue("input")
                    .jsonArray[0]
                    .jsonObject
                    .getValue("content")
                    .jsonArray
            assertEquals("input_image", content[0].jsonObject.str("type"))
            assertTrue(content[0].jsonObject.str("image_url").startsWith("data:image/jpeg;base64,"))
            assertEquals("Notes from the call", content[1].jsonObject.str("text"))
            assertEquals(CloudTextResult("Done", "gpt-6-luna", 12, 3), result)
        }

    @Test
    fun `Anthropic goes to the Messages API with its own headers`() =
        runBlocking {
            server.enqueue(
                MockResponse().setBody(
                    """{"model":"claude-haiku-5-5","stop_reason":"end_turn",
                       "content":[{"type":"thinking","thinking":""},{"type":"text","text":"Done"}],
                       "usage":{"input_tokens":20,"output_tokens":4}}""",
                ),
            )

            val result = client.generate(CloudLlmVendor.ANTHROPIC, "sk-ant-test", "claude-haiku-5-5", request)

            val sent = server.takeRequest()
            assertEquals("/v1/messages", sent.path)
            assertEquals("sk-ant-test", sent.getHeader("x-api-key"))
            assertEquals(CloudTextClient.ANTHROPIC_VERSION, sent.getHeader("anthropic-version"))
            assertNull("Haiku has no server-side fallback", sent.getHeader("anthropic-beta"))
            val body = sent.json()
            assertEquals("Summarize.", body.str("system"))
            assertEquals("low", body.getValue("output_config").jsonObject.str("effort"))
            assertFalse(body.containsKey("fallbacks"))
            assertFalse("thinking is left to the model's default", body.containsKey("thinking"))
            val content =
                body
                    .getValue("messages")
                    .jsonArray[0]
                    .jsonObject
                    .getValue("content")
                    .jsonArray
            assertEquals("image", content[0].jsonObject.str("type"))
            assertEquals(
                "image/jpeg",
                content[0]
                    .jsonObject
                    .getValue("source")
                    .jsonObject
                    .str("media_type"),
            )
            assertEquals(CloudTextResult("Done", "claude-haiku-5-5", 20, 4), result)
        }

    @Test
    fun `Sonnet and Opus ask for a server-side fallback`() =
        runBlocking {
            server.enqueue(MockResponse().setBody("""{"stop_reason":"end_turn","content":[{"type":"text","text":"ok"}]}"""))

            client.generate(CloudLlmVendor.ANTHROPIC, "sk-ant-test", "claude-sonnet-5-5", request)

            val sent = server.takeRequest()
            assertEquals(CloudTextClient.ANTHROPIC_FALLBACK_BETA, sent.getHeader("anthropic-beta"))
            assertEquals("default", sent.json().str("fallbacks"))
        }

    @Test
    fun `a Claude refusal is an error, not an empty answer`() =
        runBlocking {
            server.enqueue(MockResponse().setBody("""{"stop_reason":"refusal","content":[]}"""))
            try {
                client.generate(CloudLlmVendor.ANTHROPIC, "sk-ant-test", "claude-haiku-5-5", request)
                fail("expected a refusal error")
            } catch (e: CloudTextException) {
                assertEquals(CloudLlmVendor.ANTHROPIC, e.vendor)
                assertTrue(e.message!!.contains("declined"))
            }
        }

    @Test
    fun `Gemini goes to its OpenAI-compatible chat endpoint`() =
        runBlocking {
            server.enqueue(
                MockResponse().setBody(
                    """{"model":"gemini-3.1-flash-lite","choices":[{"message":{"role":"assistant","content":"Done"},
                       "finish_reason":"stop"}],"usage":{"prompt_tokens":9,"completion_tokens":2}}""",
                ),
            )

            val result = client.generate(CloudLlmVendor.GEMINI, "AIzaTest", "gemini-3.1-flash-lite", request)

            val sent = server.takeRequest()
            assertEquals("/v1beta/openai/chat/completions", sent.path)
            assertEquals("Bearer AIzaTest", sent.getHeader("Authorization"))
            val body = sent.json()
            assertEquals("low", body.str("reasoning_effort"))
            val messages = body.getValue("messages").jsonArray
            assertEquals("system", messages[0].jsonObject.str("role"))
            val parts = messages[1].jsonObject.getValue("content").jsonArray
            assertEquals("image_url", parts[0].jsonObject.str("type"))
            assertEquals(CloudTextResult("Done", "gemini-3.1-flash-lite", 9, 2), result)
        }

    @Test
    fun `an HTTP error names the vendor and code`() =
        runBlocking {
            server.enqueue(MockResponse().setResponseCode(401).setBody("""{"error":"bad key"}"""))
            try {
                client.generate(CloudLlmVendor.GEMINI, "AIzaTest", "gemini-3.1-flash-lite", request)
                fail("expected an error")
            } catch (e: CloudTextException) {
                assertEquals(401, e.httpCode)
                assertTrue(e.message!!.startsWith("Google Gemini error 401"))
            }
        }

    @Test
    fun `no instructions means no system field`() {
        val bare = request.copy(instructions = null, jpegImages = emptyList())
        assertFalse(CloudTextClient.openAiBody("m", bare).containsKey("instructions"))
        assertFalse(CloudTextClient.anthropicBody("m", bare).containsKey("system"))
        assertEquals(
            1,
            CloudTextClient
                .geminiBody("m", bare)
                .getValue("messages")
                .jsonArray.size,
        )
    }
}
