package com.twobits.appkit.ai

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
import java.io.IOException

/** OpenAI's transcription endpoint on the person's own key, newest model first. */
object OpenAiTranscription {
    val MODELS = listOf("gpt-transcribe", "gpt-4o-transcribe")
    private val AUDIO = "audio/mp4".toMediaType()
    private val JSON = Json { ignoreUnknownKeys = true }
    private const val HTTP_BAD_REQUEST = 400
    private const val HTTP_NOT_FOUND = 404

    suspend fun transcribe(
        client: OkHttpClient,
        key: String,
        audio: File,
        prompt: String?,
        baseUrl: String = "https://api.openai.com",
    ): String =
        withContext(Dispatchers.IO) {
            var lastError: IOException? = null
            for (model in MODELS) {
                val body =
                    MultipartBody
                        .Builder()
                        .setType(MultipartBody.FORM)
                        .addFormDataPart("model", model)
                        .addFormDataPart("file", audio.name, audio.asRequestBody(AUDIO))
                        .addFormDataPart("response_format", "json")
                        .apply { prompt?.takeIf { it.isNotBlank() }?.let { addFormDataPart("prompt", it) } }
                        .build()
                val request =
                    Request
                        .Builder()
                        .url("$baseUrl/v1/audio/transcriptions")
                        .header("Authorization", "Bearer $key")
                        .post(body)
                        .build()
                client.newCall(request).execute().use { response ->
                    val text = response.body?.string().orEmpty()
                    if (response.isSuccessful) return@withContext parseText(text)
                    val error = IOException("Transcription failed (${response.code}): ${errorMessage(text)}")
                    lastError = error
                    // A model this account can't use falls through to the next; anything else stops here.
                    if (response.code != HTTP_BAD_REQUEST && response.code != HTTP_NOT_FOUND) throw error
                }
            }
            throw lastError ?: IOException("Transcription failed.")
        }

    internal fun parseText(body: String): String =
        runCatching {
            JSON
                .parseToJsonElement(body)
                .jsonObject["text"]
                ?.jsonPrimitive
                ?.content
        }.getOrNull() ?: body.trim()

    internal fun errorMessage(body: String): String =
        runCatching {
            JSON
                .parseToJsonElement(body)
                .jsonObject["error"]
                ?.jsonObject
                ?.get("message")
                ?.jsonPrimitive
                ?.content
        }.getOrNull() ?: body.take(200)
}
