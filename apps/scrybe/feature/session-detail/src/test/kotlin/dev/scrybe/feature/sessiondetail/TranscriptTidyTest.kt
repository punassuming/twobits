package dev.scrybe.feature.sessiondetail

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TranscriptTidyTest {
    @Test
    fun `fillers and stutters go, the words stay`() {
        assertEquals(
            "There are some you know processes that we have to go through.",
            TranscriptTidy.tidySentence("There are some you know uh processes that we have to go through."),
        )
        assertEquals("Seven people.", TranscriptTidy.tidySentence("Uh seven people."))
        assertEquals("I think we should go.", TranscriptTidy.tidySentence("I, um, think we we should go."))
        assertEquals("", TranscriptTidy.tidySentence("Um."))
    }

    @Test
    fun `short replies in other scripts aren't taken for repeats`() {
        val paragraphs = TranscriptTidy.paragraphs("Привет.\n\nСпасибо.")

        assertTrue(paragraphs.joinToString(" ").contains("Привет."))
        assertTrue(paragraphs.joinToString(" ").contains("Спасибо."))
        assertEquals("Мы пойдём.", TranscriptTidy.tidySentence("Мы мы пойдём."))
    }

    @Test
    fun `units after a number are kept`() {
        assertEquals("The part is 10 mm wide.", TranscriptTidy.tidySentence("The part is 10 mm wide."))
        assertEquals("This is a 5 Ah battery.", TranscriptTidy.tidySentence("This is a 5 Ah battery."))
        assertEquals("It's 10 about that.", TranscriptTidy.tidySentence("It's 10, um, about that."))
    }

    @Test
    fun `words meant twice are kept`() {
        assertEquals("I had had enough.", TranscriptTidy.tidySentence("I had had enough."))
    }

    @Test
    fun `words that only look like fillers are kept`() {
        assertEquals("The umbrella is in the hummus aisle.", TranscriptTidy.tidySentence("The umbrella is in the hummus aisle."))
    }

    @Test
    fun `repeated short replies fold into one and short lines join a paragraph`() {
        val text =
            "For example, if we need it on like 20th, I could do the reservation on 13th. Okay. Okay. That's it. " +
                "And this is an EV setup also. The same is done at the back as well. Okay."

        val paragraphs = TranscriptTidy.paragraphs(text)

        assertEquals(1, paragraphs.size)
        assertEquals(0, Regex("Okay\\. Okay\\.").findAll(paragraphs.single()).count())
        assertEquals(2, Regex("Okay\\.").findAll(paragraphs.single()).count())
        assertTrue(paragraphs.single().startsWith("For example"))
    }

    @Test
    fun `long stretches break into paragraphs`() {
        val sentence = "This is a long enough sentence to count toward a paragraph."
        val paragraphs = TranscriptTidy.paragraphs(List(9) { sentence }.joinToString(" "))

        assertEquals(3, paragraphs.size)
    }
}
