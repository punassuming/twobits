package dev.scrybe.core.localai

import com.twobits.debuglog.DebugLogEntry
import com.twobits.debuglog.DebugLogEntryType
import com.twobits.debuglog.DebugLogStore
import dev.scrybe.core.datastore.AppPreferencesDataStore
import dev.scrybe.core.model.ProviderType
import dev.scrybe.core.model.SpeakerSegment
import dev.scrybe.core.transcription.DiarizationService
import dev.scrybe.core.transcription.OpenAiDiarizationService
import dev.scrybe.core.transcription.SessionVoiceStore
import dev.scrybe.core.transcription.TimedWordStore
import kotlinx.coroutines.flow.first
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DiarizationServiceFacade
    @Inject
    constructor(
        private val openAiService: OpenAiDiarizationService,
        private val localService: LocalDiarizationService,
        private val preferencesDataStore: AppPreferencesDataStore,
        private val debugLogStore: DebugLogStore,
        private val voiceStore: SessionVoiceStore,
        private val timedWordStore: TimedWordStore,
    ) : DiarizationService {
        override suspend fun diarize(
            sessionId: String,
            audioFile: File,
            transcriptText: String,
            providerType: ProviderType,
        ): Result<List<SpeakerSegment>> {
            val local = preferencesDataStore.aiFeaturesProvider.first() == ProviderType.LOCAL.name
            // Voices first, on the phone, whatever does the transcript (Rich, Dec 31). The cloud
            // labels below only guess who spoke from the words.
            localService.diarizeByVoice(sessionId, audioFile)?.let { voices ->
                if (local) timedWordStore.delete(sessionId) else saveWordTimes(sessionId, audioFile)
                return Result.success(voices)
            }
            return if (local) byLocalText(sessionId, audioFile, transcriptText) else byCloud(sessionId, audioFile, transcriptText, providerType)
        }

        /**
         * Word times from the cloud transcription service, so the transcript splits between the
         * voices by when each word was said. Without them it splits by position, as before.
         */
        private suspend fun saveWordTimes(
            sessionId: String,
            audioFile: File,
        ) {
            openAiService
                .timedWords(audioFile)
                .onSuccess { timedWordStore.save(sessionId, it) }
                .onFailure { error ->
                    timedWordStore.delete(sessionId)
                    debugLogStore.record(
                        DebugLogEntry(
                            timestampMs = System.currentTimeMillis(),
                            type = DebugLogEntryType.AI_CALL,
                            op = "word-times",
                            endpoint = "/v1/audio/transcriptions",
                            model = "whisper-1",
                            requestSummary = "Word times for splitting the transcript between voices",
                            success = false,
                            responseSnippet = "${error.javaClass.simpleName}: ${error.message}",
                        ),
                    )
                }
        }

        private suspend fun byCloud(
            sessionId: String,
            audioFile: File,
            transcriptText: String,
            providerType: ProviderType,
        ): Result<List<SpeakerSegment>> {
            // Cloud speaker labels come without voiceprints: drop any from an earlier
            // on-device pass, which would name the wrong speakers.
            voiceStore.delete(sessionId)
            return openAiService.diarize(sessionId, audioFile, transcriptText, providerType)
        }

        private suspend fun byLocalText(
            sessionId: String,
            audioFile: File,
            transcriptText: String,
        ): Result<List<SpeakerSegment>> {
            timedWordStore.delete(sessionId)
            val debugEnabled = preferencesDataStore.debugDiarization.first()
            // Record the routing decision itself: an on-device run makes no network calls, so
            // without this the AI call log shows nothing at all for the whole diarization —
            // indistinguishable from diarization never running.
            if (debugEnabled) {
                debugLogStore.record(
                    DebugLogEntry(
                        timestampMs = System.currentTimeMillis(),
                        type = DebugLogEntryType.AI_CALL,
                        op = "diarize",
                        endpoint = "on-device",
                        model = "local",
                        requestSummary = "AI features source is Local — routed to on-device model, not OpenAI",
                        success = true,
                    ),
                )
            }
            // The caller (SessionTranscriptionCoordinator's automatic post-transcription
            // follow-up) discards a failure here with .getOrNull() ?: return — by design,
            // this stays a silent skip in the main UI (diarization is a non-blocking
            // enhancement, not core to the recording). Recording the failure — including an
            // InsufficientMemoryException's specific reason — here is the only way it's ever
            // diagnosable at all, so unlike the routing entry above it isn't gated on
            // debugEnabled — a rare failure logging unconditionally costs nothing.
            return localService.diarizeByText(sessionId, audioFile, transcriptText).onFailure { error ->
                debugLogStore.record(
                    DebugLogEntry(
                        timestampMs = System.currentTimeMillis(),
                        type = DebugLogEntryType.AI_CALL,
                        op = "diarize",
                        endpoint = "on-device",
                        model = "local",
                        requestSummary = "AI features source is Local — routed to on-device model, not OpenAI",
                        success = false,
                        responseSnippet = "${error.javaClass.simpleName}: ${error.message}",
                        stackTrace = error.stackTraceToString(),
                    ),
                )
            }
        }
    }
