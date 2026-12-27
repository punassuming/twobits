package dev.scrybe.core.transcription

import android.util.Log
import dev.scrybe.core.database.PersonDao
import dev.scrybe.core.database.RecordingSessionDao
import dev.scrybe.core.database.RecordingSessionEntity
import dev.scrybe.core.database.SpeakerSegmentDao
import dev.scrybe.core.database.TranscriptDao
import dev.scrybe.core.database.TranscriptEntity
import dev.scrybe.core.datastore.AppPreferencesDataStore
import dev.scrybe.core.model.ProviderType
import dev.scrybe.core.model.SessionStatus
import dev.scrybe.core.model.SpeakerSegment
import dev.scrybe.core.model.TranscriptType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SessionTranscriptionCoordinator
    @Inject
    constructor(
        private val sessionDao: RecordingSessionDao,
        private val transcriptDao: TranscriptDao,
        private val speakerSegmentDao: SpeakerSegmentDao,
        private val preferencesDataStore: AppPreferencesDataStore,
        private val batchTranscriptionService: BatchTranscriptionService,
        private val diarizationService: DiarizationService,
        private val insightService: InsightService,
        private val cancellationController: TranscriptionCancellationController,
        private val personDao: PersonDao,
        private val voiceStore: SessionVoiceStore,
    ) {
        private val postTranscriptionScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        /** Speaker and insight jobs still running, by session, so a caller can wait for them. */
        private val followUps = ConcurrentHashMap<String, MutableSet<Job>>()

        /**
         * Waits for the speaker and insight jobs started for [sessionId] after its transcription.
         *
         * Those jobs load a multi-gigabyte on-device model when AI features run locally. Started
         * and left behind, they ran after the recording service had already stopped being a
         * foreground service, so Android treated the app as idle: the phone could sleep in the
         * middle of a model load (a 41 s load took over 5 minutes), and the low-memory killer
         * picked the app first. Whoever owns the transcription — the recording service or the
         * retry worker — now waits here, still in the foreground, before letting go.
         */
        suspend fun awaitFollowUps(sessionId: String) {
            followUps[sessionId]?.toList()?.joinAll()
        }

        private fun trackFollowUp(
            sessionId: String,
            job: Job,
        ) {
            followUps.getOrPut(sessionId) { ConcurrentHashMap.newKeySet() }.add(job)
            job.invokeOnCompletion {
                followUps.computeIfPresent(sessionId) { _, jobs ->
                    jobs.remove(job)
                    jobs.takeIf { it.isNotEmpty() }
                }
            }
        }

        suspend fun autoTranscribeIfEnabled(sessionId: String): Result<Boolean> {
            if (!preferencesDataStore.autoTranscribe.first()) {
                return Result.success(false)
            }

            return transcribeSession(sessionId).map { true }
        }

        suspend fun transcribeSession(sessionId: String): Result<TranscriptEntity> {
            // Registers the currently-running coroutine's own Job — not a new child — so
            // cancelling it here cancels exactly this call (and, for a batch caller looping
            // transcribeSession() directly in its own coroutine, the rest of that batch too).
            // See TranscriptionCancellationController's doc for why that's the intended behavior.
            val job = currentCoroutineContext()[Job]
            job?.let { cancellationController.register(sessionId, it) }
            try {
                return transcribeSessionInternal(sessionId)
            } catch (e: CancellationException) {
                // A cancelled job can't run further suspend work on its own context — without
                // NonCancellable this update would itself be skipped, leaving the session stuck
                // at TRANSCRIBING (global progress toast never clears, retry never becomes
                // available) until some other screen happens to reset it.
                withContext(NonCancellable) {
                    updateSessionStatus(sessionId, SessionStatus.FAILED)
                }
                throw e
            } finally {
                job?.let { cancellationController.unregister(sessionId, it) }
            }
        }

        private suspend fun transcribeSessionInternal(sessionId: String): Result<TranscriptEntity> {
            val session =
                sessionDao.getSessionByIdOnce(sessionId)
                    ?: return Result.failure(IllegalArgumentException("Session $sessionId not found"))

            val providerType =
                runCatching {
                    ProviderType.valueOf(preferencesDataStore.defaultProvider.first())
                }.getOrDefault(ProviderType.OPENAI)
            val aiFeaturesProviderType =
                runCatching {
                    ProviderType.valueOf(preferencesDataStore.aiFeaturesProvider.first())
                }.getOrDefault(ProviderType.OPENAI)

            val audioFile = File(session.audioFilePath)
            if (!audioFile.exists()) {
                updateSessionStatus(sessionId, SessionStatus.FAILED)
                return Result.failure(IllegalStateException("Audio file not found for session $sessionId"))
            }

            updateSessionStatus(sessionId, SessionStatus.TRANSCRIBING)

            val transcriptionOptions =
                if (providerType == ProviderType.OPENAI) {
                    val model = preferencesDataStore.cloudTranscriptionModel.first()
                    TranscriptionOptions(model = model.apiName)
                } else {
                    TranscriptionOptions()
                }

            val result =
                batchTranscriptionService.transcribe(
                    sessionId = sessionId,
                    audioFile = audioFile,
                    providerType = providerType,
                    options = transcriptionOptions,
                )

            return result.fold(
                onSuccess = { batchResult ->
                    val transcriptEntity = insertRawTranscript(sessionId, batchResult.text, providerType)

                    if (batchResult.isPartial) {
                        updateSessionStatus(sessionId, SessionStatus.PARTIAL_TRANSCRIPTION)
                        Log.w(
                            TAG,
                            "Session $sessionId partially transcribed: " +
                                "${batchResult.completedChunks}/${batchResult.totalChunks} chunks",
                        )
                        return Result.success(transcriptEntity)
                    }

                    markTranscribedAndLaunchFollowUps(sessionId, session, batchResult.text, aiFeaturesProviderType)
                    Result.success(transcriptEntity)
                },
                onFailure = { error ->
                    Log.e(TAG, "Failed to transcribe session $sessionId", error)
                    updateSessionStatus(sessionId, SessionStatus.FAILED)
                    Result.failure(error)
                },
            )
        }

        suspend fun retranscribePartial(sessionId: String): Result<TranscriptEntity> = transcribeSession(sessionId)

        /**
         * Accepts a transcript produced by a live realtime session as the final result for
         * [sessionId], skipping the batch API call entirely — used when
         * [RecordingForegroundService][dev.scrybe.service.recording.RecordingForegroundService]'s
         * realtime stream already produced usable text, so the batch call that would otherwise
         * run in [autoTranscribeIfEnabled] is skipped (avoids double-billing Pro users for the
         * same recording). Shares the persist/status/follow-up path [transcribeSession] uses for
         * a full (non-partial) success.
         */
        suspend fun acceptRealtimeTranscript(
            sessionId: String,
            text: String,
        ): Result<TranscriptEntity> =
            runCatching {
                val session =
                    sessionDao.getSessionByIdOnce(sessionId)
                        ?: error("Session $sessionId not found")
                val aiFeaturesProviderType =
                    runCatching {
                        ProviderType.valueOf(preferencesDataStore.aiFeaturesProvider.first())
                    }.getOrDefault(ProviderType.OPENAI)

                val transcriptEntity = insertRawTranscript(sessionId, text, ProviderType.OPENAI)
                markTranscribedAndLaunchFollowUps(sessionId, session, text, aiFeaturesProviderType)
                transcriptEntity
            }

        private suspend fun insertRawTranscript(
            sessionId: String,
            text: String,
            providerType: ProviderType,
        ): TranscriptEntity {
            transcriptDao.deleteTranscriptsForSessionAndType(sessionId = sessionId, type = TranscriptType.RAW.name)
            val transcriptEntity =
                TranscriptEntity(
                    id = UUID.randomUUID().toString(),
                    sessionId = sessionId,
                    content = text,
                    type = TranscriptType.RAW.name,
                    sourceTranscriptId = null,
                    providerType = providerType.name,
                    transformProfileId = null,
                    transformRunId = null,
                    createdAt = System.currentTimeMillis(),
                )
            transcriptDao.insertTranscript(transcriptEntity)
            return transcriptEntity
        }

        private suspend fun markTranscribedAndLaunchFollowUps(
            sessionId: String,
            session: RecordingSessionEntity,
            text: String,
            aiFeaturesProviderType: ProviderType,
        ) {
            updateSessionStatus(
                sessionId = sessionId,
                status = SessionStatus.TRANSCRIBED,
                // Realtime billing granularity isn't confirmed yet (see Phase W0 notes) — this
                // reuses the batch-per-minute estimate as a placeholder display figure; it does
                // not drive actual billing, which is enforced server-side by the Worker.
                estimatedCostUsd = TranscriptionPricing.estimateUsd(session.durationMs),
            )
            if (preferencesDataStore.enableSpeakerIdentification.first()) {
                launchDiarization(sessionId, File(session.audioFilePath), text, aiFeaturesProviderType)
            }
            if (preferencesDataStore.enableInsightAnalysis.first()) {
                launchInsights(sessionId, text, session.durationMs, aiFeaturesProviderType)
            }
        }

        suspend fun fetchSpeakerInfo(sessionId: String): Result<Int> =
            runCatching {
                val session =
                    sessionDao.getSessionByIdOnce(sessionId)
                        ?: error("Session $sessionId not found")
                val transcriptText =
                    transcriptDao
                        .getLatestTranscriptByType(sessionId, TranscriptType.EDITED.name)
                        ?.content
                        ?.takeIf { it.isNotBlank() }
                        ?: transcriptDao
                            .getLatestTranscriptByType(sessionId, TranscriptType.RAW.name)
                            ?.content
                            ?.takeIf { it.isNotBlank() }
                        ?: error("Transcribe this recording before retrieving speakers")

                val audioFile = File(session.audioFilePath)
                require(audioFile.exists()) { "Audio file not found for session $sessionId" }

                val providerType =
                    runCatching {
                        ProviderType.valueOf(preferencesDataStore.aiFeaturesProvider.first())
                    }.getOrDefault(ProviderType.OPENAI)

                val segments =
                    diarizationService
                        .diarize(sessionId, audioFile, transcriptText, providerType)
                        .getOrThrow()

                saveSegments(sessionId, segments)

                segments
                    .map { it.speakerId }
                    .distinct()
                    .size
            }

        private fun launchDiarization(
            sessionId: String,
            audioFile: File,
            transcriptText: String,
            providerType: ProviderType,
        ) {
            launchFollowUp(sessionId) {
                val segments =
                    diarizationService
                        .diarize(sessionId, audioFile, transcriptText, providerType)
                        .getOrNull()
                        ?: return@launchFollowUp
                saveSegments(sessionId, segments)
            }
        }

        /**
         * Replaces a recording's speaker rows with [segments]. Each speaker whose voiceprint
         * matches a person you've named before is linked to them and labelled as matched by voice,
         * so you can confirm or change it (Rich, Dec 27). Other speakers keep the person you'd
         * linked to their speaker number, as before.
         */
        private suspend fun saveSegments(
            sessionId: String,
            segments: List<SpeakerSegment>,
        ) {
            val existingPersonIds =
                speakerSegmentDao
                    .getSegmentsOnce(sessionId)
                    .groupBy { it.speakerId }
                    .mapValues { (_, segs) -> segs.firstOrNull { it.personId != null }?.personId }
            val voiceMatches = voiceMatches(sessionId, segments)

            speakerSegmentDao.deleteForSession(sessionId)
            speakerSegmentDao.insertSegments(
                segments.map { s ->
                    val matched = voiceMatches[s.speakerId]
                    dev.scrybe.core.database.SpeakerSegmentEntity(
                        id = s.id,
                        sessionId = s.sessionId,
                        speakerId = s.speakerId,
                        speakerLabel = if (matched != null) defaultLabel(s.speakerId) + Voiceprints.MATCHED_BY_VOICE_SUFFIX else s.speakerLabel,
                        personId = matched ?: s.personId,
                        startMs = s.startMs,
                        endMs = s.endMs,
                    )
                },
            )

            for ((speakerId, personId) in existingPersonIds) {
                if (personId != null && speakerId !in voiceMatches) {
                    speakerSegmentDao.updatePersonId(sessionId, speakerId, personId)
                }
            }
        }

        /** Speakers whose voiceprint matches a named person's, by speaker id. */
        private suspend fun voiceMatches(
            sessionId: String,
            segments: List<SpeakerSegment>,
        ): Map<String, String> {
            val voices = voiceStore.load(sessionId).filterKeys { id -> segments.any { it.speakerId == id } }
            if (voices.isEmpty()) return emptyMap()
            val people =
                personDao
                    .getAllPersonsOnce()
                    .mapNotNull { person -> Voiceprints.decode(person.voiceEmbeddingJson)?.let { person.id to it.vector } }
                    .toMap()
            if (people.isEmpty()) return emptyMap()
            val matches = voices.mapNotNull { (speakerId, voice) -> Voiceprints.matchPerson(voice, people)?.let { speakerId to it } }
            // Two voices in one recording are two people: when both match the same person, keep neither.
            val taken = matches.groupBy { it.second }.filterValues { it.size == 1 }.keys
            return matches.filter { it.second in taken }.toMap()
        }

        private fun defaultLabel(speakerId: String): String = "Speaker " + speakerId.filter { it.isDigit() }.ifEmpty { "1" }

        private fun launchInsights(
            sessionId: String,
            transcriptText: String,
            durationMs: Long,
            providerType: ProviderType,
        ) {
            launchFollowUp(sessionId) {
                val sentimentJson =
                    insightService
                        .analyzeSentiment(transcriptText, durationMs, providerType)
                        .getOrNull() ?: return@launchFollowUp
                val topicsJson =
                    insightService
                        .extractTopics(transcriptText, durationMs, providerType)
                        .getOrNull() ?: return@launchFollowUp
                sessionDao.updateInsights(
                    id = sessionId,
                    sentimentJson = sentimentJson,
                    topicsJson = topicsJson,
                    updatedAt = System.currentTimeMillis(),
                )
            }
        }

        private fun launchFollowUp(
            sessionId: String,
            block: suspend () -> Unit,
        ) {
            trackFollowUp(sessionId, postTranscriptionScope.launch { block() })
        }

        private suspend fun updateSessionStatus(
            sessionId: String,
            status: SessionStatus,
            estimatedCostUsd: Double? = null,
        ) {
            val session = sessionDao.getSessionByIdOnce(sessionId) ?: return
            sessionDao.updateSession(
                session.copy(
                    status = status.name,
                    estimatedTranscriptionCostUsd = estimatedCostUsd ?: session.estimatedTranscriptionCostUsd,
                    updatedAt = System.currentTimeMillis(),
                ),
            )
        }

        private companion object {
            const val TAG = "SessionTranscription"
        }
    }
