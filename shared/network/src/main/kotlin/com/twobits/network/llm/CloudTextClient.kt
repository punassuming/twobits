package com.twobits.network.llm

import com.twobits.network.await
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.Base64

/** One prompt for a hosted model: optional instructions, the user's text, and optional images. */
data class CloudTextRequest(
    val instructions: String?,
    val userText: String,
    /** JPEG bytes, already downscaled by the caller. */
    val jpegImages: List<ByteArray> = emptyList(),
    /** Room for the visible answer. Each adapter adds headroom for the model's own reasoning. */
    val maxOutputTokens: Int,
)

data class CloudTextResult(
    val text: String,
    val model: String?,
    val inputTokens: Int?,
    val outputTokens: Int?,
)

/** The vendor answered but declined, or the reply was cut off before any text. */
class CloudTextException(
    val vendor: CloudLlmVendor,
    val httpCode: Int?,
    message: String,
) : IOException(message)

/**
 * Sends one text request straight from the device to the user's chosen vendor with the user's
 * own key: OpenAI's Responses API, Anthropic's Messages API, or Gemini's OpenAI-compatible chat
 * endpoint. Plain OkHttp, so the apps keep one HTTP stack for all three vendors.
 *
 * Every call asks for low reasoning effort: the apps' jobs are short rewrites, labels and
 * extractions where deeper thinking mostly adds cost and delay.
 */
class CloudTextClient(
    private val okHttpClient: OkHttpClient,
    private val baseUrls: Map<CloudLlmVendor, String> = DEFAULT_BASE_URLS,
) {
    suspend fun generate(
        vendor: CloudLlmVendor,
        apiKey: String,
        model: String,
        request: CloudTextRequest,
        /** Extra request headers, e.g. the app and operation the TwoBits worker needs for Pro calls. */
        extraHeaders: Map<String, String> = emptyMap(),
    ): CloudTextResult =
        withContext(Dispatchers.IO) {
            val base = baseUrls.getValue(vendor).trimEnd('/')
            val http =
                when (vendor) {
                    CloudLlmVendor.OPENAI ->
                        Request
                            .Builder()
                            .url("$base/v1/responses")
                            .header("Authorization", "Bearer $apiKey")
                            .post(openAiBody(model, request).toRequestBody())
                    CloudLlmVendor.ANTHROPIC ->
                        Request
                            .Builder()
                            .url("$base/v1/messages")
                            .header("x-api-key", apiKey)
                            .header("anthropic-version", ANTHROPIC_VERSION)
                            .apply { if (usesServerFallback(model)) header("anthropic-beta", ANTHROPIC_FALLBACK_BETA) }
                            .post(anthropicBody(model, request).toRequestBody())
                    CloudLlmVendor.GEMINI ->
                        Request
                            .Builder()
                            .url("$base/v1beta/openai/chat/completions")
                            .header("Authorization", "Bearer $apiKey")
                            .post(geminiBody(model, request).toRequestBody())
                }.apply { extraHeaders.forEach { (name, value) -> header(name, value) } }
                    .build()

            // await() stops the request itself when the caller is cancelled (e.g. Cancel in the progress footer).
            okHttpClient.newCall(http).await().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    throw CloudTextException(
                        vendor,
                        response.code,
                        "${vendor.displayName} error ${response.code}: ${body.replace('\n', ' ').take(MAX_ERROR_CHARS)}",
                    )
                }
                val json = JSON.parseToJsonElement(body).jsonObject
                when (vendor) {
                    CloudLlmVendor.OPENAI -> parseOpenAi(json)
                    CloudLlmVendor.ANTHROPIC -> parseAnthropic(json)
                    CloudLlmVendor.GEMINI -> parseGemini(json)
                }
            }
        }

    companion object {
        val DEFAULT_BASE_URLS =
            mapOf(
                CloudLlmVendor.OPENAI to "https://api.openai.com",
                CloudLlmVendor.ANTHROPIC to "https://api.anthropic.com",
                CloudLlmVendor.GEMINI to "https://generativelanguage.googleapis.com",
            )

        internal const val ANTHROPIC_VERSION = "2023-06-01"
        internal const val ANTHROPIC_FALLBACK_BETA = "server-side-fallback-2026-07-01"

        /** Extra tokens for reasoning, which every vendor bills and counts against the cap. */
        internal const val REASONING_HEADROOM = 2048
        private const val MAX_ERROR_CHARS = 500
        private val JSON = Json { ignoreUnknownKeys = true }
        private val JSON_MEDIA = "application/json".toMediaType()

        private fun JsonObject.toRequestBody() = toString().toRequestBody(JSON_MEDIA)

        private fun ByteArray.base64(): String = Base64.getEncoder().encodeToString(this)

        /** Sonnet and Opus 5.5 can retry a declined request on another model server-side; Haiku can't. */
        internal fun usesServerFallback(model: String): Boolean = model.startsWith("claude-sonnet-5-5") || model.startsWith("claude-opus-5-5")

        internal fun openAiBody(
            model: String,
            request: CloudTextRequest,
        ): JsonObject =
            buildJsonObject {
                put("model", model)
                request.instructions?.let { put("instructions", it) }
                putJsonArray("input") {
                    addJsonObject {
                        put("role", "user")
                        putJsonArray("content") {
                            request.jpegImages.forEach { image ->
                                addJsonObject {
                                    put("type", "input_image")
                                    put("image_url", "data:image/jpeg;base64,${image.base64()}")
                                }
                            }
                            addJsonObject {
                                put("type", "input_text")
                                put("text", request.userText)
                            }
                        }
                    }
                }
                put("max_output_tokens", request.maxOutputTokens + REASONING_HEADROOM)
                putJsonObject("reasoning") { put("effort", "low") }
            }

        internal fun anthropicBody(
            model: String,
            request: CloudTextRequest,
        ): JsonObject =
            buildJsonObject {
                put("model", model)
                put("max_tokens", request.maxOutputTokens + REASONING_HEADROOM)
                request.instructions?.let { put("system", it) }
                putJsonArray("messages") {
                    addJsonObject {
                        put("role", "user")
                        putJsonArray("content") {
                            request.jpegImages.forEach { image ->
                                addJsonObject {
                                    put("type", "image")
                                    putJsonObject("source") {
                                        put("type", "base64")
                                        put("media_type", "image/jpeg")
                                        put("data", image.base64())
                                    }
                                }
                            }
                            addJsonObject {
                                put("type", "text")
                                put("text", request.userText)
                            }
                        }
                    }
                }
                putJsonObject("output_config") { put("effort", "low") }
                if (usesServerFallback(model)) put("fallbacks", "default")
            }

        internal fun geminiBody(
            model: String,
            request: CloudTextRequest,
        ): JsonObject =
            buildJsonObject {
                put("model", model)
                putJsonArray("messages") {
                    request.instructions?.let { instructions ->
                        addJsonObject {
                            put("role", "system")
                            put("content", instructions)
                        }
                    }
                    addJsonObject {
                        put("role", "user")
                        put(
                            "content",
                            buildJsonArray {
                                request.jpegImages.forEach { image ->
                                    addJsonObject {
                                        put("type", "image_url")
                                        putJsonObject("image_url") { put("url", "data:image/jpeg;base64,${image.base64()}") }
                                    }
                                }
                                addJsonObject {
                                    put("type", "text")
                                    put("text", request.userText)
                                }
                            },
                        )
                    }
                }
                put("max_tokens", request.maxOutputTokens + REASONING_HEADROOM)
                // Gemini 3 models can't turn thinking off; low keeps it short.
                put("reasoning_effort", "low")
            }

        internal fun parseOpenAi(json: JsonObject): CloudTextResult {
            val text =
                json["output_text"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                    ?: json["output"]
                        ?.jsonArray
                        .orEmpty()
                        .flatMap { it.jsonObject["content"]?.jsonArray.orEmpty() }
                        .filter { it.jsonObject.string("type") == "output_text" }
                        .joinToString("\n") { it.jsonObject.string("text").orEmpty() }
                        .trim()
            if (text.isBlank()) {
                val reason = json["incomplete_details"]?.jsonObject?.string("reason")
                throw CloudTextException(CloudLlmVendor.OPENAI, null, "OpenAI returned no text${reason?.let { " ($it)" }.orEmpty()}")
            }
            val usage = json["usage"]?.jsonObject
            return CloudTextResult(text, json.string("model"), usage?.int("input_tokens"), usage?.int("output_tokens"))
        }

        internal fun parseAnthropic(json: JsonObject): CloudTextResult {
            val stopReason = json.string("stop_reason")
            if (stopReason == "refusal") {
                throw CloudTextException(CloudLlmVendor.ANTHROPIC, null, "Claude declined this request")
            }
            val text =
                json["content"]
                    ?.jsonArray
                    .orEmpty()
                    .map { it.jsonObject }
                    .filter { it.string("type") == "text" }
                    .joinToString("") { it.string("text").orEmpty() }
                    .trim()
            if (text.isBlank()) {
                throw CloudTextException(CloudLlmVendor.ANTHROPIC, null, "Claude returned no text (stop reason: $stopReason)")
            }
            val usage = json["usage"]?.jsonObject
            return CloudTextResult(text, json.string("model"), usage?.int("input_tokens"), usage?.int("output_tokens"))
        }

        internal fun parseGemini(json: JsonObject): CloudTextResult {
            val choice = json["choices"]?.jsonArray?.firstOrNull()?.jsonObject
            val text =
                choice
                    ?.get("message")
                    ?.jsonObject
                    ?.string("content")
                    ?.trim()
                    .orEmpty()
            if (text.isBlank()) {
                val reason = choice?.string("finish_reason")
                throw CloudTextException(CloudLlmVendor.GEMINI, null, "Gemini returned no text${reason?.let { " ($it)" }.orEmpty()}")
            }
            val usage = json["usage"]?.jsonObject
            return CloudTextResult(text, json.string("model"), usage?.int("prompt_tokens"), usage?.int("completion_tokens"))
        }

        private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

        private fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull

        private fun JsonArray?.orEmpty(): List<JsonElement> = this ?: emptyList()
    }
}
