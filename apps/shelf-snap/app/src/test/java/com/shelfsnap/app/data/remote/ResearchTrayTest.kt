package com.shelfsnap.app.data.remote

import com.shelfsnap.app.data.model.ComparedEstimate
import com.shelfsnap.app.data.model.ComparedListing
import com.shelfsnap.app.data.model.ComparedValue
import com.shelfsnap.app.data.model.DeepResearchInfo
import com.shelfsnap.app.data.model.MarketComp
import com.shelfsnap.app.data.model.MarketResearch
import com.shelfsnap.app.data.model.MarketResearchDebug
import com.shelfsnap.app.data.model.PageReadOutcome
import com.shelfsnap.app.data.model.RejectedListing
import com.shelfsnap.app.data.remote.search.ResearchTabTracker
import com.twobits.webresearch.ListingPageData
import com.twobits.webresearch.ResearchTabState
import com.twobits.webresearch.trayStateForRead
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ResearchTrayTest {
    private val used = "https://www.mercari.com/us/item/m54938867292/"
    private val unused = "https://www.mercari.com/us/item/m14961278899/"
    private val gone = "https://www.mercari.com/us/item/m92374238257/"
    private val facebook = "https://www.facebook.com/marketplace/item/1880000000000002/"

    /** The Dec 25 run, reduced: one listing priced, one match left out, one gone, one Facebook page. */
    private val research =
        MarketResearch(
            comps = listOf(MarketComp("mercari", "Sony Voice Remote Control RMF-TX520U Black", 25.15, sold = false, date = "Active", sourceUrl = used)),
            averageSoldPrice = 25.15,
            deepResearch =
                DeepResearchInfo(
                    unusableMatches = listOf(RejectedListing("Sony RMF-TX520U Voice Remote Control OEM", unused, "mercari", "Judged a match but not used in the final answer")),
                ),
            debug =
                MarketResearchDebug(
                    pageOutcomes =
                        listOf(
                            PageReadOutcome("Mercari", used, verified = true, pagePrice = 25.15),
                            PageReadOutcome("Mercari", unused, verified = true, pagePrice = 17.87),
                            PageReadOutcome("Mercari", gone, verified = false, reason = "the site says the listing is gone (sold or removed)"),
                            PageReadOutcome(
                                "FB Marketplace",
                                facebook,
                                verified = false,
                                reason = "couldn't read the page: blocked or behind a sign-in (40 chars)",
                                unreadable = true,
                                detail = "9.2 s · \"Sony Rm-YD103 smart TV remote control\" · 0 JSON-LD",
                            ),
                        ),
                ),
        )

    @Test
    fun theTrayAfterARunSaysHowEachPageCounted() {
        val tabs = trayTabsFor(research).associateBy { it.url }
        assertEquals(ResearchTabState.USED, tabs.getValue(used).state)
        assertEquals(ResearchTabState.SET_ASIDE, tabs.getValue(unused).state)
        assertEquals(ResearchTabState.GONE, tabs.getValue(gone).state)
        assertEquals(ResearchTabState.NEEDS_YOU, tabs.getValue(facebook).state)
        assertEquals("Sony Rm-YD103 smart TV remote control", tabs.getValue(facebook).title)
    }

    @Test
    fun aPageYouAddJoinsThePriceAndLeavesTheSetAsideList() {
        val added = research.addingPage(unused, ListingPageData(title = "Sony RMF-TX520U Voice Remote Control OEM", price = 17.87, currency = "USD"), now = 1L)
        assertEquals(2, added.comps.size)
        assertEquals((25.15 + 17.87) / 2, added.averageSoldPrice, 0.01)
        assertTrue(added.deepResearch!!.unusableMatches!!.none { it.url == unused })
        assertEquals(ResearchTabState.ADDED, trayTabsFor(added).first { it.url == unused }.state)
    }

    @Test
    fun aPricedPageTheRunDidNotJudgeSaysItWasNotUsed() {
        // Dec 25 evening: a 49-inch Sony TV that a remote search turned up read "Read · $160".
        val tv = "https://www.craigslist.org/view/d/columbia-sony-smart-tv-49/ndGhfRqc9kn45wbSYzfFz7"
        val withTv = research.copy(debug = research.debug!!.copy(pageOutcomes = research.debug!!.pageOutcomes + PageReadOutcome("Craigslist", tv, verified = true, pagePrice = 160.0)))
        val tab = trayTabsFor(withTv).single { it.url == tv }
        assertEquals(ResearchTabState.NOT_USED, tab.state)
        assertEquals(160.0, tab.price!!, 0.0)
    }

    @Test
    fun aBotCheckPageSaysSoAndNotThatItNeedsASignIn() {
        // Dec 26: eBay pages are read in the app now (Rich's word); eBay's block page is a bot check.
        val page = "Pardon Our Interruption\nAs you were browsing something about your browser made us think you were a bot."
        assertTrue(isUnreadablePage(page))
        assertEquals(ResearchTabState.NEEDS_YOU, trayStateForRead(200, ListingPageData(text = page), "pardon our interruption").first)
        assertEquals("shows a bot check", trayStateForRead(200, ListingPageData(text = page), "pardon our interruption").second)
        // A real listing that mentions a captcha in its long text is still a listing.
        assertTrue(!isUnreadablePage("Sony remote ".repeat(200) + " captcha"))
    }

    @Test
    fun aSoldListingAddedAgainStaysSold() {
        // Codex on #256: a page's own data never says "sold", so re-adding a proven sale kept it as an asking price.
        val sold = research.copy(comps = research.comps.map { it.copy(sold = true, date = "Sold Dec 20") })
        val again = sold.addingPage(used, ListingPageData(price = 25.15, availability = "no longer available"), now = 1L)
        assertTrue(again.comps.single().sold)
        assertEquals("Sold Dec 20", again.comps.single().date)
        // A new listing from a page counts as an asking price.
        assertTrue(research.addingPage(unused, ListingPageData(price = 17.87), now = 1L).comps.none { it.sourceUrl == unused && it.sold })
    }

    @Test
    fun aListingYouDropLeavesThePrice() {
        val dropped = research.droppingPage(used)
        assertTrue(dropped.comps.isEmpty())
        assertEquals(0.0, dropped.averageSoldPrice, 0.0)
        assertEquals(
            DROPPED_BY_YOU,
            dropped.deepResearch!!
                .rejected
                .single()
                .reason,
        )
        assertEquals(ResearchTabState.SET_ASIDE, trayTabsFor(dropped).first { it.url == used }.state)
    }

    @Test
    fun aPageYouAddedAndDroppedStaysInTheTray() {
        // Codex on #256: a page the research never opened vanished from the tray once dropped.
        val elsewhere = "https://www.mercari.com/us/item/m999/"
        val dropped = research.addingPage(elsewhere, ListingPageData(price = 19.0, title = "Sony remote"), now = 1L).droppingPage(elsewhere)
        val tab = trayTabsFor(dropped).single { it.url == elsewhere }
        assertEquals(ResearchTabState.SET_ASIDE, tab.state)
        assertEquals(DROPPED_BY_YOU, tab.note)
        // Added again, it shows once, as added.
        val again = dropped.addingPage(elsewhere, ListingPageData(price = 19.0), now = 2L)
        assertEquals(ResearchTabState.ADDED, trayTabsFor(again).single { it.url == elsewhere }.state)
    }

    @Test
    fun onlyAMarketplaceListingWithADollarPriceCanBeAdded() {
        assertNull(cantUsePageReason(unused, ListingPageData(price = 17.87, currency = "USD")))
        assertNotNull(cantUsePageReason(unused, ListingPageData(price = null)))
        assertNotNull(cantUsePageReason(unused, ListingPageData(price = 17.87, currency = "CAD")))
        // eBay listings can be added now, on Rich's word (Dec 26).
        assertNull(cantUsePageReason("https://www.ebay.com/itm/325577253687", ListingPageData(price = 20.0, currency = "USD")))
        assertNotNull(cantUsePageReason("https://example.com/remote", ListingPageData(price = 20.0)))
        // A marketplace search page isn't a listing, even when it shows a price.
        assertNotNull(cantUsePageReason("https://www.mercari.com/search/?keyword=sony+remote", ListingPageData(price = 20.0)))
    }

    @Test
    fun theTrayListsEveryListingAndASetAsideOneWithAPriceCanBeAddedWithATap() {
        // Rich, Dec 26: show all results and let him pick. Listings the run never opened show too,
        // and a set-aside one with a price it found gets a + that counts it.
        val other = "https://www.ebay.com/itm/336893585333"
        val snippetComp = "https://offerup.com/item/detail/de4f32e9-3315-4"
        val withMore =
            research.copy(
                comps = research.comps + MarketComp("offerup", "Sony replacement remote", 12.0, sold = false, date = "Active", sourceUrl = snippetComp),
                deepResearch =
                    research.deepResearch!!.copy(
                        rejected = listOf(RejectedListing("Sony TV RM-Y1106 Remote", other, "ebay", "Close but not the same", nearMatch = true, price = 5.0)),
                    ),
            )
        val tabs = trayTabsFor(withMore).associateBy { it.url }
        assertEquals(ResearchTabState.USED, tabs.getValue(snippetComp).state)
        val aside = tabs.getValue(other)
        assertEquals(ResearchTabState.SET_ASIDE, aside.state)
        assertEquals(5.0, aside.price!!, 0.001)
        assertTrue(aside.canAdd)
        // A read page that wasn't used gets its page price and the + too.
        assertTrue(tabs.getValue(unused).canAdd)
        // A gone listing can't be added.
        assertTrue(!tabs.getValue(gone).canAdd)

        val added = assertNotNull(withMore.addingListing(aside)).let { withMore.addingListing(aside)!! }
        assertTrue(added.comps.any { it.sourceUrl == other && it.price == 5.0 && it.addedByYou == true })
        assertTrue(added.deepResearch!!.rejected.none { it.url == other })
        assertEquals(ResearchTabState.ADDED, trayTabsFor(added).single { it.url == other }.state)
    }

    @Test
    fun aListingYouDropCanBeAddedBackWithATap() {
        val dropped = research.droppingPage(used)
        val tab = trayTabsFor(dropped).single { it.url == used }
        assertEquals(ResearchTabState.SET_ASIDE, tab.state)
        assertTrue(tab.canAdd)
        assertEquals(25.15, dropped.addingListing(tab)!!.averageSoldPrice, 0.001)
    }

    @Test
    fun aSoldListingDroppedAndAddedBackStaysSold() {
        // Codex on #258: a $10 sale beside a $100 asking price prices at $10; dropping the sale and
        // adding it back must not turn it into an asking price.
        val sale = "https://www.ebay.com/itm/1"
        val asking = "https://www.mercari.com/us/item/m2/"
        val start =
            MarketResearch(
                comps =
                    listOf(
                        MarketComp("ebay", "Sony remote", 10.0, sold = true, date = "Sold Dec 1", sourceUrl = sale, soldAtEpoch = 5L),
                        MarketComp("mercari", "Sony remote", 100.0, sold = false, date = "Active", sourceUrl = asking),
                    ),
                deepResearch = DeepResearchInfo(),
            ).withComps(
                listOf(
                    MarketComp("ebay", "Sony remote", 10.0, sold = true, date = "Sold Dec 1", sourceUrl = sale, soldAtEpoch = 5L),
                    MarketComp("mercari", "Sony remote", 100.0, sold = false, date = "Active", sourceUrl = asking),
                ),
            )
        assertEquals(10.0, start.averageSoldPrice, 0.001)
        val dropped = start.droppingPage(sale)
        val back = dropped.addingListing(trayTabsFor(dropped).single { it.url == sale })!!
        val restored = back.comps.single { it.sourceUrl == sale }
        assertTrue(restored.sold)
        assertEquals(5L, restored.soldAtEpoch)
        assertEquals(10.0, back.averageSoldPrice, 0.001)
        assertTrue(back.deepResearch!!.rejected.none { it.url == sale })
    }

    @Test
    fun aSoldListingSetAsideAndAddedKeepsItsSale() {
        // Codex on #258: a $10 sale set aside, added beside a $100 asking price, prices at $10.
        val sale = "https://www.ebay.com/itm/9"
        val proven = MarketComp("ebay", "Sony remote", 10.0, sold = true, date = "Sold Dec 1", sourceUrl = sale, soldAtEpoch = 5L)
        val start =
            MarketResearch(deepResearch = DeepResearchInfo(rejected = listOf(RejectedListing("Sony remote", sale, "ebay", "Close", true, price = 10.0, asComp = proven))))
                .withComps(listOf(MarketComp("mercari", "Sony remote", 100.0, sold = false, date = "Active", sourceUrl = "https://www.mercari.com/us/item/m2/")))
        val added = start.addingListing(trayTabsFor(start).single { it.url == sale })!!
        val comp = added.comps.single { it.sourceUrl == sale }
        assertTrue(comp.sold)
        assertEquals(true, comp.addedByYou)
        assertEquals(10.0, added.averageSoldPrice, 0.001)
    }

    @Test
    fun standardResearchShowsOnlyItsOpenedPagesAndYourOwn() {
        // Codex on #258: standard research keeps no set-aside list, so a listing it priced from a
        // snippet gets no drop button that would lose it for good.
        val snippet = "https://offerup.com/item/detail/abc"
        val standard =
            MarketResearch(
                comps = listOf(MarketComp("offerup", "Sony remote", 12.0, sold = false, date = "Active", sourceUrl = snippet)),
                debug = MarketResearchDebug(pageOutcomes = listOf(PageReadOutcome("Mercari", unused, verified = true, pagePrice = 17.87))),
            )
        assertTrue(trayTabsFor(standard).none { it.url == snippet })
        assertEquals(listOf(unused), trayTabsFor(standard).map { it.url })
    }

    @Test
    fun aSoldListingWhosePageSaysGoneCanBeDroppedAndAddedBack() {
        // Codex on #258: a sale priced from its snippet whose page now says gone.
        val withSale =
            research.copy(comps = research.comps + MarketComp("mercari", "Sony remote", 15.0, sold = true, date = "Sold", sourceUrl = gone))
        val dropped = withSale.droppingPage(gone)
        val tab = trayTabsFor(dropped).single { it.url == gone }
        assertEquals(ResearchTabState.SET_ASIDE, tab.state)
        assertTrue(tab.canAdd)
        assertTrue(
            dropped
                .addingListing(tab)!!
                .comps
                .single { it.sourceUrl == gone }
                .sold,
        )
    }

    @Test
    fun anotherModelUsedBecauseNoModelIsSavedSaysSo() {
        val other = research.copy(comps = research.comps.map { it.copy(otherModel = true) })
        assertTrue(trayTabsFor(other).single { it.url == used }.otherModel)
    }

    @Test
    fun theLiveTrayFollowsEachPageAndKeepsItsPlace() {
        val tracker = ResearchTabTracker()
        tracker.opening(used)
        assertNull(tracker.session.value)
        tracker.start(itemId = 7)
        tracker.opening(used)
        tracker.opening(gone)
        assertEquals(
            ResearchTabState.READING,
            tracker.session.value!!
                .tabs
                .first()
                .state,
        )
        tracker.finished(used, "Sony Voice Remote", ResearchTabState.PRICED, 25.15, null)
        val tabs = tracker.session.value!!.tabs
        assertEquals(listOf(used, gone), tabs.map { it.url })
        assertEquals(ResearchTabState.PRICED, tabs.first().state)
        assertEquals("Mercari", tabs.first().marketplace)
    }

    @Test
    fun aReadPageGetsTheTrayStateItsLoadShowed() {
        assertEquals(ResearchTabState.GONE, trayStateForRead(410, ListingPageData(text = "410 Not Available"), null).first)
        // OfferUp answered HTTP 403 and still carried its listing data.
        assertEquals(ResearchTabState.PRICED, trayStateForRead(403, ListingPageData(price = 12.0), null).first)
        assertEquals(ResearchTabState.NEEDS_YOU, trayStateForRead(null, null, null).first)
        assertEquals(ResearchTabState.NEEDS_YOU, trayStateForRead(null, ListingPageData(text = "Log in to Facebook to see this item"), null).first)
        assertEquals(ResearchTabState.NEEDS_YOU, trayStateForRead(null, ListingPageData(text = "x"), "captcha").first)
        assertEquals(ResearchTabState.NO_PRICE, trayStateForRead(null, ListingPageData(text = "Sony remote, works great. ".repeat(10)), null).first)
    }

    @Test
    fun similarListingsStayBesideTheMatchesWithoutTheOneAddedAsAMatch() {
        // Rich's NUC rerun: exact matches must not drop the similar listings compared with the item.
        fun listing(
            n: Int,
            price: Double,
            value: ComparedValue,
        ) = ComparedListing("Intel NUC $n", "https://www.mercari.com/us/item/m$n/", "mercari", price, sold = false, value = value, difference = "")
        val compared =
            ComparedEstimate(
                listOf(listing(1, 60.0, ComparedValue.LESS), listing(2, 100.0, ComparedValue.SAME), listing(3, 110.0, ComparedValue.SAME)),
                estimate = 100.0,
                low = 100.0,
                high = 110.0,
            )
        val start = MarketResearch(deepResearch = DeepResearchInfo(compared = compared))
        val added =
            start.withComps(listOf(MarketComp("mercari", "Intel NUC 3", 110.0, sold = false, date = "Active", sourceUrl = "https://www.mercari.com/us/item/m3/")))
        val left = added.deepResearch!!.compared!!
        assertEquals(listOf("https://www.mercari.com/us/item/m1/", "https://www.mercari.com/us/item/m2/"), left.listings.map { it.url })
        // One worth the same is too few for an estimate, and one on one side alone gives none.
        assertNull(left.estimate)
    }

    @Test
    fun researchSavedBeforeTheAppVersionReadsItAsUnknown() {
        val old =
            com.google.gson
                .Gson()
                .fromJson("{\"pagesRead\": 2}", MarketResearchDebug::class.java)
        assertNull(old.appVersion)
    }
}
