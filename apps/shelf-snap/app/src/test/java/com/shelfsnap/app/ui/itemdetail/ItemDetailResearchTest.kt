package com.shelfsnap.app.ui.itemdetail

import com.shelfsnap.app.data.model.Item
import com.shelfsnap.app.data.model.MarketResearch
import com.shelfsnap.app.data.remote.MarketResearchOutcome
import com.shelfsnap.app.data.remote.MarketResearchProgressTracker
import com.shelfsnap.app.data.remote.PriceResearchResult
import com.shelfsnap.app.data.remote.search.ResearchTabTracker
import com.shelfsnap.app.data.repository.ItemRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

/**
 * A phone test left the item while research ran and got an empty Market tab: the result was
 * only saved if the item screen was still open. These check the run saves and reports itself.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ItemDetailResearchTest {
    private val item = Item(id = 7, brand = "Sony", title = "Sony radio")
    private val repository = mockk<ItemRepository>(relaxed = true)
    private val tracker = MarketResearchProgressTracker()

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        coEvery { repository.getById(7) } returns item
        coEvery { repository.getVisionSource() } returns "byok"
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun waitUntil(condition: () -> Boolean) =
        runBlocking {
            withTimeout(5_000) { while (!condition()) delay(10) }
        }

    private fun awaitIdle() = waitUntil { tracker.state.value == null }

    @Test
    fun resultIsSavedEvenWhenNoScreenIsWatching() {
        val research = MarketResearch(averageSoldPrice = 40.0, retrievedAt = 1L)
        val gate = CompletableDeferred<Unit>()
        coEvery { repository.researchPrice(any(), any()) } coAnswers {
            gate.await()
            PriceResearchResult(research = research, suggestedValue = 45.0)
        }
        val vm = ItemDetailViewModel(repository, tracker, ResearchTabTracker(), mockk(relaxed = true), mockk(relaxed = true))
        vm.load(7)

        vm.researchPrice()
        // Leaving the screen: the view model is gone, but the run carries on and saves itself.
        val leftBehind = ItemDetailViewModel(repository, tracker, ResearchTabTracker(), mockk(relaxed = true), mockk(relaxed = true))
        gate.complete(Unit)
        awaitIdle()
        waitUntil {
            vm.uiState.value.item
                ?.marketResearch == research
        }

        coVerify(exactly = 1) { repository.saveMarketResearch(7, research) }
        assertNull(leftBehind.uiState.value.item)
        assertEquals(
            research,
            vm.uiState.value.item
                ?.marketResearch,
        )
        assertEquals("45.00", vm.uiState.value.editEstimatedValue)
        assertFalse(vm.uiState.value.isResearching)
    }

    @Test
    fun pickingAModelSavesItAndResearchesWithIt() {
        // "Which one is yours?" after the Dec 25 evening run: the tap saves the model, then the
        // next run searches with it.
        coEvery { repository.researchPrice(any(), any()) } returns PriceResearchResult(research = MarketResearch(retrievedAt = 2L))
        val vm = ItemDetailViewModel(repository, tracker, ResearchTabTracker(), mockk(relaxed = true), mockk(relaxed = true))
        vm.load(7)

        vm.pickModel("RMF-TX520U")
        awaitIdle()

        coVerify { repository.update(match { it.id == 7L && it.model == "RMF-TX520U" }) }
        coVerify { repository.researchPrice(match { it.model == "RMF-TX520U" }, any()) }
        assertEquals("RMF-TX520U", vm.uiState.value.editModel)
    }

    @Test
    fun failureWhileAwayIsShownOnReturn() {
        tracker.launchResearch(7) { _ ->
            tracker.publish(MarketResearchOutcome(7, error = "Search failed"))
        }
        awaitIdle()

        val vm = ItemDetailViewModel(repository, tracker, ResearchTabTracker(), mockk(relaxed = true), mockk(relaxed = true))
        vm.load(7)

        assertEquals("Search failed", vm.uiState.value.error)
        assertNull(tracker.takeUnseenError(7))
    }
}
