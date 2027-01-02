package com.shelfsnap.app.data.remote.agent

import com.google.gson.JsonObject
import com.shelfsnap.app.data.model.PageReadOutcome
import com.shelfsnap.app.data.remote.search.PageReaderService
import com.twobits.agent.EvidenceStore
import com.twobits.agent.NewEvidence
import com.twobits.agent.ToolContext
import com.twobits.agent.ToolOutcome
import com.twobits.agent.Verdict
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
            val tool = ReadPageTool(reader, "key", "Jina AI Reader", rejectionReason = { null })

            val outcome = tool.call(JsonObject().apply { addProperty("id", "e1") }, ToolContext(store))

            assertTrue(outcome is ToolOutcome.Ok)
            assertTrue(page.indexOf("\$47.50") > 1_200)
            store.setVerdict("e1", Verdict.MATCH, "same", statedPrice = 47.5)
            val comps = compsFrom(store, listOf("e1"))
            assertEquals(47.5, comps.single().price, 0.001)
        }

    @Test
    fun blockedPageKeepsTheSnippetPriceAndCountsAsUnreadable() =
        runTest {
            // eBay and OfferUp pages came back at 155 and 185 characters in a phone test.
            val reader =
                object : PageReaderService {
                    override suspend fun read(
                        pageUrl: String,
                        apiKey: String,
                        maxChars: Int,
                    ): String = "Please verify you are a human to continue."
                }
            val store = EvidenceStore()
            store.add(NewEvidence("web_search", "Sony RMT-TX100U remote", "https://offerup.com/item/detail/1", "offerup", snippet = "Sony remote \$12 pickup"))
            val outcomes = mutableListOf<PageReadOutcome>()
            val tool =
                ReadPageTool(reader, "key", "Jina AI Reader", rejectionReason = { "blocked" }, onOutcome = { outcomes.add(it) })

            val outcome = tool.call(JsonObject().apply { addProperty("id", "e1") }, ToolContext(store))

            assertTrue(outcome is ToolOutcome.Ok)
            assertTrue((outcome as ToolOutcome.Ok).summary.startsWith("Couldn't read the OfferUp listing"))
            assertTrue(outcomes.single().unreadable)
            assertFalse(store.get("e1")!!.pageVerified)
            store.setVerdict("e1", Verdict.MATCH, "same", statedPrice = 12.0)
            assertEquals(12.0, compsFrom(store, listOf("e1")).single().price, 0.001)
        }

    @Test
    fun ebayPagesAreOpenedOnlyByTheInAppBrowser() =
        runTest {
            // Rich, Dec 26: "if we can read it from a web page in our browser, we should use that data".
            val opened = mutableListOf<String>()
            val reader =
                object : PageReaderService {
                    override suspend fun read(
                        pageUrl: String,
                        apiKey: String,
                        maxChars: Int,
                    ): String = "Title: Sony RMF-TX520U\nPrice: \$22.00 (from the page's listing data)".also { opened.add(pageUrl) }
                }
            val store = EvidenceStore()
            store.add(NewEvidence("seed", "Sony RMF-TX520U", "https://www.ebay.com/itm/325577253687", "ebay"))
            val args = JsonObject().apply { addProperty("id", "e1") }

            val cloud = ReadPageTool(reader, "key", "Jina AI Reader", rejectionReason = { null }).call(args, ToolContext(store))
            assertTrue(cloud is ToolOutcome.Failed)
            assertTrue(opened.isEmpty())

            val inApp = ReadPageTool(reader, "in-app-browser", "In-app browser", rejectionReason = { null }, readsEbay = true).call(args, ToolContext(store))
            assertTrue(inApp is ToolOutcome.Ok)
            assertEquals(listOf("https://www.ebay.com/itm/325577253687"), opened)
            assertTrue(ebayPagesReadable(com.shelfsnap.app.data.remote.search.ReaderProvider.IN_APP))
            assertFalse(ebayPagesReadable(com.shelfsnap.app.data.remote.search.ReaderProvider.JINA))
        }

    @Test
    fun aPageAlreadyFoundGoneIsNotOpenedAgain() =
        runTest {
            var reads = 0
            val reader =
                object : PageReaderService {
                    override suspend fun read(
                        pageUrl: String,
                        apiKey: String,
                        maxChars: Int,
                    ): String {
                        reads++
                        return "410 Not Available"
                    }
                }
            val store = EvidenceStore()
            store.add(NewEvidence("seed", "Sony remote", "https://www.mercari.com/us/item/m1", "mercari"))
            val gone = PageReadOutcome("Mercari", "https://www.mercari.com/us/item/m1", verified = false, reason = "the site says the listing is gone (sold or removed)")
            val tool = ReadPageTool(reader, "key", "In-app browser", rejectionReason = { null }, earlierFailedRead = { url -> gone.takeIf { it.url == url } })

            val outcome = tool.call(JsonObject().apply { addProperty("id", "e1") }, ToolContext(store))

            assertEquals(0, reads)
            assertTrue(outcome is ToolOutcome.Skipped)
            assertTrue((outcome as ToolOutcome.Skipped).message.contains("gone"))
        }

    @Test
    fun aMarketplaceWhoseLivePagesShowNoPriceIsJudgedFromSnippets() {
        // Rich's Jan 2 run opened ten Facebook Marketplace pages and none showed a price.
        val noPrice =
            com.shelfsnap.app.data.model
                .PageReadOutcome("FB Marketplace", "https://www.facebook.com/marketplace/item/1", verified = true)
        val gone = noPrice.copy(url = "u2", verified = false, reason = "gone")
        val priced = noPrice.copy(url = "u3", pagePrice = 40.0)
        assertFalse(marketplaceShowsNoPrices("FB Marketplace", listOf(noPrice, gone)))
        assertTrue(marketplaceShowsNoPrices("FB Marketplace", listOf(noPrice, noPrice.copy(url = "u4"))))
        assertFalse(marketplaceShowsNoPrices("FB Marketplace", listOf(noPrice, noPrice.copy(url = "u4"), priced)))
        assertFalse(marketplaceShowsNoPrices("Mercari", listOf(noPrice, noPrice.copy(url = "u4"))))
    }
}
