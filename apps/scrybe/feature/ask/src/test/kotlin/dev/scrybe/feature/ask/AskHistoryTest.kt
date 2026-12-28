package dev.scrybe.feature.ask

import com.twobits.agent.ChatTurn
import com.twobits.agent.StopReason
import dev.scrybe.core.ask.AskAddedTask
import dev.scrybe.core.ask.AskAnswer
import dev.scrybe.core.ask.AskResult
import org.junit.Assert.assertEquals
import org.junit.Test

class AskHistoryTest {
    private fun answered(
        question: String,
        answer: String,
        added: List<AskAddedTask> = emptyList(),
    ) = AskExchange(
        id = question,
        question = question,
        result = AskResult(AskAnswer(answer, emptyList(), true), null, emptyList(), 0.0, 1, 0, 0L, StopReason.FINISHED, added),
    )

    @Test
    fun `answered exchanges become turns without citation markers`() {
        val turns = historyOf(listOf(answered("Which venue?", "The lakeside hall [1][2].")))

        assertEquals(
            listOf(ChatTurn(ChatTurn.Role.USER, "Which venue?"), ChatTurn(ChatTurn.Role.ASSISTANT, "The lakeside hall.")),
            turns,
        )
    }

    @Test
    fun `failed exchanges are left out and added tasks are named`() {
        val task = AskAddedTask("t", "Book the caterer", "r", "Venue call", null, null)
        val turns =
            historyOf(
                listOf(
                    AskExchange(id = "x", question = "broken", failure = "Stopped."),
                    answered("Add a caterer task", "Done.", listOf(task)),
                ),
            )

        assertEquals(2, turns.size)
        assertEquals("Done. (Tasks added: Book the caterer.)", turns[1].text)
    }

    @Test
    fun `only the latest exchanges go along`() {
        val turns = historyOf((1..10).map { answered("q$it", "a$it") })

        assertEquals(MAX_HISTORY_EXCHANGES * 2, turns.size)
        assertEquals("q5", turns.first().text)
    }
}
