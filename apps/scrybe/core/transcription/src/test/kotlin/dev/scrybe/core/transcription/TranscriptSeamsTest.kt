package dev.scrybe.core.transcription

import org.junit.Assert.assertEquals
import org.junit.Test

class TranscriptSeamsTest {
    @Test
    fun dropsTheWordsBothChunksHeard() {
        val earlier = "We agreed to ship the beta on Friday and then review the"
        val later = "the beta on Friday and then review the numbers next week."
        assertEquals(
            "We agreed to ship the beta on Friday and then review the numbers next week.",
            TranscriptSeams.merge(earlier, later),
        )
    }

    @Test
    fun ignoresCaseAndPunctuationWhenMatching() {
        val earlier = "So that's the plan. Thanks, everyone"
        val later = "thanks everyone. Next item is the budget."
        assertEquals("So that's the plan. Thanks, everyone Next item is the budget.", TranscriptSeams.merge(earlier, later))
    }

    @Test
    fun dropsAGarbledWordAtTheCut() {
        val earlier = "and the report is due on Monday mor"
        val later = "due on Monday morning at nine."
        assertEquals("and the report is due on Monday morning at nine.", TranscriptSeams.merge(earlier, later))
    }

    @Test
    fun keepsBothTextsWhenNothingMatches() {
        assertEquals("First part ends here. Second part starts.", TranscriptSeams.merge("First part ends here.", "Second part starts."))
    }

    @Test
    fun aMatchFarFromTheEdgeIsNotASeam() {
        // "the plan" appears in both, but early in the earlier text, so it is chance, not overlap.
        val earlier = "the plan was simple and we kept to it all quarter long without any surprises at all"
        val later = "Next we look at hiring and the plan for spring."
        assertEquals("$earlier $later", TranscriptSeams.merge(earlier, later))
    }

    @Test
    fun joinSkipsBlankPartsAndMergesInOrder() {
        val parts = listOf("one two three four", "", "three four five six", "five six seven")
        assertEquals("one two three four five six seven", TranscriptSeams.join(parts))
    }
}
