package com.twobits.pricedrop.ui.search

import com.twobits.pricedrop.data.remote.PriceDropApiClient
import com.twobits.pricedrop.data.remote.model.SearchHit
import com.twobits.pricedrop.data.repository.AddResult
import com.twobits.pricedrop.data.repository.PickedSource
import com.twobits.pricedrop.data.repository.ProductSearchOutcome
import com.twobits.pricedrop.data.repository.ResearchCandidate
import com.twobits.pricedrop.data.repository.ResearchSeed
import com.twobits.pricedrop.data.repository.SearchProblem
import com.twobits.pricedrop.data.repository.WatchlistRepository
import com.twobits.pricedrop.data.research.PagePriceReader
import com.twobits.pricedrop.domain.product.ProductIdentity
import com.twobits.webresearch.ListingPageData
import com.twobits.webresearch.LoadedPage
import io.mockk.coEvery
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Search says why it found nothing, and takes a pasted link however it comes (Rich, Dec 27). */
@OptIn(ExperimentalCoroutinesApi::class)
class SearchViewModelTest {
    private val repo = mockk<WatchlistRepository>()
    private val api = mockk<PriceDropApiClient>(relaxed = true)
    private val pages = mutableMapOf<String, LoadedPage?>()
    private val readUrls = mutableListOf<String>()
    private val pageReader =
        object : PagePriceReader {
            override suspend fun read(
                url: String,
                onOpen: () -> Unit,
            ): LoadedPage? {
                readUrls += url
                return pages[url]
            }
        }
    private lateinit var viewModel: SearchViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        coEvery { api.readPage(any()) } returns ""
        viewModel = SearchViewModel(repo, api, pageReader)
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `no search service says how to set one up instead of no results`() {
        coEvery { repo.searchProductsWithStatus("fenix 9 pro") } returns
            ProductSearchOutcome(emptyList(), problem = SearchProblem.NoService)

        search("fenix 9 pro")

        val state = viewModel.uiState.value as SearchUiState.Error
        assertEquals(SearchViewModel.NO_SEARCH_SERVICE_MESSAGE, state.message)
    }

    @Test
    fun `pro search without its service says so`() {
        coEvery { repo.searchProductsWithStatus(any()) } returns
            ProductSearchOutcome(emptyList(), problem = SearchProblem.ProUnavailable)

        search("fenix 9 pro")

        assertEquals(SearchViewModel.PRO_SEARCH_UNAVAILABLE_MESSAGE, (viewModel.uiState.value as SearchUiState.Error).message)
    }

    @Test
    fun `failed services pass on what they said`() {
        coEvery { repo.searchProductsWithStatus(any()) } returns
            ProductSearchOutcome(emptyList(), problem = SearchProblem.ServicesFailed(listOf("Serper credential is missing")))

        search("fenix 9 pro")

        assertTrue((viewModel.uiState.value as SearchUiState.Error).message.contains("Serper credential is missing"))
    }

    @Test
    fun `close matches show as such`() {
        coEvery { repo.searchProductsWithStatus(any()) } returns
            ProductSearchOutcome(listOf(SearchHit("Garmin fēnix 8 Pro", 999.99, "serper", "https://example.com/f8")), closeMatchesOnly = true)

        search("fenix 9 pro")

        val state = viewModel.uiState.value as SearchUiState.Results
        assertTrue(state.closeMatchesOnly)
        assertEquals("Garmin fēnix 8 Pro", state.items.single().title)
    }

    @Test
    fun `a shared link with its title in front is read as a link`() {
        val url = "https://www.garmin.com/en-US/p/123456"
        pages[url] = LoadedPage(url, ListingPageData(title = "fēnix 8 Pro | Garmin", price = 999.99, currency = "USD"), 200, null, "")

        coEvery { repo.researchSeedFor(any(), any()) } returns ResearchSeed(emptyList(), true, emptyList())

        search("Check out fēnix 8 Pro | Garmin $url")

        assertEquals(listOf(url), readUrls)
        // A pasted page opens the pick-and-pin screen with that page ticked (Dec 30 plan).
        val pick = (viewModel.uiState.value as SearchUiState.Picking).pick
        assertEquals("fēnix 8 Pro", pick.item.title)
        assertEquals(listOf(url), pick.ticked.map { it.url })
        assertEquals(
            999.99,
            pick.ticked
                .single()
                .tab.price!!,
            0.001,
        )
    }

    @Test
    fun `picking a result reads its stores and every store page, ticks the cheapest, and tracks them`() {
        val bestBuy = "https://www.bestbuy.com/site/1"
        val target = "https://www.target.com/p/2"
        val other = "https://www.amazon.com/dp/3"
        pages[bestBuy] = LoadedPage(bestBuy, ListingPageData(title = "Apple AirPods Pro 3", price = 199.99, currency = "USD"), 200, null, "")
        pages[target] = LoadedPage(target, ListingPageData(title = "Apple AirPods Pro 3", price = 189.0, currency = "USD"), 200, null, "")
        pages[other] = LoadedPage(other, ListingPageData(title = "RIDGID Pro tool bag", price = 39.0, currency = "USD"), 200, null, "")
        coEvery { repo.researchSeedFor(any(), any()) } returns
            ResearchSeed(listOf(ResearchCandidate(target, "AirPods", null), ResearchCandidate(other, "bag", null)), true, emptyList())
        val pinned = slot<List<PickedSource>>()
        coEvery { repo.trackItem(any(), capture(pinned), any()) } returns AddResult.Added(7)
        coEvery { repo.backfillHistoryIfNeeded(7, "B0ASIN") } returns Unit
        val result = SearchResult("Apple AirPods Pro 3", 199.99, "serper", bestBuy, identity = ProductIdentity(asin = "B0ASIN"))

        viewModel.pick(result)

        val pick = (viewModel.uiState.value as SearchUiState.Picking).pick
        assertEquals(listOf(target, bestBuy), pick.sellers.map { it.url })
        assertEquals(listOf(other), pick.setAside.map { it.url })
        assertEquals(setOf(target, bestBuy), pick.ticked.map { it.url }.toSet())
        var opened = 0L
        viewModel.trackPicked(150.0) { opened = it }
        assertEquals(7L, opened)
        assertEquals(setOf(PickedSource(target, 189.0), PickedSource(bestBuy, 199.99)), pinned.captured.toSet())
        io.mockk.coVerify { repo.backfillHistoryIfNeeded(7, "B0ASIN") }
    }

    @Test
    fun `a page that opens without a readable price can still be watched`() {
        val url = "https://www.example.com/p/9"
        pages[url] = LoadedPage(url, ListingPageData(title = "Some watch"), 200, null, "")

        search(url)

        val state = viewModel.uiState.value as SearchUiState.UrlConfirm
        assertEquals("Some watch", state.title)
        assertNull(state.price)
        assertTrue(state.followsPage)
    }

    @Test
    fun `a bot check page says so`() {
        val url = "https://www.example.com/p/9"
        pages[url] = LoadedPage(url, ListingPageData(title = "Just a moment"), 403, "verify you are human", "")

        search(url)

        assertEquals(SearchViewModel.URL_BOT_CHECK_MESSAGE, (viewModel.uiState.value as SearchUiState.Error).message)
    }

    @Test
    fun `links are found in what was typed`() {
        assertEquals("https://a.com/x", SearchViewModel.productUrlIn("  https://a.com/x  "))
        assertEquals("https://a.com/x?y=1", SearchViewModel.productUrlIn("Look at this: https://a.com/x?y=1."))
        assertEquals("https://www.target.com/p/123", SearchViewModel.productUrlIn("www.target.com/p/123"))
        assertEquals("https://amzn.to/abc", SearchViewModel.productUrlIn("amzn.to/abc"))
        assertNull(SearchViewModel.productUrlIn("fenix 9 pro"))
        assertNull(SearchViewModel.productUrlIn("iPhone 16.5"))
        assertNull(SearchViewModel.productUrlIn("garmin.com"))
    }

    private fun search(text: String) {
        viewModel.onQueryChange(text)
        viewModel.search()
    }

    @Test
    fun servicesSwitchedOffAreNamed() {
        assertEquals(
            "Serper.dev has a key saved but is switched off for search. Turn it on in Settings › Services, or paste the product's link here instead.",
            SearchViewModel.messageFor(SearchProblem.ServicesOff(listOf("Serper.dev"))),
        )
    }
}
