package com.twobits.ruled.data

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Delete
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Update
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

/** A course: its name and, when known, the exam that card reviews are spaced to finish before. */
@Entity(tableName = "courses")
data class Course(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    /** The exam day as days since 1970-01-01, or null when not set. */
    val examEpochDay: Long? = null,
    val createdAt: Long = System.currentTimeMillis(),
)

/** Where a lecture's work stands. */
object LectureStatus {
    const val RECORDED = "recorded"
    const val TRANSCRIBING = "transcribing"
    const val WRITING = "writing"
    const val READY = "ready"
    const val FAILED = "failed"
}

/** One recorded class: its audio, the transcript, and the notes written from it. */
@Entity(
    tableName = "lectures",
    foreignKeys = [ForeignKey(entity = Course::class, parentColumns = ["id"], childColumns = ["courseId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("courseId")],
)
data class Lecture(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val courseId: Long,
    val number: Int,
    val title: String = "",
    val recordedAt: Long = System.currentTimeMillis(),
    val durationMs: Long = 0,
    val audioPath: String = "",
    val transcript: String = "",
    /** Notes as Markdown: headings and short points. */
    val notes: String = "",
    val status: String = LectureStatus.RECORDED,
    val error: String = "",
)

/** A flashcard, with where it came from and its review schedule. */
@Entity(
    tableName = "cards",
    foreignKeys = [ForeignKey(entity = Course::class, parentColumns = ["id"], childColumns = ["courseId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("courseId"), Index("dueAt")],
)
data class Card(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val courseId: Long,
    val lectureId: Long? = null,
    val pageId: Long? = null,
    val question: String,
    val answer: String,
    /** Where it came from, e.g. "Lecture 4" or "Problem set 6". */
    val source: String = "",
    val dueAt: Long = System.currentTimeMillis(),
    val intervalDays: Double = 0.0,
    val ease: Double = 2.5,
    val reps: Int = 0,
    val lapses: Int = 0,
)

/** A photographed page (worksheet, textbook page, slide) with its step-by-step help. */
@Entity(
    tableName = "pages",
    foreignKeys = [ForeignKey(entity = Course::class, parentColumns = ["id"], childColumns = ["courseId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("courseId")],
)
data class PagePhoto(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val courseId: Long,
    val photoPath: String,
    val title: String = "",
    /** The problem as read off the page. */
    val problem: String = "",
    /** Hints, one per line, shown one at a time. */
    val hints: String = "",
    val answer: String = "",
    /** The lecture that covered it, when one did. */
    val coveredByLectureId: Long? = null,
    val coveredNote: String = "",
    val createdAt: Long = System.currentTimeMillis(),
)

/** One dated line of a course plan: a class slot, an exam, a due date or a reading. */
@Entity(
    tableName = "plan_entries",
    foreignKeys = [ForeignKey(entity = Course::class, parentColumns = ["id"], childColumns = ["courseId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("courseId")],
)
data class PlanEntry(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val courseId: Long,
    val epochDay: Long,
    val kind: String,
    val title: String,
    /** A class slot's lecture number; a recording made that day files under it. */
    val lecture: Int? = null,
)

/** Version 2 adds course plans read from a syllabus. */
val MIGRATION_1_2 =
    object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `plan_entries` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `courseId` INTEGER NOT NULL, " +
                    "`epochDay` INTEGER NOT NULL, `kind` TEXT NOT NULL, `title` TEXT NOT NULL, `lecture` INTEGER, " +
                    "FOREIGN KEY(`courseId`) REFERENCES `courses`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_plan_entries_courseId` ON `plan_entries` (`courseId`)")
        }
    }

@Dao
interface RuledDao {
    @Query("SELECT * FROM plan_entries WHERE courseId = :courseId ORDER BY epochDay, id")
    fun observePlan(courseId: Long): Flow<List<PlanEntry>>

    @Query("SELECT * FROM plan_entries WHERE courseId = :courseId ORDER BY epochDay, id")
    suspend fun plan(courseId: Long): List<PlanEntry>

    @Query("DELETE FROM plan_entries WHERE courseId = :courseId")
    suspend fun clearPlan(courseId: Long)

    @Insert
    suspend fun insertPlan(entries: List<PlanEntry>)

    @Update
    suspend fun updatePlanEntry(entry: PlanEntry)

    @Query("SELECT * FROM courses ORDER BY createdAt DESC")
    fun observeCourses(): Flow<List<Course>>

    @Query("SELECT * FROM courses WHERE id = :id")
    fun observeCourse(id: Long): Flow<Course?>

    @Query("SELECT * FROM courses WHERE id = :id")
    suspend fun course(id: Long): Course?

    @Insert
    suspend fun insertCourse(course: Course): Long

    @Update
    suspend fun updateCourse(course: Course)

    @Delete
    suspend fun deleteCourse(course: Course)

    @Query("SELECT * FROM lectures WHERE courseId = :courseId ORDER BY number DESC")
    fun observeLectures(courseId: Long): Flow<List<Lecture>>

    @Query("SELECT * FROM lectures WHERE courseId = :courseId ORDER BY number")
    suspend fun lectures(courseId: Long): List<Lecture>

    @Query("SELECT * FROM lectures WHERE id = :id")
    fun observeLecture(id: Long): Flow<Lecture?>

    @Query("SELECT * FROM lectures WHERE id = :id")
    suspend fun lecture(id: Long): Lecture?

    @Query("SELECT COALESCE(MAX(number), 0) FROM lectures WHERE courseId = :courseId")
    suspend fun lastLectureNumber(courseId: Long): Int

    @Insert
    suspend fun insertLecture(lecture: Lecture): Long

    /** Work that was cut off when the app closed goes back to waiting, so it can be started again. */
    @Query("UPDATE lectures SET status = 'failed', error = 'Stopped before it finished. Tap Try again.' WHERE status IN ('transcribing', 'writing')")
    suspend fun markUnfinished()

    @Update
    suspend fun updateLecture(lecture: Lecture)

    @Delete
    suspend fun deleteLecture(lecture: Lecture)

    @Query("SELECT * FROM cards WHERE courseId = :courseId ORDER BY id")
    fun observeCards(courseId: Long): Flow<List<Card>>

    @Query("SELECT * FROM cards WHERE lectureId = :lectureId ORDER BY id")
    fun observeLectureCards(lectureId: Long): Flow<List<Card>>

    @Query("SELECT * FROM cards WHERE dueAt <= :now ORDER BY dueAt")
    fun observeDue(now: Long): Flow<List<Card>>

    @Query("SELECT * FROM cards WHERE courseId = :courseId AND dueAt <= :now ORDER BY dueAt")
    suspend fun dueCards(
        courseId: Long,
        now: Long,
    ): List<Card>

    @Insert
    suspend fun insertCards(cards: List<Card>)

    @Query("SELECT COUNT(*) FROM cards WHERE lectureId = :lectureId")
    suspend fun lectureCardCount(lectureId: Long): Int

    @Update
    suspend fun updateCard(card: Card)

    @Delete
    suspend fun deleteCard(card: Card)

    @Query("SELECT * FROM pages WHERE courseId = :courseId ORDER BY createdAt DESC")
    fun observePages(courseId: Long): Flow<List<PagePhoto>>

    @Query("SELECT * FROM pages WHERE courseId = :courseId ORDER BY createdAt DESC")
    suspend fun pages(courseId: Long): List<PagePhoto>

    @Query("SELECT * FROM pages WHERE id = :id")
    fun observePage(id: Long): Flow<PagePhoto?>

    @Insert
    suspend fun insertPage(page: PagePhoto): Long

    @Update
    suspend fun updatePage(page: PagePhoto)
}

@Database(entities = [Course::class, Lecture::class, Card::class, PagePhoto::class, PlanEntry::class], version = 2, exportSchema = false)
abstract class RuledDatabase : RoomDatabase() {
    abstract fun dao(): RuledDao
}
