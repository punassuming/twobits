package com.twobits.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatHistoryTest {
    @Test
    fun `no history sends the message as it is`() {
        assertEquals("Which venue?", userMessageWithHistory("Which venue?", emptyList()))
    }

    @Test
    fun `history comes first and the new message last`() {
        val sent =
            userMessageWithHistory(
                "Who pays for it?",
                listOf(ChatTurn(ChatTurn.Role.USER, "Which venue?"), ChatTurn(ChatTurn.Role.ASSISTANT, "The lakeside hall.")),
            )

        assertTrue(sent.indexOf("Which venue?") < sent.indexOf("The lakeside hall."))
        assertTrue(sent.trimEnd().endsWith("Who pays for it?"))
    }
}
