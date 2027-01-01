package com.twobits.ruled.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SchedulerTest {
    private val now = 1_800_000_000_000L

    @Test
    fun `a new card's answers come back in a minute, a day, four days`() {
        val preview = Scheduler.preview(Schedule(dueAt = now), now)
        assertEquals("1 min", preview[Grade.AGAIN])
        assertEquals("1 day", preview[Grade.HARD])
        assertEquals("1 day", preview[Grade.GOOD])
        assertEquals("4 days", preview[Grade.EASY])
    }

    @Test
    fun `good answers stretch the gap by the ease and a miss resets it`() {
        var card = Schedule(dueAt = now)
        card = Scheduler.next(card, Grade.GOOD, now)
        card = Scheduler.next(card, Grade.GOOD, now)
        assertEquals(4.0, card.intervalDays, 0.0)
        card = Scheduler.next(card, Grade.GOOD, now)
        assertEquals(10.0, card.intervalDays, 0.0)
        val missed = Scheduler.next(card, Grade.AGAIN, now)
        assertEquals(0, missed.reps)
        assertEquals(1, missed.lapses)
        assertEquals(2.3, missed.ease, 1e-9)
        assertEquals(now + 60_000, missed.dueAt)
    }

    @Test
    fun `with an exam set no review is put off past two days before it`() {
        val exam = now + 10 * DAY_MS
        val card = Schedule(intervalDays = 20.0, reps = 5, dueAt = now)
        val next = Scheduler.next(card, Grade.GOOD, now, exam)
        assertEquals(Scheduler.reviewBy(exam), next.dueAt)
        // Inside the last two days the cap moves to just before the exam.
        val late = Scheduler.next(card, Grade.GOOD, exam - DAY_MS, exam)
        assertTrue(late.dueAt < exam)
        // A past exam changes nothing.
        assertEquals(Scheduler.next(card, Grade.GOOD, now).dueAt, Scheduler.next(card, Grade.GOOD, now, now - DAY_MS).dueAt)
    }
}
