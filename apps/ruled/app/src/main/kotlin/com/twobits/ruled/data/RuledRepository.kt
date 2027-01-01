package com.twobits.ruled.data

import com.twobits.items.PhotoFiles
import com.twobits.items.TextModel
import com.twobits.ruled.domain.CardDraft
import com.twobits.ruled.domain.CourseAnswer
import com.twobits.ruled.domain.Grade
import com.twobits.ruled.domain.LectureBrief
import com.twobits.ruled.domain.QuizQuestion
import com.twobits.ruled.domain.Schedule
import com.twobits.ruled.domain.Scheduler
import com.twobits.ruled.domain.Study
import com.twobits.ruled.domain.joinSegments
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
    private val model: TextModel,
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

    /** A new lecture for [courseId], numbered after the last, and the folder its audio goes in. */
    suspend fun newLecture(courseId: Long): Pair<Long, File> {
        val number = dao.lastLectureNumber(courseId) + 1
        val id = dao.insertLecture(Lecture(courseId = courseId, number = number, recordedAt = clock()))
        return id to storage.folder(id)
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
                val texts = pieces.map { transcriber.transcribe(it, course.name) }
                val transcript = joinSegments(texts)
                check(transcript.isNotBlank()) { "No speech was heard in this recording." }
                lecture = lecture.copy(transcript = transcript)
            }
            lecture = lecture.copy(status = LectureStatus.WRITING)
            dao.updateLecture(lecture)
            val reply = model.complete(Study.NOTES_INSTRUCTIONS, Study.notesText(course.name, lecture.number, lecture.transcript), emptyList(), NOTES_TOKENS)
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
        Study.parseQuiz(model.complete(Study.QUIZ_INSTRUCTIONS, lecture.notes, emptyList(), QUIZ_TOKENS)).ifEmpty {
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

    private suspend fun helpWithPage(
        pageId: Long,
        courseId: Long,
        photo: File,
    ) {
        val lectures = dao.lectures(courseId).filter { it.status == LectureStatus.READY }
        val image = photos.forAi(photo) ?: error("The photo couldn't be read.")
        val reply = model.complete(Study.pageHelpInstructions(lectures.map { it.brief() }), "Help me with this page.", listOf(image), PAGE_TOKENS)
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
        return Study.parseAnswer(model.complete(Study.ASK_INSTRUCTIONS, text, emptyList(), ASK_TOKENS))
    }

    /** Five cards from a passage (an answer, say), saved to the course. Returns how many were made. */
    suspend fun cardsFrom(
        courseId: Long,
        passage: String,
        source: String,
    ): Int {
        val drafts = Study.parseCards(model.complete(Study.CARDS_INSTRUCTIONS, passage, emptyList(), CARDS_TOKENS))
        dao.insertCards(drafts.map { it.toCard(courseId, source) })
        return drafts.size
    }

    private fun CardDraft.toCard(
        courseId: Long,
        source: String,
        lectureId: Long? = null,
    ) = Card(courseId = courseId, lectureId = lectureId, question = question, answer = answer, source = source, dueAt = clock())

    companion object {
        private const val NOTES_TOKENS = 6_000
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
