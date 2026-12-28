package com.twobits.pricedrop.ui.ask

import org.junit.Assert.assertEquals
import org.junit.Test

/** Ask sends the new question last, so the model answers it and not the one before (Rich, Dec 27). */
class ChatHistoryTest {
    @Test
    fun `the new question goes last`() {
        val earlier =
            listOf(
                ChatMessage("user", "Is this a real product? https://www.target.com/p/airpods-5"),
                ChatMessage("assistant", "That link shows Apple AirPods 5."),
            )

        val sent = chatHistoryFor(earlier, "find links to fenix 9 pro")

        assertEquals(3, sent.size)
        assertEquals(ChatMessage("user", "find links to fenix 9 pro"), sent.last())
    }

    @Test
    fun `a long chat sends only its latest messages`() {
        val earlier = (1..50).map { ChatMessage(if (it % 2 == 0) "assistant" else "user", "m$it") }

        val sent = chatHistoryFor(earlier, "q")

        assertEquals(MAX_HISTORY_MESSAGES + 1, sent.size)
        assertEquals("m31", sent.first().content)
        assertEquals("q", sent.last().content)
    }
}
