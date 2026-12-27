package dev.scrybe.core.ask

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.twobits.agent.AgentTool
import com.twobits.agent.Evidence
import com.twobits.agent.EvidenceStore
import com.twobits.agent.NewEvidence
import com.twobits.agent.Schema
import com.twobits.agent.ToolContext
import com.twobits.agent.ToolOutcome
import com.twobits.agent.ToolSpec
import com.twobits.agent.stringArg
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Collections
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/** What an answer's citation points at: a moment in a recording, or one of its tasks. */
data class AskCitation(
    val recordingId: String,
    val recordingTitle: String,
    val recordedAtMs: Long,
    /** Roughly where the passage starts in the audio; null for a task or when unknown. */
    val startMs: Long?,
    /** The words the citation rests on, cut for display. */
    val quote: String,
    val isTask: Boolean = false,
)

/**
 * Everything the tools of one run share: the library, the short refs the model uses for
 * recordings (r1, r2…) and the citation behind each evidence id a tool handed out.
 */
internal class AskRunContext(
    val library: AskLibrary,
    val zone: ZoneId,
) {
    private val refLock = Any()
    private val refById = LinkedHashMap<String, String>()
    private val idByRef = HashMap<String, String>()
    private val citationsByUrl = ConcurrentHashMap<String, AskCitation>()
    private val recordingsMutex = Mutex()
    private var recordingsCache: List<AskRecording>? = null
    private val transcriptCache = ConcurrentHashMap<String, List<AskPassage>>()
    private val added = Collections.synchronizedList(ArrayList<AskAddedTask>())

    /**
     * Held while a create_task call checks the cap and duplicates and adds its task, because the
     * harness runs batched calls side by side and two identical calls must not both add one.
     */
    val taskMutex = Mutex()

    fun recordAdded(task: AskAddedTask) {
        added += task
    }

    fun addedTasks(): List<AskAddedTask> = synchronized(added) { added.toList() }

    fun refFor(recordingId: String): String =
        synchronized(refLock) {
            refById.getOrPut(recordingId) {
                "r${refById.size + 1}".also { idByRef[it] = recordingId }
            }
        }

    fun idForRef(ref: String?): String? = ref?.trim()?.lowercase()?.let { synchronized(refLock) { idByRef[it] } }

    suspend fun recordings(): List<AskRecording> =
        recordingsMutex.withLock {
            recordingsCache ?: library.recordings().also { recordingsCache = it }
        }

    suspend fun recording(id: String): AskRecording? = recordings().firstOrNull { it.id == id }

    suspend fun transcript(recordingId: String): List<AskPassage> = transcriptCache[recordingId] ?: library.transcript(recordingId).also { transcriptCache[recordingId] = it }

    fun citationFor(record: Evidence): AskCitation? = citationsByUrl[record.url]

    fun addPassage(
        evidence: EvidenceStore,
        source: String,
        passage: AskPassage,
        recording: AskRecording,
    ): Evidence {
        val url = "scrybe://recording/${passage.recordingId}/part/${passage.pieceIndex}"
        citationsByUrl.putIfAbsent(
            url,
            AskCitation(
                recordingId = recording.id,
                recordingTitle = recording.title,
                recordedAtMs = recording.createdAtMs,
                startMs = passage.startMs,
                quote = passage.text.take(MAX_QUOTE_CHARS),
            ),
        )
        return evidence.add(
            NewEvidence(
                source = source,
                title = recording.title,
                url = url,
                date = dateOf(recording.createdAtMs),
                snippet = passage.text,
            ),
        )
    }

    /** A recording as a whole, for answers about when or what was recorded. */
    fun addRecording(
        evidence: EvidenceStore,
        source: String,
        recording: AskRecording,
    ): Evidence {
        val url = "scrybe://recording/${recording.id}"
        val summary = listOfNotNull(dateOf(recording.createdAtMs), recording.tags.takeIf { it.isNotEmpty() }?.joinToString(", ")).joinToString(" \u00b7 ")
        citationsByUrl.putIfAbsent(
            url,
            AskCitation(
                recordingId = recording.id,
                recordingTitle = recording.title,
                recordedAtMs = recording.createdAtMs,
                startMs = null,
                quote = summary.take(MAX_QUOTE_CHARS),
            ),
        )
        return evidence.add(NewEvidence(source = source, title = recording.title, url = url, date = dateOf(recording.createdAtMs), snippet = summary))
    }

    fun addTask(
        evidence: EvidenceStore,
        source: String,
        task: AskTask,
        recording: AskRecording?,
    ): Evidence {
        val url = "scrybe://task/${task.id}"
        citationsByUrl.putIfAbsent(
            url,
            AskCitation(
                recordingId = task.recordingId,
                recordingTitle = recording?.title.orEmpty(),
                recordedAtMs = recording?.createdAtMs ?: 0L,
                startMs = null,
                quote = task.text.take(MAX_QUOTE_CHARS),
                isTask = true,
            ),
        )
        return evidence.add(NewEvidence(source = source, title = "Task: ${task.text}", url = url, snippet = task.text))
    }

    fun dateOf(ms: Long): String = DAY.format(Instant.ofEpochMilli(ms).atZone(zone))

    fun dayOf(ms: Long): LocalDate = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()

    companion object {
        const val MAX_QUOTE_CHARS = 280
        private val DAY = DateTimeFormatter.ofPattern("yyyy-MM-dd EEE", Locale.US)

        /** "12:30" or "1:02:30", for where a passage starts. */
        fun clock(ms: Long): String {
            val total = ms / 1000
            val h = total / 3600
            val m = (total % 3600) / 60
            val s = total % 60
            return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
        }
    }
}

/** Search the whole library (or one recording) for passages about a question or topic. */
internal class SearchTranscriptsTool(
    private val run: AskRunContext,
) : AgentTool {
    override val spec =
        ToolSpec(
            name = NAME,
            description =
                "Find the transcript passages closest to a question or topic across all recordings, or within " +
                    "one recording. Returns up to $MAX_RESULTS passages, each with an evidence id to cite, the " +
                    "recording's ref, date and part number.",
            parameters =
                Schema.obj(
                    mapOf(
                        "query" to Schema.string("What to look for, in a few words or a short question"),
                        "recording" to Schema.string("Optional: a recording ref such as r2, to search only that recording"),
                    ),
                    listOf("query"),
                ),
        )

    override fun progressLabel(args: JsonObject): String = "Searching your recordings for \u201c${args.stringArg("query").orEmpty().take(LABEL_CHARS)}\u201d"

    override suspend fun call(
        args: JsonObject,
        context: ToolContext,
    ): ToolOutcome {
        val query = args.stringArg("query") ?: return ToolOutcome.Failed("query is required", retryable = true)
        val onlyRef = args.stringArg("recording")
        val onlyId =
            onlyRef?.let { ref ->
                run.idForRef(ref) ?: return ToolOutcome.Failed("Unknown recording ref $ref; use a ref a tool returned", retryable = true)
            }
        val found = run.library.searchPassages(query, if (onlyId == null) MAX_RESULTS else WIDE_RESULTS)
        val passages =
            found.passages
                .filter { onlyId == null || it.recordingId == onlyId }
                .let { list ->
                    // Within one recording, words can find what the library-wide vectors ranked low.
                    if (onlyId != null && list.size < MAX_RESULTS) {
                        (list + WordSearch.rank(query, run.transcript(onlyId), MAX_RESULTS)).distinctBy { it.pieceIndex }
                    } else {
                        list
                    }
                }.take(MAX_RESULTS)
        val results = JsonArray()
        passages.forEach { passage ->
            val recording = run.recording(passage.recordingId) ?: return@forEach
            val record = run.addPassage(context.evidence, NAME, passage, recording)
            results.add(passageJson(run, record, passage, recording, MAX_SEARCH_PASSAGE_CHARS))
        }
        val method = if (found.method == PassageSearchMethod.MEANING) "meaning" else "words"
        val result =
            JsonObject().apply {
                addProperty("method", method)
                add("passages", results)
                if (results.size() == 0) addProperty("note", "Nothing matched. Try other words, or list_recordings by date.")
            }
        val summary = "Found ${results.size()} passage${if (results.size() == 1) "" else "s"} by $method for \u201c${query.take(LABEL_CHARS)}\u201d"
        return ToolOutcome.Ok(result, summary)
    }

    companion object {
        const val NAME = "search_transcripts"
        const val MAX_RESULTS = 6
        const val WIDE_RESULTS = 40
    }
}

/** Read consecutive parts of one recording's transcript. */
internal class ReadTranscriptTool(
    private val run: AskRunContext,
) : AgentTool {
    override val spec =
        ToolSpec(
            name = NAME,
            description =
                "Read $PARTS_PER_READ consecutive parts of one recording's transcript, starting at a part number " +
                    "(1 is the start). Use it to see what was said around a passage, or to read a short recording " +
                    "whole. Each part comes with an evidence id.",
            parameters =
                Schema.obj(
                    mapOf(
                        "recording" to Schema.string("A recording ref such as r2"),
                        "part" to Schema.integer("The first part to read; 1 when left out"),
                    ),
                    listOf("recording"),
                ),
        )

    override fun progressLabel(args: JsonObject): String = "Reading a transcript"

    override suspend fun call(
        args: JsonObject,
        context: ToolContext,
    ): ToolOutcome {
        val ref = args.stringArg("recording") ?: return ToolOutcome.Failed("recording is required", retryable = true)
        val id = run.idForRef(ref) ?: return ToolOutcome.Failed("Unknown recording ref $ref; use a ref a tool returned", retryable = true)
        val recording = run.recording(id) ?: return ToolOutcome.Failed("That recording is gone", retryable = false)
        val pieces = run.transcript(id)
        if (pieces.isEmpty()) {
            return ToolOutcome.Ok(JsonObject().apply { addProperty("note", "This recording has no transcript yet.") }, "${recording.title} has no transcript")
        }
        val requested = args.get("part")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asInt ?: 1
        val first = (requested - 1).coerceIn(0, pieces.lastIndex)
        val slice = pieces.subList(first, (first + PARTS_PER_READ).coerceAtMost(pieces.size))
        val parts = JsonArray()
        slice.forEach { piece ->
            val record = run.addPassage(context.evidence, NAME, piece, recording)
            parts.add(passageJson(run, record, piece, recording))
        }
        val result =
            JsonObject().apply {
                addProperty("recording", run.refFor(id))
                addProperty("title", recording.title)
                addProperty("total_parts", pieces.size)
                add("parts", parts)
                val next = first + slice.size
                if (next < pieces.size) addProperty("next_part", next + 1)
            }
        val label = recording.title.ifBlank { "a recording" }
        return ToolOutcome.Ok(result, "Read parts ${first + 1}\u2013${first + slice.size} of $label")
    }

    companion object {
        const val NAME = "read_transcript"
        const val PARTS_PER_READ = 4
    }
}

/** List recordings by date, title, tag or person, without their transcripts. */
internal class ListRecordingsTool(
    private val run: AskRunContext,
) : AgentTool {
    override val spec =
        ToolSpec(
            name = NAME,
            description =
                "List recordings, newest first, with an evidence id to cite, ref, title, date, length, tags, people " +
                    "and open task count. " +
                    "Filter by words in the title or tags, a person's name, or a date range. Use it for questions " +
                    "about when something was recorded or what was recorded on a day.",
            parameters =
                Schema.obj(
                    mapOf(
                        "text" to Schema.string("Optional: words to find in titles or tags"),
                        "person" to Schema.string("Optional: a person's name, as assigned to a speaker"),
                        "from_date" to Schema.string("Optional: first day, YYYY-MM-DD"),
                        "to_date" to Schema.string("Optional: last day, YYYY-MM-DD"),
                    ),
                ),
        )

    override fun progressLabel(args: JsonObject): String = "Looking through your recordings"

    override suspend fun call(
        args: JsonObject,
        context: ToolContext,
    ): ToolOutcome {
        val text = args.stringArg("text")?.lowercase()
        val person = args.stringArg("person")?.lowercase()
        val from = args.stringArg("from_date")?.let { parseDay(it) ?: return badDate(it) }
        val to = args.stringArg("to_date")?.let { parseDay(it) ?: return badDate(it) }
        val matches =
            run.recordings().filter { recording ->
                val day = run.dayOf(recording.createdAtMs)
                (from == null || !day.isBefore(from)) &&
                    (to == null || !day.isAfter(to)) &&
                    (text == null || recording.title.lowercase().contains(text) || recording.tags.any { it.lowercase().contains(text) }) &&
                    (person == null || recording.people.any { it.lowercase().contains(person) })
            }
        val list = JsonArray()
        matches.take(MAX_RESULTS).forEach { recording ->
            val record = run.addRecording(context.evidence, NAME, recording)
            list.add(
                JsonObject().apply {
                    addProperty("id", record.id)
                    addProperty("ref", run.refFor(recording.id))
                    addProperty("title", recording.title)
                    addProperty("date", run.dateOf(recording.createdAtMs))
                    addProperty("minutes", (recording.durationMs / MS_PER_MINUTE).coerceAtLeast(if (recording.durationMs > 0) 1 else 0))
                    if (recording.tags.isNotEmpty()) add("tags", JsonArray().apply { recording.tags.forEach { add(it) } })
                    if (recording.people.isNotEmpty()) add("people", JsonArray().apply { recording.people.forEach { add(it) } })
                    if (recording.openTaskCount > 0) addProperty("open_tasks", recording.openTaskCount)
                    if (!recording.hasTranscript) addProperty("no_transcript", true)
                },
            )
        }
        val result =
            JsonObject().apply {
                addProperty("matched", matches.size)
                add("recordings", list)
                if (matches.size > MAX_RESULTS) addProperty("note", "Showing the newest $MAX_RESULTS; narrow the dates to see others.")
            }
        return ToolOutcome.Ok(result, "Listed ${matches.size} recording${if (matches.size == 1) "" else "s"}")
    }

    private fun badDate(value: String) = ToolOutcome.Failed("Dates must be YYYY-MM-DD, not $value", retryable = true)

    companion object {
        const val NAME = "list_recordings"
        const val MAX_RESULTS = 25
        private const val MS_PER_MINUTE = 60_000L

        fun parseDay(value: String): LocalDate? =
            try {
                LocalDate.parse(value.trim())
            } catch (_: DateTimeParseException) {
                null
            }
    }
}

/** List tasks found in recordings. */
internal class ListTasksTool(
    private val run: AskRunContext,
) : AgentTool {
    override val spec =
        ToolSpec(
            name = NAME,
            description =
                "List tasks (action items) found in recordings or added by hand, with assignee, due note and the " +
                    "recording they came from. Each task comes with an evidence id to cite.",
            parameters =
                Schema.obj(
                    mapOf(
                        "status" to Schema.string("Which tasks; open when left out", listOf("open", "done", "all")),
                        "recording" to Schema.string("Optional: a recording ref such as r2"),
                        "assignee" to Schema.string("Optional: part of the assignee's name"),
                    ),
                ),
        )

    override fun progressLabel(args: JsonObject): String = "Checking your tasks"

    override suspend fun call(
        args: JsonObject,
        context: ToolContext,
    ): ToolOutcome {
        val status = args.stringArg("status")?.lowercase() ?: "open"
        val recordingId =
            args.stringArg("recording")?.let { ref ->
                run.idForRef(ref) ?: return ToolOutcome.Failed("Unknown recording ref $ref; use a ref a tool returned", retryable = true)
            }
        val assignee = args.stringArg("assignee")?.lowercase()
        val tasks =
            run.library.tasks().filter { task ->
                (status == "all" || (status == "done") == task.isDone) &&
                    (recordingId == null || task.recordingId == recordingId) &&
                    (assignee == null || task.assignee?.lowercase()?.contains(assignee) == true)
            }
        val list = JsonArray()
        tasks.take(MAX_RESULTS).forEach { task ->
            val recording = run.recording(task.recordingId)
            val record = run.addTask(context.evidence, NAME, task, recording)
            list.add(
                JsonObject().apply {
                    addProperty("id", record.id)
                    addProperty("task", task.text)
                    task.assignee?.let { addProperty("assignee", it) }
                    task.dueLabel?.let { addProperty("due", it) }
                    addProperty("done", task.isDone)
                    if (recording != null) {
                        addProperty("recording", run.refFor(recording.id))
                        addProperty("recording_title", recording.title)
                        addProperty("recording_date", run.dateOf(recording.createdAtMs))
                    }
                },
            )
        }
        val result =
            JsonObject().apply {
                addProperty("matched", tasks.size)
                add("tasks", list)
            }
        return ToolOutcome.Ok(result, "Found ${tasks.size} task${if (tasks.size == 1) "" else "s"}")
    }

    companion object {
        const val NAME = "list_tasks"
        const val MAX_RESULTS = 25
    }
}

/**
 * Adds a task to a recording when you ask Ask to (Rich, Dec 27: the harness should be able to make
 * tasks from its reasoning). The task is saved straight away, like one added by hand, and listed
 * under the answer so you can see what was added.
 */
internal class CreateTaskTool(
    private val run: AskRunContext,
) : AgentTool {
    override val spec =
        ToolSpec(
            name = NAME,
            description =
                "Add an open task (to-do) to a recording, only when the user asks for tasks to be added. " +
                    "Returns an evidence id for the new task.",
            parameters =
                Schema.obj(
                    mapOf(
                        "recording" to Schema.string("The recording ref the task comes from, such as r2"),
                        "task" to Schema.string("The task, as a short instruction"),
                        "assignee" to Schema.string("Optional: who should do it"),
                        "due" to Schema.string("Optional: when it's due, as said, e.g. Friday"),
                    ),
                    listOf("recording", "task"),
                ),
        )

    override fun progressLabel(args: JsonObject): String = "Adding a task"

    override suspend fun call(
        args: JsonObject,
        context: ToolContext,
    ): ToolOutcome {
        val ref = args.stringArg("recording")
        val recordingId = run.idForRef(ref) ?: return ToolOutcome.Failed("Unknown recording ref $ref; use a ref a tool returned", retryable = true)
        val text =
            args
                .stringArg("task")
                ?.trim()
                ?.take(MAX_TASK_CHARS)
                ?.takeIf { it.isNotEmpty() } ?: return ToolOutcome.Failed("task is required", retryable = true)
        val assignee = args.stringArg("assignee")?.trim()?.takeIf { it.isNotEmpty() }
        val due = args.stringArg("due")?.trim()?.takeIf { it.isNotEmpty() }
        val recording = run.recording(recordingId) ?: return ToolOutcome.Failed("Unknown recording ref $ref", retryable = true)
        val task =
            run.taskMutex.withLock {
                if (run.addedTasks().size >= MAX_TASKS_PER_RUN) {
                    return ToolOutcome.Failed("At most $MAX_TASKS_PER_RUN tasks can be added in one answer", retryable = false)
                }
                val existing =
                    run.library.tasks().firstOrNull { it.recordingId == recordingId && !it.isDone && it.text.equals(text, ignoreCase = true) }
                if (existing != null) return ToolOutcome.Failed("That task is already open on this recording", retryable = false)
                val added =
                    run.library.addTask(recordingId, text, assignee, due)
                        ?: return ToolOutcome.Failed("Tasks can't be added here", retryable = false)
                run.recordAdded(AskAddedTask(added.id, added.text, recording.id, recording.title, added.assignee, added.dueLabel))
                added
            }
        val record = run.addTask(context.evidence, NAME, task, recording)
        val result =
            JsonObject().apply {
                addProperty("id", record.id)
                addProperty("added", task.text)
                addProperty("recording", run.refFor(recording.id))
            }
        return ToolOutcome.Ok(result, "Added a task to ${recording.title}")
    }

    companion object {
        const val NAME = "create_task"
        const val MAX_TASKS_PER_RUN = 5
        const val MAX_TASK_CHARS = 200
    }
}

private fun passageJson(
    run: AskRunContext,
    record: Evidence,
    passage: AskPassage,
    recording: AskRecording,
    maxChars: Int = Int.MAX_VALUE,
): JsonObject =
    JsonObject().apply {
        addProperty("id", record.id)
        addProperty("recording", run.refFor(recording.id))
        addProperty("title", recording.title)
        addProperty("date", run.dateOf(recording.createdAtMs))
        addProperty("part", passage.pieceIndex + 1)
        passage.startMs?.let { addProperty("at", "about ${AskRunContext.clock(it)}") }
        addProperty("text", passage.text.take(maxChars))
        if (passage.text.length > maxChars) addProperty("cut", "Shortened; read_transcript this part for all of it")
    }

/**
 * Six search passages of this size, with their fields, stay under the harness's 8,000-character
 * result cap. A cut passage says so, and read_transcript returns parts whole (4 parts of at most
 * 1,200 characters fit the cap too).
 */
private const val MAX_SEARCH_PASSAGE_CHARS = 1_000
private const val LABEL_CHARS = 60
