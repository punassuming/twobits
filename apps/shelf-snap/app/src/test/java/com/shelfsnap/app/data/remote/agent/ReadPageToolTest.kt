package com.shelfsnap.app.data.remote.agent

import com.google.gson.JsonObject
import com.shelfsnap.app.data.remote.search.PageReaderService
import com.twobits.agent.EvidenceStore
import com.twobits.agent.NewEvidence
import com.twobits.agent.ToolContext
import com.twobits.agent.ToolOutcome
import com.twobits.agent.Verdict
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReadPageToolTest {
    @Test
    fun priceFurtherDownThePageCanStillBeConfirmed() =
        runTest {
            val page = "Instant Pot Duo 6 qt. " + "Details about the cooker. ".repeat(80) + "Sold for \$47.50"
            val reader =
                object : PageReaderService {
                    override suspend fun read(
                        pageUrl: String,
                        apiKey: String,
                        maxChars: Int,
                    ): String = page.take(maxChars)
                }
            val store = EvidenceStore()
            store.add(NewEvidence("web_search", "Instant Pot Duo", "https://www.mercari.com/us/item/m9", "mercari"))
            val tool = ReadPageTool(reader, "key", "Jina AI Reader") { null }

            val outcome = tool.call(JsonObject().apply { addProperty("id", "e1") }, ToolContext(store))

            assertTrue(outcome is ToolOutcome.Ok)
            assertTrue(page.indexOf("\$47.50") > 1_200)
            store.setVerdict("e1", Verdict.MATCH, "same", statedPrice = 47.5)
            val comps = compsFrom(store, listOf("e1"))
            assertEquals(47.5, comps.single().price, 0.001)
        }
}
