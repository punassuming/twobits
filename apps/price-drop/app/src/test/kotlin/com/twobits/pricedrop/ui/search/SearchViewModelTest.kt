package com.twobits.pricedrop.ui.search

import com.twobits.pricedrop.data.remote.PriceDropApiClient
import com.twobits.pricedrop.data.remote.model.SearchHit
import com.twobits.pricedrop.data.repository.ProductSearchOutcome
import com.twobits.pricedrop.data.repository.SearchProblem
import com.twobits.pricedrop.data.repository.WatchlistRepository
import com.twobits.pricedrop.data.research.PagePriceReader
import com.twobits.webresearch.ListingPageData
import com.twobits.webresearch.LoadedPage
import io.mockk.coEvery
import io.mockk.mockk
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

        search("Check out fēnix 8 Pro | Garmin $url")

        assertEquals(listOf(url), readUrls)
        val state = viewModel.uiState.value as SearchUiState.UrlConfirm
        assertEquals("fēnix 8 Pro", state.title)
        assertEquals(999.99, state.price!!, 0.001)
        assertTrue(state.followsPage)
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
