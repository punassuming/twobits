package com.twobits.ruled.data

import com.twobits.items.PhotoFiles
import com.twobits.items.TextModel
import com.twobits.ruled.domain.CardDraft
import com.twobits.ruled.domain.CourseAnswer
import com.twobits.ruled.domain.CoursePlan
import com.twobits.ruled.domain.Grade
import com.twobits.ruled.domain.LectureBrief
import com.twobits.ruled.domain.PlanKind
import com.twobits.ruled.domain.QuizQuestion
import com.twobits.ruled.domain.Schedule
import com.twobits.ruled.domain.Scheduler
import com.twobits.ruled.domain.Study
import com.twobits.ruled.domain.SyllabusPlan
import com.twobits.ruled.domain.joinSegments
import com.twobits.ruled.pro.RuledJobs
import com.twobits.ruled.recording.LectureRecorder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.File
import java.time.LocalDate
import java.time.ZoneId

/** Where lecture audio is kept: one folder per lecture. */
class LectureStorage(
    private val root: File,
) {
    fun folder(lectureId: Long): File = File(root, "lecture_$lectureId")

    fun delete(lectureId: Long) {
        folder(lectureId).deleteRecursively()
    }
}

class RuledRepository(
    private val dao: RuledDao,
    /** The AI for each job, by the worker's operation name: Pro, the person's key or the phone. */
    private val models: (String) -> TextModel,
    private val transcriber: Transcriber,
    private val photos: PhotoFiles,
    private val storage: LectureStorage,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val clock: () -> Long = System::currentTimeMillis,
) {
    fun observeCourses(): Flow<List<Course>> = dao.observeCourses()

    fun observeCourse(id: Long): Flow<Course?> = dao.observeCourse(id)

    fun observeLectures(courseId: Long): Flow<List<Lecture>> = dao.observeLectures(courseId)

    fun observeLecture(id: Long): Flow<Lecture?> = dao.observeLecture(id)

    fun observeCards(courseId: Long): Flow<List<Card>> = dao.observeCards(courseId)

    fun observeLectureCards(lectureId: Long): Flow<List<Card>> = dao.observeLectureCards(lectureId)

    fun observeDue(now: Long = clock()): Flow<List<Card>> = dao.observeDue(now)

    fun observePages(courseId: Long): Flow<List<PagePhoto>> = dao.observePages(courseId)

    fun observePage(id: Long): Flow<PagePhoto?> = dao.observePage(id)

    suspend fun markUnfinished() = dao.markUnfinished()

    suspend fun addCourse(name: String): Long = dao.insertCourse(Course(name = name.trim()))

    suspend fun renameCourse(
        course: Course,
        name: String,
    ) = dao.updateCourse(course.copy(name = name.trim()))

    suspend fun setExam(
        course: Course,
        day: LocalDate?,
    ) = dao.updateCourse(course.copy(examEpochDay = day?.toEpochDay()))

    suspend fun deleteCourse(course: Course) {
        dao.lectures(course.id).forEach { storage.delete(it.id) }
        dao.pages(course.id).forEach { photos.delete(it.photoPath) }
        dao.deleteCourse(course)
    }

    /**
     * A new lecture for [courseId] and the folder its audio goes in. When the course plan has a class
     * today that hasn't been recorded, the lecture files under that slot's number and topic; otherwise
     * it's numbered after the last.
     */
    suspend fun newLecture(courseId: Long): Pair<Long, File> {
        val today =
            java.time.Instant
                .ofEpochMilli(clock())
                .atZone(ZoneId.systemDefault())
                .toLocalDate()
                .toEpochDay()
        val taken = dao.lectures(courseId).map { it.number }.toSet()
        val slot = dao.plan(courseId).firstOrNull { it.kind == PlanKind.CLASS && it.epochDay == today && it.lecture != null && it.lecture !in taken }
        val number = slot?.lecture ?: (dao.lastLectureNumber(courseId) + 1)
        val title = slot?.title?.substringAfter(": ", "").orEmpty()
        val id = dao.insertLecture(Lecture(courseId = courseId, number = number, title = title, recordedAt = clock()))
        return id to storage.folder(id)
    }

    fun observePlan(courseId: Long): Flow<List<PlanEntry>> = dao.observePlan(courseId)

    /** Reads a syllabus photo into a plan for the student to check; nothing is saved yet. */
    suspend fun readSyllabus(photo: File): SyllabusPlan {
        val image = photos.forAi(photo) ?: error("The photo couldn't be read.")
        val today =
            java.time.Instant
                .ofEpochMilli(clock())
                .atZone(ZoneId.systemDefault())
                .toLocalDate()
        val reply = models(RuledJobs.COURSE_PLAN).complete(CoursePlan.INSTRUCTIONS, CoursePlan.prompt(today), listOf(image), PLAN_TOKENS)
        return CoursePlan.parse(reply) ?: error("No dates could be read from that page. Try a photo of the schedule part of the syllabus.")
    }

    /** Saves a checked plan in place of the course's old one, and spaces reviews to its next exam. */
    suspend fun savePlan(
        courseId: Long,
        plan: SyllabusPlan,
    ) {
        dao.clearPlan(courseId)
        dao.insertPlan(plan.lines.map { PlanEntry(courseId = courseId, epochDay = it.day.toEpochDay(), kind = it.kind, title = it.title, lecture = it.lecture) })
        val today =
            java.time.Instant
                .ofEpochMilli(clock())
                .atZone(ZoneId.systemDefault())
                .toLocalDate()
        plan.nextExam(today)?.let { exam -> dao.course(courseId)?.let { dao.updateCourse(it.copy(examEpochDay = exam.toEpochDay())) } }
    }

    /** Moves one plan line to another day ("Fix a date"). */
    suspend fun moveEntry(
        entry: PlanEntry,
        day: LocalDate,
    ) {
        dao.updatePlanEntry(entry.copy(epochDay = day.toEpochDay()))
        if (entry.kind != PlanKind.EXAM) return
        // Reviews are spaced to the course's next exam, so a moved exam moves that deadline too.
        val today =
            java.time.Instant
                .ofEpochMilli(clock())
                .atZone(ZoneId.systemDefault())
                .toLocalDate()
                .toEpochDay()
        val next = nextExamDay(dao.plan(entry.courseId), today)
        dao.course(entry.courseId)?.let { dao.updateCourse(it.copy(examEpochDay = next)) }
    }

    suspend fun finishRecording(
        lectureId: Long,
        durationMs: Long,
    ) {
        val lecture = dao.lecture(lectureId) ?: return
        val pieces = LectureRecorder.segments(storage.folder(lectureId))
        if (pieces.isEmpty()) {
            storage.delete(lectureId)
            dao.deleteLecture(lecture)
            return
        }
        dao.updateLecture(lecture.copy(durationMs = durationMs, audioPath = storage.folder(lectureId).absolutePath))
        processInBackground(lectureId)
    }

    suspend fun deleteLecture(lecture: Lecture) {
        storage.delete(lecture.id)
        dao.deleteLecture(lecture)
    }

    suspend fun renameLecture(
        lecture: Lecture,
        title: String,
    ) = dao.updateLecture(lecture.copy(title = title.trim()))

    /** Transcribes and writes notes away from the screen, so leaving it doesn't stop the work. */
    fun processInBackground(lectureId: Long) {
        scope.launch { process(lectureId) }
    }

    /** Transcript (if not already made), then notes and cards. Failures are kept on the lecture with a reason. */
    suspend fun process(lectureId: Long) {
        val start = dao.lecture(lectureId) ?: return
        val course = dao.course(start.courseId) ?: return
        var lecture = start.copy(error = "")
        try {
            if (lecture.transcript.isBlank()) {
                lecture = lecture.copy(status = LectureStatus.TRANSCRIBING)
                dao.updateLecture(lecture)
                val pieces = LectureRecorder.segments(storage.folder(lectureId))
                // Each piece's text is kept beside it as it finishes, so a class interrupted part way
                // (the app closed during a long on-phone transcription) picks up where it stopped.
                val texts =
                    pieces.map { piece ->
                        val saved = File(piece.parentFile, TEXT_PREFIX + piece.name + ".txt")
                        saved.takeIf { it.isFile }?.readText() ?: transcriber.transcribe(piece, course.name).also { saved.writeText(it) }
                    }
                val transcript = joinSegments(texts)
                check(transcript.isNotBlank()) { "No speech was heard in this recording." }
                lecture = lecture.copy(transcript = transcript)
            }
            lecture = lecture.copy(status = LectureStatus.WRITING)
            dao.updateLecture(lecture)
            val reply = models(RuledJobs.NOTES).complete(Study.NOTES_INSTRUCTIONS, Study.notesText(course.name, lecture.number, lecture.transcript), emptyList(), NOTES_TOKENS)
            val notes = Study.parseNotes(reply) ?: error("The notes couldn't be read from the AI's reply. Try again.")
            lecture =
                lecture.copy(
                    title = lecture.title.ifBlank { notes.title },
                    notes = notes.notes,
                    status = LectureStatus.READY,
                )
            dao.updateLecture(lecture)
            if (dao.lectureCardCount(lectureId) == 0) {
                dao.insertCards(notes.cards.map { it.toCard(course.id, "Lecture ${lecture.number}", lectureId = lectureId) })
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            dao.updateLecture(lecture.copy(status = LectureStatus.FAILED, error = e.message ?: "Something went wrong."))
        }
    }

    suspend fun quiz(lecture: Lecture): List<QuizQuestion> =
        Study.parseQuiz(models(RuledJobs.QUIZ).complete(Study.QUIZ_INSTRUCTIONS, lecture.notes, emptyList(), QUIZ_TOKENS)).ifEmpty {
            error("The quiz couldn't be read from the AI's reply. Try again.")
        }

    /** Cards due now, for one course or (with null) all of them. */
    suspend fun dueCards(courseId: Long?): List<Card> = if (courseId == null) dao.observeDue(clock()).first() else dao.dueCards(courseId, clock())

    /** What each answer would do to [card], as "1 min", "4 days". */
    suspend fun preview(card: Card): Map<Grade, String> = Scheduler.preview(card.schedule(), clock(), dao.course(card.courseId)?.examEpochDay?.let(::examStart))

    suspend fun course(id: Long): Course? = dao.course(id)

    suspend fun grade(
        card: Card,
        grade: Grade,
    ) {
        val exam = dao.course(card.courseId)?.examEpochDay?.let(::examStart)
        val next = Scheduler.next(card.schedule(), grade, clock(), exam)
        dao.updateCard(card.copy(intervalDays = next.intervalDays, ease = next.ease, reps = next.reps, lapses = next.lapses, dueAt = next.dueAt))
    }

    suspend fun saveCard(card: Card) = if (card.id == 0L) dao.insertCards(listOf(card)) else dao.updateCard(card)

    suspend fun deleteCard(card: Card) = dao.deleteCard(card)

    /** Photographs a page into the course and works out help for it. Returns the page id. */
    suspend fun addPage(
        courseId: Long,
        photo: File,
    ): Long {
        val id = dao.insertPage(PagePhoto(courseId = courseId, photoPath = photo.absolutePath, createdAt = clock()))
        helpWithPage(id, courseId, photo)
        return id
    }

    /** Reads the page again from a cropped photo, so a cut-off or cluttered shot can be framed. */
    suspend fun recropPage(
        pageId: Long,
        croppedPath: String,
    ) {
        val page = dao.observePage(pageId).first() ?: return
        dao.updatePage(page.copy(photoPath = croppedPath))
        helpWithPage(pageId, page.courseId, File(croppedPath))
    }

    private suspend fun helpWithPage(
        pageId: Long,
        courseId: Long,
        photo: File,
    ) {
        val lectures = dao.lectures(courseId).filter { it.status == LectureStatus.READY }
        val image = photos.forAi(photo) ?: error("The photo couldn't be read.")
        val reply = models(RuledJobs.PAGE_HELP).complete(Study.pageHelpInstructions(lectures.map { it.brief() }), "Help me with this page.", listOf(image), PAGE_TOKENS)
        val help = Study.parsePageHelp(reply) ?: error("The page couldn't be read. Try a sharper photo.")
        val covered = help.coveredLecture?.let { n -> lectures.firstOrNull { it.number == n } }
        val page = dao.pages(courseId).firstOrNull { it.id == pageId } ?: return
        dao.updatePage(
            page.copy(
                title = help.title,
                problem = help.problem,
                hints = help.hints.joinToString("\n"),
                answer = help.answer,
                coveredByLectureId = covered?.id,
                coveredNote = if (covered != null) help.coveredNote else "",
            ),
        )
    }

    suspend fun ask(
        courseId: Long,
        question: String,
    ): CourseAnswer {
        val course = dao.course(courseId) ?: error("This course is gone.")
        val lectures = dao.lectures(courseId).filter { it.notes.isNotBlank() || it.transcript.isNotBlank() }
        val pages = dao.pages(courseId).filter { it.problem.isNotBlank() }
        check(lectures.isNotEmpty() || pages.isNotEmpty()) { "Record a class or add a page photo first, so there's something to answer from." }
        val text =
            Study.askText(
                course.name,
                question,
                lectures.map { LectureBrief(it.number, it.title, it.notes + "\n\nTranscript:\n" + it.transcript) },
                pages.map { LectureBrief(0, it.title, it.problem + "\n" + it.answer) },
            )
        return Study.parseAnswer(models(RuledJobs.ASK).complete(Study.ASK_INSTRUCTIONS, text, emptyList(), ASK_TOKENS))
    }

    /** Five cards from a passage (an answer, say), saved to the course. Returns how many were made. */
    suspend fun cardsFrom(
        courseId: Long,
        passage: String,
        source: String,
    ): Int {
        val drafts = Study.parseCards(models(RuledJobs.CARDS).complete(Study.CARDS_INSTRUCTIONS, passage, emptyList(), CARDS_TOKENS))
        dao.insertCards(drafts.map { it.toCard(courseId, source) })
        return drafts.size
    }

    private fun CardDraft.toCard(
        courseId: Long,
        source: String,
        lectureId: Long? = null,
    ) = Card(courseId = courseId, lectureId = lectureId, question = question, answer = answer, source = source, dueAt = clock())

    companion object {
        /** Not "piece_", so the recorder never lists a saved text as audio. */
        private const val TEXT_PREFIX = "text_"

        private const val NOTES_TOKENS = 6_000
        private const val PLAN_TOKENS = 4_000
        private const val QUIZ_TOKENS = 2_000
        private const val PAGE_TOKENS = 2_500
        private const val ASK_TOKENS = 1_500
        private const val CARDS_TOKENS = 1_500

        fun Card.schedule() = Schedule(intervalDays, ease, reps, lapses, dueAt)

        fun Lecture.brief() = LectureBrief(number, title, notes)

        /** The start of the exam day, in the phone's time zone. */
        fun examStart(epochDay: Long): Long =
            LocalDate
                .ofEpochDay(epochDay)
                .atStartOfDay(ZoneId.systemDefault())
                .toInstant()
                .toEpochMilli()
    }
}

/** The first exam on or after [today] in a course plan, as an epoch day, or null when none is left. */
internal fun nextExamDay(
    plan: List<PlanEntry>,
    today: Long,
): Long? = plan.filter { it.kind == PlanKind.EXAM && it.epochDay >= today }.minOfOrNull { it.epochDay }
