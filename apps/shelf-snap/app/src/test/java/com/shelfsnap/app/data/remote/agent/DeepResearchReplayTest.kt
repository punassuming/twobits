package com.shelfsnap.app.data.remote.agent

import androidx.test.core.app.ApplicationProvider
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.shelfsnap.app.data.model.Condition
import com.shelfsnap.app.data.model.Item
import com.shelfsnap.app.data.remote.PriceResearchResult
import com.shelfsnap.app.data.remote.PriceResearchService
import com.shelfsnap.app.data.remote.isUnreadablePage
import com.shelfsnap.app.data.remote.search.PageReaderResolver
import com.shelfsnap.app.data.remote.search.PageReaderService
import com.shelfsnap.app.data.remote.search.ReaderProvider
import com.shelfsnap.app.data.remote.search.ResolveReply
import com.shelfsnap.app.data.remote.search.SearchProvider
import com.shelfsnap.app.data.remote.search.WebSearchResolver
import com.shelfsnap.app.data.remote.search.WebSearchResult
import com.shelfsnap.app.data.remote.search.WebSearchService
import com.shelfsnap.app.data.remote.search.goneListingText
import com.shelfsnap.app.data.remote.search.isSearchRedirect
import com.shelfsnap.app.data.remote.search.marketplaceHostKey
import com.shelfsnap.app.data.remote.search.parseSerperResults
import com.shelfsnap.app.data.remote.search.resolveRedirectLinks
import com.twobits.agent.ModelAdapter
import com.twobits.agent.ModelConversation
import com.twobits.agent.ModelReply
import com.twobits.agent.ModelUsage
import com.twobits.agent.ToolCall
import com.twobits.agent.ToolChoice
import com.twobits.agent.ToolSpec
import com.twobits.webresearch.ListingPageData
import com.twobits.webresearch.toReaderText
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.Base64

/**
 * Replays a phone run offline: the real seed search, link handling, page checks, Deep research
 * harness and result building, with Serper's answers, page text and the model's choices served
 * from a fixture. No network and no paid calls, so a bad run can be reproduced and fixed for free.
 *
 * The fixture `deep-research-replay/sony-remote-2026-12-22.json` is the Dec 22 Sony remote run,
 * rebuilt from its screenshots. Serper's answers go through the real Serper parser; links marked
 * `goto` or `opaque` come back as google.com/goto redirects, the way they did on the phone.
 * The model is a rule-based stand-in ([RuleModel]) that judges titles the way that run's model did.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class DeepResearchReplayTest {
    private val fixture = loadFixture("sony-remote-2026-12-22.json")

    @Test
    fun dec22RunKeepsListingsAndGivesACloseVariantRange() {
        // As on the phone: only same-brand close models are near matches, nothing is a match.
        val result = replay(RuleModel(matchWhen = { false }))
        val research = result.research
        val debug = research.debug!!
        val deep = research.deepResearch!!

        // Every listing-scoped search now counts all its results as listings (the phone saw 1 to 3
        // of 8), including links whose redirect couldn't be read.
        debug.queries.filter { listingScoped(it.query) }.forEach { query ->
            assertEquals("${query.query}: ${query.unrecognizedUrls}", query.resultCount, query.legitResultCount)
        }
        assertTrue(debug.queries.flatMap { it.unrecognizedUrls.orEmpty() }.none { it.contains("google.com/goto") })
        // Craigslist: both /view/d/ posts and the classic post pages count; the search page doesn't.
        val craigslist = debug.queries.single { it.query.contains("site:craigslist.org") }
        // The Dec 24 run left one goto link under Craigslist; the later second try resolves it.
        assertEquals(5, craigslist.legitResultCount)
        assertEquals(listOf("https://www.craigslist.org/search/sss?query=sony%20remote"), craigslist.unrecognizedUrls)

        // Pages: the blocked eBay page reads as unreadable and another eBay listing takes its slot;
        // unresolved redirect links are never opened; Deep research opened none itself.
        assertTrue(debug.pageOutcomes.single { it.url == "https://www.ebay.com/itm/325577253687" }.unreadable)
        assertTrue(debug.pageOutcomes.any { it.url.contains("ebay.com") && it.verified })
        assertTrue(debug.pageOutcomes.none { it.url.contains("google.com") })
        assertEquals(debug.pageOutcomes.count { it.verified }, debug.pagesRead)
        assertEquals(0, deep.pageReads)

        // The item has no model saved, so the close models count (Rich, Dec 26): a price from
        // them, each marked as another model, and no "no exact match" range.
        assertNotNull(result.suggestedValue)
        assertTrue(research.comps.isNotEmpty())
        assertTrue(research.comps.all { it.otherModel == true })
        assertNull(deep.variantRange)
        // Bundles and lots never count: the 3-pack sold at $11.99 isn't used.
        assertTrue(research.comps.none { it.title.contains("3 Pack") })
        assertTrue(deep.rejected.filter { it.title.contains("3 Pack") }.none { it.nearMatch })
        // A listing used in the price isn't also listed as set aside.
        assertTrue(deep.rejected.none { rejected -> research.comps.any { it.sourceUrl == rejected.url } })
        assertNotNull(deep.missingDetail)
    }

    @Test
    fun dec22RunWithAModelSavedSetsOtherModelsAsideAndGivesARange() {
        // With a model saved, close models stay set aside: no price, a rough range from them.
        val result = replay(RuleModel(matchWhen = { false }), item = fixture.item.copy(model = "RMF-TX520U"))
        val research = result.research
        val deep = research.deepResearch!!
        assertNull(result.suggestedValue)
        assertTrue(research.comps.isEmpty())
        val range = assertNotNull(deep.variantRange).let { deep.variantRange!! }
        assertTrue(range.count >= 2)
        assertTrue(range.low <= range.median && range.median <= range.high)
        assertTrue(deep.rejected.filter { it.title.contains("3 Pack") }.none { it.nearMatch })
        // "Checked N results" adds up to the listings set aside.
        val checked = deep.steps.filter { it.startsWith("Checked ") }.sumOf { it.removePrefix("Checked ").substringBefore(' ').toInt() }
        assertEquals(deep.rejected.size, checked)
    }

    @Test
    fun whenGoogleHoldsTheLinksResultsStillCountAndAreJudgedFromTheirSnippets() {
        val result = replay(RuleModel(matchWhen = { false }), googleHoldsLinks = true)
        val debug = result.research.debug!!

        // Nothing resolved, yet every listing-scoped result still counts as a listing.
        debug.queries.filter { listingScoped(it.query) }.forEach { query ->
            assertEquals(query.query, query.resultCount, query.legitResultCount)
        }
        // Redirect links are never sent to the page reader.
        assertTrue(debug.pageOutcomes.none { it.url.contains("google.com") })
        // No model saved, so close models judged from their snippets price the item.
        assertTrue(result.research.comps.isNotEmpty())
    }

    @Test
    fun aSameBrandListingWithTheItemsFeaturesPricesTheItem() {
        // What the new prompt line asks for: a Sony RMF-TX800U voice remote with the item's app
        // buttons counts as a match when the item has no model of its own.
        val result = replay(RuleModel(matchWhen = { title -> title.contains("RMF-TX800U") }))
        val research = result.research

        assertTrue("comps: ${research.comps}", research.comps.size >= 3)
        assertTrue(research.comps.all { it.platformKey in setOf("ebay", "mercari", "offerup", "craigslist", "fbmarket") })
        val suggested = assertNotNull(result.suggestedValue).let { result.suggestedValue!! }
        assertTrue("suggested $suggested", suggested in 10.0..25.0)
        assertNull(research.deepResearch!!.variantRange)
    }

    @Test
    fun dec24FoundModelNumberIsSearchedEverywhereAndTextPricesCount() {
        // Dec 24 on 1.34.8: the model found RMF-TX520U and matched three listings, but stated no
        // price for them, so nothing was priced. Now it searches every marketplace with the model
        // number, and a match's own listing price in its text is enough.
        val model = RuleModel(matchWhen = { it.contains("RMF-TX520U", ignoreCase = true) }, statePrices = false, followUp = "Sony RMF-TX520U")
        val result = replay(model)
        val deep = result.research.deepResearch!!

        assertTrue(deep.steps.any { it.startsWith("Searched every marketplace for \"Sony RMF-TX520U\"") })
        assertTrue("comps: ${result.research.comps}", result.research.comps.isNotEmpty())
        assertNotNull(result.suggestedValue)
        assertTrue(deep.unusableMatches.orEmpty().isEmpty())
    }

    @Test
    fun theInAppBrowserReadsPricesThatSnippetsLack() {
        // Snippets with no prices, Mercari and OfferUp blocking cloud reads: with the in-app
        // browser, the pages' own listing data prices the matches.
        val model = RuleModel(matchWhen = { it.contains("RMF-TX520U", ignoreCase = true) }, statePrices = false, followUp = "Sony RMF-TX520U")
        val withJina = replay(model)
        val withBrowser = replay(RuleModel(matchWhen = { it.contains("RMF-TX520U", ignoreCase = true) }, statePrices = false, followUp = "Sony RMF-TX520U"), inAppBrowser = true)

        val outcomes = withBrowser.research.debug!!.pageOutcomes
        assertTrue(outcomes.filter { marketplaceHostKey(it.url) == "mercari" }.all { it.verified && it.pagePrice != null })
        assertTrue(withBrowser.research.comps.any { it.platformKey == "mercari" && it.price == 21.0 })
        assertNotNull(withBrowser.suggestedValue)
        // The cloud reader's run, on the same snippets, can't price Mercari at all.
        assertTrue(
            withJina.research.debug!!
                .pageOutcomes
                .filter { marketplaceHostKey(it.url) == "mercari" }
                .none { it.verified },
        )
    }

    @Test
    fun dec25MatchesTheModelNeverOpenedAreReadInCode() {
        // Dec 25: every match came from the model-number search and the model opened none, so
        // the in-app browser never saw them. Code now opens unpriced matches before pricing.
        val model = RuleModel(matchWhen = { it.contains("RMF-TX520U", ignoreCase = true) }, statePrices = false, followUp = "Sony RMF-TX520U", readsMatches = false)
        val result = replay(model, inAppBrowser = true)

        val opened =
            result.research.debug!!
                .pageOutcomes
                .filter { marketplaceHostKey(it.url) == "mercari" && it.pagePrice != null }
        assertTrue(opened.isNotEmpty())
        assertTrue(opened.all { it.detail == "replay page" })
        // The reads count in the run's totals.
        assertTrue(result.research.deepResearch!!.pageReads >= opened.size)
        assertTrue(result.research.comps.any { it.platformKey == "mercari" && it.price == 21.0 })
        assertNotNull(result.suggestedValue)
    }

    @Test
    fun aMatchWhosePageSaysRemovedIsNotPriced() {
        // A code read with no model turn after it: a removed listing's page must not set a price.
        val model = RuleModel(matchWhen = { it.contains("RMF-TX520U", ignoreCase = true) }, statePrices = false, followUp = "Sony RMF-TX520U", readsMatches = false)
        val result = replay(model, inAppBrowser = true, removedPages = true)
        assertTrue(result.research.comps.none { it.platformKey == "mercari" })
        assertTrue(
            result.research.deepResearch!!
                .rejected
                .any { it.reason.startsWith("Page check:") },
        )
    }

    @Test
    fun dec25MatchesPricedAfterTheModelFinishedCountInThePrice() {
        // Dec 25 on 1.34.10: the model cited one match, then code read four more matches' prices
        // after it had finished. Those showed as "judged a match but not used" and the price
        // rested on one listing. A match whose page now gives its price counts.
        val model =
            RuleModel(
                matchWhen = { it.contains("RMF-TX520U", ignoreCase = true) },
                statePrices = false,
                followUp = "Sony RMF-TX520U",
                readsMatches = false,
                citesOnly = 1,
            )
        val result = replay(model, inAppBrowser = true)
        // The model cited one match; the others were priced from their pages after it finished.
        val cited = 1
        assertTrue(result.research.comps.size > cited)
        assertTrue(result.research.comps.any { it.platformKey == "fbmarket" && it.price == 15.0 })
    }

    @Test
    fun aListingTheSiteSaysIsGoneIsSetAsideNotVerified() {
        // Mercari answers HTTP 410 "Not Available" for a sold or removed item. The page has text,
        // so it used to show as Verified with no price; it's a dead listing.
        val service = PriceResearchService(ApplicationProvider.getApplicationContext(), mockk(), mockk(), mockk(relaxed = true))
        assertEquals("the site says the listing is gone (sold or removed)", service.confirmedListingRejectionReason(goneListingText(410)))
        assertFalse(isUnreadablePage(goneListingText(410)))

        val model = RuleModel(matchWhen = { it.contains("RMF-TX520U", ignoreCase = true) }, statePrices = false, followUp = "Sony RMF-TX520U", readsMatches = false)
        val result = replay(model, inAppBrowser = true, gonePages = true)
        val mercari =
            result.research.debug!!
                .pageOutcomes
                .filter { marketplaceHostKey(it.url) == "mercari" }
        assertTrue(mercari.isNotEmpty())
        assertTrue(mercari.none { it.verified })
        assertTrue(result.research.comps.none { it.platformKey == "mercari" })
        assertTrue(
            result.research.deepResearch!!
                .rejected
                .any { it.reason.contains("listing is gone") },
        )
    }

    @Test
    fun dec25EveningAPickedModelIsSearchedFromTheStartAndPricesTheItem() {
        // Rich's Dec 25 evening run on 1.34.11: no model on the item, six Sony remotes back, no
        // price. After "Which one is yours?" saves RMF-TX520U, the standard searches use it and
        // its listings price the item.
        val model = RuleModel(matchWhen = { it.contains("RMF-TX520U", ignoreCase = true) })
        val result = replay(model, item = fixture.item.copy(model = "RMF-TX520U"))
        val queries =
            result.research.debug!!
                .queries
                .map { it.query }

        // Every marketplace gets the model; the generic searches beside them don't need it.
        assertEquals("queries: $queries", 8, queries.count { it.contains("RMF-TX520U") })
        assertTrue("queries: $queries", queries.first().contains("RMF-TX520U"))
        assertTrue("comps: ${result.research.comps}", result.research.comps.isNotEmpty())
        assertNotNull(result.suggestedValue)
    }

    // --- Replay plumbing -----------------------------------------------------------------------

    private fun replay(
        model: RuleModel,
        googleHoldsLinks: Boolean = false,
        inAppBrowser: Boolean = false,
        removedPages: Boolean = false,
        gonePages: Boolean = false,
        item: Item = fixture.item,
    ): PriceResearchResult {
        // With the in-app browser, search snippets carry no prices (as on the Dec 24 run) and the
        // pages that cloud readers can't open give their price from their listing data.
        val serper = ReplaySerper(fixture, googleHoldsLinks, snippetPrices = !inAppBrowser)
        val reader = ReplayReader(fixture, inAppBrowser, removedPages, gonePages)
        val searchResolver = mockk<WebSearchResolver>()
        every { searchResolver.resolve(SearchProvider.SERPER) } returns serper
        every { searchResolver.resolve(neq(SearchProvider.SERPER)) } returns null
        val readerResolver = mockk<PageReaderResolver>()
        every { readerResolver.resolve(any()) } returns reader
        val standard = PriceResearchService(ApplicationProvider.getApplicationContext(), searchResolver, readerResolver, mockk(relaxed = true))
        val agent = ShelfSnapPriceAgent(standard, searchResolver, readerResolver, mockk(relaxed = true))
        agent.adapterFactory = { model }
        val request =
            DeepResearchRequest(
                item = item,
                model = "gpt-6-luna",
                openAiAuthHeader = "Bearer replay",
                searchProviders = listOf(SearchProvider.SERPER to "replay"),
                readerProvider = if (inAppBrowser) ReaderProvider.IN_APP else ReaderProvider.JINA,
                readerKey = "replay",
            )
        return runBlocking { agent.research(request) }
    }

    private fun listingScoped(query: String): Boolean = listOf("ebay.com/itm", "mercari.com/us/item", "offerup.com/item", "facebook.com/marketplace/item").any { query.contains("site:$it") }

    private class Fixture(
        val item: Item,
        val search: List<Pair<String, JsonArray>>,
        val pages: Map<String, String>,
    )

    private fun loadFixture(name: String): Fixture {
        val file =
            listOf("src/test/resources/deep-research-replay/$name", "app/src/test/resources/deep-research-replay/$name")
                .map(::File)
                .first { it.exists() }
        val root = JsonParser.parseString(file.readText()).asJsonObject
        val item = root.getAsJsonObject("item")
        return Fixture(
            item =
                Item(
                    id = 1,
                    title = item.get("title").asString,
                    brand = item.get("brand").asString,
                    model = item.get("model").asString,
                    category = item.get("category").asString,
                    description = item.get("description").asString,
                    condition = Condition.GOOD,
                ),
            search = root.getAsJsonArray("search").map { it.asJsonObject.let { s -> s.get("scope").asString to s.getAsJsonArray("organic") } },
            pages = root.getAsJsonObject("pages").entrySet().associate { it.key to it.value.asString },
        )
    }

    /** Serper as it answered on the phone, through the real parser. */
    private class ReplaySerper(
        private val fixture: Fixture,
        private val googleHoldsLinks: Boolean,
        private val snippetPrices: Boolean = true,
    ) : WebSearchService {
        override val provider = SearchProvider.SERPER

        override suspend fun search(
            query: String,
            apiKey: String,
            limit: Int,
        ): List<WebSearchResult> {
            val organic = fixture.search.firstOrNull { (scope, _) -> query.contains("site:$scope") }?.second ?: JsonArray()
            val body =
                JsonObject().apply {
                    add(
                        "organic",
                        JsonArray().apply {
                            organic.forEach { el ->
                                val src = el.asJsonObject
                                add(
                                    JsonObject().apply {
                                        addProperty("title", src.get("title").asString)
                                        addProperty("link", servedLink(src.get("link").asString, src.get("via").asString))
                                        val snippet = src.get("snippet").asString
                                        addProperty("snippet", if (snippetPrices) snippet else snippet.replace(Regex("^\\$[0-9.]+ · "), ""))
                                    },
                                )
                            }
                        },
                    )
                }
            val parsed = parseSerperResults(body.toString(), limit)
            // Serper's /resolve, as described for the Oct 30 change: goto links resolve (here,
            // after one short retry-after), opaque ones never do.
            val redirects = parsed.withIndex().filter { isSearchRedirect(it.value.url) }.associate { it.index to it.value.url }
            var calls = 0
            val resolved =
                resolveRedirectLinks(redirects, maxWaitMs = 1_000) { links ->
                    calls++
                    // Google releases links about 30 s after the search; too long to wait for.
                    if (googleHoldsLinks) return@resolveRedirectLinks ResolveReply(emptyMap(), retryAfterSeconds = 30)
                    val ready = links.filter { (_, link) -> link in tokens }.let { if (calls == 1) it.take(it.size / 2) else it }
                    ResolveReply(ready.associate { (index, link) -> index to tokens.getValue(link) }, retryAfterSeconds = if (calls == 1) 0 else null)
                }
            return parsed.mapIndexed { index, result -> resolved[index]?.let { result.copy(url = it) } ?: result }
        }

        // The service runs its searches at once on several threads: plain maps here lost a
        // goto token now and then, so an eBay listing was never resolved or opened (main CI, Jan 2).
        private val tokens: MutableMap<String, String> = java.util.concurrent.ConcurrentHashMap()
        private val late: MutableMap<String, String> = java.util.concurrent.ConcurrentHashMap()
        private val lateCallCount =
            java.util.concurrent.atomic
                .AtomicInteger(0)
        val lateCalls: Int get() = lateCallCount.get()

        override suspend fun resolveLater(
            links: List<String>,
            apiKey: String,
        ): Map<String, String> {
            lateCallCount.incrementAndGet()
            return if (googleHoldsLinks) emptyMap() else links.mapNotNull { link -> late[link]?.let { link to it } }.toMap()
        }

        /** The link as Serper returned it: plain, a readable goto redirect, or an unreadable one. */
        private fun servedLink(
            link: String,
            via: String,
        ): String =
            when (via) {
                // Google's encrypted token: nothing readable inside, only Serper can resolve it.
                "goto" -> goto(link).also { tokens[it] = link }
                "opaque" -> goto(link)
                "late" -> goto(link).also { late[it] = link }
                else -> link
            }

        private fun goto(link: String): String {
            val token = Base64.getUrlEncoder().withoutPadding().encodeToString(("CAES" + link.hashCode()).toByteArray())
            return "https://www.google.com/goto?url=$token"
        }
    }

    /** Page text: the fixture's where given, otherwise a readable listing built from the result. */
    private class ReplayReader(
        private val fixture: Fixture,
        private val inAppBrowser: Boolean = false,
        private val removedPages: Boolean = false,
        private val gonePages: Boolean = false,
    ) : PageReaderService {
        override fun lastDiagnosis(pageUrl: String): String? = "replay page".takeIf { inAppBrowser }

        private val byUrl =
            fixture.search
                .flatMap { (_, organic) -> organic.map { it.asJsonObject } }
                .associate { it.get("link").asString to it }

        override suspend fun read(
            pageUrl: String,
            apiKey: String,
            maxChars: Int,
        ): String? {
            val src = byUrl[pageUrl]
            if (inAppBrowser && gonePages && marketplaceHostKey(pageUrl) == "mercari") return goneListingText(410)
            if (inAppBrowser && src != null && marketplaceHostKey(pageUrl) in setOf("mercari", "offerup", "fbmarket")) {
                // What the in-app browser builds from a page's listing data (ListingPageData).
                val price =
                    Regex("^\\$([0-9.]+)")
                        .find(src.get("snippet").asString)
                        ?.groupValues
                        ?.get(1)
                        ?.toDoubleOrNull()
                val notes = if (removedPages) "This listing has been removed by the seller. " + "Browse similar items. ".repeat(20) else "Seller notes: works."
                return ListingPageData(title = src.get("title").asString, price = price, currency = "USD", condition = "Used", text = notes).toReaderText(maxChars)
            }
            fixture.pages[pageUrl]?.let { return it }
            if (src == null) return null
            if (marketplaceHostKey(pageUrl) in setOf("mercari", "offerup")) return "Pardon our interruption. Please verify you are a human."

            val text =
                "${src.get("title").asString}\n\n${src.get("snippet").asString}\n\n" +
                    "Condition: used, works as it should. Ships within two days, or local pickup. " +
                    "Listed by a seller with good reviews. Ask any questions before buying. " +
                    "Item is exactly as pictured, from a smoke-free home, and comes with batteries."
            return text.take(maxChars)
        }
    }

    /**
     * Stands in for the model: judges every new result by its title, runs follow-up searches on four
     * marketplaces, then finishes. [matchWhen] decides what counts as a match; other Sony voice
     * remotes are near matches; the rest are rejected, as in the Dec 22 run.
     */
    private class RuleModel(
        private val matchWhen: (String) -> Boolean,
        private val statePrices: Boolean = true,
        /** When set, one search_all_marketplaces call with these words replaces the per-site searches. */
        private val followUp: String? = null,
        /** False for a model that never opens a match, as on the Dec 25 phone run. */
        private val readsMatches: Boolean = true,
        /** When set, the finish cites only this many matches, as the Dec 25 model cited one. */
        private val citesOnly: Int? = null,
    ) : ModelAdapter,
        ModelConversation {
        private val pending = ArrayDeque<Triple<String, String, Double?>>()
        private val matches = mutableListOf<String>()

        /** Matches with no price yet: opened with read_page, as the prompt asks. */
        private val toRead = ArrayDeque<String>()
        private val searches = ArrayDeque(if (followUp != null) listOf("all") else listOf("mercari", "offerup", "fbmarket", "craigslist"))
        private var finished = false
        private var turn = 0

        override fun start(
            systemPrompt: String,
            userMessage: String,
            tools: List<ToolSpec>,
        ): ModelConversation {
            queue(JsonParser.parseString(userMessage).asJsonObject.getAsJsonArray("evidence"))
            return this
        }

        override suspend fun next(choice: ToolChoice): ModelReply {
            turn++
            val forced = choice is ToolChoice.Only
            val call =
                when {
                    pending.isNotEmpty() && !forced -> judgeAll()
                    toRead.isNotEmpty() && !forced -> ToolCall("r$turn", "read_page", """{"id":"${toRead.removeFirst()}"}""")
                    searches.isNotEmpty() && !finished && !forced && followUp != null -> {
                        searches.removeFirst()
                        ToolCall("s$turn", "search_all_marketplaces", """{"query":"$followUp"}""")
                    }
                    searches.isNotEmpty() && !finished && !forced ->
                        ToolCall("s$turn", "marketplace_search", """{"platform":"${searches.removeFirst()}","query":"Sony RMF-TX800U voice remote"}""")
                    else -> {
                        finished = true
                        val ids = matches.take(citesOnly ?: matches.size).joinToString(",") { "\"$it\"" }
                        ToolCall(
                            "f$turn",
                            "finish",
                            """{"matches":[$ids],"summary":"Replay finish.","confidence":20,""" +
                                """"missing_detail":"The model number printed on the back of the remote, e.g. RMF-TX800U or RMF-TX920U."}""",
                        )
                    }
                }
            return ModelReply("", listOf(call), ModelUsage(3_000, 200))
        }

        override fun addToolResults(results: List<Pair<ToolCall, String>>) {
            results.forEach { (_, output) ->
                val obj = runCatching { JsonParser.parseString(output).asJsonObject }.getOrNull() ?: return@forEach
                obj.getAsJsonArray("results")?.let(::queue)
                obj.getAsJsonArray("searches")?.forEach { search -> queue(search.asJsonObject.getAsJsonArray("results")) }
            }
        }

        override fun addUserNote(text: String) = Unit

        private fun queue(records: JsonArray?) {
            records?.forEach { el ->
                val obj = el.asJsonObject
                // Like the real model, state the price the text shows (code checks it against the text).
                val price = obj.get("price")?.asDouble ?: obj.getAsJsonArray("dollar_amounts_in_text")?.firstOrNull()?.asDouble
                pending.add(Triple(obj.get("id").asString, obj.get("title").asString, price))
            }
        }

        private fun judgeAll(): ToolCall {
            val verdicts =
                pending.joinToString(",") { (id, title, price) ->
                    val verdict =
                        when {
                            matchWhen(title) && !Regex("(?i)lot|pack|parts|tv \\(|tv with").containsMatchIn(title) ->
                                "match".also {
                                    matches.add(id)
                                    if (price == null && readsMatches) toRead.add(id)
                                }
                            title.contains("Sony", ignoreCase = true) &&
                                title.contains("remote", ignoreCase = true) &&
                                !Regex("(?i)blu-?ray|lot|pack|parts|tv with").containsMatchIn(title) -> "near_match"
                            else -> "reject"
                        }
                    // Prices only for matches: near matches lean on the one amount their text shows.
                    val stated = price?.takeIf { verdict == "match" && statePrices }?.let { ",\"price\":$it" }.orEmpty()
                    """{"id":"$id","verdict":"$verdict","note":"replay: $verdict"$stated}"""
                }
            pending.clear()
            return ToolCall("v$turn", "record_evidence", """{"verdicts":[$verdicts]}""")
        }
    }
}
