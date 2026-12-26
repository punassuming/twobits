package dev.scrybe.core.ask

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WordSearchTest {
    private val passages =
        listOf(
            AskPassage("a", 0, "We talked about the budget for the venue.", null),
            AskPassage("a", 1, "The venue deposit and the venue contract are due Friday.", null),
            AskPassage("b", 0, "Groceries and the dentist.", null),
            AskPassage("b", 1, "Plans for the venues in June, budget agreed.", null),
        )

    @Test
    fun ranksByDistinctWordsThenRepeats() {
        val ranked = WordSearch.rank("What did we say about the venue budget?", passages, 3)

        // Both words beat one word said twice; plurals count.
        assertEquals(listOf("a0", "b1", "a1"), ranked.map { "${it.recordingId}${it.pieceIndex}" })
    }

    @Test
    fun dropsStopWordsAndShortWords() {
        assertEquals(setOf("venue", "budget"), WordSearch.termsOf("What did we say about the venue budget?"))
        assertTrue(WordSearch.rank("what is it", passages, 5).isEmpty())
    }
}
