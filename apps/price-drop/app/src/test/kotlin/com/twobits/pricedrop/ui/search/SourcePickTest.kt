package com.twobits.pricedrop.ui.search

import com.twobits.pricedrop.data.model.WatchedProduct
import com.twobits.pricedrop.data.repository.PickedSource
import com.twobits.webresearch.ResearchTab
import com.twobits.webresearch.ResearchTabState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The pick-and-pin screen's ticks and lists (Dec 30 plan, section 2). */
class SourcePickTest {
    private val item = WatchedProduct(title = "AirPods Pro 3", model = "MFHP4LL/A")

    private fun site(url: String) = url.substringAfter("www.").substringBefore('/')

    private fun reading(vararg urls: String) = withPages(SourcePick(item = item), urls.map { it to null }, ::site)

    private fun priced(
        url: String,
        price: Double,
    ) = ResearchTab(url, site(url), state = ResearchTabState.PRICED, price = price)

    private val bestBuy = "https://www.bestbuy.com/site/1"
    private val target = "https://www.target.com/p/2"
    private val amazon = "https://www.amazon.com/dp/3"
    private val walmart = "https://www.walmart.com/ip/4"
    private val target2 = "https://www.target.com/p/5"

    @Test
    fun `the cheapest three stores that showed a price start ticked, one page a store`() {
        var pick = reading(bestBuy, target, amazon, walmart, target2)
        pick = withRead(pick, priced(walmart, 229.0))
        pick = withRead(pick, priced(target2, 189.0))
        pick = withRead(pick, priced(bestBuy, 199.99))
        pick = withRead(pick, priced(target, 199.99))
        pick = withRead(pick, priced(amazon, 219.0))

        assertEquals(setOf(target2, bestBuy, amazon), pick.ticked.map { it.url }.toSet())
    }

    @Test
    fun `pages still reading, without a price or set aside are never ticked by default`() {
        var pick = reading(bestBuy, target, amazon, walmart)
        pick = withRead(pick, ResearchTab(target, "target.com", state = ResearchTabState.NO_PRICE))
        pick = withRead(pick, ResearchTab(amazon, "amazon.com", state = ResearchTabState.SET_ASIDE, price = 9.0, note = "another product"))
        pick = withRead(pick, priced(walmart, 229.0))

        assertEquals(listOf(walmart), pick.ticked.map { it.url })
        assertEquals(listOf(amazon), pick.setAside.map { it.url })
        assertFalse(pick.canTick(pick.rows.first { it.url == target }))
        assertTrue(pick.reading)
    }

    @Test
    fun `once you tick or untick a row the default ticks stop moving`() {
        var pick = reading(bestBuy, target, amazon)
        pick = withRead(pick, priced(bestBuy, 199.99))
        pick = toggled(pick, bestBuy)
        pick = withRead(pick, priced(target, 189.0))

        assertTrue(pick.touched)
        assertTrue(pick.ticked.isEmpty())
    }

    @Test
    fun `a pasted page stays the one ticked row while research fills in the rest`() {
        val pasted = withPages(SourcePick(item = item, pastedUrl = amazon), listOf(amazon to 219.0, bestBuy to null), ::site)
        val pick = withRead(withRead(pasted, priced(amazon, 219.0)), priced(bestBuy, 199.99))

        assertEquals(listOf(amazon), pick.ticked.map { it.url })
    }

    @Test
    fun `a ticked page that turns out to be another product is unticked`() {
        var pick = reading(bestBuy)
        pick = withRead(pick, priced(bestBuy, 199.99))
        pick = toggled(toggled(pick, bestBuy), bestBuy)
        pick = withRead(pick, ResearchTab(bestBuy, "bestbuy.com", state = ResearchTabState.SET_ASIDE, price = 199.99))

        assertTrue(pick.ticked.isEmpty())
    }

    @Test
    fun `ticked pages are pinned and the other priced pages are found`() {
        var pick = reading(bestBuy, target, amazon)
        pick = withRead(pick, priced(bestBuy, 199.99))
        pick = withRead(pick, priced(target, 189.0))
        pick = withRead(pick, ResearchTab(amazon, "amazon.com", state = ResearchTabState.NEEDS_YOU, note = "a robot check"))
        pick = toggled(pick, bestBuy)

        assertEquals(listOf(PickedSource(target, 189.0)), pinnedSources(pick))
        assertEquals(listOf(PickedSource(bestBuy, 199.99)), foundSources(pick))
    }

    @Test
    fun `sellers list priced pages cheapest first, then pages still reading, then the rest`() {
        var pick = reading(bestBuy, target, amazon, walmart)
        pick = withRead(pick, priced(bestBuy, 199.99))
        pick = withRead(pick, priced(target, 189.0))
        pick = withRead(pick, ResearchTab(amazon, "amazon.com", state = ResearchTabState.NEEDS_YOU))

        assertEquals(listOf(target, bestBuy, walmart, amazon), pick.sellers.map { it.url })
    }

    @Test
    fun `the progress line and the track button say where things stand`() {
        var pick = reading(bestBuy, target).copy(searching = false)
        assertEquals("Model MFHP4LL/A · read 0 of 2 pages", pickProgress(pick))
        pick = withRead(withRead(pick, priced(bestBuy, 199.99)), priced(target, 189.0))
        assertEquals("Model MFHP4LL/A · read 2 pages", pickProgress(pick))
        assertEquals("Track 2 sources", trackLabel(pick.ticked.size))
        assertEquals("Tick a source to track", trackLabel(0))
        assertEquals("Searching the stores…", pickProgress(SourcePick(item = item.copy(model = ""))))
    }

    @Test
    fun `a store ticked in search without its page gets its cheapest page ticked once read`() {
        // You ticked Target in the results, but the search gave no Target page (Codex on #275).
        var pick = withPages(SourcePick(item = item, touched = true, wantedStores = setOf("target")), listOf(target to null, target2 to null, walmart to null), ::site).copy(searching = false)
        pick = withRead(pick, priced(target, 199.99))
        pick = withRead(pick, priced(target2, 189.0))
        pick = withRead(pick, priced(walmart, 179.0))

        assertEquals(listOf(target2), pick.ticked.map { it.url })
    }

    @Test
    fun `a page ticked in search is ticked only once read with this item's price`() {
        var pick = withPages(SourcePick(item = item, touched = true, wantedUrls = setOf(bestBuy, amazon)), listOf(bestBuy to null, amazon to null), ::site)

        assertTrue(pick.ticked.isEmpty())
        pick = withRead(pick, priced(bestBuy, 199.0))
        pick = withRead(pick, ResearchTab(amazon, "amazon.com", state = ResearchTabState.NO_PRICE))

        assertEquals(listOf(bestBuy), pick.ticked.map { it.url })
    }

    @Test
    fun `a store's page you untick after it was ticked for you stays unticked`() {
        var pick = withPages(SourcePick(item = item, touched = true, wantedStores = setOf("target")), listOf(target to null, walmart to null), ::site).copy(searching = false)
        pick = withRead(pick, priced(target, 199.99))
        pick = toggled(pick, target)
        pick = withRead(pick, priced(walmart, 179.0))

        assertTrue(pick.ticked.isEmpty())
    }
}
