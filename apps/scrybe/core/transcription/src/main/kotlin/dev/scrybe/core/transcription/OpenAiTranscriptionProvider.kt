package dev.scrybe.core.transcription

import android.util.Log
import com.twobits.debuglog.DebugLogEntry
import com.twobits.debuglog.DebugLogEntryType
import com.twobits.debuglog.DebugLogStore
import com.twobits.network.await
import dev.scrybe.core.datastore.AppPreferencesDataStore
import dev.scrybe.core.model.ProviderType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import java.io.File
import java.io.IOException
import javax.inject.Inject

class OpenAiTranscriptionProvider
    @Inject
    constructor(
        private val okHttpClient: OkHttpClient,
        private val json: Json,
        private val endpointResolver: OpenAiEndpointResolver,
        private val audioChunker: OpenAiAudioChunker,
        private val debugLogStore: DebugLogStore,
        private val preferencesDataStore: AppPreferencesDataStore,
    ) : TranscriptionProvider {
        override val providerType: ProviderType = ProviderType.OPENAI

        override suspend fun transcribe(
            audioFile: File,
            options: TranscriptionOptions,
        ): Result<TranscriptResult> =
            runCatching {
                withContext(Dispatchers.IO) {
                    val debugEnabled = preferencesDataStore.debugDiarization.first()
                    val endpoint = endpointResolver.resolve()
                    // gpt-transcribe and the gpt-4o transcription models accept instructions via
                    // `prompt`; use it to stop mixed-language audio being normalized into one
                    // language, naming the user's spoken languages when configured. whisper-1 is
                    // excluded — see PRESERVE_LANGUAGES_PROMPT's doc.
                    val effectiveOptions =
                        if (options.prompt == null && acceptsInstructionPrompt(options.model)) {
                            options.copy(prompt = preserveLanguagesPrompt(preferencesDataStore.spokenLanguages.first()))
                        } else {
                            options
                        }

                    val audioChunks = audioChunker.createChunksIfNeeded(audioFile)
                    try {
                        val parts = mutableListOf<String>()
                        for (chunk in audioChunks) {
                            parts.add(
                                transcribeChunk(
                                    audioFile = chunk,
                                    endpoint = endpoint,
                                    options = effectiveOptions,
                                    debugEnabled = debugEnabled,
                                ),
                            )
                        }
                        val transcriptText = TranscriptSeams.join(parts)

                        TranscriptResult(
                            text = transcriptText.trim(),
                            language = null,
                            durationSeconds = null,
                        )
                    } finally {
                        audioChunker.cleanupChunks(audioChunks, audioFile)
                    }
                }
            }

        private suspend fun transcribeChunk(
            audioFile: File,
            endpoint: OpenAiEndpoint,
            options: TranscriptionOptions,
            debugEnabled: Boolean,
        ): String {
            var lastError: Exception = IllegalStateException("No attempts made")
            for (attempt in 0 until MAX_CHUNK_ATTEMPTS) {
                try {
                    return doTranscribeChunk(audioFile, endpoint, options, debugEnabled)
                } catch (e: ChunkApiException) {
                    lastError = e
                    if (!e.isRetriable || attempt == MAX_CHUNK_ATTEMPTS - 1) throw e
                } catch (e: IOException) {
                    lastError = e
                    if (attempt == MAX_CHUNK_ATTEMPTS - 1) throw e
                }
                val delayMs = RETRY_BASE_DELAY_MS shl attempt
                Log.w(TAG, "Chunk attempt ${attempt + 1}/$MAX_CHUNK_ATTEMPTS failed; retrying in ${delayMs}ms", lastError)
                delay(delayMs)
            }
            throw lastError
        }

        private suspend fun doTranscribeChunk(
            audioFile: File,
            endpoint: OpenAiEndpoint,
            options: TranscriptionOptions,
            debugEnabled: Boolean,
        ): String {
            val mediaType = audioFile.toMediaType()
            val requestBody =
                MultipartBody
                    .Builder()
                    .setType(MultipartBody.FORM)
                    .addFormDataPart("model", options.model)
                    .addFormDataPart(
                        "file",
                        audioFile.name,
                        audioFile.asRequestBody(mediaType.toMediaType()),
                    ).apply {
                        // gpt-transcribe takes a `languages` list in place of `language`, and
                        // rejects a request that sends both.
                        options.language?.let {
                            addFormDataPart(if (options.model == GPT_TRANSCRIBE) "languages[]" else "language", it)
                        }
                        options.prompt?.let { addFormDataPart("prompt", it) }
                        addFormDataPart("response_format", options.responseFormat)
                    }.build()

            val request =
                Request
                    .Builder()
                    .url("${endpoint.baseUrl}/v1/audio/transcriptions")
                    .header("Authorization", "Bearer ${endpoint.authToken}")
                    .header("X-TwoBits-App", "scrybe")
                    .header("X-TwoBits-Op", "transcribe")
                    .header("Accept", "application/json")
                    .post(requestBody)
                    .build()

            var recorded = false
            val startedAtMs = System.currentTimeMillis()

            suspend fun recordOnce(
                success: Boolean,
                httpStatus: Int?,
                snippet: String,
                stackTrace: String? = null,
            ) {
                if (recorded) return
                // A failure is recorded whether or not "AI call debug" is on: it is rare, and it is
                // the one outcome anyone debugging needs to see. Only the success path stays opt-in.
                // This is the same gap that was closed for the on-device paths, left here in the
                // cloud ones — a failed cloud transcription used to log nothing at all by default.
                if (success && !debugEnabled) return
                recorded = true
                debugLogStore.record(
                    DebugLogEntry(
                        timestampMs = System.currentTimeMillis(),
                        type = DebugLogEntryType.AI_CALL,
                        op = "transcribe",
                        endpoint = "/v1/audio/transcriptions",
                        model = options.model,
                        requestSummary = "file=${audioFile.name}, format=${options.responseFormat}",
                        success = success,
                        httpStatus = httpStatus,
                        responseSnippet = snippet,
                        stackTrace = stackTrace,
                        durationMs = System.currentTimeMillis() - startedAtMs,
                    ),
                )
            }

            return runCatching {
                // .await(), not .execute() — a Cancel action needs to actually abort this
                // request, not just stop the coroutine waiting on it (see Call.await()'s doc).
                okHttpClient.newCall(request).await().use { response ->
                    if (!response.isSuccessful) {
                        val errorBody =
                            response.body
                                ?.string()
                                .orEmpty()
                                .replace("\n", " ")
                                .take(500)
                        Log.e(TAG, "OpenAI transcription failed: ${response.code} ${response.message} $errorBody")
                        recordOnce(success = false, httpStatus = response.code, snippet = errorBody)
                        throw ChunkApiException(
                            code = response.code,
                            message =
                                "OpenAI API error: ${response.code} ${response.message}" +
                                    if (errorBody.isNotBlank()) " - $errorBody" else "",
                        )
                    }
                    val body = response.body?.string() ?: throw IllegalStateException("Empty response body")
                    val parsed = json.decodeFromString<OpenAiTranscriptionResponse>(body)
                    val text = parsed.text
                    val outputTokens = parsed.usage?.outputTokens
                    if (outputTokens != null && outputTokens >= OUTPUT_TOKEN_WARNING) {
                        // The gpt-4o family stops writing at about 2,048 output tokens and still
                        // answers 200, so a cut-off transcript looks like a normal one. Chunks are
                        // kept short to stay clear of this; a hit means the chunk length needs
                        // lowering, so it is logged even with debug off.
                        Log.w(TAG, "Transcription of ${audioFile.name} used $outputTokens output tokens; text may be cut off")
                        debugLogStore.record(
                            DebugLogEntry(
                                timestampMs = System.currentTimeMillis(),
                                type = DebugLogEntryType.AI_CALL,
                                op = "transcribe",
                                endpoint = "/v1/audio/transcriptions",
                                model = options.model,
                                requestSummary = "file=${audioFile.name}",
                                success = false,
                                httpStatus = response.code,
                                responseSnippet = "Possibly cut off: $outputTokens output tokens, ${text.length} chars",
                                durationMs = System.currentTimeMillis() - startedAtMs,
                            ),
                        )
                        recorded = true
                    }
                    recordOnce(success = true, httpStatus = response.code, snippet = "${text.length} chars")
                    text
                }
            }.getOrElse { error ->
                recordOnce(
                    success = false,
                    httpStatus = null,
                    snippet = "${error.javaClass.simpleName}: ${error.message}",
                    stackTrace = error.stackTraceToString(),
                )
                throw error
            }
        }

        private class ChunkApiException(
            val code: Int,
            message: String,
        ) : IllegalStateException(message) {
            val isRetriable: Boolean get() = code == 429 || code >= 500
        }

        @Serializable
        private data class OpenAiTranscriptionResponse(
            val text: String,
            val usage: Usage? = null,
        )

        @Serializable
        private data class Usage(
            @SerialName("output_tokens") val outputTokens: Int? = null,
        )

        private fun File.toMediaType(): String =
            when (extension.lowercase()) {
                "m4a", "mp4" -> "audio/mp4"
                "mp3" -> "audio/mpeg"
                "wav" -> "audio/wav"
                "ogg" -> "audio/ogg"
                "webm" -> "audio/webm"
                "aac" -> "audio/aac"
                else -> "application/octet-stream"
            }

        private companion object {
            const val TAG = "OpenAiTranscription"
            const val MAX_CHUNK_ATTEMPTS = 3
            const val RETRY_BASE_DELAY_MS = 2_000L
            const val OUTPUT_TOKEN_WARNING = 2_000
        }
    }
