package com.twobits.ruled.data

import com.twobits.items.AiSettingsStore
import com.twobits.network.llm.CloudLlmVendor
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

/** Speech to text for one recorded piece. */
fun interface Transcriber {
    suspend fun transcribe(
        audio: File,
        hint: String?,
    ): String
}

class NoTranscriptionKeyException : IllegalStateException("Transcribing needs an OpenAI key. Add one in Settings, or in another TwoBits app.")

/**
 * OpenAI's transcription endpoint on the student's own key. Notes can be written with any vendor, but only OpenAI
 * transcribes here, so the OpenAI key is looked up whichever vendor is picked for writing.
 */
class OpenAiTranscriber(
    private val client: OkHttpClient,
    private val settings: AiSettingsStore,
    private val baseUrl: String = "https://api.openai.com",
) : Transcriber {
    override suspend fun transcribe(
        audio: File,
        hint: String?,
    ): String =
        withContext(Dispatchers.IO) {
            val key = settings.key(CloudLlmVendor.OPENAI) ?: throw NoTranscriptionKeyException()
            var lastError: IOException? = null
            for (model in MODELS) {
                val body =
                    MultipartBody
                        .Builder()
                        .setType(MultipartBody.FORM)
                        .addFormDataPart("model", model)
                        .addFormDataPart("file", audio.name, audio.asRequestBody(AUDIO))
                        .addFormDataPart("response_format", "json")
                        .apply { hint?.takeIf { it.isNotBlank() }?.let { addFormDataPart("prompt", "A class lecture: $it.") } }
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
                    lastError = IOException("Transcription failed (${response.code}): ${errorMessage(text)}")
                    // A model this account can't use falls through to the next; anything else stops here.
                    if (response.code != HTTP_BAD_REQUEST && response.code != HTTP_NOT_FOUND) throw lastError!!
                }
            }
            throw lastError ?: IOException("Transcription failed.")
        }

    companion object {
        /** Newest first; the older one is kept for accounts without the newer model. */
        val MODELS = listOf("gpt-transcribe", "gpt-4o-transcribe")
        private val AUDIO = "audio/mp4".toMediaType()
        private const val HTTP_BAD_REQUEST = 400
        private const val HTTP_NOT_FOUND = 404
        private val json = Json { ignoreUnknownKeys = true }

        internal fun parseText(body: String): String =
            runCatching {
                json
                    .parseToJsonElement(body)
                    .jsonObject["text"]
                    ?.jsonPrimitive
                    ?.content
            }.getOrNull() ?: body.trim()

        internal fun errorMessage(body: String): String =
            runCatching {
                json
                    .parseToJsonElement(body)
                    .jsonObject["error"]
                    ?.jsonObject
                    ?.get("message")
                    ?.jsonPrimitive
                    ?.content
            }.getOrNull() ?: body.take(200)
    }
}
