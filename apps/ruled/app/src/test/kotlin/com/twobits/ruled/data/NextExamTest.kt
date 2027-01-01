package com.twobits.ruled.data

import com.twobits.ruled.domain.PlanKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NextExamTest {
    private fun entry(
        day: Long,
        kind: String,
    ) = PlanEntry(courseId = 1, epochDay = day, kind = kind, title = "")

    @Test
    fun `the next exam is the first one still ahead, whatever order the plan is in`() {
        val plan = listOf(entry(30, PlanKind.EXAM), entry(12, PlanKind.CLASS), entry(20, PlanKind.EXAM), entry(5, PlanKind.EXAM))
        assertEquals(20L, nextExamDay(plan, today = 10))
        assertNull(nextExamDay(plan, today = 31))
    }
}
