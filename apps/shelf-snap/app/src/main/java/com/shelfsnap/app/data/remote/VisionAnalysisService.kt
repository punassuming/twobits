package com.shelfsnap.app.data.remote

import android.graphics.BitmapFactory
import android.util.Base64
import android.util.Log
import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.shelfsnap.app.data.model.Condition
import com.shelfsnap.app.util.ApiKeyValidator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Analyses photos of a donation item via OpenAI vision models and returns structured
 * metadata. GPT-5-family models are routed through the Responses API; older models
 * use Chat Completions.
 *
 * The API key is supplied at call-time so the user can update it at any point via Settings.
 */
@Singleton
class VisionAnalysisService
    @Inject
    constructor() {
        private val client =
            OkHttpClient
                .Builder()
                .connectTimeout(30, TimeUnit.SECONDS)
                .readTimeout(60, TimeUnit.SECONDS)
                .build()

        private val gson = Gson()
        private val json = "application/json; charset=utf-8".toMediaType()

        /**
         * Sends a lightweight GET /v1/models request to verify that [apiKey] is accepted by
         * OpenAI. Returns [Result.success] or [Result.failure] with a user-facing message.
         */
        suspend fun testKey(apiKey: String): Result<Unit> =
            withContext(Dispatchers.IO) {
                if (!ApiKeyValidator.isValid(apiKey)) {
                    return@withContext Result.failure(IOException(ERROR_INVALID_KEY))
                }
                runCatching {
                    val request =
                        Request
                            .Builder()
                            .url("https://api.openai.com/v1/models")
                            .addHeader("Authorization", "Bearer $apiKey")
                            .build()
                    client.newCall(request).execute().use { response ->
                        if (!response.isSuccessful) {
                            throw IOException(friendlyHttpError(response.code))
                        }
                    }
                }.recoverCatching { e ->
                    val friendly = if (e is IOException && e.message != null) e.message!! else friendlyNetworkError(e)
                    throw IOException(friendly)
                }
            }

        /**
         * Analyses [photoPaths] and returns a [DraftItemResult].
         * Returns a result with [DraftItemResult.error] set if the call fails.
         *
         * [baseUrl] and [authHeader] can be overridden to route through the TwoBits
         * Worker proxy in Pro mode instead of calling OpenAI directly.
         */
        suspend fun analyse(
            photoPaths: List<String>,
            apiKey: String,
            model: String,
            baseUrl: String = "https://api.openai.com",
            authHeader: String = "Bearer $apiKey",
        ): DraftItemResult =
            withContext(Dispatchers.IO) {
                // Fail fast on a missing/obviously-invalid key — no network round-trip needed.
                // Skip validation when routing through the Worker (the key is a RevenueCat user ID).
                if (baseUrl == "https://api.openai.com" && !ApiKeyValidator.isValid(apiKey)) {
                    Log.w(TAG, "Analysis aborted: API key missing or invalid format")
                    return@withContext errorResult(ERROR_INVALID_KEY)
                }
                runCatching {
                    val isResponsesApi = isResponsesModel(model)
                    val requestBody =
                        if (isResponsesApi) {
                            buildResponsesBody(photoPaths, model)
                        } else {
                            buildChatBody(photoPaths, model)
                        }
                    val endpoint = if (isResponsesApi) "v1/responses" else "v1/chat/completions"
                    val request =
                        Request
                            .Builder()
                            .url("$baseUrl/$endpoint")
                            .addHeader("Authorization", authHeader)
                            .addHeader("X-TwoBits-App", "shelfsnap")
                            .addHeader("X-TwoBits-Op", "vision")
                            .addHeader("Content-Type", "application/json")
                            .post(gson.toJson(requestBody).toRequestBody(json))
                            .build()

                    client.newCall(request).execute().use { response ->
                        val body = response.body?.string() ?: ""
                        if (!response.isSuccessful) {
                            // Log the status (never the key or request body) to aid field debugging.
                            Log.w(TAG, "OpenAI request failed: HTTP ${response.code}")
                            return@use errorResult(friendlyHttpError(response.code))
                        }
                        parseResponse(body, isResponsesApi)
                    }
                }.getOrElse { e ->
                    Log.w(TAG, "OpenAI request threw ${e.javaClass.simpleName}")
                    errorResult(friendlyNetworkError(e))
                }
            }

        private fun isResponsesModel(model: String): Boolean = model.startsWith("gpt-5") || model.startsWith("gpt-6")

        private fun buildChatBody(
            photoPaths: List<String>,
            model: String,
        ): JsonObject {
            val userContent =
                JsonArray().apply {
                    add(
                        JsonObject().apply {
                            addProperty("type", "text")
                            addProperty("text", USER_PROMPT)
                        },
                    )
                    photoPaths.forEach { path ->
                        add(
                            JsonObject().apply {
                                addProperty("type", "image_url")
                                add(
                                    "image_url",
                                    JsonObject().apply {
                                        addProperty("url", "data:image/jpeg;base64,${encodeImageToBase64(path)}")
                                        addProperty("detail", "high")
                                    },
                                )
                            },
                        )
                    }
                }
            return JsonObject().apply {
                addProperty("model", model)
                add("messages", buildMessages(userContent))
                addProperty("max_tokens", 800)
            }
        }

        private fun buildResponsesBody(
            photoPaths: List<String>,
            model: String,
        ): JsonObject {
            // Responses API content parts: image_url is a plain string and detail is a sibling
            // property — a different shape from Chat Completions' nested image_url object.
            val userContent =
                JsonArray().apply {
                    add(
                        JsonObject().apply {
                            addProperty("type", "input_text")
                            addProperty("text", USER_PROMPT)
                        },
                    )
                    photoPaths.forEach { path ->
                        add(
                            JsonObject().apply {
                                addProperty("type", "input_image")
                                addProperty("image_url", "data:image/jpeg;base64,${encodeImageToBase64(path)}")
                                addProperty("detail", "high")
                            },
                        )
                    }
                }
            return JsonObject().apply {
                addProperty("model", model)
                add("input", buildMessages(userContent))
                // Reasoning tokens count against max_output_tokens; leave headroom for the JSON.
                addProperty("max_output_tokens", 1200)
                add("reasoning", JsonObject().apply { addProperty("effort", "low") })
            }
        }

        private fun buildMessages(userContent: JsonArray): JsonArray =
            JsonArray().apply {
                add(
                    JsonObject().apply {
                        addProperty("role", "system")
                        addProperty("content", SYSTEM_PROMPT)
                    },
                )
                add(
                    JsonObject().apply {
                        addProperty("role", "user")
                        add("content", userContent)
                    },
                )
            }

        private fun parseResponse(
            responseJson: String,
            isResponsesApi: Boolean,
        ): DraftItemResult =
            runCatching {
                val root = JsonParser.parseString(responseJson).asJsonObject
                val content =
                    if (isResponsesApi) {
                        extractResponsesText(root)
                    } else {
                        root
                            .getAsJsonArray("choices")
                            .get(0)
                            .asJsonObject
                            .getAsJsonObject("message")
                            .get("content")
                            .asString
                    }

                parseDraftItemJson(content)
            }.getOrElse { e ->
                Log.w(TAG, "Failed to parse OpenAI response: ${e.javaClass.simpleName}")
                errorResult(ERROR_PARSE)
            }

        /**
         * Pulls the assistant text out of a Responses API payload. The `output` array
         * usually starts with a `reasoning` item for gpt-5 models, so the message item
         * must be located by type rather than by index.
         */
        private fun extractResponsesText(root: JsonObject): String {
            val output = root.getAsJsonArray("output")
            val message =
                output
                    .firstOrNull { el ->
                        el.asJsonObject.get("type")?.asString == "message"
                    }?.asJsonObject ?: error("No message item in Responses output")
            return message
                .getAsJsonArray("content")
                .mapNotNull { part ->
                    val obj = part.asJsonObject
                    if (obj.get("type")?.asString == "output_text") obj.get("text")?.asString else null
                }.joinToString("")
        }

        /**
         * Base64-encodes a JPEG image file for the vision request, downscaling only if the
         * source exceeds [MAX_UPLOAD_DIM]. That cap matches OpenAI's own "high" detail
         * preprocessing (fit within 2048×2048, then the shortest side is scaled to 768px before
         * tiling) — sending anything larger just wastes upload bytes the API would downscale
         * anyway. Model numbers and serial numbers on product labels are small text, which is
         * exactly what gets lost if the image arrives softer than that: "detail": "low" (or an
         * image pre-shrunk below its threshold) processes a fixed 512×512 tile and reliably
         * misses text at that scale.
         */
        private fun encodeImageToBase64(path: String): String {
            val options =
                BitmapFactory.Options().apply {
                    inJustDecodeBounds = true
                }
            BitmapFactory.decodeFile(path, options)
            // inSampleSize must be a power of 2 — BitmapFactory silently rounds any other value
            // down to the nearest one, so a plain width/MAX_UPLOAD_DIM division (which truncates
            // toward zero, e.g. a common 4032px-wide capture / 2048 = 1) can decode at full
            // resolution instead of shrinking it. Doubling until both dimensions fit guarantees
            // the decoded bitmap is actually at or under the cap.
            var inSampleSize = 1
            while (options.outWidth / inSampleSize > MAX_UPLOAD_DIM || options.outHeight / inSampleSize > MAX_UPLOAD_DIM) {
                inSampleSize *= 2
            }
            val scaled =
                BitmapFactory.Options().apply {
                    this.inSampleSize = inSampleSize
                }
            val bitmap = BitmapFactory.decodeFile(path, scaled)
            val out = ByteArrayOutputStream()
            bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, UPLOAD_JPEG_QUALITY, out)
            bitmap.recycle()
            return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        }

        private fun errorResult(message: String) =
            DraftItemResult(
                category = "",
                brand = "",
                model = "",
                description = "",
                tags = emptyList(),
                condition = Condition.GOOD,
                estimatedValue = 0.0,
                confidencePercent = 0,
                error = message,
            )

        companion object {
            private const val TAG = "VisionAnalysisService"

            // OpenAI's "high" detail tier fits the image within 2048×2048, then scales its
            // shortest side to 768px before tiling — matching the upload cap here avoids
            // shipping bytes the API discards while keeping small text (model/serial numbers)
            // legible, unlike the previous 512px cap that forced low-detail-equivalent processing.
            private const val MAX_UPLOAD_DIM = 2048
            private const val UPLOAD_JPEG_QUALITY = 90

            internal val SYSTEM_PROMPT =
                """
                You are an expert at evaluating household goods for charitable donation.
                Given one or more photos of a single item, respond ONLY with valid JSON in this exact schema:
                {
                  "category": "<choose exactly one: Clothing & Accessories, Shoes, Electronics, Books & Media, Furniture, Home & Kitchen, Toys & Games, Sports & Outdoors, Tools & Garden, Collectibles, Baby & Kids, Other>",
                  "brand": "<brand or manufacturer name, or empty string if unknown>",
                  "model": "<the specific product/style name or model number when identifiable from packaging, labels, or design (e.g. 'Air Force 1 07', 'Instant Pot Duo 6Qt'), not just a generic category restated — read any visible text on tags, boxes, or engraved/printed labels closely for exact model or serial numbers; empty string if truly unidentifiable>",
                  "itemType": "<2–4 words naming what the item is, specific enough to search for, e.g. 'voice TV remote', 'stand mixer', 'denim trucker jacket'. Never a broad category such as 'electronics' or 'home goods'.>",
                  "title": "<a specific, marketable resale listing title, in the style an experienced reseller would write. Lead with brand, then what the item is (itemType), then the model name or number when known, then the single most distinguishing visible attribute (color, material, or size) if it fits naturally, e.g. 'Sony Voice TV Remote RMF-TX520U Black'. Never just the category or the brand. Keep it under 80 characters. Always fill it, even when the brand and model are unknown.>",
                  "description": "<3–5 sentence marketplace listing description. Cover: overall condition and appearance, notable features or design elements, any visible defects or wear, material/fabric/finish if discernible, and how the item is best used. Write as if posting on eBay — specific, factual, no fluff.>",
                  "tags": ["<6–10 searchable marketplace keywords — include brand name (if present), style/era, material, dominant color, use case, and condition descriptor. All lowercase.>"],
                  "condition": "<one of: EXCELLENT, GOOD, FAIR, POOR>",
                  "estimatedValue": <number, USD resale/donation estimate>,
                  "confidencePercent": <integer 0-100>
                }
                Do not include any explanation outside the JSON object.
                """.trimIndent()

            internal const val USER_PROMPT =
                "Please analyse the item in the following photo(s) and return the JSON."

            // Keys must be lowercase because normalizeCategory lowercases model output before lookup.
            private val normalizedCategories =
                mapOf(
                    "apparel" to "Clothing & Accessories",
                    "baby & kids" to "Baby & Kids",
                    "books & media" to "Books & Media",
                    "books" to "Books & Media",
                    "clothing & accessories" to "Clothing & Accessories",
                    "clothing" to "Clothing & Accessories",
                    "collectibles" to "Collectibles",
                    "electronics" to "Electronics",
                    "furniture" to "Furniture",
                    "home & kitchen" to "Home & Kitchen",
                    "home decor" to "Home & Kitchen",
                    "kitchenware" to "Home & Kitchen",
                    "other" to "Other",
                    "shoes" to "Shoes",
                    "sports & outdoors" to "Sports & Outdoors",
                    "sporting goods" to "Sports & Outdoors",
                    "tools & garden" to "Tools & Garden",
                    "toys & games" to "Toys & Games",
                    "toys" to "Toys & Games",
                )

            internal fun normalizeCategory(category: String?): String {
                val normalized = category?.trim()?.lowercase().orEmpty()
                return normalizedCategories[normalized] ?: "Other"
            }

            internal const val ERROR_INVALID_KEY =
                "Invalid or missing OpenAI API key. Check Settings."
            internal const val ERROR_RATE_LIMITED =
                "Rate limited by OpenAI. Wait a moment and try again."
            internal const val ERROR_UNAVAILABLE =
                "OpenAI is temporarily unavailable. Try again shortly."
            internal const val ERROR_TIMEOUT =
                "Analysis timed out. Check your connection and try again."
            internal const val ERROR_NETWORK =
                "Network error. Check your connection and try again."
            internal const val ERROR_PARSE =
                "Couldn't read the AI response. Please try again."
            internal const val ERROR_UNKNOWN = "Something went wrong. Please try again."

            /** Maps an HTTP status code to a user-facing message. */
            internal fun friendlyHttpError(code: Int): String =
                when {
                    code == 401 || code == 403 -> ERROR_INVALID_KEY
                    code == 404 -> ERROR_MODEL_NOT_FOUND
                    code == 429 -> ERROR_RATE_LIMITED
                    code in 500..599 -> ERROR_UNAVAILABLE
                    else -> ERROR_UNAVAILABLE
                }

            internal const val ERROR_MODEL_NOT_FOUND =
                "Selected model isn't available. Try a different model in Settings → AI."

            /** Maps a thrown exception to a user-facing message. */
            internal fun friendlyNetworkError(e: Throwable): String =
                when (e) {
                    is SocketTimeoutException -> ERROR_TIMEOUT
                    is IOException -> ERROR_NETWORK
                    else -> ERROR_UNKNOWN
                }
        }
    }

/**
 * Parses a model's raw text response (markdown-fenced or not) against the JSON schema
 * [VisionAnalysisService.SYSTEM_PROMPT] asks for. Shared by [VisionAnalysisService] (which
 * extracts [content] from an OpenAI response envelope first) and `LocalVisionService` (which
 * gets it directly from [com.twobits.localai.LiteRtLmEngine.generateWithImage]).
 */
internal fun parseDraftItemJson(content: String): DraftItemResult {
    val cleaned =
        content
            .removePrefix("```json")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
    val obj = JsonParser.parseString(cleaned).asJsonObject
    return DraftItemResult(
        category = VisionAnalysisService.normalizeCategory(obj.get("category")?.asString),
        brand = obj.get("brand")?.asString ?: "",
        model = obj.get("model")?.asString ?: "",
        title = draftTitle(obj),
        description = obj.get("description")?.asString ?: "",
        tags = obj.getAsJsonArray("tags")?.map { it.asString } ?: emptyList(),
        condition =
            runCatching {
                Condition.valueOf(obj.get("condition")?.asString ?: "GOOD")
            }.getOrDefault(Condition.GOOD),
        estimatedValue = obj.get("estimatedValue")?.asDouble ?: 0.0,
        confidencePercent = obj.get("confidencePercent")?.asInt ?: 0,
    )
}

/**
 * The item's title, always saying what the item is. A photo run titled a Sony remote just
 * "Electronics", and every search after it was too generic (Rich, Dec 25: "Make sure the
 * identifier puts not just the item number but also rough description"). When the model's title
 * is empty or only restates the category or brand, it's built from brand, item type and model.
 */
internal fun draftTitle(obj: JsonObject): String {
    fun field(name: String) =
        obj
            .get(name)
            ?.takeIf { it.isJsonPrimitive }
            ?.asString
            ?.trim()
            .orEmpty()
    val title = field("title")
    val brand = field("brand")
    val model = field("model")
    val itemType = field("itemType")
    val category = field("category")
    val bare = title.lowercase().replace(Regex("[^a-z0-9]+"), " ").trim()
    val restated =
        bare.isEmpty() ||
            bare in setOf(brand.lowercase(), category.lowercase(), "$brand $category".lowercase().trim(), "$category $brand".lowercase().trim()) ||
            category.lowercase().replace(Regex("[^a-z0-9]+"), " ").trim() == bare
    if (!restated) return title
    val built = listOf(brand, itemType, model).filter { it.isNotBlank() }.distinctBy { it.lowercase() }.joinToString(" ")
    return built.takeIf { itemType.isNotBlank() || model.isNotBlank() } ?: title
}
