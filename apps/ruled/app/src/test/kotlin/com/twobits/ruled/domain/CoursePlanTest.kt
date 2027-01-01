package com.twobits.ruled.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate

class CoursePlanTest {
    private val reply =
        """
        ```json
        {"course":"Biology 101","meets":["Tue","thursday"],"start":"2027-01-05","end":"2027-01-21",
         "no_class":["2027-01-19"],
         "topics":[{"week":1,"title":"cells and membranes"},{"week":1,"title":"proteins and enzymes"},
                   {"date":"2027-01-14","title":"DNA"},{"week":9,"title":"beyond the term"}],
         "events":[{"date":"2027-01-12","kind":"lab","title":"Lab 1 report"},
                   {"date":"2027-01-21","kind":"exam","title":"Midterm"},
                   {"date":"soon","kind":"exam","title":"No date"},
                   {"date":"2027-01-07","kind":"reading","title":"Chapter 3"}]}
        ```
        """.trimIndent()

    @Test
    fun `class slots are worked out from the meeting days, skipping days off`() {
        val plan = CoursePlan.parse(reply)!!
        assertEquals("Biology 101", plan.course)
        assertEquals(listOf(DayOfWeek.TUESDAY, DayOfWeek.THURSDAY), plan.meets)
        val classes = plan.lines.filter { it.kind == PlanKind.CLASS }
        // Jan 5, 7, 12, 14, 21; Jan 19 is off.
        assertEquals(listOf(5, 7, 12, 14, 21), classes.map { it.day.dayOfMonth })
        assertEquals(listOf(1, 2, 3, 4, 5), classes.map { it.lecture })
        assertEquals("Lecture 1: cells and membranes", classes[0].title)
        assertEquals("Lecture 2: proteins and enzymes", classes[1].title)
        assertEquals("Lecture 3", classes[2].title)
        assertEquals("Lecture 4: DNA", classes[3].title)
    }

    @Test
    fun `dated events keep their kind, undated ones are dropped, and the next exam spaces reviews`() {
        val plan = CoursePlan.parse(reply)!!
        val events = plan.lines.filter { it.kind != PlanKind.CLASS }
        assertEquals(listOf("Chapter 3", "Lab 1 report", "Midterm"), events.map { it.title })
        assertEquals(listOf(PlanKind.READING, PlanKind.DUE, PlanKind.EXAM), events.map { it.kind })
        assertEquals(LocalDate.of(2027, 1, 21), plan.nextExam(LocalDate.of(2027, 1, 1)))
        assertNull(plan.nextExam(LocalDate.of(2027, 2, 1)))
        // A class and an event on the same day: the class comes first.
        assertTrue(plan.lines.indexOfFirst { it.title == "Midterm" } > plan.lines.indexOfFirst { it.lecture == 5 })
    }

    @Test
    fun `a reply with no dates is no plan`() {
        assertNull(CoursePlan.parse("""{"course":"Art","meets":[]}"""))
        assertNull(CoursePlan.parse("sorry"))
    }

    @Test
    fun `the calendar file has one all-day event per line, with its text escaped`() {
        val ics = CoursePlan.ics("Bio, 101", listOf(PlanLine(LocalDate.of(2027, 1, 5), PlanKind.CLASS, "Lecture 1; cells", 1)), "20270101T000000Z")
        assertTrue(ics.startsWith("BEGIN:VCALENDAR\r\n"))
        assertTrue(ics.contains("DTSTART;VALUE=DATE:20270105\r\nDTEND;VALUE=DATE:20270106"))
        assertTrue(ics.contains("SUMMARY:Bio\\, 101 · Lecture 1\\; cells"))
        assertEquals(1, Regex("BEGIN:VEVENT").findAll(ics).count())
    }
}
