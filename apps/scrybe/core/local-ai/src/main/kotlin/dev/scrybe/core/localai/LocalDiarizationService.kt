package dev.scrybe.core.localai

import com.twobits.debuglog.DebugLogEntry
import com.twobits.debuglog.DebugLogEntryType
import com.twobits.debuglog.DebugLogStore
import com.twobits.localai.LocalInferenceGate
import dev.scrybe.core.model.ProviderType
import dev.scrybe.core.model.SpeakerSegment
import dev.scrybe.core.transcription.DiarizationService
import dev.scrybe.core.transcription.SessionVoiceStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class LocalDiarizationService
    @Inject
    constructor(
        private val localLlmService: LocalLlmService,
        private val modelManager: LocalModelManager,
        private val voiceStore: SessionVoiceStore,
        private val debugLogStore: DebugLogStore,
    ) : DiarizationService {
        override suspend fun diarize(
            sessionId: String,
            audioFile: File,
            transcriptText: String,
            providerType: ProviderType,
        ): Result<List<SpeakerSegment>> {
            // By voice first (Rich, Dec 27): the text model below only guesses turns from the
            // words, and often hears one speaker where there were several.
            diarizeByVoice(sessionId, audioFile)?.let { return Result.success(it) }
            return diarizeByText(sessionId, audioFile, transcriptText)
        }

        /**
         * Speakers separated by their voices, on the phone, or null when the speaker models can't
         * run. Used whatever does the transcript (Rich, Dec 31): the cloud path only guessed
         * speakers from the words.
         */
        suspend fun diarizeByVoice(
            sessionId: String,
            audioFile: File,
        ): List<SpeakerSegment>? {
            val (segmentation, embedding) = modelManager.ensureSpeakerModels() ?: return null
            val startedAtMs = System.currentTimeMillis()
            val result =
                try {
                    withContext(Dispatchers.IO) {
                        LocalInferenceGate.withGate { AcousticDiarizer(segmentation, embedding).use { it.diarize(audioFile) } }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (
                    @Suppress("TooGenericExceptionCaught") e: Exception,
                ) {
                    log(false, "${e.javaClass.simpleName}: ${e.message}", startedAtMs, e.stackTraceToString())
                    return null
                } catch (e: UnsatisfiedLinkError) {
                    log(false, "Native library: ${e.message}", startedAtMs, e.stackTraceToString())
                    return null
                }
            val speakerIds = result.voiceprints.keys.associateWith { "speaker_${it + 1}" }
            voiceStore.save(sessionId, result.voiceprints.mapKeys { (voice, _) -> speakerIds.getValue(voice) })
            log(true, "${result.voiceprints.size} voices · ${result.turns.size} turns", startedAtMs, null)
            return result.turns.map { turn ->
                SpeakerSegment(
                    id = UUID.randomUUID().toString(),
                    sessionId = sessionId,
                    speakerId = speakerIds[turn.speaker] ?: "speaker_${turn.speaker + 1}",
                    speakerLabel = null,
                    personId = null,
                    startMs = turn.startMs,
                    endMs = turn.endMs,
                )
            }
        }

        private fun log(
            success: Boolean,
            snippet: String,
            startedAtMs: Long,
            stackTrace: String?,
        ) = debugLogStore.record(
            DebugLogEntry(
                timestampMs = System.currentTimeMillis(),
                type = DebugLogEntryType.AI_CALL,
                op = "diarize-voices",
                endpoint = "on-device",
                model = "pyannote-3.0 + wespeaker-resnet34",
                success = success,
                responseSnippet = snippet,
                durationMs = System.currentTimeMillis() - startedAtMs,
                stackTrace = stackTrace,
            ),
        )

        /** The old way, when the speaker models can't be downloaded: the text model guesses turns. */
        suspend fun diarizeByText(
            sessionId: String,
            audioFile: File,
            transcriptText: String,
        ): Result<List<SpeakerSegment>> =
            runCatching {
                if (transcriptText.isBlank()) return@runCatching emptyList()

                // A failed local LLM call (most commonly: no on-device model installed) must
                // surface as an error, not collapse into an empty list — an empty result reads
                // as "no distinct speakers were detected" in the UI, hiding the real problem.
                val speakerTurns =
                    localLlmService
                        .identifySpeakerTurns(transcriptText)
                        .getOrElse { cause ->
                            error(
                                "On-device speaker identification failed (${cause.message ?: cause.javaClass.simpleName}). " +
                                    "Download the local model in AI configuration, or switch AI features off Local.",
                            )
                        }

                if (speakerTurns.size <= 1) return@runCatching emptyList()

                val durationMs = (audioFile.length() / BYTES_PER_MS_ESTIMATE).coerceAtLeast(1L)
                val segmentDurationMs = durationMs / speakerTurns.size

                speakerTurns.mapIndexed { index, speakerId ->
                    SpeakerSegment(
                        id = UUID.randomUUID().toString(),
                        sessionId = sessionId,
                        speakerId = speakerId,
                        speakerLabel = null,
                        personId = null,
                        startMs = index * segmentDurationMs,
                        endMs = ((index + 1) * segmentDurationMs).coerceAtMost(durationMs),
                    )
                }
            }

        private companion object {
            // Rough estimate: AAC at 128 kbps ≈ 16 bytes/ms
            const val BYTES_PER_MS_ESTIMATE = 16L
        }
    }
