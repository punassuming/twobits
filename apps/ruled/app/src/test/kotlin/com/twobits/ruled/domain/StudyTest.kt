package com.twobits.ruled.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StudyTest {
    @Test
    fun `transcript pieces get time marks and read back into passages`() {
        val transcript = joinSegments(listOf("Signals reach a cell three ways.", "", "Receptors bind first."))
        assertEquals("[00:00] Signals reach a cell three ways.\n\n[10:00] Receptors bind first.", transcript)
        val parts = passages(transcript)
        assertEquals(listOf(0L, 600_000L), parts.map { it.atMs })
        assertEquals("Receptors bind first.", parts[1].text)
        assertEquals("1:02:10", stamp(3_730_000))
    }

    @Test
    fun `notes and cards are read from a reply with stray words around it`() {
        val reply =
            """Here you go:
            ```json
            {"title":"Cell signalling","notes":"## [02:10] Three ways\n- touch\n- hormone","cards":[{"q":"What binds the signal first?","a":"The receptor."},{"q":"","a":"x"}]}
            ```"""
        val notes = Study.parseNotes(reply)!!
        assertEquals("Cell signalling", notes.title)
        assertTrue(notes.notes.startsWith("## [02:10]"))
        assertEquals(listOf(CardDraft("What binds the signal first?", "The receptor.")), notes.cards)
        assertNull(Study.parseNotes("no json here"))
    }

    @Test
    fun `quiz questions with a bad answer index are dropped`() {
        val reply =
            """{"questions":[{"q":"What carries the signal inside?","choices":["cAMP","DNA","ATP","RNA"],"answer":0,"why":"A second messenger."},
               {"q":"Broken","choices":["a","b"],"answer":5}]}"""
        val quiz = Study.parseQuiz(reply)
        assertEquals(1, quiz.size)
        assertEquals("cAMP", quiz[0].choices[quiz[0].answer])
    }

    @Test
    fun `page help keeps hints in order and the covering lecture`() {
        val reply =
            """{"title":"Problem set 6, question 3","problem":"Explain how the signal gets bigger.",
               "hints":["What does the receptor switch on first?","Each enzyme makes many cAMP."],"answer":"Each step multiplies.","lecture":14,"covered":"second messengers"}"""
        val help = Study.parsePageHelp(reply)!!
        assertEquals(2, help.hints.size)
        assertEquals(14, help.coveredLecture)
        assertEquals("second messengers", help.coveredNote)
        val noLecture = Study.parsePageHelp("""{"problem":"x","hints":[],"lecture":null}""")!!
        assertNull(noLecture.coveredLecture)
        assertTrue(Study.pageHelpInstructions(listOf(LectureBrief(14, "Cell signalling", "cAMP"))).contains("14. Cell signalling: cAMP"))
    }

    @Test
    fun `an answer keeps its sources, and a reply without JSON is kept as the answer`() {
        val answer = Study.parseAnswer("""{"answer":"Mitosis makes two identical cells.","sources":["Lecture 7 at 22:10: know this table"]}""")
        assertEquals(listOf("Lecture 7 at 22:10: know this table"), answer.sources)
        assertEquals("Plain words.", Study.parseAnswer("Plain words.").answer)
        val text = Study.askText("Biology 101", "What is mitosis?", listOf(LectureBrief(7, "Cell division", "notes")), emptyList())
        assertTrue(text.contains("## Lecture 7: Cell division"))
    }
}
