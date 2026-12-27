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
    ) : DiarizationService {
        override suspend fun diarize(
            sessionId: String,
            audioFile: File,
            transcriptText: String,
            providerType: ProviderType,
        ): Result<List<SpeakerSegment>> =
            if (preferencesDataStore.aiFeaturesProvider.first() == ProviderType.LOCAL.name) {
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
                localService.diarize(sessionId, audioFile, transcriptText, providerType).onFailure { error ->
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
            } else {
                // Cloud speaker labels come without voiceprints: drop any from an earlier
                // on-device pass, which would name the wrong speakers.
                voiceStore.delete(sessionId)
                openAiService.diarize(sessionId, audioFile, transcriptText, providerType)
            }
    }
