package com.twobits.network.llm

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import kotlin.math.sqrt

/**
 * Vectors for a list of texts, in the same order, each scaled to length 1. [model] is the model
 * the vendor says it used, so a caller can tell when vectors made earlier came from another one.
 */
class EmbeddingResult(
    val vectors: List<FloatArray>,
    val model: String,
    val inputTokens: Int?,
)

/**
 * Embeds text with a hosted model: OpenAI's `/v1/embeddings` (straight to OpenAI with the user's
 * key, or through the TwoBits Worker for Pro, which speaks the same API) or Gemini's
 * `batchEmbedContents` with the user's key. Plain OkHttp, like [CloudTextClient].
 *
 * Longer lists are sent in batches of [MAX_BATCH].
 */
class CloudEmbeddingClient(
    private val okHttpClient: OkHttpClient,
    private val baseUrls: Map<CloudLlmVendor, String> = CloudTextClient.DEFAULT_BASE_URLS,
) {
    /** With the user's own key, straight to the model's vendor. */
    suspend fun embed(
        model: CloudEmbeddingModel,
        apiKey: String,
        texts: List<String>,
    ): EmbeddingResult =
        when (model.vendor) {
            CloudLlmVendor.OPENAI ->
                embedOpenAiCompatible(baseUrls.getValue(CloudLlmVendor.OPENAI), apiKey, model.apiName, model.dimensions, texts)
            CloudLlmVendor.GEMINI -> embedGemini(apiKey, model.apiName, model.dimensions, texts)
            CloudLlmVendor.ANTHROPIC -> throw CloudTextException(model.vendor, null, "Anthropic offers no embedding model")
        }

    /**
     * OpenAI's embeddings API at [baseUrl]: OpenAI itself, or the TwoBits Worker, which needs
     * [extraHeaders] to know the app and the operation and picks the model itself.
     */
    suspend fun embedOpenAiCompatible(
        baseUrl: String,
        bearer: String,
        model: String,
        dimensions: Int,
        texts: List<String>,
        extraHeaders: Map<String, String> = emptyMap(),
    ): EmbeddingResult =
        batched(texts) { batch ->
            val request =
                Request
                    .Builder()
                    .url("${baseUrl.trimEnd('/')}/v1/embeddings")
                    .header("Authorization", "Bearer $bearer")
                    .apply { extraHeaders.forEach { (name, value) -> header(name, value) } }
                    .post(openAiBody(model, dimensions, batch).toRequestBody())
                    .build()
            parseOpenAi(call(CloudLlmVendor.OPENAI, request), batch.size)
        }

    suspend fun embedGemini(
        apiKey: String,
        model: String,
        dimensions: Int,
        texts: List<String>,
    ): EmbeddingResult =
        batched(texts) { batch ->
            val base = baseUrls.getValue(CloudLlmVendor.GEMINI).trimEnd('/')
            val request =
                Request
                    .Builder()
                    .url("$base/v1beta/models/$model:batchEmbedContents")
                    .header("x-goog-api-key", apiKey)
                    .post(geminiBody(model, dimensions, batch).toRequestBody())
                    .build()
            parseGemini(call(CloudLlmVendor.GEMINI, request), batch.size, model)
        }

    private suspend fun call(
        vendor: CloudLlmVendor,
        request: Request,
    ): JsonObject =
        withContext(Dispatchers.IO) {
            okHttpClient.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    throw CloudTextException(
                        vendor,
                        response.code,
                        "${vendor.displayName} error ${response.code}: ${body.replace('\n', ' ').take(MAX_ERROR_CHARS)}",
                    )
                }
                JSON.parseToJsonElement(body).jsonObject
            }
        }

    companion object {
        /** Well inside both vendors' per-request limits, and small enough to resume quickly. */
        const val MAX_BATCH = 64
        private const val MAX_ERROR_CHARS = 500
        private val JSON = Json { ignoreUnknownKeys = true }
        private val JSON_MEDIA = "application/json".toMediaType()

        private fun JsonObject.toRequestBody() = toString().toRequestBody(JSON_MEDIA)

        private suspend fun batched(
            texts: List<String>,
            embedBatch: suspend (List<String>) -> EmbeddingResult,
        ): EmbeddingResult {
            if (texts.isEmpty()) return EmbeddingResult(emptyList(), "", 0)
            val results = texts.chunked(MAX_BATCH).map { embedBatch(it) }
            val model = results.first().model
            check(results.all { it.model == model }) { "The vendor switched models partway through" }
            val tokens = results.map { it.inputTokens }
            return EmbeddingResult(
                vectors = results.flatMap { it.vectors },
                model = model,
                inputTokens = if (tokens.all { it != null }) tokens.sumOf { it!! } else null,
            )
        }

        internal fun openAiBody(
            model: String,
            dimensions: Int,
            texts: List<String>,
        ): JsonObject =
            buildJsonObject {
                put("model", model)
                putJsonArray("input") { texts.forEach { add(JsonPrimitive(it)) } }
                put("dimensions", dimensions)
                put("encoding_format", "float")
            }

        internal fun geminiBody(
            model: String,
            dimensions: Int,
            texts: List<String>,
        ): JsonObject =
            buildJsonObject {
                putJsonArray("requests") {
                    texts.forEach { text ->
                        addJsonObject {
                            put("model", "models/$model")
                            putJsonObject("content") {
                                putJsonArray("parts") { addJsonObject { put("text", text) } }
                            }
                            put("output_dimensionality", dimensions)
                        }
                    }
                }
            }

        internal fun parseOpenAi(
            json: JsonObject,
            expected: Int,
        ): EmbeddingResult {
            val items =
                json["data"]
                    ?.jsonArray
                    .orEmpty()
                    .map { it.jsonObject }
                    .sortedBy { it.int("index") ?: Int.MAX_VALUE }
            val vectors = items.map { normalized(it["embedding"]) }
            checkCount(CloudLlmVendor.OPENAI, vectors, expected)
            val model =
                json.string("model")
                    ?: throw CloudTextException(CloudLlmVendor.OPENAI, null, "OpenAI didn't say which model it used")
            return EmbeddingResult(vectors, model, json["usage"]?.jsonObject?.int("prompt_tokens"))
        }

        /** Gemini doesn't name the model in its answer, so the requested one stands. */
        internal fun parseGemini(
            json: JsonObject,
            expected: Int,
            model: String,
        ): EmbeddingResult {
            val vectors =
                json["embeddings"]
                    ?.jsonArray
                    .orEmpty()
                    .map { normalized(it.jsonObject["values"]) }
            checkCount(CloudLlmVendor.GEMINI, vectors, expected)
            return EmbeddingResult(vectors, model, null)
        }

        private fun checkCount(
            vendor: CloudLlmVendor,
            vectors: List<FloatArray>,
            expected: Int,
        ) {
            if (vectors.size != expected || vectors.any { it.isEmpty() }) {
                throw CloudTextException(vendor, null, "${vendor.displayName} returned ${vectors.size} vectors for $expected texts")
            }
            if (vectors.any { it.size != vectors.first().size }) {
                throw CloudTextException(vendor, null, "${vendor.displayName} returned vectors of different sizes")
            }
        }

        /** Scaled to length 1, so a dot product is the cosine similarity whatever the vendor did. */
        internal fun normalized(element: JsonElement?): FloatArray {
            val values = (element as? JsonArray).orEmpty().map { (it as? JsonPrimitive)?.floatOrNull ?: Float.NaN }
            if (values.any { it.isNaN() }) return FloatArray(0)
            val length = sqrt(values.sumOf { (it * it).toDouble() }).toFloat()
            if (length == 0f) return FloatArray(0)
            return FloatArray(values.size) { values[it] / length }
        }

        private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

        private fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull

        private fun JsonArray?.orEmpty(): List<JsonElement> = this ?: emptyList()
    }
}
