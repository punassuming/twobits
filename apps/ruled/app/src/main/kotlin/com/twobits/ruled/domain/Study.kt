package com.twobits.ruled.domain

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject

data class CardDraft(
    val question: String,
    val answer: String,
)

/** What the notes step returns for one lecture. */
data class LectureNotes(
    val title: String,
    val notes: String,
    val cards: List<CardDraft>,
)

data class QuizQuestion(
    val question: String,
    val choices: List<String>,
    val answer: Int,
    val why: String,
)

/** Help for a photographed problem: hints first, the full answer kept back until asked for. */
data class PageHelp(
    val title: String,
    val problem: String,
    val hints: List<String>,
    val answer: String,
    val coveredLecture: Int?,
    val coveredNote: String,
)

data class CourseAnswer(
    val answer: String,
    val sources: List<String>,
)

/** Lecture notes, page reading or a course, as the study prompts see it. */
data class LectureBrief(
    val number: Int,
    val title: String,
    val text: String,
)

/** The study prompts and the readers for their replies. Replies are JSON; stray words and code fences are tolerated. */
object Study {
    private val json = Json { ignoreUnknownKeys = true }
    private const val MAX_TRANSCRIPT_CHARS = 120_000
    private const val MAX_CONTEXT_CHARS = 60_000
    const val MAX_CARDS = 20

    const val NOTES_INSTRUCTIONS =
        "You turn a class recording's transcript into study notes for a student aged 13 or older. " +
            "The transcript has time marks like [05:00]. Reply with JSON only: " +
            "{\"title\":\"short lecture title\",\"notes\":\"Markdown notes\",\"cards\":[{\"q\":\"question\",\"a\":\"answer\"}]}. " +
            "Notes: a heading per topic starting with the nearest time mark, e.g. \"## [11:45] Receptors\", then short points. " +
            "Keep what the teacher stressed, including anything said to be on a test. Don't add facts that weren't said. " +
            "Cards: up to 20, one idea each, answer in a sentence, drawn only from what was said."

    fun notesText(
        course: String,
        number: Int,
        transcript: String,
    ): String = "Course: $course\nLecture $number transcript:\n${transcript.take(MAX_TRANSCRIPT_CHARS)}"

    fun parseNotes(reply: String): LectureNotes? {
        val root = objectIn(reply) ?: return null
        val notes = root.text("notes")?.takeIf { it.isNotBlank() } ?: return null
        val cards =
            (root["cards"] as? JsonArray)
                .orEmpty()
                .mapNotNull { (it as? JsonObject)?.card() }
                .take(MAX_CARDS)
        return LectureNotes(root.text("title").orEmpty().trim(), notes.trim(), cards)
    }

    const val QUIZ_INSTRUCTIONS =
        "You write a short multiple-choice quiz from a student's lecture notes. Reply with JSON only: " +
            "{\"questions\":[{\"q\":\"question\",\"choices\":[\"A\",\"B\",\"C\",\"D\"],\"answer\":0,\"why\":\"one sentence\"}]}. " +
            "Five questions, four choices each, answer is the index of the right choice, drawn only from the notes."

    fun parseQuiz(reply: String): List<QuizQuestion> =
        (objectIn(reply)?.get("questions") as? JsonArray).orEmpty().mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val question = obj.text("q")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val choices = (obj["choices"] as? JsonArray).orEmpty().mapNotNull { it.asText()?.takeIf { c -> c.isNotBlank() } }
            val answer = (obj["answer"] as? JsonPrimitive)?.intOrNull ?: return@mapNotNull null
            if (choices.size < 2 || answer !in choices.indices) return@mapNotNull null
            QuizQuestion(question, choices, answer, obj.text("why").orEmpty())
        }

    /** The page-help prompt: explain first, hints that build, and the answer kept for last. */
    fun pageHelpInstructions(lectures: List<LectureBrief>): String =
        "You help a student aged 13 or older with a photographed homework or textbook page. Teach, don't just answer. " +
            "Read the main problem on the page. Reply with JSON only: " +
            "{\"title\":\"e.g. Problem set 6, question 3\",\"problem\":\"the problem as written\"," +
            "\"hints\":[\"hint 1\",\"hint 2\",\"hint 3\"],\"answer\":\"the worked answer\",\"lecture\":14,\"covered\":\"second messengers\"}. " +
            "Hints: two to four, each a nudge that builds on the last, none giving the answer away. " +
            "lecture: the number of the lecture below that covered this, and covered: the topic in a few words; null if none did.\n" +
            "Lectures:\n" + lectures.joinToString("\n") { "${it.number}. ${it.title}: ${it.text.take(300).replace('\n', ' ')}" }

    fun parsePageHelp(reply: String): PageHelp? {
        val root = objectIn(reply) ?: return null
        val problem = root.text("problem")?.takeIf { it.isNotBlank() } ?: return null
        val hints = (root["hints"] as? JsonArray).orEmpty().mapNotNull { it.asText()?.trim()?.takeIf { h -> h.isNotEmpty() } }
        return PageHelp(
            title =
                root
                    .text("title")
                    .orEmpty()
                    .trim()
                    .ifBlank { "Page" },
            problem = problem.trim(),
            hints = hints,
            answer = root.text("answer").orEmpty().trim(),
            coveredLecture = (root["lecture"] as? JsonPrimitive)?.intOrNull,
            coveredNote = root.text("covered").orEmpty().trim(),
        )
    }

    const val ASK_INSTRUCTIONS =
        "You answer a student's question from their own course material only: lecture notes, transcripts and page photos' text. " +
            "Reply with JSON only: {\"answer\":\"plain answer in a few sentences\",\"sources\":[\"Lecture 7 at 22:10: quote or topic\"]}. " +
            "Say if the material doesn't cover it. If the teacher said something is on an exam, say so and cite it."

    /** The course material for a question, newest lectures trimmed last, within a budget. */
    fun askText(
        course: String,
        question: String,
        lectures: List<LectureBrief>,
        pages: List<LectureBrief>,
    ): String {
        val material = StringBuilder()
        for (lecture in lectures) {
            if (material.length > MAX_CONTEXT_CHARS) break
            material.append("\n## Lecture ${lecture.number}: ${lecture.title}\n").append(lecture.text.take(MAX_CONTEXT_CHARS / 4))
        }
        for (page in pages) {
            if (material.length > MAX_CONTEXT_CHARS) break
            material.append("\n## Page photo: ${page.title}\n").append(page.text.take(2_000))
        }
        return "Course: $course\nQuestion: $question\nMaterial:$material"
    }

    fun parseAnswer(reply: String): CourseAnswer {
        val root = objectIn(reply) ?: return CourseAnswer(reply.trim(), emptyList())
        val answer =
            root
                .text("answer")
                ?.trim()
                .orEmpty()
                .ifBlank { reply.trim() }
        return CourseAnswer(answer, (root["sources"] as? JsonArray).orEmpty().mapNotNull { it.asText()?.trim()?.takeIf { s -> s.isNotEmpty() } })
    }

    const val CARDS_INSTRUCTIONS =
        "You write flashcards from a passage for a student. Reply with JSON only: {\"cards\":[{\"q\":\"question\",\"a\":\"answer\"}]}. " +
            "Five cards, one idea each, drawn only from the passage."

    fun parseCards(reply: String): List<CardDraft> = (objectIn(reply)?.get("cards") as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.card() }.take(MAX_CARDS)

    private fun JsonObject.card(): CardDraft? {
        val q = (text("q") ?: text("question"))?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val a = (text("a") ?: text("answer"))?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return CardDraft(q, a)
    }

    internal fun objectIn(reply: String): JsonObject? {
        val start = reply.indexOf('{')
        val end = reply.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        return runCatching { json.parseToJsonElement(reply.substring(start, end + 1)).jsonObject }.getOrNull()
    }

    private fun JsonObject.text(key: String): String? = this[key]?.asText()

    private fun JsonElement.asText(): String? = (this as? JsonPrimitive)?.takeIf { it.isString || it.contentOrNull != "null" }?.contentOrNull

    private fun JsonArray?.orEmpty(): List<JsonElement> = this ?: emptyList()
}
