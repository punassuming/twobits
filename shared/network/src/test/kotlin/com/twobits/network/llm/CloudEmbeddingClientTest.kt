package com.twobits.network.llm

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class CloudEmbeddingClientTest {
    private lateinit var server: MockWebServer
    private lateinit var client: CloudEmbeddingClient

    @Before
    fun setUp() {
        server = MockWebServer().apply { start() }
        val base = server.url("/").toString()
        client = CloudEmbeddingClient(OkHttpClient(), CloudLlmVendor.entries.associateWith { base })
    }

    @After
    fun tearDown() = server.shutdown()

    private fun RecordedRequest.json(): JsonObject = Json.parseToJsonElement(body.readUtf8()).jsonObject

    private fun openAiReply(
        vararg vectors: List<Float>,
        model: String = "text-embedding-3-small",
    ): MockResponse {
        // Out of order on purpose: the client must sort by index.
        val data =
            vectors
                .mapIndexed { index, vector -> """{"object":"embedding","index":$index,"embedding":${vector.joinToString(",", "[", "]")}}""" }
                .reversed()
                .joinToString(",")
        return MockResponse().setBody("""{"object":"list","model":"$model","data":[$data],"usage":{"prompt_tokens":12,"total_tokens":12}}""")
    }

    @Test
    fun `openAi sends the texts, model and size, and returns unit vectors in order`() =
        runBlocking {
            server.enqueue(openAiReply(listOf(3f, 4f), listOf(0f, 2f)))

            val result = client.embed(CloudEmbeddingModel.OPENAI_SMALL, "sk-test", listOf("one", "two"))

            val request = server.takeRequest()
            assertEquals("/v1/embeddings", request.path)
            assertEquals("Bearer sk-test", request.getHeader("Authorization"))
            val body = request.json()
            assertEquals("text-embedding-3-small", body["model"]!!.jsonPrimitive.content)
            assertEquals(listOf("one", "two"), body["input"]!!.jsonArray.map { it.jsonPrimitive.content })
            assertEquals(768, body["dimensions"]!!.jsonPrimitive.int)
            assertArrayEquals(floatArrayOf(0.6f, 0.8f), result.vectors[0], 1e-6f)
            assertArrayEquals(floatArrayOf(0f, 1f), result.vectors[1], 1e-6f)
            assertEquals("text-embedding-3-small", result.model)
            assertEquals(12, result.inputTokens)
        }

    @Test
    fun `the worker path carries the app and operation headers`() =
        runBlocking {
            server.enqueue(openAiReply(listOf(1f, 0f)))

            client.embedOpenAiCompatible(
                baseUrl = server.url("/").toString(),
                bearer = "rc-user",
                model = "text-embedding-3-small",
                dimensions = 768,
                texts = listOf("query"),
                extraHeaders = mapOf("X-TwoBits-App" to "scrybe", "X-TwoBits-Op" to "embed"),
            )

            val request = server.takeRequest()
            assertEquals("Bearer rc-user", request.getHeader("Authorization"))
            assertEquals("scrybe", request.getHeader("X-TwoBits-App"))
            assertEquals("embed", request.getHeader("X-TwoBits-Op"))
        }

    @Test
    fun `long lists go in batches and come back in one piece`() =
        runBlocking {
            val texts = (1..CloudEmbeddingClient.MAX_BATCH + 3).map { "text $it" }
            server.enqueue(openAiReply(*Array(CloudEmbeddingClient.MAX_BATCH) { listOf(1f, 0f) }))
            server.enqueue(openAiReply(*Array(3) { listOf(0f, 1f) }))

            val result = client.embed(CloudEmbeddingModel.OPENAI_SMALL, "sk-test", texts)

            assertEquals(texts.size, result.vectors.size)
            assertEquals(2, server.requestCount)
            assertEquals(
                CloudEmbeddingClient.MAX_BATCH,
                server
                    .takeRequest()
                    .json()["input"]!!
                    .jsonArray.size,
            )
            assertEquals(
                3,
                server
                    .takeRequest()
                    .json()["input"]!!
                    .jsonArray.size,
            )
            assertEquals(24, result.inputTokens)
        }

    @Test
    fun `gemini uses batchEmbedContents with the key header and the shorter size`() =
        runBlocking {
            server.enqueue(MockResponse().setBody("""{"embeddings":[{"values":[0,5]},{"values":[2,0]}]}"""))

            val result = client.embed(CloudEmbeddingModel.GEMINI_2, "AIza-test", listOf("a", "b"))

            val request = server.takeRequest()
            assertEquals("/v1beta/models/gemini-embedding-2:batchEmbedContents", request.path)
            assertEquals("AIza-test", request.getHeader("x-goog-api-key"))
            assertEquals(null, request.getHeader("Authorization"))
            val requests = request.json()["requests"]!!.jsonArray.map { it.jsonObject }
            assertEquals(2, requests.size)
            assertEquals("models/gemini-embedding-2", requests[0]["model"]!!.jsonPrimitive.content)
            assertEquals(768, requests[0]["output_dimensionality"]!!.jsonPrimitive.int)
            assertEquals(
                "b",
                requests[1]["content"]!!
                    .jsonObject["parts"]!!
                    .jsonArray[0]
                    .jsonObject["text"]!!
                    .jsonPrimitive.content,
            )
            assertArrayEquals(floatArrayOf(0f, 1f), result.vectors[0], 1e-6f)
            assertArrayEquals(floatArrayOf(1f, 0f), result.vectors[1], 1e-6f)
            assertEquals("gemini-embedding-2", result.model)
        }

    @Test
    fun `a missing vector or an error status is an error, not a short list`() =
        runBlocking {
            server.enqueue(openAiReply(listOf(1f, 0f)))
            try {
                client.embed(CloudEmbeddingModel.OPENAI_SMALL, "sk-test", listOf("one", "two"))
                fail("expected an error")
            } catch (e: CloudTextException) {
                assertTrue(e.message!!.contains("1 vectors for 2"))
            }

            server.enqueue(MockResponse().setResponseCode(401).setBody("""{"error":{"message":"bad key"}}"""))
            try {
                client.embed(CloudEmbeddingModel.GEMINI_2, "AIza-test", listOf("one"))
                fail("expected an error")
            } catch (e: CloudTextException) {
                assertEquals(401, e.httpCode)
                assertEquals(CloudLlmVendor.GEMINI, e.vendor)
            }
        }

    @Test
    fun `anthropic has no embedding model to offer`() {
        assertTrue(CloudEmbeddingModel.forVendor(CloudLlmVendor.ANTHROPIC).isEmpty())
        assertEquals(CloudEmbeddingModel.OPENAI_SMALL, CloudEmbeddingModel.fromApiName("retired-model"))
        assertEquals(CloudLlmVendor.OPENAI, CloudEmbeddingModel.pro.vendor)
    }
}
