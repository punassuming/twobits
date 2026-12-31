package dev.scrybe.feature.sessiondetail

import android.content.Context
import android.os.Environment
import android.util.Log
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.scrybe.core.audio.AudioPlayer
import dev.scrybe.core.audio.PlaybackState
import dev.scrybe.core.common.TagsCodec
import dev.scrybe.core.common.TransformStepsCodec
import dev.scrybe.core.common.WaveformCodec
import dev.scrybe.core.database.CustomRecordingTypeDao
import dev.scrybe.core.database.CustomRecordingTypeEntity
import dev.scrybe.core.database.FolderDao
import dev.scrybe.core.database.FolderEntity
import dev.scrybe.core.database.PersonDao
import dev.scrybe.core.database.RecordingSessionDao
import dev.scrybe.core.database.SessionTaskDao
import dev.scrybe.core.database.SpeakerSegmentDao
import dev.scrybe.core.database.TranscriptDao
import dev.scrybe.core.database.TranscriptEntity
import dev.scrybe.core.database.TransformProfileDao
import dev.scrybe.core.database.TransformProfileEntity
import dev.scrybe.core.database.TransformRunDao
import dev.scrybe.core.datastore.AppPreferencesDataStore
import dev.scrybe.core.export.ExportCoordinator
import dev.scrybe.core.export.ExportFormat
import dev.scrybe.core.export.ObsidianExporter
import dev.scrybe.core.localai.AutoRenameServiceFacade
import dev.scrybe.core.model.AudioFormat
import dev.scrybe.core.model.Person
import dev.scrybe.core.model.ProviderType
import dev.scrybe.core.model.RecordingMode
import dev.scrybe.core.model.RecordingSession
import dev.scrybe.core.model.SentimentSegment
import dev.scrybe.core.model.SessionStatus
import dev.scrybe.core.model.SessionTask
import dev.scrybe.core.model.SpeakerSegment
import dev.scrybe.core.model.TopicMarker
import dev.scrybe.core.model.Transcript
import dev.scrybe.core.model.TranscriptType
import dev.scrybe.core.model.TransformProfile
import dev.scrybe.core.transcription.DiarizationDebugInfo
import dev.scrybe.core.transcription.DiarizationDebugStore
import dev.scrybe.core.transcription.RetranscribeWorker
import dev.scrybe.core.transcription.SessionTranscriptionCoordinator
import dev.scrybe.core.transcription.SessionVoiceStore
import dev.scrybe.core.transcription.TimedWord
import dev.scrybe.core.transcription.TimedWordStore
import dev.scrybe.core.transcription.TranscriptionCancellationController
import dev.scrybe.core.transcription.Voiceprints
import dev.scrybe.core.transforms.OpenAiTagSuggestionService
import dev.scrybe.core.transforms.OpenAiTaskExtractionService
import dev.scrybe.core.transforms.RecordingModeSuggestionService
import dev.scrybe.core.transforms.SessionTransformCoordinator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File
import java.time.Duration
import java.time.Instant
import java.util.UUID
import javax.inject.Inject

@HiltViewModel
class SessionDetailViewModel
    @Inject
    constructor(
        savedStateHandle: SavedStateHandle,
        private val sessionDao: RecordingSessionDao,
        private val customRecordingTypeDao: CustomRecordingTypeDao,
        private val folderDao: FolderDao,
        private val transcriptDao: TranscriptDao,
        private val transformProfileDao: TransformProfileDao,
        private val transformRunDao: TransformRunDao,
        private val speakerSegmentDao: SpeakerSegmentDao,
        private val personDao: PersonDao,
        private val sessionTaskDao: SessionTaskDao,
        private val preferencesDataStore: AppPreferencesDataStore,
        private val diarizationDebugStore: DiarizationDebugStore,
        private val sessionTranscriptionCoordinator: SessionTranscriptionCoordinator,
        private val transcriptionCancellationController: TranscriptionCancellationController,
        private val sessionTransformCoordinator: SessionTransformCoordinator,
        private val autoRenameService: AutoRenameServiceFacade,
        private val tagSuggestionService: OpenAiTagSuggestionService,
        private val taskExtractionService: OpenAiTaskExtractionService,
        private val modeSuggestionService: RecordingModeSuggestionService,
        private val exportCoordinator: ExportCoordinator,
        private val obsidianExporter: ObsidianExporter,
        private val audioPlayer: AudioPlayer,
        private val sessionVoiceStore: SessionVoiceStore,
        private val timedWordStore: TimedWordStore,
        @ApplicationContext private val context: Context,
    ) : ViewModel() {
        private val sessionId: String = checkNotNull(savedStateHandle["sessionId"])

        private val _uiState = MutableStateFlow<SessionDetailUiState>(SessionDetailUiState.Loading)
        val uiState: StateFlow<SessionDetailUiState> = _uiState.asStateFlow()
        private val playbackSpeedFlow = MutableStateFlow(1.0f)
        private val isTransforming = MutableStateFlow(false)
        private val isFetchingSpeakerInfo = MutableStateFlow(false)
        private val isExtractingTasks = MutableStateFlow(false)
        private val playbackSeekMutex = Mutex()
        private val renamePromptDismissed = MutableStateFlow(false)
        private val tagSuggestionState = MutableStateFlow<TagSuggestionUiState>(TagSuggestionUiState.Idle)
        private val _analysisSuggestion = MutableStateFlow<AnalysisSuggestionState?>(null)
        val analysisSuggestion: StateFlow<AnalysisSuggestionState?> = _analysisSuggestion.asStateFlow()
        private val _events = MutableSharedFlow<SessionDetailEvent>()
        val events = _events.asSharedFlow()

        /** Latest diarization debug state: pref toggle + the stored run record, if any. */
        private data class DiarizationDebugState(
            val enabled: Boolean = false,
            val info: DiarizationDebugInfo? = null,
        )

        private val diarizationDebugState = MutableStateFlow(DiarizationDebugState())

        val folders: StateFlow<List<FolderEntity>> =
            folderDao.getAllFolders().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

        private data class SideData(
            val tagSuggestion: TagSuggestionUiState,
            val speakerSegments: List<SpeakerSegment>,
            val persons: List<Person>,
            val timedWords: List<TimedWord>,
        )

        private data class PlaybackBundle(
            val playbackState: PlaybackState,
            val showRenameAfterRecording: Boolean,
            val renamePromptDismissed: Boolean,
            val playbackSpeed: Float,
        )

        private data class DetailContext(
            val defaultProfileId: String?,
            val isTransforming: Boolean,
            val isFetchingSpeakerInfo: Boolean,
            val playbackBundle: PlaybackBundle,
            val sideData: SideData,
        )

        init {
            viewModelScope.launch {
                // Re-read the debug record whenever the toggle flips or a diarization run
                // lands new segments for this session.
                combine(
                    preferencesDataStore.debugDiarization,
                    speakerSegmentDao.getSegmentsForSession(sessionId),
                ) { enabled, _ -> enabled }
                    .collect { enabled ->
                        diarizationDebugState.value =
                            if (enabled) {
                                DiarizationDebugState(
                                    enabled = true,
                                    info = withContext(Dispatchers.IO) { diarizationDebugStore.read(sessionId) },
                                )
                            } else {
                                DiarizationDebugState()
                            }
                    }
            }
            viewModelScope.launch {
                val session = sessionDao.getSessionByIdOnce(sessionId)
                // A session's own detail screen is also the one accidental escape hatch for a
                // TRANSCRIBING row orphaned by a killed process (see ScrybeApplication's
                // app-start reconciliation, which handles the common case at launch already) —
                // kept as a safety net for a row that predates that fix, or slips through it for
                // any other reason. Gated on isActive() so this never stomps a transcription
                // that's genuinely still running in this process, which the unconditional
                // version before this check did not rule out.
                if (session?.status == SessionStatus.TRANSCRIBING.name &&
                    !transcriptionCancellationController.isActive(sessionId)
                ) {
                    sessionDao.updateSession(
                        session.copy(
                            status = SessionStatus.FAILED.name,
                            updatedAt = System.currentTimeMillis(),
                        ),
                    )
                }
                val playbackBundle =
                    combine(
                        audioPlayer.playbackState,
                        preferencesDataStore.showRenameAfterRecording,
                        renamePromptDismissed,
                        playbackSpeedFlow,
                    ) { playbackState, showRenameAfterRecording, renamePromptDismissed, playbackSpeed ->
                        PlaybackBundle(playbackState, showRenameAfterRecording, renamePromptDismissed, playbackSpeed)
                    }
                val sideData =
                    combine(
                        tagSuggestionState,
                        speakerSegmentDao.getSegmentsForSession(sessionId).map { entities ->
                            entities.map { e ->
                                SpeakerSegment(
                                    id = e.id,
                                    sessionId = e.sessionId,
                                    speakerId = e.speakerId,
                                    speakerLabel = e.speakerLabel,
                                    personId = e.personId,
                                    startMs = e.startMs,
                                    endMs = e.endMs,
                                )
                            }
                        },
                        personDao.getAllPersons().map { entities ->
                            entities.map { e ->
                                Person(
                                    id = e.id,
                                    name = e.name,
                                    voiceEmbeddingJson = e.voiceEmbeddingJson,
                                    createdAt = Instant.ofEpochMilli(e.createdAt),
                                )
                            }
                        },
                        // Word times are written with the speaker turns, so read them again when those change.
                        speakerSegmentDao.getSegmentsForSession(sessionId).map {
                            withContext(Dispatchers.IO) { timedWordStore.load(sessionId) }
                        },
                    ) { tag, speakers, persons, timedWords -> SideData(tag, speakers, persons, timedWords) }
                val detailContext =
                    combine(
                        preferencesDataStore.defaultTransformProfileId,
                        isTransforming,
                        isFetchingSpeakerInfo,
                        playbackBundle,
                        sideData,
                    ) { defaultProfileId, isTransforming, isFetchingSpeakerInfo, playbackBundle, sideData ->
                        DetailContext(
                            defaultProfileId = defaultProfileId,
                            isTransforming = isTransforming,
                            isFetchingSpeakerInfo = isFetchingSpeakerInfo,
                            playbackBundle = playbackBundle,
                            sideData = sideData,
                        )
                    }
                combine(
                    combine(
                        sessionDao.getSessionById(sessionId),
                        transcriptDao.getTranscriptsForSession(sessionId),
                        transformProfileDao.getAllProfiles(),
                    ) { sessionEntity, transcriptEntities, profileEntities ->
                        Triple(sessionEntity, transcriptEntities, profileEntities)
                    },
                    detailContext,
                    sessionTaskDao.getTasksForSession(sessionId).map { entities ->
                        entities.map { e ->
                            SessionTask(
                                id = e.id,
                                sessionId = e.sessionId,
                                text = e.text,
                                assignee = e.assignee,
                                dueLabel = e.dueLabel,
                                isDone = e.isDone,
                                createdAt = Instant.ofEpochMilli(e.createdAt),
                            )
                        }
                    },
                    combine(isExtractingTasks, diarizationDebugState) { extracting, debugState ->
                        extracting to debugState
                    },
                ) { sessionBundle, detailContext, tasks, (extractingTasks, debugState) ->
                    val (sessionEntity, transcriptEntities, profileEntities) = sessionBundle
                    val (defaultProfileId, isTransforming, isFetchingSpeakerInfo, playbackBundle, sideData) = detailContext
                    val (playbackState, showRenameAfterRecording, renamePromptDismissed, playbackSpeed) = playbackBundle
                    val (tagSuggestion, speakerSegments, persons, timedWords) = sideData
                    if (sessionEntity == null) {
                        SessionDetailUiState.Error("Session not found")
                    } else {
                        val recordingSession =
                            RecordingSession(
                                id = sessionEntity.id,
                                title = sessionEntity.title,
                                tags = TagsCodec.decode(sessionEntity.tags),
                                audioFilePath = sessionEntity.audioFilePath,
                                durationMs = sessionEntity.durationMs,
                                fileSizeBytes = sessionEntity.fileSizeBytes,
                                audioFormat = AudioFormat.valueOf(sessionEntity.audioFormat),
                                sampleRateHz = sessionEntity.sampleRateHz,
                                encodingBitRate = sessionEntity.encodingBitRate,
                                channelCount = sessionEntity.channelCount,
                                waveformSamples = WaveformCodec.decode(sessionEntity.waveformSamples),
                                status = SessionStatus.valueOf(sessionEntity.status),
                                isArchived = sessionEntity.isArchived,
                                isFavorite = sessionEntity.isFavorite,
                                estimatedTranscriptionCostUsd = sessionEntity.estimatedTranscriptionCostUsd,
                                locationLat = sessionEntity.locationLat,
                                locationLng = sessionEntity.locationLng,
                                locationLabel = sessionEntity.locationLabel,
                                sentimentJson = sessionEntity.sentimentJson,
                                topicsJson = sessionEntity.topicsJson,
                                mode = RecordingMode.valueOf(sessionEntity.mode),
                                customTypeId = sessionEntity.customTypeId,
                                createdAt = Instant.ofEpochMilli(sessionEntity.createdAt),
                                updatedAt = Instant.ofEpochMilli(sessionEntity.updatedAt),
                            )
                        val transcripts =
                            transcriptEntities.map { entity ->
                                Transcript(
                                    id = entity.id,
                                    sessionId = entity.sessionId,
                                    content = entity.content,
                                    type = TranscriptType.valueOf(entity.type),
                                    sourceTranscriptId = entity.sourceTranscriptId,
                                    providerType = entity.providerType?.let { ProviderType.valueOf(it) },
                                    transformProfileId = entity.transformProfileId,
                                    transformRunId = entity.transformRunId,
                                    createdAt = Instant.ofEpochMilli(entity.createdAt),
                                )
                            }
                        val sessionMode = sessionEntity.mode
                        val profiles =
                            profileEntities
                                .filter { entity -> entity.mode == null || entity.mode == sessionMode }
                                .sortedWith(compareByDescending<TransformProfileEntity> { it.isDefault }.thenBy { it.name })
                                .map { entity ->
                                    TransformProfile(
                                        id = entity.id,
                                        name = entity.name,
                                        description = entity.description,
                                        systemPrompt = entity.systemPrompt,
                                        steps = TransformStepsCodec.decode(entity.steps, fallback = entity.systemPrompt),
                                        providerType = ProviderType.valueOf(entity.providerType),
                                        isDefault = entity.isDefault,
                                        modelName = entity.modelName,
                                        mode = entity.mode?.let { runCatching { RecordingMode.valueOf(it) }.getOrNull() },
                                        useCount = entity.useCount,
                                    )
                                }
                        val originalTranscript =
                            transcripts
                                .filter { it.type == TranscriptType.RAW }
                                .maxByOrNull { it.createdAt }
                        val currentTranscript =
                            transcripts
                                .filter { it.type == TranscriptType.EDITED }
                                .maxByOrNull { it.createdAt }
                                ?: originalTranscript
                        val sentimentSegments =
                            runCatching {
                                json.decodeFromString<List<SentimentSegment>>(
                                    sessionEntity.sentimentJson ?: "[]",
                                )
                            }.getOrElse { emptyList() }
                        val topicMarkers =
                            runCatching {
                                json.decodeFromString<List<TopicMarker>>(
                                    sessionEntity.topicsJson ?: "[]",
                                )
                            }.getOrElse { emptyList() }
                        SessionDetailUiState.Success(
                            session = recordingSession,
                            transcripts = transcripts,
                            originalTranscript = originalTranscript,
                            currentTranscript = currentTranscript,
                            profiles = profiles,
                            defaultProfileId = defaultProfileId,
                            isTranscribing = recordingSession.status == SessionStatus.TRANSCRIBING,
                            isTransforming = isTransforming,
                            isPlaying =
                                playbackState.filePath == recordingSession.audioFilePath &&
                                    playbackState.isPlaying,
                            playbackPositionMs =
                                if (playbackState.filePath == recordingSession.audioFilePath) {
                                    playbackState.currentPositionMs
                                } else {
                                    0L
                                },
                            playbackDurationMs =
                                if (playbackState.filePath == recordingSession.audioFilePath) {
                                    playbackState.durationMs
                                } else {
                                    recordingSession.durationMs
                                },
                            playbackSpeed = playbackSpeed,
                            shouldPromptForRename =
                                shouldPromptForRename(
                                    session = recordingSession,
                                    showRenameAfterRecording = showRenameAfterRecording,
                                    renamePromptDismissed = renamePromptDismissed,
                                ),
                            tagSuggestionState = tagSuggestion,
                            isFetchingSpeakerInfo = isFetchingSpeakerInfo,
                            speakerSegments = speakerSegments,
                            timedWords = timedWords,
                            persons = persons,
                            sentimentSegments = sentimentSegments,
                            topicMarkers = topicMarkers,
                            tasks = tasks,
                            isExtractingTasks = extractingTasks,
                            debugDiarizationEnabled = debugState.enabled,
                            diarizationDebug = debugState.info,
                        )
                    }
                }.catch { emit(SessionDetailUiState.Error(it.message ?: "Unknown error")) }
                    .collect { _uiState.value = it }
            }
        }

        fun transform(profileId: String) {
            viewModelScope.launch {
                isTransforming.value = true
                val profileName =
                    (_uiState.value as? SessionDetailUiState.Success)
                        ?.profiles
                        ?.firstOrNull { it.id == profileId }
                        ?.name
                        ?: "Transform"
                sessionTransformCoordinator
                    .transformLatestRawTranscript(sessionId, profileId)
                    .onSuccess { transcript ->
                        _events.emit(
                            SessionDetailEvent.TransformResult(
                                profileName = profileName,
                                text = transcript.content,
                            ),
                        )
                    }.onFailure {
                        Log.e(TAG, "Transform failed for session $sessionId", it)
                        _events.emit(SessionDetailEvent.Message(it.message ?: "Transform failed"))
                    }
                isTransforming.value = false
            }
        }

        fun transformDefaultProfile() {
            val state = _uiState.value as? SessionDetailUiState.Success ?: return
            val defaultProfileId =
                state.defaultProfileId
                    ?: state.profiles.firstOrNull()?.id
            if (defaultProfileId == null) {
                viewModelScope.launch {
                    _events.emit(SessionDetailEvent.Message("Create a profile before transforming"))
                }
                return
            }
            transform(defaultProfileId)
        }

        fun transcribe() {
            // RetranscribeWorker, not a direct coordinator call: this ViewModel's own scope is
            // torn down the moment the user navigates away from this screen, and an on-device
            // transcription of a long recording can run for many minutes — easily longer than
            // the user keeps this screen open, or even the app in the foreground at all. The
            // worker survives both. This screen's uiState already reacts to the session's own DB
            // row (see the combine building it below), so it picks up the result on its own
            // whenever it's next visible — no completion callback is needed here.
            RetranscribeWorker.enqueue(context, sessionId)
            viewModelScope.launch {
                _events.emit(SessionDetailEvent.Message("Transcription started."))
            }
        }

        fun resetTranscriptionState() {
            viewModelScope.launch {
                val session = sessionDao.getSessionByIdOnce(sessionId) ?: return@launch
                sessionDao.updateSession(
                    session.copy(
                        status = SessionStatus.RECORDED.name,
                        updatedAt = System.currentTimeMillis(),
                    ),
                )
                _events.emit(SessionDetailEvent.Message("Transcription state cleared"))
            }
        }

        fun setArchived(archived: Boolean) {
            viewModelScope.launch {
                val session = sessionDao.getSessionByIdOnce(sessionId) ?: return@launch
                sessionDao.updateSession(
                    session.copy(
                        isArchived = archived,
                        status = if (archived) SessionStatus.ARCHIVED.name else restoreStatus(session.status),
                        updatedAt = System.currentTimeMillis(),
                    ),
                )
                _events.emit(SessionDetailEvent.Message(if (archived) "Recording archived" else "Recording restored"))
            }
        }

        fun setFavorite(favorite: Boolean) {
            viewModelScope.launch {
                sessionDao.setFavorite(sessionId, favorite, System.currentTimeMillis())
            }
        }

        private fun restoreStatus(status: String): String {
            val current = runCatching { SessionStatus.valueOf(status) }.getOrDefault(SessionStatus.RECORDED)
            return if (current == SessionStatus.ARCHIVED) SessionStatus.RECORDED.name else current.name
        }

        fun exportAll() {
            val state = _uiState.value as? SessionDetailUiState.Success ?: return
            viewModelScope.launch {
                val outputDir =
                    File(
                        context.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS) ?: context.filesDir,
                        "exports",
                    )

                val exports =
                    listOf(
                        exportCoordinator.export(state.session, state.transcripts, ExportFormat.MARKDOWN, outputDir),
                        exportCoordinator.export(state.session, state.transcripts, ExportFormat.TXT, outputDir),
                        exportCoordinator.export(state.session, state.transcripts, ExportFormat.JSON, outputDir),
                    )

                val vaultUri = preferencesDataStore.obsidianVaultUri.first()
                val obsidianExport =
                    if (vaultUri.isNotBlank()) {
                        obsidianExporter.export(state.session, state.transcripts, vaultUri)
                    } else {
                        null
                    }

                val failure = (exports + listOfNotNull(obsidianExport)).firstOrNull { it.isFailure }?.exceptionOrNull()
                if (failure != null) {
                    _events.emit(SessionDetailEvent.Message(failure.message ?: "Export failed"))
                } else {
                    val message =
                        if (obsidianExport != null) {
                            "Exported files to ${outputDir.absolutePath} and to your Obsidian vault"
                        } else {
                            "Exported files to ${outputDir.absolutePath}"
                        }
                    _events.emit(SessionDetailEvent.Message(message))
                }
            }
        }

        fun shareLatestTranscript() {
            val state = _uiState.value as? SessionDetailUiState.Success ?: return
            viewModelScope.launch {
                val transcript = state.currentTranscript
                if (transcript == null) {
                    _events.emit(SessionDetailEvent.Message("No transcript available to share"))
                } else {
                    _events.emit(
                        SessionDetailEvent.ShareText(
                            title = state.session.title,
                            text = transcript.content,
                        ),
                    )
                }
            }
        }

        fun sendToTaskForge() {
            val state = _uiState.value as? SessionDetailUiState.Success ?: return
            viewModelScope.launch {
                val transcript = state.currentTranscript
                if (transcript == null) {
                    _events.emit(SessionDetailEvent.Message("No transcript available to send"))
                    return@launch
                }
                val enabled = preferencesDataStore.taskForgeEnabled.first()
                if (!enabled) {
                    _events.emit(SessionDetailEvent.Message("Enable external integration in Settings first"))
                    return@launch
                }
                val packageName = preferencesDataStore.taskForgePackageName.first()
                val action = preferencesDataStore.taskForgeAction.first()
                _events.emit(
                    SessionDetailEvent.SendToExternal(
                        title = state.session.title,
                        text = transcript.content,
                        packageName = packageName,
                        action = action.ifBlank { "android.intent.action.SEND" },
                    ),
                )
            }
        }

        fun shareAudioFile() {
            val state = _uiState.value as? SessionDetailUiState.Success ?: return
            viewModelScope.launch {
                val audioPath = state.session.audioFilePath
                val audioFile = File(audioPath)
                if (!audioFile.exists()) {
                    _events.emit(SessionDetailEvent.Message("Audio file is no longer available"))
                } else {
                    _events.emit(
                        SessionDetailEvent.ShareFile(
                            title = state.session.title,
                            path = audioPath,
                            mimeType = audioMimeTypeFor(audioFile.extension),
                        ),
                    )
                }
            }
        }

        fun togglePlayback() {
            val state = _uiState.value as? SessionDetailUiState.Success ?: return
            viewModelScope.launch {
                if (state.isPlaying) {
                    audioPlayer.pause()
                } else {
                    audioPlayer
                        .play(state.session.audioFilePath)
                        .onFailure {
                            _events.emit(SessionDetailEvent.Message(it.message ?: "Playback failed"))
                        }
                }
            }
        }

        fun seekPlayback(positionMs: Long) {
            val state = _uiState.value as? SessionDetailUiState.Success ?: return
            viewModelScope.launch {
                playbackSeekMutex.withLock {
                    val currentPlayback = audioPlayer.playbackState.value
                    if (currentPlayback.filePath == state.session.audioFilePath) {
                        audioPlayer.seekTo(positionMs)
                    } else {
                        audioPlayer
                            .prepare(state.session.audioFilePath, positionMs)
                            .onFailure {
                                _events.emit(SessionDetailEvent.Message(it.message ?: "Playback failed"))
                            }
                    }
                }
            }
        }

        fun stopPlayback() {
            audioPlayer.stop()
        }

        fun skipBackward() {
            val state = _uiState.value as? SessionDetailUiState.Success ?: return
            seekPlayback((state.playbackPositionMs - 10_000L).coerceAtLeast(0L))
        }

        fun skipForward() {
            val state = _uiState.value as? SessionDetailUiState.Success ?: return
            seekPlayback((state.playbackPositionMs + 10_000L).coerceAtMost(state.playbackDurationMs))
        }

        fun cycleSpeed() {
            val speeds = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
            val current = playbackSpeedFlow.value
            val nextIndex = (speeds.indexOf(current) + 1).mod(speeds.size)
            val next = speeds[nextIndex]
            playbackSpeedFlow.value = next
            audioPlayer.setPlaybackSpeed(next)
        }

        fun renameSession(newTitle: String) {
            val trimmed = newTitle.trim()
            if (trimmed.isBlank()) return
            viewModelScope.launch {
                val session = sessionDao.getSessionByIdOnce(sessionId) ?: return@launch
                sessionDao.updateSession(
                    session.copy(
                        title = trimmed,
                        updatedAt = System.currentTimeMillis(),
                    ),
                )
                renamePromptDismissed.value = true
                _events.emit(SessionDetailEvent.Message("Recording renamed"))
            }
        }

        fun saveTags(tags: List<String>) {
            // normalizeInput also splits on comma/semicolon so a pasted "a, b" draft becomes two tags.
            val normalizedTags = tags.flatMap(TagsCodec::normalizeInput).distinct()
            viewModelScope.launch {
                val session = sessionDao.getSessionByIdOnce(sessionId) ?: return@launch
                sessionDao.updateSession(
                    session.copy(
                        tags = TagsCodec.encode(normalizedTags),
                        updatedAt = System.currentTimeMillis(),
                    ),
                )
                tagSuggestionState.value = TagSuggestionUiState.Idle
                _events.emit(
                    SessionDetailEvent.Message(
                        if (normalizedTags.isEmpty()) "Tags cleared" else "Saved ${normalizedTags.size} tags",
                    ),
                )
            }
        }

        fun suggestTags() {
            val state = _uiState.value as? SessionDetailUiState.Success ?: return
            val transcriptText = state.currentTranscript?.content ?: state.originalTranscript?.content
            if (transcriptText.isNullOrBlank()) {
                viewModelScope.launch {
                    _events.emit(SessionDetailEvent.Message("Transcribe this recording before suggesting tags"))
                }
                return
            }

            viewModelScope.launch {
                tagSuggestionState.value = TagSuggestionUiState.Loading
                tagSuggestionService
                    .suggestTags(
                        title = state.session.title,
                        transcriptText = transcriptText,
                        existingTags = state.session.tags,
                    ).fold(
                        onSuccess = { suggestedTags ->
                            tagSuggestionState.value = TagSuggestionUiState.Success(suggestedTags)
                        },
                        onFailure = { error ->
                            tagSuggestionState.value =
                                TagSuggestionUiState.Error(error.message ?: "Failed to suggest tags")
                        },
                    )
            }
        }

        fun clearTagSuggestionState() {
            tagSuggestionState.value = TagSuggestionUiState.Idle
        }

        fun extractTasks() {
            val state = _uiState.value as? SessionDetailUiState.Success ?: return
            val transcriptText =
                state.currentTranscript?.content ?: state.originalTranscript?.content
            if (transcriptText.isNullOrBlank()) {
                viewModelScope.launch {
                    _events.emit(SessionDetailEvent.Message("Transcribe this recording before extracting tasks"))
                }
                return
            }
            viewModelScope.launch {
                isExtractingTasks.value = true
                taskExtractionService
                    .extractTasks(sessionId, transcriptText)
                    .fold(
                        onSuccess = { tasks ->
                            val entities =
                                tasks.map { task ->
                                    dev.scrybe.core.database.SessionTaskEntity(
                                        id = task.id,
                                        sessionId = task.sessionId,
                                        text = task.text,
                                        assignee = task.assignee,
                                        dueLabel = task.dueLabel,
                                        isDone = task.isDone,
                                        createdAt = task.createdAt.toEpochMilli(),
                                    )
                                }
                            sessionTaskDao.insertTasks(entities)
                            _events.emit(
                                SessionDetailEvent.Message(
                                    if (tasks.isEmpty()) "No tasks found" else "Extracted ${tasks.size} task${if (tasks.size == 1) "" else "s"}",
                                ),
                            )
                        },
                        onFailure = { error ->
                            Log.e(TAG, "Task extraction failed for session $sessionId", error)
                            _events.emit(SessionDetailEvent.Message(error.message ?: "Task extraction failed"))
                        },
                    )
                isExtractingTasks.value = false
            }
        }

        fun toggleTaskDone(taskId: String) {
            val state = _uiState.value as? SessionDetailUiState.Success ?: return
            val task = state.tasks.firstOrNull { it.id == taskId } ?: return
            viewModelScope.launch {
                sessionTaskDao.updateIsDone(taskId, !task.isDone)
            }
        }

        fun addTask(text: String) {
            val trimmed = text.trim()
            if (trimmed.isBlank()) return
            viewModelScope.launch {
                val entity =
                    dev.scrybe.core.database.SessionTaskEntity(
                        id =
                            java.util.UUID
                                .randomUUID()
                                .toString(),
                        sessionId = sessionId,
                        text = trimmed,
                        assignee = null,
                        dueLabel = null,
                        isDone = false,
                        createdAt =
                            java.time.Instant
                                .now()
                                .toEpochMilli(),
                    )
                sessionTaskDao.insertTasks(listOf(entity))
            }
        }

        fun fetchSpeakerInfo() {
            viewModelScope.launch {
                isFetchingSpeakerInfo.value = true
                sessionTranscriptionCoordinator
                    .fetchSpeakerInfo(sessionId)
                    .onSuccess { speakerCount ->
                        _events.emit(
                            SessionDetailEvent.Message(
                                if (speakerCount > 0) {
                                    "Retrieved speaker info for $speakerCount speaker${if (speakerCount == 1) "" else "s"}"
                                } else {
                                    "No distinct speakers were detected"
                                },
                            ),
                        )
                    }.onFailure {
                        _events.emit(SessionDetailEvent.Message(it.message ?: "Unable to retrieve speaker info"))
                    }
                isFetchingSpeakerInfo.value = false
            }
        }

        fun assignPersonToSpeaker(
            speakerId: String,
            personId: String?,
        ) {
            viewModelScope.launch {
                speakerSegmentDao.updatePersonId(sessionId, speakerId, personId)
                confirmSpeaker(speakerId, personId)
            }
        }

        /**
         * A speaker you named: the "matched by voice" mark comes off, and the person's voiceprint
         * learns this voice, so their later recordings can be matched by voice (Rich, Dec 27).
         */
        private suspend fun confirmSpeaker(
            speakerId: String,
            personId: String?,
        ) {
            speakerSegmentDao.updateSpeakerLabel(sessionId, speakerId, null)
            if (personId == null) return
            val voice = sessionVoiceStore.load(sessionId)[speakerId] ?: return
            val person = personDao.getPersonOnce(personId) ?: return
            val learned = Voiceprints.addVoice(Voiceprints.decode(person.voiceEmbeddingJson), voice)
            personDao.updateVoiceprint(personId, Voiceprints.encode(learned))
        }

        fun createPersonAndAssign(
            speakerId: String,
            name: String,
        ) {
            val trimmed = name.trim()
            if (trimmed.isBlank()) return
            viewModelScope.launch {
                val person =
                    dev.scrybe.core.database.PersonEntity(
                        id =
                            java.util.UUID
                                .randomUUID()
                                .toString(),
                        name = trimmed,
                        voiceEmbeddingJson = null,
                        createdAt = System.currentTimeMillis(),
                    )
                personDao.insertPerson(person)
                speakerSegmentDao.updatePersonId(sessionId, speakerId, person.id)
                confirmSpeaker(speakerId, person.id)
            }
        }

        fun mergeSpeakers(
            sourceSpeakerId: String,
            targetSpeakerId: String,
        ) {
            viewModelScope.launch {
                val segments = speakerSegmentDao.getSegmentsOnce(sessionId)
                val sourceSegment = segments.firstOrNull { it.speakerId == sourceSpeakerId }
                val targetSegment = segments.firstOrNull { it.speakerId == targetSpeakerId }
                speakerSegmentDao.mergeSpeakerId(sessionId, sourceSpeakerId, targetSpeakerId)
                val finalLabel = targetSegment?.speakerLabel ?: sourceSegment?.speakerLabel
                val finalPersonId = targetSegment?.personId ?: sourceSegment?.personId
                speakerSegmentDao.updateSpeakerLabel(sessionId, targetSpeakerId, finalLabel)
                speakerSegmentDao.updatePersonId(sessionId, targetSpeakerId, finalPersonId)
            }
        }

        fun splitSpeakerAt(
            speakerId: String,
            splitAtMs: Long,
        ) {
            viewModelScope.launch {
                val segments = speakerSegmentDao.getSegmentsOnce(sessionId)
                val target =
                    segments.firstOrNull { it.speakerId == speakerId && it.startMs < splitAtMs && splitAtMs < it.endMs }
                        ?: return@launch
                val maxSpeakerNum =
                    segments
                        .mapNotNull { it.speakerId.removePrefix("SPEAKER_").toIntOrNull() }
                        .maxOrNull() ?: 1
                val newSpeakerId = "SPEAKER_${maxSpeakerNum + 1}"
                speakerSegmentDao.deleteSegmentById(target.id)
                speakerSegmentDao.insertSegments(
                    listOf(
                        target.copy(id = UUID.randomUUID().toString(), endMs = splitAtMs),
                        target.copy(
                            id = UUID.randomUUID().toString(),
                            speakerId = newSpeakerId,
                            speakerLabel = null,
                            personId = null,
                            startMs = splitAtMs,
                        ),
                    ),
                )
            }
        }

        fun saveTranscriptEdit(content: String) {
            val trimmed = content.trim()
            if (trimmed.isBlank()) return
            viewModelScope.launch {
                val existingEdited = transcriptDao.getLatestTranscriptByType(sessionId, TranscriptType.EDITED.name)
                val rawTranscript = transcriptDao.getLatestTranscriptByType(sessionId, TranscriptType.RAW.name)
                if (rawTranscript == null) {
                    _events.emit(SessionDetailEvent.Message("Transcribe this record before editing"))
                    return@launch
                }

                transcriptDao.insertTranscript(
                    TranscriptEntity(
                        id =
                            existingEdited?.id ?: java.util.UUID
                                .randomUUID()
                                .toString(),
                        sessionId = sessionId,
                        content = trimmed,
                        type = TranscriptType.EDITED.name,
                        sourceTranscriptId = rawTranscript.id,
                        providerType = rawTranscript.providerType,
                        transformProfileId = null,
                        transformRunId = null,
                        createdAt = System.currentTimeMillis(),
                    ),
                )

                val session = sessionDao.getSessionByIdOnce(sessionId) ?: return@launch
                sessionDao.updateSession(
                    session.copy(
                        status = SessionStatus.EDITED.name,
                        updatedAt = System.currentTimeMillis(),
                    ),
                )
                _events.emit(SessionDetailEvent.Message("Transcript saved"))
            }
        }

        fun deleteTranscript(transcriptId: String) {
            viewModelScope.launch {
                val transcript = transcriptDao.getTranscriptById(transcriptId) ?: return@launch
                val allTranscripts = transcriptDao.getTranscriptsForSession(sessionId).first()
                when (TranscriptType.valueOf(transcript.type)) {
                    TranscriptType.RAW -> {
                        allTranscripts.forEach { item ->
                            item.transformRunId?.let { transformRunDao.deleteRun(it) }
                        }
                        transformRunDao.deleteRunsForSession(sessionId)
                        transcriptDao.deleteTranscriptsForSession(sessionId)
                    }

                    TranscriptType.EDITED -> {
                        val dependentTransforms =
                            allTranscripts.filter { item ->
                                item.type == TranscriptType.TRANSFORMED.name && item.sourceTranscriptId == transcript.id
                            }
                        dependentTransforms.forEach { item ->
                            transcriptDao.deleteTranscript(item.id)
                            item.transformRunId?.let { transformRunDao.deleteRun(it) }
                        }
                        transcriptDao.deleteTranscript(transcriptId)
                    }

                    TranscriptType.TRANSFORMED -> {
                        transcriptDao.deleteTranscript(transcriptId)
                        transcript.transformRunId?.let { transformRunDao.deleteRun(it) }
                    }
                }

                val remaining = transcriptDao.getTranscriptsForSession(sessionId).first()
                val session = sessionDao.getSessionByIdOnce(sessionId) ?: return@launch
                val nextStatus =
                    when {
                        remaining.any { it.type == TranscriptType.EDITED.name } -> SessionStatus.EDITED
                        remaining.any { it.type == TranscriptType.RAW.name } -> SessionStatus.TRANSCRIBED
                        session.status == SessionStatus.FAILED.name -> SessionStatus.FAILED
                        else -> SessionStatus.RECORDED
                    }
                sessionDao.updateSession(
                    session.copy(
                        status = nextStatus.name,
                        updatedAt = System.currentTimeMillis(),
                    ),
                )

                val message =
                    when (TranscriptType.valueOf(transcript.type)) {
                        TranscriptType.TRANSFORMED -> "Transformation deleted"
                        TranscriptType.EDITED -> "Edited transcript deleted"
                        TranscriptType.RAW -> "Transcript deleted"
                    }
                _events.emit(SessionDetailEvent.Message(message))
            }
        }

        fun dismissRenamePrompt() {
            renamePromptDismissed.value = true
        }

        fun moveToFolder(folderId: String?) {
            viewModelScope.launch {
                sessionDao.moveSessionsToFolder(listOf(sessionId), folderId, System.currentTimeMillis())
            }
        }

        fun createFolderAndMove(name: String) {
            viewModelScope.launch {
                val folder =
                    FolderEntity(
                        id = UUID.randomUUID().toString(),
                        name = name.trim(),
                        parentFolderId = null,
                        createdAt = System.currentTimeMillis(),
                    )
                folderDao.insertFolder(folder)
                sessionDao.moveSessionsToFolder(listOf(sessionId), folder.id, System.currentTimeMillis())
            }
        }

        fun deleteSession() {
            viewModelScope.launch {
                val session = sessionDao.getSessionByIdOnce(sessionId) ?: return@launch
                runCatching {
                    deleteAudioFileIfSafe(session.audioFilePath)
                    transcriptDao.deleteTranscriptsForSession(sessionId)
                    transformRunDao.deleteRunsForSession(sessionId)
                    sessionDao.deleteSession(sessionId)
                    diarizationDebugStore.delete(sessionId)
                }.onSuccess {
                    _events.emit(SessionDetailEvent.NavigateBack)
                }.onFailure {
                    _events.emit(SessionDetailEvent.Message(it.message ?: "Unable to delete record"))
                }
            }
        }

        suspend fun suggestTitle(): String? {
            val state = _uiState.value as? SessionDetailUiState.Success ?: return null
            val transcriptText = state.currentTranscript?.content ?: state.originalTranscript?.content
            if (transcriptText.isNullOrBlank()) return null
            return autoRenameService.suggestTitle(transcriptText, state.session.title).getOrNull()
        }

        fun aiRename() {
            val state = _uiState.value as? SessionDetailUiState.Success ?: return
            val transcriptText =
                state.currentTranscript?.content ?: state.originalTranscript?.content
            if (transcriptText.isNullOrBlank()) {
                viewModelScope.launch {
                    _events.emit(SessionDetailEvent.Message("Transcribe this recording before AI renaming"))
                }
                return
            }
            viewModelScope.launch {
                autoRenameService.suggestTitle(transcriptText, state.session.title).fold(
                    onSuccess = { newTitle ->
                        val session = sessionDao.getSessionByIdOnce(sessionId) ?: return@launch
                        sessionDao.updateSession(
                            session.copy(
                                title = newTitle,
                                updatedAt = System.currentTimeMillis(),
                            ),
                        )
                        _events.emit(SessionDetailEvent.Message("Recording renamed to \"$newTitle\""))
                    },
                    onFailure = {
                        _events.emit(SessionDetailEvent.Message(it.message ?: "AI rename failed"))
                    },
                )
            }
        }

        fun analyzeRecording() {
            val state = _uiState.value as? SessionDetailUiState.Success ?: return
            val transcriptText =
                state.currentTranscript?.content?.takeIf { it.isNotBlank() }
                    ?: run {
                        viewModelScope.launch { _events.emit(SessionDetailEvent.Message("Transcribe this recording before analyzing")) }
                        return
                    }
            _analysisSuggestion.value = AnalysisSuggestionState(isLoading = true)
            viewModelScope.launch {
                val titleDeferred = async { autoRenameService.suggestTitle(transcriptText, state.session.title) }
                val tagsDeferred =
                    async {
                        tagSuggestionService.suggestTags(state.session.title, transcriptText, state.session.tags)
                    }
                val modeDeferred = async { modeSuggestionService.suggestMode(transcriptText) }
                _analysisSuggestion.value =
                    AnalysisSuggestionState(
                        suggestedTitle = titleDeferred.await().getOrNull(),
                        suggestedTags = tagsDeferred.await().getOrNull() ?: emptyList(),
                        suggestedMode = modeDeferred.await().getOrNull(),
                    )
            }
        }

        fun acceptTitleSuggestion() {
            val title = _analysisSuggestion.value?.suggestedTitle?.takeIf { it.isNotBlank() } ?: return
            renameSession(title)
        }

        fun acceptTagsSuggestion() {
            val tags = _analysisSuggestion.value?.suggestedTags?.takeIf { it.isNotEmpty() } ?: return
            saveTags(tags)
        }

        val customTypes: StateFlow<List<CustomRecordingTypeEntity>> =
            customRecordingTypeDao
                .getAll()
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

        /** Reassigns this recording's type: a built-in mode, or a custom type (mode = CUSTOM). */
        fun setRecordingType(
            mode: RecordingMode,
            customTypeId: String? = null,
        ) {
            viewModelScope.launch {
                val session = sessionDao.getSessionByIdOnce(sessionId) ?: return@launch
                sessionDao.updateSession(
                    session.copy(
                        mode = if (customTypeId != null) RecordingMode.CUSTOM.name else mode.name,
                        customTypeId = customTypeId,
                        updatedAt = System.currentTimeMillis(),
                    ),
                )
            }
        }

        /** Updates the location label in place (blank clears it); coordinates are kept. */
        fun updateLocationLabel(label: String) {
            viewModelScope.launch {
                val session = sessionDao.getSessionByIdOnce(sessionId) ?: return@launch
                sessionDao.updateLocation(
                    id = sessionId,
                    lat = session.locationLat,
                    lng = session.locationLng,
                    label = label.trim().ifBlank { null },
                    updatedAt = System.currentTimeMillis(),
                )
            }
        }

        fun acceptModeSuggestion() {
            val mode = _analysisSuggestion.value?.suggestedMode ?: return
            viewModelScope.launch {
                val session = sessionDao.getSessionByIdOnce(sessionId) ?: return@launch
                sessionDao.updateSession(session.copy(mode = mode.name, updatedAt = System.currentTimeMillis()))
            }
        }

        fun dismissAnalysis() {
            _analysisSuggestion.value = null
        }

        override fun onCleared() {
            audioPlayer.stop()
            super.onCleared()
        }

        private val json = Json { ignoreUnknownKeys = true }

        private companion object {
            const val TAG = "SessionDetailViewModel"
            val DEFAULT_TITLE_PREFIX = "Recording "
            val RENAME_PROMPT_WINDOW: Duration = Duration.ofMinutes(10)

            fun audioMimeTypeFor(extension: String): String =
                when (extension.lowercase()) {
                    "m4a", "mp4" -> "audio/mp4"
                    "ogg" -> "audio/ogg"
                    "webm" -> "audio/webm"
                    else -> "audio/*"
                }

            fun shouldPromptForRename(
                session: RecordingSession,
                showRenameAfterRecording: Boolean,
                renamePromptDismissed: Boolean,
            ): Boolean {
                if (!showRenameAfterRecording || renamePromptDismissed) return false
                if (!session.title.startsWith(DEFAULT_TITLE_PREFIX)) return false
                return Duration.between(session.createdAt, Instant.now()) <= RENAME_PROMPT_WINDOW
            }
        }

        private suspend fun deleteAudioFileIfSafe(audioFilePath: String) {
            if (sessionDao.countSessionsByAudioFilePath(audioFilePath) > 1) {
                return
            }
            File(audioFilePath).takeIf { it.exists() }?.delete()
        }
    }
