package com.twobits.appkit

import com.twobits.agent.TextCompletion
import com.twobits.agent.TextToolAdapter
import com.twobits.appkit.chat.ChatField
import com.twobits.appkit.chat.ChatSubject
import com.twobits.appkit.chat.FieldChange
import com.twobits.appkit.chat.ItemChatAgent
import com.twobits.appkit.chat.conditionChatField
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ItemChatTest {
    private val subject =
        ChatSubject(
            name = "Pyrex bowl",
            fields = listOf(ChatField("year", "Year", ""), ChatField("pattern", "Pattern", "Primary"), conditionChatField("good")),
        )

    @Test
    fun `what the person says lands in the fields, and a value a field doesn't take is refused`() =
        runTest {
            val replies =
                ArrayDeque(
                    listOf(
                        """{"tool":"update_item","arguments":{"year":"1962","condition":"Fair","colour":"yellow"}}""",
                        """{"tool":"finish","arguments":{"reply":"Noted the year and the wear."}}""",
                    ),
                )
            val adapter = TextToolAdapter(TextCompletion { _, _, _ -> replies.removeFirst() })
            val reply = ItemChatAgent().send("Hoardr", subject, "It's from 1962 and a bit scuffed", emptyList(), adapter)
            assertEquals("Noted the year and the wear.", reply.reply)
            assertEquals(
                listOf(FieldChange("year", "Year", "", "1962"), FieldChange("condition", "Condition", "good", "fair")),
                reply.changes,
            )
            assertNull(reply.error)
        }

    @Test
    fun `a choice field takes only its choices, matched without case`() {
        val field = ChatField("kind", "Kind", "", choices = listOf("Books", "Toys"))
        assertEquals("Books", ItemChatAgent.accepted(field, " books "))
        assertNull(ItemChatAgent.accepted(field, "Lamps"))
        assertEquals("anything", ItemChatAgent.accepted(ChatField("n", "Notes", ""), "anything"))
    }

    @Test
    fun `undo puts back only fields still holding what that reply wrote`() {
        val changes = listOf(FieldChange("year", "Year", "", "1962"), FieldChange("notes", "Notes", "a", "a b"))
        val (undo, kept) =
            com.twobits.appkit.chat.ItemChatSession
                .undoable(changes, mapOf("year" to "1962", "notes" to "a b c"))
        assertEquals(listOf("year"), undo.map { it.key })
        assertEquals(listOf("notes"), kept.map { it.key })
    }
}
