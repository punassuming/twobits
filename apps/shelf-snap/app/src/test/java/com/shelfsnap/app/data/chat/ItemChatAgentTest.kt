package com.shelfsnap.app.data.chat

import com.shelfsnap.app.data.model.Condition
import com.shelfsnap.app.data.model.Item
import com.shelfsnap.app.data.model.ListingStatus
import com.shelfsnap.app.data.model.MarketResearch
import com.shelfsnap.app.data.model.PlatformListing
import com.shelfsnap.app.ui.chat.ItemChatViewModel
import com.twobits.agent.ChatTurn
import com.twobits.agent.ModelAdapter
import com.twobits.agent.ModelConversation
import com.twobits.agent.ModelPrice
import com.twobits.agent.ModelReply
import com.twobits.agent.ModelUsage
import com.twobits.agent.StopReason
import com.twobits.agent.ToolCall
import com.twobits.agent.ToolChoice
import com.twobits.agent.ToolSpec
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class ItemChatAgentTest {
    private val item =
        Item(
            id = 3,
            title = "Nintendo Switch",
            brand = "Nintendo",
            category = "Game console",
            condition = Condition.EXCELLENT,
            description = "Console with dock.",
            listings = listOf(PlatformListing("ebay", ListingStatus.DRAFT, 220.0, title = "Nintendo Switch", description = "Console with dock.")),
            marketResearch = MarketResearch(retrievedAt = 10L, lowPrice = 150.0, highPrice = 260.0),
        )
    private val price = ModelPrice(0.10, 0.50)

    private fun request(message: String) = ItemChatRequest(item, message, price, maxCostUsd = 0.03)

    @Test
    fun `writes what the user says into the fields and the listing`() =
        runTest {
            val script =
                Script(
                    call(
                        "update_item",
                        """{"model":"OLED","color":"White","condition":"GOOD","description":"Console with dock. Small scratch on the back.","tags":["console","oled"]}""",
                    ),
                    call("update_listing", """{"platform":"ebay","title":"Nintendo Switch OLED White 64GB"}"""),
                    call("finish", """{"reply":"Got it, I added the OLED details."}"""),
                )
            val result = ItemChatAgent().send(request("It's the white OLED, small scratch on the back"), script)

            assertEquals(StopReason.FINISHED, result.stopReason)
            assertEquals("Got it, I added the OLED details.", result.reply)
            assertNull(result.error)
            assertEquals("OLED", result.item.model)
            assertEquals(Condition.GOOD, result.item.condition)
            assertEquals(listOf("console", "oled"), result.item.tags)
            assertEquals(
                "Nintendo Switch OLED White 64GB",
                result.item.listings
                    .single()
                    .title,
            )
            assertEquals(
                listOf("model", "color", "condition", "description", "tags", "listing:ebay:title"),
                result.changes.map { it.key },
            )
            assertTrue(researchOutOfDate(item, result.changes))
            assertTrue(script.userMessage.contains("\"brand\":\"Nintendo\""))
            assertTrue(script.userMessage.contains("small scratch on the back"))
        }

    @Test
    fun `a value that doesn't fit is refused and the rest kept`() =
        runTest {
            val script =
                Script(
                    call("update_item", """{"condition":"MINT","size":"64 GB","weight":"1 lb"}"""),
                    call("finish", """{"reply":"Saved the size."}"""),
                )
            val result = ItemChatAgent().send(request("64 gig, mint"), script)

            assertEquals(Condition.EXCELLENT, result.item.condition)
            assertEquals("64 GB", result.item.size)
            assertEquals(listOf("size"), result.changes.map { it.key })
            assertTrue(script.outputs.first().contains("\"refused\""))
        }

    @Test
    fun `a listing the item doesn't have is refused`() =
        runTest {
            val script =
                Script(
                    call("update_listing", """{"platform":"poshmark","title":"x"}"""),
                    call("finish", """{"reply":"There's no Poshmark listing."}"""),
                )
            val result = ItemChatAgent().send(request("change the poshmark title"), script)
            assertTrue(result.changes.isEmpty())
            assertTrue(script.outputs.first().contains("no poshmark listing"))
        }

    @Test
    fun `a question changes nothing`() =
        runTest {
            val script = Script(call("finish", """{"reply":"Research found 150 to 260 dollars."}"""))
            val result = ItemChatAgent().send(request("what's it worth?"), script)
            assertEquals("Research found 150 to 260 dollars.", result.reply)
            assertTrue(result.changes.isEmpty())
            assertEquals(item, result.item)
        }

    @Test
    fun `a failed model call gives a plain error`() =
        runTest {
            val result = ItemChatAgent().send(request("hello"), Script(failAtEnd = true))
            assertEquals(StopReason.MODEL_ERROR, result.stopReason)
            assertNotNull(result.error)
            assertNull(result.reply)
        }

    @Test
    fun `changes made before a failure are kept and reported`() =
        runTest {
            val script = Script(call("update_item", """{"color":"Red"}"""), failAtEnd = true)
            val result = ItemChatAgent().send(request("it's red"), script)
            assertEquals("Red", result.item.color)
            assertEquals("Updated 1 detail.", result.reply)
            assertNull(result.error)
        }

    @Test
    fun `history carries each reply's changes and leaves out errors`() {
        val messages =
            listOf(
                ItemChatMessage("1", fromUser = true, text = "it's white", at = 1),
                ItemChatMessage("2", fromUser = false, text = "Done.", at = 2, changes = listOf(ItemFieldChange("color", "Color", "", "White"))),
                ItemChatMessage("3", fromUser = false, text = "Couldn't reach the AI.", at = 3, isError = true),
                ItemChatMessage("4", fromUser = false, text = "Done.", at = 4, changes = listOf(ItemFieldChange("size", "Size", "", "XL")), undone = true),
            )
        val history = ItemChatViewModel.historyOf(messages)
        assertEquals(3, history.size)
        assertEquals(ChatTurn.Role.USER, history[0].role)
        assertEquals("Done. (Changed: Color.)", history[1].text)
        assertEquals("Done. (The user undid these changes: Size.)", history[2].text)
    }

    private fun call(
        name: String,
        args: String,
    ) = ModelReply("", listOf(ToolCall("c-$name-${args.hashCode()}", name, args)), ModelUsage(1_500, 120))
}

private class Script(
    vararg replies: ModelReply,
    private val failAtEnd: Boolean = false,
) : ModelAdapter,
    ModelConversation {
    private val queue = ArrayDeque(replies.toList())
    val outputs = mutableListOf<String>()
    var userMessage = ""

    override fun start(
        systemPrompt: String,
        userMessage: String,
        tools: List<ToolSpec>,
    ): ModelConversation {
        this.userMessage = userMessage
        return this
    }

    override suspend fun next(choice: ToolChoice): ModelReply {
        if (queue.isEmpty() && failAtEnd) throw IOException("model down")
        return queue.removeFirstOrNull() ?: ModelReply("", emptyList())
    }

    override fun addToolResults(results: List<Pair<ToolCall, String>>) {
        results.forEach { outputs.add(it.second) }
    }

    override fun addUserNote(text: String) = Unit
}
