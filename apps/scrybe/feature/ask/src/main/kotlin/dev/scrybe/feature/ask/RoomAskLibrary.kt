package dev.scrybe.feature.ask

import dev.scrybe.core.ask.AskLibrary
import dev.scrybe.core.ask.AskPassage
import dev.scrybe.core.ask.AskRecording
import dev.scrybe.core.ask.AskTask
import dev.scrybe.core.ask.PassageSearchMethod
import dev.scrybe.core.ask.PassageSearchResult
import dev.scrybe.core.ask.WordSearch
import dev.scrybe.core.common.TagsCodec
import dev.scrybe.core.database.PersonDao
import dev.scrybe.core.database.RecordingSessionDao
import dev.scrybe.core.database.RecordingSessionEntity
import dev.scrybe.core.database.SessionTaskDao
import dev.scrybe.core.database.SessionTaskEntity
import dev.scrybe.core.database.SpeakerSegmentDao
import dev.scrybe.core.database.TranscriptDao
import dev.scrybe.core.localai.SearchByMeaning
import dev.scrybe.core.localai.SearchableLibrarySource
import dev.scrybe.core.localai.SearchableRecording
import dev.scrybe.core.localai.TranscriptPiece
import dev.scrybe.core.localai.searchTranscriptOf
import dev.scrybe.core.localai.transcriptPiecesOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.withContext
import java.util.UUID
import javax.inject.Inject

/**
 * The Scrybe database and search by meaning as Ask's tools see them. Reads, and adds a task when asked.
 *
 * Passages come from the same vectors (and on-phone cache) as the Capture screen's search by
 * meaning, so the library is described to it exactly as Capture describes it: every recording,
 * with the transcript text [searchTranscriptOf] picks. When search by meaning can't run (no
 * embedding model downloaded and no cloud route), passages are found by their words instead.
 */
class RoomAskLibrary
    @Inject
    constructor(
        private val sessionDao: RecordingSessionDao,
        private val transcriptDao: TranscriptDao,
        private val segmentDao: SpeakerSegmentDao,
        private val personDao: PersonDao,
        private val taskDao: SessionTaskDao,
        private val searchByMeaning: SearchByMeaning,
    ) : AskLibrary,
        SearchableLibrarySource {
        override suspend fun searchableRecordings(): List<SearchableRecording> =
            withContext(Dispatchers.IO) {
                val texts = transcriptTexts()
                sessionDao.getAllSessionsOnce().map { session ->
                    SearchableRecording(
                        id = session.id,
                        title = session.title,
                        tags = TagsCodec.decode(session.tags),
                        transcript = texts[session.id].orEmpty(),
                    )
                }
            }

        override fun changes(): Flow<Unit> = combine(sessionDao.getAllSessions(), transcriptDao.getAllTranscripts()) { _, _ -> }

        override suspend fun recordings(): List<AskRecording> =
            withContext(Dispatchers.IO) {
                val sessions = sessionDao.getAllSessionsOnce()
                val texts = transcriptTexts()
                val names = personDao.getAllPersonsOnce().associate { it.id to it.name }
                val peopleBySession =
                    segmentDao
                        .getAllSegmentsOnce()
                        .filter { it.personId != null }
                        .groupBy { it.sessionId }
                        .mapValues { (_, segments) -> segments.mapNotNull { names[it.personId] }.distinct() }
                val openTasks =
                    taskDao
                        .getAllTasksOnce()
                        .filter { !it.isDone }
                        .groupingBy { it.sessionId }
                        .eachCount()
                sessions.map { session ->
                    AskRecording(
                        id = session.id,
                        title = session.title,
                        createdAtMs = session.createdAt,
                        durationMs = session.durationMs,
                        tags = TagsCodec.decode(session.tags),
                        people = peopleBySession[session.id].orEmpty(),
                        openTaskCount = openTasks[session.id] ?: 0,
                        hasTranscript = !texts[session.id].isNullOrBlank(),
                    )
                }
            }

        override suspend fun searchPassages(
            query: String,
            limit: Int,
        ): PassageSearchResult {
            val (sessions, texts) =
                withContext(Dispatchers.IO) { sessionDao.getAllSessionsOnce() to transcriptTexts() }
            val searchable =
                sessions.map { session ->
                    SearchableRecording(
                        id = session.id,
                        title = session.title,
                        tags = TagsCodec.decode(session.tags),
                        transcript = texts[session.id].orEmpty(),
                    )
                }
            val sessionsById = sessions.associateBy { it.id }
            val matches = if (searchByMeaning.isAvailable()) searchByMeaning.passages(query, searchable, limit) else null
            if (matches != null) {
                val piecesCache = HashMap<String, List<TranscriptPiece>>()
                val passages =
                    matches.mapNotNull { match ->
                        val session = sessionsById[match.recordingId] ?: return@mapNotNull null
                        val pieces = piecesCache.getOrPut(session.id) { transcriptPiecesOf(texts[session.id].orEmpty()) }
                        pieces.getOrNull(match.pieceIndex)?.let { passageOf(session, match.pieceIndex, it) }
                    }
                return PassageSearchResult(passages, PassageSearchMethod.MEANING)
            }
            val everyPiece =
                sessions.flatMap { session ->
                    transcriptPiecesOf(texts[session.id].orEmpty()).mapIndexed { index, piece -> passageOf(session, index, piece) }
                }
            return PassageSearchResult(WordSearch.rank(query, everyPiece, limit), PassageSearchMethod.WORDS)
        }

        override suspend fun transcript(recordingId: String): List<AskPassage> =
            withContext(Dispatchers.IO) {
                val session = sessionDao.getSessionByIdOnce(recordingId) ?: return@withContext emptyList()
                val text =
                    transcriptDao
                        .getAllTranscriptsOnce()
                        .filter { it.sessionId == recordingId }
                        .let { searchTranscriptOf(it, { t -> t.type }, { t -> t.createdAt }, { t -> t.content }) }
                        .orEmpty()
                transcriptPiecesOf(text).mapIndexed { index, piece -> passageOf(session, index, piece) }
            }

        override suspend fun tasks(): List<AskTask> =
            withContext(Dispatchers.IO) {
                taskDao.getAllTasksOnce().map { task ->
                    AskTask(
                        id = task.id,
                        recordingId = task.sessionId,
                        text = task.text,
                        assignee = task.assignee?.takeIf { it.isNotBlank() },
                        dueLabel = task.dueLabel?.takeIf { it.isNotBlank() },
                        isDone = task.isDone,
                    )
                }
            }

        override suspend fun addTask(
            recordingId: String,
            text: String,
            assignee: String?,
            dueLabel: String?,
        ): AskTask? =
            withContext(Dispatchers.IO) {
                if (sessionDao.getSessionByIdOnce(recordingId) == null) return@withContext null
                val entity =
                    SessionTaskEntity(
                        id = UUID.randomUUID().toString(),
                        sessionId = recordingId,
                        text = text,
                        assignee = assignee,
                        dueLabel = dueLabel,
                        createdAt = System.currentTimeMillis(),
                    )
                taskDao.insertTasks(listOf(entity))
                AskTask(entity.id, recordingId, text, assignee, dueLabel, isDone = false)
            }

        private suspend fun transcriptTexts(): Map<String, String> =
            transcriptDao
                .getAllTranscriptsOnce()
                .groupBy { it.sessionId }
                .mapValues { (_, values) -> searchTranscriptOf(values, { it.type }, { it.createdAt }, { it.content }).orEmpty() }

        private fun passageOf(
            session: RecordingSessionEntity,
            index: Int,
            piece: TranscriptPiece,
        ) = AskPassage(
            recordingId = session.id,
            pieceIndex = index,
            text = piece.text,
            startMs = estimatedStartMs(session.durationMs, piece),
        )

        companion object {
            /**
             * Where a piece roughly starts in the audio, from how far into the text it starts.
             * Speech pace varies, so this is shown as "about"; null when the length is unknown.
             */
            fun estimatedStartMs(
                durationMs: Long,
                piece: TranscriptPiece,
            ): Long? {
                if (durationMs <= 0L || piece.totalChars <= 0) return null
                return durationMs * piece.startChar / piece.totalChars
            }
        }
    }
