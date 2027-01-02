package com.twobits.appkit.ai

import com.twobits.network.await
import com.twobits.network.llm.CloudLlmVendor
import com.twobits.network.llm.CloudTextClient
import com.twobits.network.llm.CloudTextException
import com.twobits.network.llm.CloudTextRequest
import com.twobits.network.llm.CloudTextResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import java.io.File

/**
 * Pro calls through the TwoBits worker. The worker speaks OpenAI's API, checks the app's own
 * RevenueCat entitlement for the user id sent as the bearer token, picks the model for
 * `<appId>.<op>` and keeps OpenAI's key to itself.
 */
class ProGateway(
    private val okHttpClient: OkHttpClient,
    private val appId: String,
    private val userId: () -> String,
    private val baseUrl: String = WORKER_BASE,
) {
    private val client = CloudTextClient(okHttpClient, CloudTextClient.DEFAULT_BASE_URLS + (CloudLlmVendor.OPENAI to baseUrl))

    suspend fun complete(
        op: String,
        request: CloudTextRequest,
    ): CloudTextResult =
        // The worker overwrites the model; this name is only a placeholder it replaces.
        client.generate(CloudLlmVendor.OPENAI, userId(), PLACEHOLDER_MODEL, request, headers(op))

    /** Speech to text for one audio file, on the worker's transcription model for [op]. */
    suspend fun transcribe(
        op: String,
        audio: File,
        prompt: String?,
    ): String =
        withContext(Dispatchers.IO) {
            val body =
                MultipartBody
                    .Builder()
                    .setType(MultipartBody.FORM)
                    .addFormDataPart("model", PLACEHOLDER_TRANSCRIBE_MODEL)
                    .addFormDataPart("file", audio.name, audio.asRequestBody(AUDIO))
                    .addFormDataPart("response_format", "json")
                    .apply { prompt?.takeIf { it.isNotBlank() }?.let { addFormDataPart("prompt", it) } }
                    .build()
            val request =
                Request
                    .Builder()
                    .url("${baseUrl.trimEnd('/')}/v1/audio/transcriptions")
                    .header("Authorization", "Bearer ${userId()}")
                    .apply { headers(op).forEach { (name, value) -> header(name, value) } }
                    .post(body)
                    .build()
            okHttpClient.newCall(request).await().use { response ->
                val text = response.body?.string().orEmpty()
                if (!response.isSuccessful) throw CloudTextException(CloudLlmVendor.OPENAI, response.code, "Pro transcription failed (${response.code}): ${text.take(MAX_ERROR)}")
                runCatching {
                    JSON
                        .parseToJsonElement(text)
                        .jsonObject["text"]
                        ?.jsonPrimitive
                        ?.content
                }.getOrNull() ?: text.trim()
            }
        }

    internal fun headers(op: String) = mapOf("X-TwoBits-App" to appId, "X-TwoBits-Op" to op)

    companion object {
        const val WORKER_BASE = "https://api.twobits.app"
        private const val PLACEHOLDER_MODEL = "gpt-6-luna"
        private const val PLACEHOLDER_TRANSCRIBE_MODEL = "gpt-transcribe"
        private const val MAX_ERROR = 300
        private val AUDIO = "audio/mp4".toMediaType()
        private val JSON = Json { ignoreUnknownKeys = true }
    }
}
