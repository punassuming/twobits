package com.shelfsnap.app.data.chat

import android.content.Context
import com.google.gson.JsonObject
import com.shelfsnap.app.data.model.Item
import com.shelfsnap.app.data.pro.executionModeFromSourceKey
import com.shelfsnap.app.data.remote.agent.ProRunGrant
import com.shelfsnap.app.data.remote.agent.modelPriceFor
import com.shelfsnap.app.data.remote.agent.parseProRunGrant
import com.shelfsnap.app.data.repository.ItemRepository
import com.shelfsnap.app.util.ApiKeyValidator
import com.twobits.agent.AgentEvent
import com.twobits.agent.ChatTurn
import com.twobits.agent.ModelAdapter
import com.twobits.agent.OpenAiResponsesAdapter
import com.twobits.agent.OpenAiResponsesConfig
import com.twobits.agent.StopReason
import com.twobits.agent.TextCompletion
import com.twobits.agent.TextToolAdapter
import com.twobits.billing.SubscriptionRepository
import com.twobits.billing.SubscriptionTier
import com.twobits.core.pro.ExecutionMode
import com.twobits.debuglog.DebugLogEntry
import com.twobits.debuglog.DebugLogEntryType
import com.twobits.debuglog.DebugLogStore
import com.twobits.localai.withLocalLlmEngine
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/** Where a chat message's model calls go. */
sealed class ItemChatRoute {
    data class OwnKey(
        val apiKey: String,
    ) : ItemChatRoute()

    data class Pro(
        val appUserId: String,
    ) : ItemChatRoute()

    /** The downloaded model on the phone, through the shared agent loop's plain-text tool calls. */
    data class OnDevice(
        val modelFile: File,
    ) : ItemChatRoute()

    data class Unavailable(
        val reason: String,
    ) : ItemChatRoute()
}

/**
 * Runs the item chat: picks the route (Pro when Market research runs on Pro, otherwise the
 * person's own OpenAI key), runs [ItemChatAgent] and logs each call to Debug info. Saving the
 * item and the chat is the caller's job.
 */
@Singleton
class ItemChatService
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val repository: ItemRepository,
        private val subscriptionRepository: SubscriptionRepository,
        private val debugLogStore: DebugLogStore,
    ) {
        private val client =
            OkHttpClient
                .Builder()
                .connectTimeout(30, TimeUnit.SECONDS)
                .readTimeout(MODEL_TIMEOUT_S, TimeUnit.SECONDS)
                .build()
        private val agent = ItemChatAgent()

        suspend fun route(): ItemChatRoute {
            val mode = executionModeFromSourceKey(repository.observeTextSource().first())
            if (mode == ExecutionMode.PRO) {
                subscriptionRepository.ensureFresh()
                if (subscriptionRepository.subscriptionTier.value is SubscriptionTier.Pro) {
                    return ItemChatRoute.Pro(subscriptionRepository.getAppUserId())
                }
            }
            if (mode == ExecutionMode.LOCAL) {
                repository.localTextModelFile()?.let { return ItemChatRoute.OnDevice(it) }
            }
            val key = repository.getApiKey()
            return if (ApiKeyValidator.isValid(key)) {
                ItemChatRoute.OwnKey(key)
            } else {
                // No key: a model already on the phone still lets the chat work.
                repository.localTextModelFile()?.let { ItemChatRoute.OnDevice(it) }
                    ?: ItemChatRoute.Unavailable("Add an OpenAI key or download an on-device model in AI configuration, or use Shelf Snap Pro, to chat about items.")
            }
        }

        suspend fun send(
            item: Item,
            message: String,
            history: List<ChatTurn>,
        ): ItemChatResult {
            val model = repository.getReasoningModel().apiName
            val (adapter, cap) =
                when (val route = route()) {
                    is ItemChatRoute.Unavailable -> return failure(item, route.reason)
                    is ItemChatRoute.OwnKey -> adapterFor(model, "Bearer ${route.apiKey}", OPENAI_BASE, emptyMap()) to OWN_KEY_CAP_USD
                    is ItemChatRoute.OnDevice -> onDeviceAdapter(route.modelFile) to OWN_KEY_CAP_USD
                    is ItemChatRoute.Pro -> {
                        val auth = "Bearer ${route.appUserId}"
                        val grant = startProRun(auth)
                        val token = grant.token ?: return failure(item, grant.refusal ?: PRO_UNAVAILABLE)
                        val headers = mapOf("X-TwoBits-App" to APP, "X-TwoBits-Op" to OP, "X-TwoBits-Run" to token)
                        adapterFor(model, auth, ItemRepository.WORKER_BASE, headers) to PRO_CAP_USD
                    }
                }
            val started = System.currentTimeMillis()
            val result =
                agent.send(
                    ItemChatRequest(item, message, modelPriceFor(model), cap, history),
                    adapter,
                    onEvent = { event -> log(event, model) },
                )
            debugLogStore.record(
                DebugLogEntry(
                    timestampMs = System.currentTimeMillis(),
                    type = DebugLogEntryType.AI_CALL,
                    op = "item-chat-summary",
                    model = model,
                    requestSummary = "${message.length} chars, ${history.size} earlier turns",
                    success = result.error == null,
                    responseSnippet = "${result.changes.size} changes, $%.4f, ${result.stopReason}".format(result.costUsd),
                    durationMs = System.currentTimeMillis() - started,
                ),
            )
            return result
        }

        /**
         * The phone's model: it has no tool-call API, so tools go as JSON in plain text
         * ([TextToolAdapter]). Each turn loads the engine, with a start marker written first, as every
         * on-device call does, so a native crash still shows in the debug log.
         */
        private fun onDeviceAdapter(modelFile: File): ModelAdapter =
            TextToolAdapter(
                TextCompletion { system, conversation, _ ->
                    withContext(Dispatchers.IO) {
                        debugLogStore.record(
                            DebugLogEntry(
                                timestampMs = System.currentTimeMillis(),
                                type = DebugLogEntryType.AI_CALL,
                                op = "item-chat-start",
                                startMarker = true,
                                endpoint = "on-device",
                                model = modelFile.name,
                                requestSummary = "${conversation.length} chars",
                                success = true,
                            ),
                        )
                        try {
                            withLocalLlmEngine(context, modelFile, systemInstruction = system) { engine -> engine.generate(conversation) }
                        } catch (e: kotlinx.coroutines.CancellationException) {
                            // Closes the start marker above, so a chat left mid-reply isn't taken for a crash.
                            debugLogStore.record(
                                DebugLogEntry(
                                    timestampMs = System.currentTimeMillis(),
                                    type = DebugLogEntryType.AI_CALL,
                                    op = "item-chat-cancelled",
                                    endpoint = "on-device",
                                    model = modelFile.name,
                                    success = false,
                                ),
                            )
                            throw e
                        }
                    }
                },
            )

        private fun adapterFor(
            model: String,
            auth: String,
            baseUrl: String,
            headers: Map<String, String>,
        ): ModelAdapter =
            OpenAiResponsesAdapter(
                OpenAiResponsesConfig(model = model, authHeader = auth, baseUrl = baseUrl, extraHeaders = headers),
                client,
            )

        private fun failure(
            item: Item,
            reason: String,
        ) = ItemChatResult(null, item, emptyList(), reason, 0.0, StopReason.MODEL_ERROR)

        private fun log(
            event: AgentEvent,
            model: String,
        ) {
            val entry =
                when (event) {
                    is AgentEvent.ModelCall ->
                        DebugLogEntry(
                            timestampMs = System.currentTimeMillis(),
                            type = DebugLogEntryType.AI_CALL,
                            op = "item-chat",
                            model = model,
                            requestSummary = "turn ${event.turn}",
                            success = event.error == null,
                            responseSnippet = event.error?.message ?: modelCallSummary(event),
                            durationMs = event.durationMs,
                        )
                    is AgentEvent.ToolRun ->
                        DebugLogEntry(
                            timestampMs = System.currentTimeMillis(),
                            type = DebugLogEntryType.SERVICE_CALL,
                            op = "item-chat-${event.tool}",
                            success = !event.failed,
                            responseSnippet = (event.message ?: event.summary).take(LOG_CHARS),
                            durationMs = event.durationMs,
                        )
                }
            debugLogStore.record(entry)
        }

        private fun modelCallSummary(event: AgentEvent.ModelCall): String {
            val tools = event.toolNames.joinToString().ifEmpty { "none" }
            return "tools: $tools, ${event.usage.inputTokens} in / ${event.usage.outputTokens} out"
        }

        /** Asks the worker for one Pro chat message, which caps that message's model spend. */
        private suspend fun startProRun(auth: String): ProRunGrant =
            withContext(Dispatchers.IO) {
                val body =
                    JsonObject().apply {
                        addProperty("app", APP)
                        addProperty("kind", KIND)
                    }
                val request =
                    Request
                        .Builder()
                        .url("${ItemRepository.WORKER_BASE}/v1/agent/run")
                        .addHeader("Authorization", auth)
                        .addHeader("X-TwoBits-App", APP)
                        .addHeader("Content-Type", "application/json")
                        .post(body.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                        .build()
                runCatching {
                    client.newCall(request).execute().use { response ->
                        val grant = parseProRunGrant(response.code, response.body?.string().orEmpty())
                        when {
                            grant.token != null -> grant
                            response.code == HTTP_TOO_MANY -> grant.copy(refusal = "You've used this month's Pro chat messages.")
                            else -> grant.copy(refusal = PRO_UNAVAILABLE)
                        }
                    }
                }.getOrElse { ProRunGrant(token = null, refusal = PRO_UNAVAILABLE) }
            }

        private companion object {
            const val APP = "shelfsnap"
            const val KIND = "chat"
            const val OP = "item-chat"
            const val OPENAI_BASE = "https://api.openai.com"
            const val MODEL_TIMEOUT_S = 60L
            const val HTTP_TOO_MANY = 429
            const val LOG_CHARS = 300

            /** One message on the person's own key: a typical one costs a fraction of a cent. */
            const val OWN_KEY_CAP_USD = 0.03

            /** Must match the worker's AGENT_RUNS["shelfsnap.chat"].capUsd. */
            const val PRO_CAP_USD = 0.01
            const val PRO_UNAVAILABLE = "Item chat isn't available on Pro right now. It works with your own OpenAI key."
        }
    }
