package com.twobits.ruled.domain

import kotlin.math.max
import kotlin.math.roundToLong

/** How well a card was remembered. */
enum class Grade(
    val label: String,
) {
    AGAIN("Again"),
    HARD("Hard"),
    GOOD("Good"),
    EASY("Easy"),
}

/** A card's review state. */
data class Schedule(
    val intervalDays: Double = 0.0,
    val ease: Double = START_EASE,
    val reps: Int = 0,
    val lapses: Int = 0,
    val dueAt: Long = 0,
)

const val START_EASE = 2.5
private const val MIN_EASE = 1.3
private const val MINUTE_MS = 60_000L
private const val HOUR_MS = 60 * MINUTE_MS
const val DAY_MS = 24 * HOUR_MS

/** Days of slack before an exam: reviews are spaced to finish this far ahead of it. */
const val EXAM_BUFFER_DAYS = 2

/**
 * A simple spaced-review schedule: each good answer stretches the gap by the card's ease, a miss brings it back
 * in a minute. With an exam set, no review is put off past the exam's review-by day, so the last pass comes in time.
 */
object Scheduler {
    fun next(
        current: Schedule,
        grade: Grade,
        now: Long,
        examAt: Long? = null,
    ): Schedule {
        val raw =
            when (grade) {
                Grade.AGAIN ->
                    current.copy(
                        intervalDays = 0.0,
                        ease = max(MIN_EASE, current.ease - 0.2),
                        reps = 0,
                        lapses = current.lapses + 1,
                        dueAt = now + MINUTE_MS,
                    )
                Grade.HARD -> {
                    val days = max(1.0, current.intervalDays * 1.2)
                    current.copy(intervalDays = days, ease = max(MIN_EASE, current.ease - 0.15), reps = current.reps + 1, dueAt = now + days.toMs())
                }
                Grade.GOOD -> {
                    val days =
                        when (current.reps) {
                            0 -> 1.0
                            1 -> 4.0
                            else -> max(current.intervalDays + 1, current.intervalDays * current.ease)
                        }
                    current.copy(intervalDays = days, reps = current.reps + 1, dueAt = now + days.toMs())
                }
                Grade.EASY -> {
                    val days = if (current.reps == 0) 4.0 else max(current.intervalDays + 2, current.intervalDays * current.ease * 1.3)
                    current.copy(intervalDays = days, ease = current.ease + 0.15, reps = current.reps + 1, dueAt = now + days.toMs())
                }
            }
        return raw.copy(dueAt = capForExam(raw.dueAt, now, examAt))
    }

    /** What each answer would do, as "1 min", "1 day", "4 days". */
    fun preview(
        current: Schedule,
        now: Long,
        examAt: Long? = null,
    ): Map<Grade, String> = Grade.entries.associateWith { gap(next(current, it, now, examAt).dueAt - now) }

    /** The day reviews should be done by for an exam at [examAt]. */
    fun reviewBy(examAt: Long): Long = examAt - EXAM_BUFFER_DAYS * DAY_MS

    internal fun capForExam(
        due: Long,
        now: Long,
        examAt: Long?,
    ): Long {
        if (examAt == null || examAt <= now) return due
        val reviewBy = reviewBy(examAt)
        val cap = if (now < reviewBy) reviewBy else examAt - 6 * HOUR_MS
        return if (due > cap && cap > now) cap else due
    }

    fun gap(ms: Long): String =
        when {
            ms < HOUR_MS -> "${max(1, ms / MINUTE_MS)} min"
            ms < DAY_MS -> "${(ms.toDouble() / HOUR_MS).roundToLong()} hr"
            else -> {
                val days = (ms.toDouble() / DAY_MS).roundToLong()
                if (days == 1L) "1 day" else "$days days"
            }
        }

    private fun Double.toMs(): Long = (this * DAY_MS).roundToLong()
}
