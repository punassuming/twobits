package com.twobits.pricedrop.data.remote

import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.twobits.billing.SubscriptionRepository
import com.twobits.core.pro.ExecutionMode
import com.twobits.debuglog.DebugLogEntry
import com.twobits.debuglog.DebugLogEntryType
import com.twobits.debuglog.DebugLogStore
import com.twobits.pricedrop.data.provider.AiFeature
import com.twobits.pricedrop.data.provider.PriceDropProvider
import com.twobits.pricedrop.data.provider.ProviderSettingsStore
import com.twobits.pricedrop.data.remote.dto.BarcodeResponseDto
import com.twobits.pricedrop.data.remote.dto.ChatResponseDto
import com.twobits.pricedrop.data.remote.dto.HistoryPointDto
import com.twobits.pricedrop.data.remote.dto.HistoryResponseDto
import com.twobits.pricedrop.data.remote.dto.OfferDto
import com.twobits.pricedrop.data.remote.dto.PriceResponseDto
import com.twobits.pricedrop.data.remote.dto.SearchResponseDto
import com.twobits.pricedrop.data.remote.dto.SearchResultDto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Calls PriceDrop data endpoints. In Pro mode all non-chat requests route through [PRO_BASE_URL]
 * using the RevenueCat app-user ID as the Bearer token (Worker holds all provider keys).
 * In BYOK mode every provider is called directly at its own base URL with the user's key —
 * the Worker is never involved. OpenAI (chat) follows the same rule: Pro → Worker proxy,
 * BYOK → api.openai.com directly.
 */
@Singleton
class PriceDropApiClient
    @Inject
    constructor(
        private val client: OkHttpClient,
        private val gson: Gson,
        private val subscriptionRepository: SubscriptionRepository,
        private val providerSettings: ProviderSettingsStore,
        private val debugLogStore: DebugLogStore,
    ) {
        private val jsonMedia = "application/json; charset=utf-8".toMediaType()

        // ---------------------------------------------------------------------------
        // Public API
        // ---------------------------------------------------------------------------

        suspend fun price(
            asin: String? = null,
            upc: String? = null,
        ): PriceResponseDto =
            when (providerSettings.getMode(PriceDropProvider.RAINFOREST)) {
                ExecutionMode.BYOK -> {
                    priceDirect(asin, upc, byokKey(PriceDropProvider.RAINFOREST))
                }

                ExecutionMode.PRO -> {
                    val body =
                        JsonObject().apply {
                            asin?.takeIf { it.isNotBlank() }?.let { addProperty("asin", it) }
                            upc?.takeIf { it.isNotBlank() }?.let { addProperty("upc", it) }
                        }
                    workerPost("/v1/pricedrop/price", body, PriceResponseDto::class.java, op = "price")
                }

                // Rainforest has no local capability and never offers it in the UI.
                ExecutionMode.OFF, ExecutionMode.LOCAL -> {
                    PriceResponseDto(found = false)
                }
            }

        suspend fun history(asin: String): HistoryResponseDto =
            when (providerSettings.getMode(PriceDropProvider.RAINFOREST)) {
                ExecutionMode.BYOK -> {
                    historyDirect(asin, byokKey(PriceDropProvider.RAINFOREST))
                }

                ExecutionMode.PRO -> {
                    val body = JsonObject().apply { addProperty("asin", asin) }
                    workerPost("/v1/pricedrop/history", body, HistoryResponseDto::class.java, op = "history")
                }

                // Rainforest has no local capability and never offers it in the UI.
                ExecutionMode.OFF, ExecutionMode.LOCAL -> {
                    HistoryResponseDto()
                }
            }

        suspend fun barcode(upc: String): BarcodeResponseDto =
            when (providerSettings.getMode(PriceDropProvider.RAINFOREST)) {
                ExecutionMode.BYOK -> {
                    barcodeDirect(upc, byokKey(PriceDropProvider.RAINFOREST))
                }

                ExecutionMode.PRO -> {
                    val body = JsonObject().apply { addProperty("upc", upc) }
                    workerPost("/v1/pricedrop/barcode", body, BarcodeResponseDto::class.java, op = "barcode")
                }

                // Rainforest has no local capability and never offers it in the UI.
                ExecutionMode.OFF, ExecutionMode.LOCAL -> {
                    BarcodeResponseDto(found = false)
                }
            }

        /**
         * Shopping-scoped chat. Both whether Ask runs at all AND whether it routes through the
         * Worker's OpenAI proxy (Pro) or calls api.openai.com directly (BYOK) come from
         * [AiFeature.ASK]'s own independently-stored Source — never from OpenAI's shared
         * provider mode, which extractProductFromPage() (Product search's URL-paste extraction)
         * also reads; branching on the shared mode here would let toggling Ask silently change
         * Search's routing too. The BYOK API key itself is still the one shared OpenAI
         * credential — only the on/off/Pro-vs-BYOK decision is Ask-specific.
         * [history] is the full conversation (all user + assistant turns) including the new user
         * message as the last entry; the system prompt is prepended here. Model is resolved from
         * the user's AI Config selection for [AiFeature.ASK].
         */
        suspend fun chat(
            systemPrompt: String,
            history: List<com.twobits.pricedrop.ui.ask.ChatMessage>,
            searchStores: (suspend (String) -> String)? = null,
        ): String {
            val askSource = providerSettings.getFeatureSource(AiFeature.ASK)
            if (askSource == ExecutionMode.OFF) {
                throw IOException("Ask assistant is turned off. Enable it with a BYOK key or Pro in Settings.")
            }
            // LOCAL routes through AskViewModel's own LocalAskSession before reaching here —
            // this function is the cloud (BYOK/Pro) path only.
            if (askSource == ExecutionMode.LOCAL) {
                throw IllegalStateException("chat() does not handle ExecutionMode.LOCAL — route through LocalAskSession instead.")
            }
            val isProMode = askSource == ExecutionMode.PRO
            val baseUrl =
                if (isProMode) {
                    PRO_BASE_URL
                } else {
                    PriceDropProvider.OPENAI.byokBaseUrl.trimEnd('/')
                }
            val authHeader =
                if (isProMode) {
                    "Bearer ${subscriptionRepository.getAppUserId()}"
                } else {
                    "Bearer ${byokKey(PriceDropProvider.OPENAI)}"
                }
            val selectedModel = providerSettings.getFeatureModel(AiFeature.ASK)
            val model = selectedModel.ifBlank { if (isProMode) PRO_CHAT_MODEL else BYOK_CHAT_MODEL }
            val webSearchEnabledForAsk = PriceDropProvider.WEB_SEARCH.key in providerSettings.getFeatureProviders(AiFeature.ASK)
            val groundingContext =
                if (isByok(PriceDropProvider.WEB_SEARCH) && webSearchEnabledForAsk) {
                    val userQuery = history.lastOrNull { it.role == "user" }?.content.orEmpty()
                    if (userQuery.isNotBlank()) {
                        runCatching {
                            val results =
                                searchDirectJina(
                                    userQuery.take(200),
                                    3,
                                    providerSettings.getKey(PriceDropProvider.WEB_SEARCH),
                                )
                            if (results.results.isEmpty()) {
                                ""
                            } else {
                                "\n\nLive web context:\n" +
                                    results.results
                                        .mapIndexed { i, r -> "${i + 1}. ${r.title} — ${r.url}" }
                                        .joinToString("\n")
                            }
                        }.getOrDefault("")
                    } else {
                        ""
                    }
                } else {
                    ""
                }
            val messages =
                JsonArray().apply {
                    add(
                        JsonObject().apply {
                            addProperty("role", "system")
                            addProperty("content", systemPrompt + groundingContext)
                        },
                    )
                    history.forEach { msg ->
                        add(
                            JsonObject().apply {
                                addProperty("role", msg.role)
                                addProperty("content", msg.content)
                            },
                        )
                    }
                }
            // gpt-5 and gpt-6 models take OpenAI's Responses API, not chat completions: sent to the
            // older endpoint, Ask failed with HTTP 400 on "hello" (Rich, Dec 30).
            if (!isProMode && usesResponsesApi(model)) {
                return chatResponses(baseUrl, authHeader, model, systemPrompt + groundingContext, history, searchStores)
            }
            // With your own key, the model can search the stores through PriceDrop's own search
            // (Rich, Dec 29: Ask said it couldn't look for prices). Pro's gateway takes no tools.
            val tools = if (!isProMode && searchStores != null) storeSearchTools() else null
            if (tools != null) {
                val system = messages[0].asJsonObject
                system.addProperty("content", system.get("content").asString + STORE_SEARCH_PROMPT)
            }
            repeat(MAX_TOOL_ROUNDS + 1) { round ->
                val body =
                    JsonObject().apply {
                        addProperty("model", model)
                        add("messages", messages)
                        if (tools != null && round < MAX_TOOL_ROUNDS) add("tools", tools)
                    }
                val reply =
                    post(
                        "$baseUrl/v1/chat/completions",
                        body,
                        JsonObject::class.java,
                        authHeader,
                        op = "chat",
                        logType = DebugLogEntryType.AI_CALL,
                    )
                val message =
                    reply
                        .getAsJsonArray("choices")
                        ?.firstOrNull()
                        ?.asJsonObject
                        ?.getAsJsonObject("message") ?: return ""
                val calls = message.getAsJsonArray("tool_calls")
                if (calls == null || calls.size() == 0 || searchStores == null) {
                    return message
                        .get("content")
                        ?.takeIf { it.isJsonPrimitive }
                        ?.asString
                        .orEmpty()
                }
                messages.add(message)
                calls.forEach { call ->
                    val obj = call.asJsonObject
                    val query = storeSearchQuery(obj.getAsJsonObject("function")?.get("arguments")?.asString)
                    val result = if (query.isBlank()) "Give a query to search for." else runCatching { searchStores(query) }.getOrElse { "Store search failed: ${it.message}" }
                    messages.add(
                        JsonObject().apply {
                            addProperty("role", "tool")
                            addProperty("tool_call_id", obj.get("id")?.asString.orEmpty())
                            addProperty("content", result)
                        },
                    )
                }
            }
            return ""
        }

        /**
         * Ask on the Responses API: the conversation as input items, the store search as a
         * function tool, and each turn's output items (reasoning included) replayed with the
         * tool's results, as the API asks of reasoning models that call functions.
         */
        private suspend fun chatResponses(
            baseUrl: String,
            authHeader: String,
            model: String,
            instructions: String,
            history: List<com.twobits.pricedrop.ui.ask.ChatMessage>,
            searchStores: (suspend (String) -> String)?,
        ): String {
            val input =
                JsonArray().apply {
                    history.forEach { msg ->
                        add(
                            JsonObject().apply {
                                addProperty("role", msg.role)
                                addProperty("content", msg.content)
                            },
                        )
                    }
                }
            val system = instructions + if (searchStores != null) STORE_SEARCH_PROMPT else ""
            repeat(MAX_TOOL_ROUNDS + 1) { round ->
                val withTools = searchStores != null && round < MAX_TOOL_ROUNDS
                val reply =
                    post(
                        "$baseUrl/v1/responses",
                        responsesBody(model, system, input, if (withTools) responsesStoreSearchTools() else null),
                        JsonObject::class.java,
                        authHeader,
                        op = "chat",
                        logType = DebugLogEntryType.AI_CALL,
                    )
                val calls = responsesCalls(reply)
                if (calls.isEmpty() || searchStores == null) return responsesText(reply)
                reply.getAsJsonArray("output")?.forEach { input.add(it) }
                calls.forEach { (callId, arguments) ->
                    val query = storeSearchQuery(arguments)
                    val result = if (query.isBlank()) "Give a query to search for." else runCatching { searchStores(query) }.getOrElse { "Store search failed: ${it.message}" }
                    input.add(
                        JsonObject().apply {
                            addProperty("type", "function_call_output")
                            addProperty("call_id", callId)
                            addProperty("output", result)
                        },
                    )
                }
            }
            return ""
        }

        /** Ask's store search as a Responses API function tool. */
        private fun responsesStoreSearchTools(): JsonArray =
            JsonArray().apply {
                storeSearchTools().forEach { tool ->
                    val function = tool.asJsonObject.getAsJsonObject("function")
                    add(
                        JsonObject().apply {
                            addProperty("type", "function")
                            addProperty("name", function.get("name").asString)
                            addProperty("description", function.get("description").asString)
                            add("parameters", function.get("parameters"))
                            addProperty("strict", false)
                        },
                    )
                }
            }

        /** The one tool Ask's model gets: PriceDrop's store search. */
        private fun storeSearchTools(): JsonArray =
            JsonArray().apply {
                add(
                    JsonObject().apply {
                        addProperty("type", "function")
                        add(
                            "function",
                            JsonObject().apply {
                                addProperty("name", "search_stores")
                                addProperty("description", "Search the stores PriceDrop knows for a product's current prices and store links.")
                                add(
                                    "parameters",
                                    JsonObject().apply {
                                        addProperty("type", "object")
                                        add(
                                            "properties",
                                            JsonObject().apply {
                                                add(
                                                    "query",
                                                    JsonObject().apply {
                                                        addProperty("type", "string")
                                                        addProperty("description", "The product to search for, e.g. a brand and model name")
                                                    },
                                                )
                                            },
                                        )
                                        add("required", JsonArray().apply { add("query") })
                                    },
                                )
                            },
                        )
                    },
                )
            }

        // ---------------------------------------------------------------------------
        // BYOK — direct provider calls
        // ---------------------------------------------------------------------------

        private suspend fun priceDirect(
            asin: String?,
            upc: String?,
            apiKey: String,
        ): PriceResponseDto =
            withContext(Dispatchers.IO) {
                val startedAtMs = System.currentTimeMillis()
                val urlBuilder =
                    "https://api.rainforestapi.com/request"
                        .toHttpUrl()
                        .newBuilder()
                        .addQueryParameter("api_key", apiKey)
                if (asin != null) {
                    urlBuilder.addQueryParameter("type", "product")
                    urlBuilder.addQueryParameter("asin", asin)
                } else {
                    urlBuilder.addQueryParameter("type", "search")
                    urlBuilder.addQueryParameter("keywords", upc!!)
                }
                val request =
                    Request
                        .Builder()
                        .url(urlBuilder.build())
                        .get()
                        .build()
                runCatching {
                    client.newCall(request).execute().use { response ->
                        val text = response.body?.string().orEmpty()
                        if (!response.isSuccessful) throw IOException(friendlyError(response.code, text))
                        val data = gson.fromJson(text, JsonObject::class.java)
                        val product =
                            data["product"]?.asJsonObject
                                ?: data["search_results"]
                                    ?.asJsonArray
                                    ?.firstOrNull()
                                    ?.asJsonObject
                                    ?.get("product")
                                    ?.asJsonObject
                                ?: return@use PriceResponseDto(found = false)

                        val listings = product["sellers_results"]?.asJsonObject?.get("listings")?.asJsonArray ?: JsonArray()
                        val offers =
                            listings
                                .mapNotNull { listing ->
                                    val l = listing.asJsonObject
                                    val price = l["price"]?.asJsonObject?.get("value")?.let { runCatching { it.asDouble }.getOrNull() } ?: return@mapNotNull null
                                    OfferDto(
                                        seller = l["seller"]?.asJsonObject?.get("name")?.asString ?: "",
                                        price = price,
                                        shipping = l["shipping_charge"]?.asJsonObject?.get("value")?.let { runCatching { it.asDouble }.getOrNull() } ?: 0.0,
                                        availability = l["availability"]?.asJsonObject?.get("type")?.asString ?: "unknown",
                                        url = l["link"]?.asString ?: product["link"]?.asString ?: "",
                                    )
                                }.take(10)

                        PriceResponseDto(
                            found = true,
                            title = product["title"]?.asString,
                            asin = product["asin"]?.asString,
                            price =
                                product["buybox_winner"]
                                    ?.asJsonObject
                                    ?.get("price")
                                    ?.asJsonObject
                                    ?.get("value")
                                    ?.let { runCatching { it.asDouble }.getOrNull() },
                            currency =
                                product["buybox_winner"]
                                    ?.asJsonObject
                                    ?.get("price")
                                    ?.asJsonObject
                                    ?.get("currency")
                                    ?.asString ?: "USD",
                            availability =
                                product["buybox_winner"]
                                    ?.asJsonObject
                                    ?.get("availability")
                                    ?.asJsonObject
                                    ?.get("type")
                                    ?.asString ?: "unknown",
                            url = product["link"]?.asString,
                            offers = offers,
                        )
                    }
                }.onSuccess {
                    debugLogStore.record(
                        DebugLogEntry(
                            timestampMs = System.currentTimeMillis(),
                            type = DebugLogEntryType.SERVICE_CALL,
                            op = "price",
                            endpoint = "rainforest",
                            success = true,
                            responseSnippet = if (it.found) "found" else "not found",
                            durationMs = System.currentTimeMillis() - startedAtMs,
                        ),
                    )
                }.onFailure { e ->
                    debugLogStore.record(
                        DebugLogEntry(
                            timestampMs = System.currentTimeMillis(),
                            type = DebugLogEntryType.SERVICE_CALL,
                            op = "price",
                            endpoint = "rainforest",
                            success = false,
                            responseSnippet = "${e.javaClass.simpleName}: ${e.message}",
                            durationMs = System.currentTimeMillis() - startedAtMs,
                            stackTrace = e.stackTraceToString(),
                        ),
                    )
                }.getOrThrow()
            }

        // Mirrors the worker's pdHistory: Rainforest already provides Amazon price history
        // alongside product data, eliminating the need for a separate Keepa subscription.
        private suspend fun historyDirect(
            asin: String,
            apiKey: String,
        ): HistoryResponseDto =
            withContext(Dispatchers.IO) {
                val startedAtMs = System.currentTimeMillis()
                val url =
                    "https://api.rainforestapi.com/request"
                        .toHttpUrl()
                        .newBuilder()
                        .addQueryParameter("api_key", apiKey)
                        .addQueryParameter("type", "product")
                        .addQueryParameter("asin", asin)
                        .addQueryParameter("include_fields", "product.price_history")
                        .build()
                val request =
                    Request
                        .Builder()
                        .url(url)
                        .get()
                        .build()
                runCatching {
                    client.newCall(request).execute().use { response ->
                        val text = response.body?.string().orEmpty()
                        if (!response.isSuccessful) throw IOException(friendlyError(response.code, text))
                        val data = gson.fromJson(text, JsonObject::class.java)
                        val product = data["product"]?.asJsonObject ?: return@use HistoryResponseDto()

                        val rawHistory = product["price_history"]?.asJsonArray ?: JsonArray()
                        val history =
                            rawHistory.mapNotNull { entry ->
                                val e = entry.asJsonObject
                                val price = e["price"]?.let { runCatching { it.asDouble }.getOrNull() } ?: return@mapNotNull null
                                val ts = e["date"]?.asString?.let { parseRainforestDate(it) } ?: return@mapNotNull null
                                HistoryPointDto(ts = ts, price = price)
                            }
                        val lowestPrice = history.minOfOrNull { it.price }
                        HistoryResponseDto(history = history, lowestPrice = lowestPrice)
                    }
                }.onSuccess {
                    debugLogStore.record(
                        DebugLogEntry(
                            timestampMs = System.currentTimeMillis(),
                            type = DebugLogEntryType.SERVICE_CALL,
                            op = "history",
                            endpoint = "rainforest",
                            success = true,
                            responseSnippet = "${it.history.size} points",
                            durationMs = System.currentTimeMillis() - startedAtMs,
                        ),
                    )
                }.onFailure { e ->
                    debugLogStore.record(
                        DebugLogEntry(
                            timestampMs = System.currentTimeMillis(),
                            type = DebugLogEntryType.SERVICE_CALL,
                            op = "history",
                            endpoint = "rainforest",
                            success = false,
                            responseSnippet = "${e.javaClass.simpleName}: ${e.message}",
                            durationMs = System.currentTimeMillis() - startedAtMs,
                            stackTrace = e.stackTraceToString(),
                        ),
                    )
                }.getOrThrow()
            }

        // Rainforest's price_history dates have been observed as ISO-8601 ("2024-01-15" or
        // full instants); try both and skip entries that don't parse rather than guessing.
        private fun parseRainforestDate(raw: String): Long? =
            runCatching {
                java.time.Instant
                    .parse(raw)
                    .toEpochMilli()
            }.recoverCatching {
                java.time.LocalDate
                    .parse(raw)
                    .atStartOfDay(java.time.ZoneOffset.UTC)
                    .toInstant()
                    .toEpochMilli()
            }.getOrNull()

        private suspend fun barcodeDirect(
            upc: String,
            apiKey: String,
        ): BarcodeResponseDto =
            withContext(Dispatchers.IO) {
                val startedAtMs = System.currentTimeMillis()
                val url =
                    "https://api.rainforestapi.com/request"
                        .toHttpUrl()
                        .newBuilder()
                        .addQueryParameter("api_key", apiKey)
                        .addQueryParameter("type", "search")
                        .addQueryParameter("keywords", upc)
                        .addQueryParameter("page", "1")
                        .build()
                val request =
                    Request
                        .Builder()
                        .url(url)
                        .get()
                        .build()
                runCatching {
                    client.newCall(request).execute().use { response ->
                        val text = response.body?.string().orEmpty()
                        if (!response.isSuccessful) throw IOException(friendlyError(response.code, text))
                        val data = gson.fromJson(text, JsonObject::class.java)
                        val product =
                            data["search_results"]
                                ?.asJsonArray
                                ?.firstOrNull()
                                ?.asJsonObject
                                ?.get("product")
                                ?.asJsonObject
                                ?: return@use BarcodeResponseDto(found = false)
                        BarcodeResponseDto(
                            found = true,
                            title = product["title"]?.asString,
                            asin = product["asin"]?.asString,
                            imageUrl = product["image"]?.asString,
                            price = product["price"]?.asJsonObject?.get("value")?.let { runCatching { it.asDouble }.getOrNull() },
                            url = product["link"]?.asString,
                        )
                    }
                }.onSuccess {
                    debugLogStore.record(
                        DebugLogEntry(
                            timestampMs = System.currentTimeMillis(),
                            type = DebugLogEntryType.SERVICE_CALL,
                            op = "barcode",
                            endpoint = "rainforest",
                            success = true,
                            responseSnippet = if (it.found) "found" else "not found",
                            durationMs = System.currentTimeMillis() - startedAtMs,
                        ),
                    )
                }.onFailure { e ->
                    debugLogStore.record(
                        DebugLogEntry(
                            timestampMs = System.currentTimeMillis(),
                            type = DebugLogEntryType.SERVICE_CALL,
                            op = "barcode",
                            endpoint = "rainforest",
                            success = false,
                            responseSnippet = "${e.javaClass.simpleName}: ${e.message}",
                            durationMs = System.currentTimeMillis() - startedAtMs,
                            stackTrace = e.stackTraceToString(),
                        ),
                    )
                }.getOrThrow()
            }

        // ---------------------------------------------------------------------------
        // Jina AI — web search + page reading (WEB_SEARCH BYOK)
        // ---------------------------------------------------------------------------

        private suspend fun searchDirectJina(
            query: String,
            maxResults: Int,
            apiKey: String,
        ): SearchResponseDto =
            withContext(Dispatchers.IO) {
                val startedAtMs = System.currentTimeMillis()
                val url =
                    "https://s.jina.ai/"
                        .toHttpUrl()
                        .newBuilder()
                        .addQueryParameter("q", query)
                        .build()
                val request =
                    Request
                        .Builder()
                        .url(url)
                        .addHeader("Authorization", "Bearer $apiKey")
                        .addHeader("Accept", "application/json")
                        .addHeader("X-Return-Format", "json")
                        .get()
                        .build()
                runCatching {
                    client.newCall(request).execute().use { response ->
                        val text = response.body?.string().orEmpty()
                        if (!response.isSuccessful) throw IOException(friendlyError(response.code, text))
                        val data = gson.fromJson(text, JsonObject::class.java)
                        val results =
                            (data.getAsJsonArray("data") ?: JsonArray())
                                .take(maxResults)
                                .map { item ->
                                    val r = item.asJsonObject
                                    val itemUrl = r["url"]?.asString
                                    SearchResultDto(
                                        title = r["title"]?.asString,
                                        price = null,
                                        source = runCatching { itemUrl?.toHttpUrl()?.host }.getOrNull(),
                                        url = itemUrl,
                                    )
                                }
                        SearchResponseDto(results)
                    }
                }.onSuccess {
                    debugLogStore.record(
                        DebugLogEntry(
                            timestampMs = System.currentTimeMillis(),
                            type = DebugLogEntryType.SERVICE_CALL,
                            op = "web-search",
                            endpoint = "jina",
                            requestSummary = query,
                            success = true,
                            responseSnippet = "${it.results.size} results",
                            durationMs = System.currentTimeMillis() - startedAtMs,
                        ),
                    )
                }.onFailure { e ->
                    debugLogStore.record(
                        DebugLogEntry(
                            timestampMs = System.currentTimeMillis(),
                            type = DebugLogEntryType.SERVICE_CALL,
                            op = "web-search",
                            endpoint = "jina",
                            requestSummary = query,
                            success = false,
                            responseSnippet = "${e.javaClass.simpleName}: ${e.message}",
                            durationMs = System.currentTimeMillis() - startedAtMs,
                            stackTrace = e.stackTraceToString(),
                        ),
                    )
                }.getOrThrow()
            }

        /**
         * Reads a product page via the active reader provider ([ProviderSettingsStore.getPageReaderProvider]).
         *
         * Firecrawl and Jina are gated differently: Firecrawl is never added to any [AiFeature],
         * so it has no feature-picker UI that ever sets its [ExecutionMode] to BYOK — a saved key is
         * its only on/off signal (it has no Worker/Pro route to gate against anyway). Jina keeps the
         * existing [PriceDropProvider.WEB_SEARCH] BYOK-mode gate, so Pro-mode users still get "" here
         * (the Worker handles page reading server-side for them) exactly as before.
         */
        suspend fun readPage(url: String): String =
            when (providerSettings.getPageReaderProvider()) {
                PriceDropProvider.FIRECRAWL -> {
                    val key = providerSettings.getKey(PriceDropProvider.FIRECRAWL)
                    if (key.isBlank()) "" else readPageFirecrawl(url, key)
                }

                else -> {
                    if (!isByok(PriceDropProvider.WEB_SEARCH)) {
                        ""
                    } else {
                        readPageDirect(url, providerSettings.getKey(PriceDropProvider.WEB_SEARCH))
                    }
                }
            }

        private suspend fun readPageDirect(
            url: String,
            apiKey: String,
        ): String =
            withContext(Dispatchers.IO) {
                val startedAtMs = System.currentTimeMillis()
                runCatching {
                    val encodedUrl = java.net.URLEncoder.encode(url, "UTF-8")
                    val request =
                        Request
                            .Builder()
                            .url("https://r.jina.ai/$encodedUrl")
                            .addHeader("Authorization", "Bearer $apiKey")
                            .get()
                            .build()
                    client.newCall(request).execute().use { response ->
                        if (!response.isSuccessful) return@use ""
                        response.body?.string().orEmpty()
                    }
                }.onSuccess {
                    debugLogStore.record(
                        DebugLogEntry(
                            timestampMs = System.currentTimeMillis(),
                            type = DebugLogEntryType.SERVICE_CALL,
                            op = "jina-read",
                            endpoint = "jina-reader",
                            requestSummary = url,
                            success = it.isNotEmpty(),
                            responseSnippet = "${it.length} chars",
                            durationMs = System.currentTimeMillis() - startedAtMs,
                        ),
                    )
                }.onFailure { e ->
                    debugLogStore.record(
                        DebugLogEntry(
                            timestampMs = System.currentTimeMillis(),
                            type = DebugLogEntryType.SERVICE_CALL,
                            op = "jina-read",
                            endpoint = "jina-reader",
                            requestSummary = url,
                            success = false,
                            responseSnippet = "${e.javaClass.simpleName}: ${e.message}",
                            durationMs = System.currentTimeMillis() - startedAtMs,
                            stackTrace = e.stackTraceToString(),
                        ),
                    )
                }.getOrDefault("")
            }

        private suspend fun readPageFirecrawl(
            url: String,
            apiKey: String,
        ): String =
            withContext(Dispatchers.IO) {
                val startedAtMs = System.currentTimeMillis()
                runCatching {
                    val body =
                        JsonObject()
                            .apply {
                                addProperty("url", url)
                                add("formats", JsonArray().apply { add("markdown") })
                                // Live-tested against a real eBay item page: without a US
                                // location, eBay served a GDPR cookie-consent shell (~380 chars,
                                // no listing content) instead of the actual page. Applied to
                                // every read, not just eBay — both apps are US-market shopping
                                // tools, so a US location is a safe default throughout.
                                add("location", JsonObject().apply { addProperty("country", "US") })
                            }.toString()
                            .toRequestBody(jsonMedia)
                    val request =
                        Request
                            .Builder()
                            .url("https://api.firecrawl.dev/v2/scrape")
                            .addHeader("Authorization", "Bearer $apiKey")
                            .addHeader("Content-Type", "application/json")
                            .post(body)
                            .build()
                    client.newCall(request).execute().use { response ->
                        if (!response.isSuccessful) return@use ""
                        parseFirecrawlMarkdown(response.body?.string().orEmpty())
                    }
                }.onSuccess {
                    debugLogStore.record(
                        DebugLogEntry(
                            timestampMs = System.currentTimeMillis(),
                            type = DebugLogEntryType.SERVICE_CALL,
                            op = "firecrawl-read",
                            endpoint = "firecrawl-reader",
                            requestSummary = url,
                            success = it.isNotEmpty(),
                            responseSnippet = "${it.length} chars",
                            durationMs = System.currentTimeMillis() - startedAtMs,
                        ),
                    )
                }.onFailure { e ->
                    debugLogStore.record(
                        DebugLogEntry(
                            timestampMs = System.currentTimeMillis(),
                            type = DebugLogEntryType.SERVICE_CALL,
                            op = "firecrawl-read",
                            endpoint = "firecrawl-reader",
                            requestSummary = url,
                            success = false,
                            responseSnippet = "${e.javaClass.simpleName}: ${e.message}",
                            durationMs = System.currentTimeMillis() - startedAtMs,
                            stackTrace = e.stackTraceToString(),
                        ),
                    )
                }.getOrDefault("")
            }

        /**
         * `{"success": true, "data": {"markdown": "...", "metadata": {...}}}` — confirmed against
         * both official SDKs' own response parsing (js-sdk's `res.data.data`, python-sdk's
         * `body["data"]`) and Firecrawl's docs. The top-level fallback guards only a future API
         * change, not present ambiguity.
         */
        private fun parseFirecrawlMarkdown(json: String): String =
            runCatching {
                val root = gson.fromJson(json, JsonObject::class.java)
                (root.getAsJsonObject("data")?.get("markdown") ?: root.get("markdown"))?.asString.orEmpty()
            }.getOrDefault("")

        /**
         * Uses OpenAI to extract product title and price from Jina-read page content.
         * Falls back to ([URL_FALLBACK_TITLE], null) on any parsing or network error.
         */
        suspend fun extractProductFromPage(
            pageContent: String,
            @Suppress("UNUSED_PARAMETER") url: String,
        ): Pair<String, Double?> {
            if (pageContent.isBlank()) return URL_FALLBACK_TITLE to null
            val isProMode = !isByok(PriceDropProvider.OPENAI)
            val baseUrl =
                if (isProMode) PRO_BASE_URL else PriceDropProvider.OPENAI.byokBaseUrl.trimEnd('/')
            val authHeader =
                if (isProMode) {
                    "Bearer ${subscriptionRepository.getAppUserId()}"
                } else {
                    "Bearer ${byokKey(PriceDropProvider.OPENAI)}"
                }
            val selectedModel = providerSettings.getFeatureModel(AiFeature.SEARCH)
            val model = selectedModel.ifBlank { if (isProMode) PRO_CHAT_MODEL else BYOK_CHAT_MODEL }
            if (!isProMode && usesResponsesApi(model)) {
                return runCatching {
                    val input =
                        JsonArray().apply {
                            add(
                                JsonObject().apply {
                                    addProperty("role", "user")
                                    addProperty("content", pageContent.take(3_000))
                                },
                            )
                        }
                    val reply = post("$baseUrl/v1/responses", responsesBody(model, EXTRACT_PRODUCT_PROMPT, input, null), JsonObject::class.java, authHeader, op = "extract-product", logType = DebugLogEntryType.AI_CALL)
                    productFromJson(responsesText(reply))
                }.getOrDefault(URL_FALLBACK_TITLE to null)
            }
            return runCatching {
                val body =
                    JsonObject().apply {
                        addProperty("model", model)
                        add(
                            "messages",
                            JsonArray().apply {
                                add(
                                    JsonObject().apply {
                                        addProperty("role", "system")
                                        addProperty(
                                            "content",
                                            "Extract the product name and current price from this page content. " +
                                                "Respond with ONLY valid JSON: " +
                                                "{\"title\":\"...\",\"price\":number_or_null}",
                                        )
                                    },
                                )
                                add(
                                    JsonObject().apply {
                                        addProperty("role", "user")
                                        addProperty("content", pageContent.take(3_000))
                                    },
                                )
                            },
                        )
                    }
                val dto =
                    post(
                        "$baseUrl/v1/chat/completions",
                        body,
                        ChatResponseDto::class.java,
                        authHeader,
                        op = "extract-product",
                        logType = DebugLogEntryType.AI_CALL,
                    )
                productFromJson(
                    dto.choices
                        .firstOrNull()
                        ?.message
                        ?.content
                        .orEmpty(),
                )
            }.getOrDefault(URL_FALLBACK_TITLE to null)
        }

        private fun productFromJson(text: String): Pair<String, Double?> {
            val json =
                gson.fromJson(
                    text
                        .trim()
                        .removePrefix("```json")
                        .removePrefix("```")
                        .removeSuffix("```"),
                    JsonObject::class.java,
                )
            val title = json["title"]?.asString?.takeIf { it.isNotBlank() } ?: URL_FALLBACK_TITLE
            val price = json["price"]?.let { runCatching { it.asDouble }.getOrNull() }
            return title to price
        }

        // ---------------------------------------------------------------------------
        // Helpers
        // ---------------------------------------------------------------------------

        private suspend fun isByok(provider: PriceDropProvider): Boolean = providerSettings.getMode(provider) == ExecutionMode.BYOK

        /**
         * The stored key for [provider], required to be non-blank. Call only after [isByok] is
         * true for the same provider — a user can flip a provider's mode to BYOK without saving a
         * key yet, and without this guard that reaches the upstream provider with an empty key,
         * surfacing as a confusing raw HTTP error instead of a clear "add your key" message.
         */
        private suspend fun byokKey(provider: PriceDropProvider): String {
            val key = providerSettings.getKey(provider)
            if (key.isBlank()) {
                throw IOException("Add your ${provider.displayName} key in Settings, or switch it back to Pro.")
            }
            return key
        }

        /** Pro-mode Worker call. Auth is always the RevenueCat App User ID. */
        private suspend fun <T> workerPost(
            path: String,
            body: JsonObject,
            type: Class<T>,
            op: String? = null,
        ): T = post("$PRO_BASE_URL$path", body, type, "Bearer ${subscriptionRepository.getAppUserId()}", op = op)

        private suspend fun <T> post(
            url: String,
            body: JsonObject,
            type: Class<T>,
            authHeader: String,
            op: String? = null,
            logType: DebugLogEntryType = DebugLogEntryType.SERVICE_CALL,
        ): T =
            withContext(Dispatchers.IO) {
                val startedAtMs = System.currentTimeMillis()
                val builder =
                    Request
                        .Builder()
                        .url(url)
                        .addHeader("Authorization", authHeader)
                        .addHeader("X-TwoBits-App", "pricedrop")
                        .addHeader("Content-Type", "application/json")
                        .post(gson.toJson(body).toRequestBody(jsonMedia))
                if (op != null) builder.addHeader("X-TwoBits-Op", op)
                val request = builder.build()
                runCatching {
                    client.newCall(request).execute().use { response ->
                        val text = response.body?.string().orEmpty()
                        if (!response.isSuccessful) {
                            throw IOException(friendlyError(response.code, text))
                        }
                        gson.fromJson(text, type)
                    }
                }.onSuccess {
                    debugLogStore.record(
                        DebugLogEntry(
                            timestampMs = System.currentTimeMillis(),
                            type = logType,
                            op = op ?: "post",
                            endpoint = url,
                            success = true,
                            durationMs = System.currentTimeMillis() - startedAtMs,
                        ),
                    )
                }.onFailure { e ->
                    debugLogStore.record(
                        DebugLogEntry(
                            timestampMs = System.currentTimeMillis(),
                            type = logType,
                            op = op ?: "post",
                            endpoint = url,
                            success = false,
                            responseSnippet = "${e.javaClass.simpleName}: ${e.message}",
                            durationMs = System.currentTimeMillis() - startedAtMs,
                            stackTrace = e.stackTraceToString(),
                        ),
                    )
                }.getOrThrow()
            }

        private fun friendlyError(
            code: Int,
            body: String,
        ): String =
            when (code) {
                401 -> {
                    "Sign-in required to use PriceDrop connectors."
                }

                403 -> {
                    "PriceDrop Pro subscription required."
                }

                429 -> {
                    "Monthly usage limit reached. Try again next month or add your own keys."
                }

                in 500..599 -> {
                    "The price service is temporarily unavailable. Try again shortly."
                }

                else -> {
                    errorMessage(body)?.let { "Request failed ($code): $it" } ?: "Request failed ($code)."
                }
            }

        companion object {
            const val PRO_BASE_URL = "https://api.twobits.app"

            /** Title returned by [extractProductFromPage] when the page couldn't be read. */
            const val URL_FALLBACK_TITLE = "Product from URL"
            private const val PRO_CHAT_MODEL = "gpt-6-luna"
            private const val BYOK_CHAT_MODEL = "gpt-6-luna"
            private const val MAX_TOOL_ROUNDS = 2
            private const val EXTRACT_PRODUCT_PROMPT =
                "Extract the product name and current price from this page content. " +
                    "Respond with ONLY valid JSON: {\"title\":\"...\",\"price\":number_or_null}"
            private const val STORE_SEARCH_PROMPT =
                "\n\nYou can search the stores with the search_stores tool. When the user asks where to buy " +
                    "something, for prices or for links, search for the product (use the product named earlier " +
                    "in the chat when the latest message doesn't name one) and answer from the results: name " +
                    "the store, the price and the link for the best few. Say the results are from just now. " +
                    "If the search finds nothing or fails, say so plainly."
        }
    }

/** True for models OpenAI serves on the Responses API only: gpt-5 and gpt-6, as Shelf Snap sends them. */
internal fun usesResponsesApi(model: String): Boolean = model.startsWith("gpt-5") || model.startsWith("gpt-6")

/** A Responses API request: stateless, reasoning replayed, low effort, room for a short answer. */
internal fun responsesBody(
    model: String,
    instructions: String,
    input: JsonArray,
    tools: JsonArray?,
): JsonObject =
    JsonObject().apply {
        addProperty("model", model)
        addProperty("instructions", instructions)
        add("input", input.deepCopy())
        if (tools != null) {
            add("tools", tools)
            addProperty("tool_choice", "auto")
        }
        addProperty("store", false)
        add("include", JsonArray().apply { add("reasoning.encrypted_content") })
        add("reasoning", JsonObject().apply { addProperty("effort", "low") })
        addProperty("max_output_tokens", 2_000)
    }

/** The text of a Responses API reply: every output_text part of its message items. */
internal fun responsesText(root: JsonObject): String =
    root
        .getAsJsonArray("output")
        ?.filter { it.isJsonObject && it.asJsonObject.get("type")?.asString == "message" }
        ?.flatMap {
            it.asJsonObject
                .getAsJsonArray("content")
                ?.toList()
                .orEmpty()
        }?.filter { it.isJsonObject && it.asJsonObject.get("type")?.asString == "output_text" }
        ?.joinToString("") {
            it.asJsonObject
                .get("text")
                ?.asString
                .orEmpty()
        }.orEmpty()

/** Each function call of a Responses API reply: its call id and its arguments' JSON text. */
internal fun responsesCalls(root: JsonObject): List<Pair<String, String>> =
    root
        .getAsJsonArray("output")
        ?.filter { it.isJsonObject && it.asJsonObject.get("type")?.asString == "function_call" }
        ?.map {
            it.asJsonObject
                .get("call_id")
                ?.asString
                .orEmpty() to (it.asJsonObject.get("arguments")?.asString ?: "{}")
        }.orEmpty()

/**
 * The error a service gave in its body: OpenAI's `{"error":{"message":…}}`, or a plain
 * `{"error":"…"}`. It was dropped before, so Ask showed only "Request failed (400)".
 */
internal fun errorMessage(body: String): String? =
    runCatching {
        val error =
            com.google.gson.JsonParser
                .parseString(body)
                .asJsonObject
                .get("error")
        when {
            error == null || error.isJsonNull -> null
            error.isJsonPrimitive -> error.asString
            error.isJsonObject ->
                error.asJsonObject
                    .get("message")
                    ?.takeIf { it.isJsonPrimitive }
                    ?.asString
            else -> null
        }?.trim()?.take(MAX_ERROR_CHARS)?.ifBlank { null }
    }.getOrNull()

private const val MAX_ERROR_CHARS = 200

/** The query from a search_stores call's arguments, e.g. `{"query":"AirPods Pro 3"}`; blank when absent. */
internal fun storeSearchQuery(arguments: String?): String =
    runCatching {
        com.google.gson.JsonParser
            .parseString(arguments.orEmpty())
            .asJsonObject
            .get("query")
            ?.asString
            ?.trim()
    }.getOrNull().orEmpty()
