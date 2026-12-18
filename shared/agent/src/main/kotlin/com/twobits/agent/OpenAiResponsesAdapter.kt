package com.twobits.agent

import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

/**
 * Settings for [OpenAiResponsesAdapter]. [baseUrl] is `https://api.openai.com` for own-key users
 * or the TwoBits worker for Pro, which replaces [model] with its own choice for the operation
 * named in [extraHeaders].
 */
data class OpenAiResponsesConfig(
    val model: String,
    val authHeader: String,
    val baseUrl: String = "https://api.openai.com",
    val extraHeaders: Map<String, String> = emptyMap(),
    val maxOutputTokens: Int = 1_200,
    val reasoningEffort: String = "low",
)

/**
 * Function calling over the OpenAI Responses API (`POST /v1/responses`).
 *
 * Runs stateless (`store: false`): each turn resends the whole history, and the response's
 * output items, reasoning included (`reasoning.encrypted_content`), are replayed as they came
 * back, which is what the API asks for when reasoning models call functions.
 */
class OpenAiResponsesAdapter(
    private val config: OpenAiResponsesConfig,
    private val client: OkHttpClient = defaultClient(),
) : ModelAdapter {
    override fun start(
        systemPrompt: String,
        userMessage: String,
        tools: List<ToolSpec>,
    ): ModelConversation = Conversation(systemPrompt, userMessage, tools)

    private inner class Conversation(
        systemPrompt: String,
        userMessage: String,
        private val tools: List<ToolSpec>,
    ) : ModelConversation {
        private val input =
            JsonArray().apply {
                add(message("system", systemPrompt))
                add(message("user", userMessage))
            }

        override suspend fun next(choice: ToolChoice): ModelReply =
            withContext(Dispatchers.IO) {
                val body = buildResponsesRequest(config, input, tools, choice)
                val request =
                    Request
                        .Builder()
                        .url("${config.baseUrl.trimEnd('/')}/v1/responses")
                        .addHeader("Authorization", config.authHeader)
                        .addHeader("Content-Type", "application/json")
                        .apply { config.extraHeaders.forEach { (name, value) -> addHeader(name, value) } }
                        .post(GSON.toJson(body).toRequestBody(JSON))
                        .build()
                client.newCall(request).execute().use { response ->
                    val text = response.body?.string().orEmpty()
                    if (!response.isSuccessful) {
                        throw ModelHttpException(response.code, "Model call failed: HTTP ${response.code}")
                    }
                    val root = JsonParser.parseString(text).asJsonObject
                    root.getAsJsonArray("output")?.forEach { input.add(it) }
                    parseResponsesReply(root)
                }
            }

        override fun addToolResults(results: List<Pair<ToolCall, String>>) {
            results.forEach { (call, output) ->
                input.add(
                    JsonObject().apply {
                        addProperty("type", "function_call_output")
                        addProperty("call_id", call.callId)
                        addProperty("output", output)
                    },
                )
            }
        }

        override fun addUserNote(text: String) {
            input.add(message("user", text))
        }
    }

    companion object {
        private val GSON = Gson()
        private val JSON = "application/json; charset=utf-8".toMediaType()

        fun defaultClient(): OkHttpClient =
            OkHttpClient
                .Builder()
                .connectTimeout(30, TimeUnit.SECONDS)
                .readTimeout(60, TimeUnit.SECONDS)
                .callTimeout(90, TimeUnit.SECONDS)
                .build()

        private fun message(
            role: String,
            content: String,
        ): JsonObject =
            JsonObject().apply {
                addProperty("role", role)
                addProperty("content", content)
            }
    }
}

/** The request body for one Responses turn. Internal for tests. */
internal fun buildResponsesRequest(
    config: OpenAiResponsesConfig,
    input: JsonArray,
    tools: List<ToolSpec>,
    choice: ToolChoice,
): JsonObject =
    JsonObject().apply {
        addProperty("model", config.model)
        add("input", input.deepCopy())
        add(
            "tools",
            JsonArray().apply {
                tools.forEach { spec ->
                    add(
                        JsonObject().apply {
                            addProperty("type", "function")
                            addProperty("name", spec.name)
                            addProperty("description", spec.description)
                            add("parameters", spec.parameters)
                            addProperty("strict", false)
                        },
                    )
                }
            },
        )
        when (choice) {
            ToolChoice.Auto -> addProperty("tool_choice", "auto")
            ToolChoice.Required -> addProperty("tool_choice", "required")
            is ToolChoice.Only ->
                add(
                    "tool_choice",
                    JsonObject().apply {
                        addProperty("type", "function")
                        addProperty("name", choice.name)
                    },
                )
        }
        addProperty("parallel_tool_calls", true)
        addProperty("store", false)
        add("include", JsonArray().apply { add("reasoning.encrypted_content") })
        addProperty("max_output_tokens", config.maxOutputTokens)
        add("reasoning", JsonObject().apply { addProperty("effort", config.reasoningEffort) })
    }

/** Reads text, function calls and token usage from a Responses API body. Internal for tests. */
internal fun parseResponsesReply(root: JsonObject): ModelReply {
    val calls = mutableListOf<ToolCall>()
    val text = StringBuilder()
    root.getAsJsonArray("output")?.forEach { element ->
        val item = element.takeIf { it.isJsonObject }?.asJsonObject ?: return@forEach
        when (item.get("type")?.asString) {
            "function_call" ->
                calls.add(
                    ToolCall(
                        callId = item.get("call_id")?.asString.orEmpty(),
                        name = item.get("name")?.asString.orEmpty(),
                        arguments = item.get("arguments")?.asString ?: "{}",
                    ),
                )
            "message" ->
                item.getAsJsonArray("content")?.forEach { part ->
                    val obj = part.asJsonObject
                    if (obj.get("type")?.asString == "output_text") text.append(obj.get("text")?.asString.orEmpty())
                }
        }
    }
    val usage = root.getAsJsonObject("usage")
    return ModelReply(
        text = text.toString(),
        toolCalls = calls,
        usage =
            ModelUsage(
                inputTokens = usage?.get("input_tokens")?.asInt ?: 0,
                outputTokens = usage?.get("output_tokens")?.asInt ?: 0,
            ),
    )
}
