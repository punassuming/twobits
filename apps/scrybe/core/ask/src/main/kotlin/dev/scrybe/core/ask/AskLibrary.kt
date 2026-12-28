package dev.scrybe.core.ask

/** What Ask knows about one recording, without its transcript. */
data class AskRecording(
    val id: String,
    val title: String,
    val createdAtMs: Long,
    val durationMs: Long,
    val tags: List<String>,
    /** Names of the people assigned to its speakers. */
    val people: List<String>,
    val openTaskCount: Int,
    val hasTranscript: Boolean,
)

/**
 * One piece of a recording's transcript, as search by meaning cuts it. [startMs] is roughly where
 * the piece starts in the audio, or null when that isn't known.
 */
data class AskPassage(
    val recordingId: String,
    val pieceIndex: Int,
    val text: String,
    val startMs: Long?,
)

/** A task found in a recording, or added by hand. */
data class AskTask(
    val id: String,
    val recordingId: String,
    val text: String,
    val assignee: String?,
    val dueLabel: String?,
    val isDone: Boolean,
)

/** How passages were found: by meaning (vectors) or, when that can't run, by the words themselves. */
enum class PassageSearchMethod { MEANING, WORDS }

data class PassageSearchResult(
    val passages: List<AskPassage>,
    val method: PassageSearchMethod,
)

/**
 * The person's library as Ask's tools read it. The one change an Ask run can make is adding a
 * task, when you ask for one; it can't change or delete a recording, a task or a person.
 */
interface AskLibrary {
    /** Every recording, newest first. */
    suspend fun recordings(): List<AskRecording>

    /** The transcript passages closest to [query], best first, at most [limit]. */
    suspend fun searchPassages(
        query: String,
        limit: Int,
    ): PassageSearchResult

    /** Every piece of one recording's transcript, in order; empty when it has none. */
    suspend fun transcript(recordingId: String): List<AskPassage>

    /** Every task, open and done. */
    suspend fun tasks(): List<AskTask>

    /** Adds an open task to a recording; null when this library can't add tasks. */
    suspend fun addTask(
        recordingId: String,
        text: String,
        assignee: String?,
        dueLabel: String?,
    ): AskTask? = null
}
