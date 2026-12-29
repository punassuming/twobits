package com.shelfsnap.app.data.remote

import androidx.test.core.app.ApplicationProvider
import com.shelfsnap.app.data.model.Condition
import com.shelfsnap.app.data.model.Item
import com.shelfsnap.app.data.remote.agent.NOTHING_READ
import com.shelfsnap.app.data.remote.search.PageReaderResolver
import com.shelfsnap.app.data.remote.search.PageReaderService
import com.shelfsnap.app.data.remote.search.ReaderProvider
import com.shelfsnap.app.data.remote.search.SearchProvider
import com.shelfsnap.app.data.remote.search.WebSearchResolver
import com.shelfsnap.app.data.remote.search.WebSearchResult
import com.shelfsnap.app.data.remote.search.WebSearchService
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException
import java.io.InterruptedIOException
import java.util.Collections

/** The Dec 28 phone run: every Serper search timed out and nothing else was tried. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class SearchFallbackTest {
    private val item = Item(id = 1, title = "Sony TV Remote Control", brand = "Sony", category = "Electronics", condition = Condition.GOOD)

    private class Fake(
        override val provider: SearchProvider,
        /** How many searches fail before the service starts answering; -1 for never. */
        private val failFirst: Int = 0,
    ) : WebSearchService {
        val queries: MutableList<String> = Collections.synchronizedList(mutableListOf())
        var resets = 0
        private var calls = 0

        override suspend fun search(
            query: String,
            apiKey: String,
            limit: Int,
        ): List<WebSearchResult> {
            queries.add(query)
            val n = synchronized(this) { calls++ }
            if (failFirst < 0 || n < failFirst) throw InterruptedIOException("timeout")
            return listOf(WebSearchResult("Sony remote", "https://www.mercari.com/us/item/m$n/", "Sony remote"))
        }

        override fun resetConnections() {
            resets++
        }
    }

    private fun service(vararg fakes: Fake): PriceResearchService {
        val resolver = mockk<WebSearchResolver>()
        fakes.forEach { fake -> every { resolver.resolve(fake.provider) } returns fake }
        return PriceResearchService(ApplicationProvider.getApplicationContext(), resolver, mockk(relaxed = true), mockk(relaxed = true))
    }

    private fun seed(
        service: PriceResearchService,
        providers: List<Pair<SearchProvider, String>>,
        maxSearchUsd: Double? = null,
    ) = runBlocking { service.gatherSeedEvidence(item, providers, null, null, null, null, {}, maxSearchUsd) }

    @Test
    fun marketplaceSearchesMoveToAProviderThatStillAnswers() {
        val serper = Fake(SearchProvider.SERPER, failFirst = -1)
        val jina = Fake(SearchProvider.JINA)

        val evidence = seed(service(serper, jina), listOf(SearchProvider.SERPER to "k", SearchProvider.JINA to "k"))

        assertTrue(jina.queries.any { it.contains("site:mercari.com") })
        assertTrue(evidence.results.isNotEmpty())
        assertEquals(setOf("serper"), evidence.downProviderKeys)
        // Serper's marketplace searches all failed, so its broadening searches were skipped.
        assertTrue(serper.queries.none { "site:" !in it })
    }

    @Test
    fun aLoneProviderGetsOneTryOnAFreshConnection() {
        val firstRun = Fake(SearchProvider.SERPER, failFirst = -1)
        val down = seed(service(firstRun), listOf(SearchProvider.SERPER to "k"))
        // Still down: one probe after the reset, not a second round of every search.
        val core = firstRun.queries.size - 1
        assertTrue(firstRun.resets >= 1)
        assertTrue(down.results.isEmpty())
        assertTrue(down.error!!.startsWith("Serper.dev didn't answer"))
        assertTrue(core > 1)

        val recovering = Fake(SearchProvider.SERPER, failFirst = core)
        val evidence = seed(service(recovering), listOf(SearchProvider.SERPER to "k"))
        assertTrue(evidence.results.isNotEmpty())
        assertNull(evidence.error)
        assertTrue(evidence.downProviderKeys.isEmpty())
        // The probe and then the rest of the first round, once each.
        assertEquals(core * 2, recovering.queries.size)
    }

    @Test
    fun recoverySearchesStayWithinTheSeedAllowance() {
        // Codex on #265: replaying every search after a probe must not pass the seed allowance.
        val down = Fake(SearchProvider.SEARCHAPI, failFirst = -1)
        seed(service(down), listOf(SearchProvider.SEARCHAPI to "k"), maxSearchUsd = 0.012)
        val firstRound = down.queries.size - 1
        val searchapi = Fake(SearchProvider.SEARCHAPI, failFirst = firstRound)

        seed(service(searchapi), listOf(SearchProvider.SEARCHAPI to "k"), maxSearchUsd = 0.012)

        // Failed searches aren't billed; answered ones cost $0.004, so $0.012 pays for three.
        assertTrue(firstRound > 3)
        assertEquals(3, searchapi.queries.size - firstRound)
    }

    @Test
    fun providersRetryingTogetherShareTheSeedAllowance() {
        // Codex on #265: two providers retrying at once mustn't each get the whole allowance.
        val providers = listOf(SearchProvider.SEARCHAPI to "k", SearchProvider.SERPER to "k")
        val downApi = Fake(SearchProvider.SEARCHAPI, failFirst = -1)
        val downSerper = Fake(SearchProvider.SERPER, failFirst = -1)
        seed(service(downApi, downSerper), providers, maxSearchUsd = 0.012)
        val apiFirstRound = downApi.queries.size - 1
        val serperFirstRound = downSerper.queries.size
        val searchapi = Fake(SearchProvider.SEARCHAPI, failFirst = apiFirstRound)
        val serper = Fake(SearchProvider.SERPER, failFirst = -1)

        seed(service(searchapi, serper), providers, maxSearchUsd = 0.012)

        // SearchAPI is shared out first and takes all $0.012 (three searches); Serper gets no retry.
        assertEquals(3, searchapi.queries.size - apiFirstRound)
        assertEquals(serperFirstRound, serper.queries.size)
    }

    @Test
    fun braveTakingOverStaysWithinTheSeedAllowance() {
        // Codex on #265: Brave's marketplace and broadening searches share what's left.
        val serper = Fake(SearchProvider.SERPER, failFirst = -1)
        val brave = Fake(SearchProvider.BRAVE)

        seed(service(serper, brave), listOf(SearchProvider.SERPER to "k", SearchProvider.BRAVE to "k"), maxSearchUsd = 0.006)

        // Brave costs $0.002 a search, so $0.006 pays for three.
        assertEquals(3, brave.queries.size)
    }

    @Test
    fun aSeedReadThatGotNothingCanBeTriedAgain() {
        // Codex on #265: a read that timed out isn't a blocked page, so a later read may open it.
        val reader = mockk<PageReaderService>(relaxed = true)
        coEvery { reader.read(any(), any(), any()) } returns null
        val readers = mockk<PageReaderResolver>()
        every { readers.resolve(any()) } returns reader
        val resolver = mockk<WebSearchResolver>()
        val searchapi = Fake(SearchProvider.SEARCHAPI)
        every { resolver.resolve(SearchProvider.SEARCHAPI) } returns searchapi
        val service = PriceResearchService(ApplicationProvider.getApplicationContext(), resolver, readers, mockk(relaxed = true))

        val evidence =
            runBlocking {
                service.gatherSeedEvidence(item, listOf(SearchProvider.SEARCHAPI to "k"), ReaderProvider.IN_APP, "in-app", null, null, {}, null)
            }

        assertTrue(evidence.pageOutcomes.isNotEmpty())
        assertTrue(evidence.pageOutcomes.all { it.reason == NOTHING_READ })
    }

    @Test
    fun ioFailuresOtherThanTimeoutsAreReported() {
        val failing =
            object : WebSearchService {
                override val provider = SearchProvider.SERPER

                override suspend fun search(
                    query: String,
                    apiKey: String,
                    limit: Int,
                ): List<WebSearchResult> = throw IOException("Serper search failed: HTTP 403")
            }
        val resolver = mockk<WebSearchResolver>()
        every { resolver.resolve(SearchProvider.SERPER) } returns failing
        val service = PriceResearchService(ApplicationProvider.getApplicationContext(), resolver, mockk(relaxed = true), mockk(relaxed = true))

        val evidence = seed(service, listOf(SearchProvider.SERPER to "k"))

        assertTrue(evidence.error!!.contains("HTTP 403"))
    }
}
