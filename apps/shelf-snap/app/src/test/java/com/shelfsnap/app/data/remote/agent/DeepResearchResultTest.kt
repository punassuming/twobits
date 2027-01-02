package com.shelfsnap.app.data.remote.agent

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.shelfsnap.app.data.remote.SearchEvidence
import com.twobits.agent.AgentRunResult
import com.twobits.agent.EvidenceStore
import com.twobits.agent.NewEvidence
import com.twobits.agent.StepKind
import com.twobits.agent.StopReason
import com.twobits.agent.TraceStep
import com.twobits.agent.Verdict
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeepResearchResultTest {
    @Test
    fun closeVariantsGiveARoughRangeOnlyWhenNothingMatched() {
        val store = EvidenceStore()
        store.add(NewEvidence("seed", "Sony RMF-TX800U remote", "https://www.mercari.com/us/item/m1", "mercari", 18.0))
        store.add(NewEvidence("seed", "Sony RMF-TX920U remote", "https://offerup.com/item/detail/2", "offerup", 25.0))
        store.add(NewEvidence("seed", "Sony remote, blog", "https://blog.example/r", null, 99.0))
        store.add(NewEvidence("seed", "Universal remote", "https://www.mercari.com/us/item/m3", "mercari", 6.0))
        store.setVerdict("e1", Verdict.NEAR_MATCH, "close model")
        store.setVerdict("e2", Verdict.NEAR_MATCH, "close model")
        store.setVerdict("e3", Verdict.NEAR_MATCH, "not a marketplace")
        store.setVerdict("e4", Verdict.REJECT, "universal")
        store.add(NewEvidence("seed", "Sony RMF-TX800U remote 2 pack", "https://www.mercari.com/us/item/m6", "mercari", 40.0))
        store.add(NewEvidence("seed", "Sony remotes", "https://offerup.com/item/detail/7", "offerup", 45.0))
        store.setVerdict("e5", Verdict.NEAR_MATCH, "close model, two remotes")
        store.setVerdict("e6", Verdict.NEAR_MATCH, "bundle of three")

        val result = buildDeepResearchResult(run(store, matches = emptyList()), seed())

        assertNull(result.suggestedValue)
        val range = result.research.deepResearch!!.variantRange!!
        assertEquals(2, range.count)
        assertEquals(18.0, range.low, 0.001)
        assertEquals(25.0, range.high, 0.001)

        // With a real match, the variant range is left out.
        store.add(NewEvidence("seed", "Sony RMF-TX800U exact", "https://www.ebay.com/itm/7", "ebay", 20.0, true))
        store.setVerdict("e7", Verdict.MATCH, "same")
        val matched = buildDeepResearchResult(run(store, matches = listOf("e7")), seed())
        assertNull(matched.research.deepResearch!!.variantRange)
    }

    @Test
    fun withNoModelSavedCloseModelsPriceTheItem() {
        // Rich's Dec 26 run: 25 Sony remotes set aside as close models, no price, though the item
        // names no model. With no model, close models count; bundles, rejects and listings off
        // the marketplaces still don't.
        val store = EvidenceStore()
        store.add(NewEvidence("seed", "Sony RM-YD059 remote", "https://www.mercari.com/us/item/m1", "mercari", 19.97))
        store.add(NewEvidence("seed", "Sony RMF-TX500U remote", "https://www.craigslist.org/view/d/x/2.html", "craigslist", 40.0))
        store.add(NewEvidence("seed", "Sony remote, blog", "https://blog.example/r", null, 99.0))
        store.add(NewEvidence("seed", "Sony Smart TV 49\"", "https://www.craigslist.org/view/d/y/4.html", "craigslist", 160.0))
        store.add(NewEvidence("seed", "Sony remotes lot of 3", "https://offerup.com/item/detail/5", "offerup", 30.0))
        store.setVerdict("e1", Verdict.NEAR_MATCH, "close model")
        store.setVerdict("e2", Verdict.NEAR_MATCH, "close model")
        store.setVerdict("e3", Verdict.NEAR_MATCH, "not a marketplace")
        store.setVerdict("e4", Verdict.REJECT, "a TV, not a remote")
        store.setVerdict("e5", Verdict.NEAR_MATCH, "close models")

        val noModel = buildDeepResearchResult(run(store, matches = emptyList()), seed(), itemHasModel = false)
        val comps = noModel.research.comps
        assertEquals(setOf("https://www.mercari.com/us/item/m1", "https://www.craigslist.org/view/d/x/2.html"), comps.map { it.sourceUrl }.toSet())
        assertTrue(comps.all { it.otherModel == true })
        assertEquals(29.985, noModel.suggestedValue!!, 0.01)
        assertNull(noModel.research.deepResearch!!.variantRange)
        val rejected = noModel.research.deepResearch!!.rejected
        assertTrue(rejected.none { it.url in comps.map { c -> c.sourceUrl } })
        // The TV stays set aside, with its price, so it can still be added by hand.
        assertEquals(160.0, rejected.single { it.title.startsWith("Sony Smart TV") }.price!!, 0.001)

        // A match left out of the answer keeps its confirmed price too, so the tray can add it.
        store.add(NewEvidence("seed", "Sony remote, exact", "https://www.mercari.com/us/item/m9", "mercari", 21.0))
        store.setVerdict("e6", Verdict.MATCH, "same")
        val unused = buildDeepResearchResult(run(store, matches = emptyList()), seed(), itemHasModel = true).research.deepResearch!!.unusableMatches!!
        assertEquals(21.0, unused.single { it.url.endsWith("m9") }.price!!, 0.001)

        val withModel = buildDeepResearchResult(run(store, matches = emptyList()), seed(), itemHasModel = true)
        assertNull(withModel.suggestedValue)
        assertTrue(withModel.research.comps.isEmpty())
    }

    @Test
    fun aUniversalRemoteIsNotAnotherModelOfTheBrand() {
        // Rich's Dec 27 run counted a universal remote "for Sony TV" in a Sony remote's price.
        val store = EvidenceStore()
        store.add(NewEvidence("seed", "Sony OEM Remote Control RMF-TX810U", "https://www.ebay.com/itm/1", "ebay", 15.39))
        store.add(NewEvidence("seed", "Remote Control for Sony TV & Bravia Smart LCD LED TV Universal", "https://www.ebay.com/itm/2", "ebay", 18.99))
        store.setVerdict("e1", Verdict.NEAR_MATCH, "another model")
        store.setVerdict("e2", Verdict.NEAR_MATCH, "another model")

        val comps = buildDeepResearchResult(run(store, matches = emptyList()), seed(), itemHasModel = false, itemBrand = "Sony").research.comps
        assertEquals(listOf("https://www.ebay.com/itm/1"), comps.map { it.sourceUrl })
        assertTrue(looksThirdParty("Replacement for Sony RMF-TX500U", "Sony"))
        assertFalse(looksThirdParty("Sony replacement Black TV Remote", "Sony"))
        // Codex on #263: the brand's own "universal" product is still the brand's.
        assertFalse(looksThirdParty("Logitech Harmony 650 Universal Remote", "Logitech"))
        assertFalse(looksThirdParty("Universal Audio Apollo Twin", "Universal Audio"))
        assertFalse(looksThirdParty("Universal remote control", ""))
        assertFalse(looksThirdParty("Sony OEM Remote Control RMF-TX810U for Select Sony TVs Black", "Sony"))
        assertTrue(looksThirdParty("Remote Control for Sony TV & Bravia", "Sony"))
    }

    @Test
    fun itemsMadeToFitOrCopyABrandAreSpottedInAnyCategory() {
        assertTrue(looksThirdParty("Battery for DeWalt 20V MAX DCB205", "DeWalt"))
        assertTrue(looksThirdParty("DeWalt compatible 20V battery 2-pack", "DeWalt"))
        assertTrue(looksThirdParty("Replacement bowl fits KitchenAid 5 qt", "KitchenAid"))
        assertTrue(looksThirdParty("Lego compatible Millennium Falcon building blocks", "Lego"))
        assertTrue(looksThirdParty("Coach inspired shoulder bag", "Coach"))
        assertTrue(looksThirdParty("Nike Air Jordan 1 replica", "Nike"))
        assertTrue(looksThirdParty("Case for iPhone 13 Pro", "Apple", setOf("iphone", "pro")))
        assertFalse(looksThirdParty("DeWalt DCB205 20V MAX battery", "DeWalt"))
        assertFalse(looksThirdParty("Apple iPhone 13 Pro 256GB", "Apple", setOf("iphone", "pro")))
        // Codex on #263: a prefix before the brand doesn't make it someone else's.
        assertFalse(looksThirdParty("Genuine Sony RMF-TX810U Remote Control for Sony TV", "Sony"))
        assertTrue(looksThirdParty("Universal remote for Sony TV", "Sony"))
        assertFalse(looksThirdParty("For sale: Sony RMF-TX810U remote", "Sony"))
    }

    @Test
    fun accessoriesAndBrokenItemsAreNotAnotherModel() {
        val phone = setOf("iphone", "pro")
        assertTrue(looksLikeAccessory("Apple iPhone 13 Pro case", phone))
        assertTrue(looksLikeAccessory("Screen protector iPhone 13 Pro", phone))
        assertFalse(looksLikeAccessory("Apple iPhone 13 Pro 256GB with charger", phone))
        assertFalse(looksLikeAccessory("Sony remote with 2 AAA batteries", setOf("remote", "control")))
        assertFalse(looksLikeAccessory("Sony RMF-TX810U Remote batteries included", setOf("remote", "control")))
        // Codex on #263: an accessory named as missing.
        assertFalse(looksLikeAccessory("DeWalt DCD771 drill no battery", setOf("cordless", "drill")))
        // Codex on #263: a detail in the middle of the title isn't what's sold.
        assertFalse(looksLikeAccessory("Apple iPhone 13 Pro 256GB Battery Health 92%", phone))
        assertFalse(looksLikeAccessory("DeWalt DCD771 drill, charger not included", setOf("cordless", "drill")))
        assertFalse(looksLikeAccessory("DeWalt DCD771 drill tool only, battery sold separately", setOf("cordless", "drill")))
        assertFalse(looksLikeAccessory("Coach Tabby shoulder bag with strap", setOf("tabby", "shoulder", "bag")))
        assertTrue(looksThirdParty("Replacement strap for Coach Tabby", "Coach", setOf("tabby", "shoulder", "bag")))
        // A case is the item itself when the item is a case.
        assertFalse(looksLikeAccessory("Pelican 1510 carry-on case", setOf("pelican", "carry-on", "case")))
        // Codex on #263: plurals on either side.
        assertFalse(looksLikeAccessory("DeWalt DCB205 battery", setOf("batteries")))
        assertFalse(looksLikeAccessory("DeWalt 20V batteries 2-pack", setOf("battery")))

        val store = EvidenceStore()
        store.add(NewEvidence("seed", "Apple iPhone 13 256GB", "https://www.ebay.com/itm/1", "ebay", 420.0))
        store.add(NewEvidence("seed", "Apple iPhone 13 Pro leather case", "https://www.ebay.com/itm/2", "ebay", 25.0))
        store.add(NewEvidence("seed", "Apple iPhone 13 Pro for parts, cracked", "https://www.ebay.com/itm/3", "ebay", 90.0))
        listOf("e1", "e2", "e3").forEach { store.setVerdict(it, Verdict.NEAR_MATCH, "another model") }
        store.add(NewEvidence("seed", "Apple iPhone 13 Pro 128GB tested working, sold as-is", "https://www.ebay.com/itm/4", "ebay", 400.0))
        store.setVerdict("e4", Verdict.NEAR_MATCH, "another model")
        val comps = otherModelComps(store, itemBrand = "Apple", itemWords = phone)
        assertEquals(listOf("https://www.ebay.com/itm/1", "https://www.ebay.com/itm/4"), comps.map { it.sourceUrl })
    }

    @Test
    fun aMatchWhosePageIsGoneIsNotListedAsWaitingForAPrice() {
        // Rich's Dec 27 run: a gone Mercari listing showed under "1 match without a usable price".
        val store = EvidenceStore()
        store.add(NewEvidence("seed", "Sony TV Remote Control Bravia Sync RM-YD028", "https://www.mercari.com/us/item/m9", "mercari"))
        store.update("e1") { it.copy(snippet = it.snippet + "\nThis listing is gone: the site answered HTTP 410 (page not found), so it was sold or removed.") }
        store.setVerdict("e1", Verdict.MATCH, "same kind")

        assertTrue(unusableMatches(store, listOf("e1"), emptyList()).isEmpty())
    }

    @Test
    fun onlyAnAmountThatReadsAsTheListingPriceCounts() {
        fun amount(
            title: String,
            snippet: String,
        ): Double? {
            val store = EvidenceStore()
            store.add(NewEvidence("seed", title, "https://www.mercari.com/us/item/m1", "mercari", snippet = snippet))
            return singleAmountInText(store.all().single())
        }
        assertEquals(18.0, amount("Sony remote", "\$18 · Sony RMF-TX800U")!!, 0.001)
        assertEquals(40.0, amount("Sony remote", "Asking \$40 firm, shipping \$10")!!, 0.001)
        assertEquals(10.0, amount("Sony TV remote - \$10", "Pick up only")!!, 0.001)
        assertNull(amount("Sony remote", "Works great. Shipping \$5.99"))
        assertNull(amount("Sony remote, free shipping \$5", "Works great"))
        // Charges in the snippet, named before or after the amount, aren't the price.
        assertNull(amount("Sony remote", "\$5 shipping. Works great."))
        assertNull(amount("Sony remote", "Shipping price: \$5"))
        assertEquals(15.0, amount("Sony remote", "\$15 · Works great, \$4 shipping")!!, 0.001)
        assertEquals(15.0, amount("Sony remote", "Price: \$15 + shipping")!!, 0.001)
        // A range, or another price later in the text, isn't one listing price.
        assertNull(amount("Sony remote", "Price: \$10–\$50 depending on condition"))
        assertNull(amount("Sony remote", "\$20 · \$35 with the stand"))
        assertEquals(20.0, amount("Sony remote", "\$20 · was \$35 new")!!, 0.001)
        // A reference price isn't the asking price.
        assertNull(amount("Sony RMF-TX520U remote (MSRP \$80)", "Contact seller for price"))
        assertNull(amount("Sony remote", "Retail \$49.99. Message me."))
        assertEquals(20.0, amount("Sony remote \$20", "Originally \$45")!!, 0.001)
        // Two different prices: no way to tell which, so none.
        assertNull(amount("Sony remote \$12", "\$15 · or best offer"))
    }

    @Test
    fun bundleWordsAreSpotted() {
        assertTrue(looksLikeBundle("LOT of 3 remotes"))
        assertTrue(looksLikeBundle("Sony remote 2 pack"))
        assertTrue(looksLikeBundle("bundle of three"))
        assertFalse(looksLikeBundle("Sony RMF-TX800U voice remote"))
        assertFalse(looksLikeBundle("Sony Bravia remote, works great"))
        assertTrue(looksLikeBundle("Sony remote x2"))
        assertFalse(looksLikeBundle("Apple iPhone X 64 GB unlocked"))
        assertFalse(looksLikeBundle("Apple iPhone X 256 GB unlocked"))
        assertFalse(looksLikeBundle("Monitor 1920x1080"))
        assertFalse(looksLikeBundle("Voice remote, easy to pair"))
    }

    @Test
    fun pricesComeFromCitedMatchesOnly() {
        val store = EvidenceStore()
        store.add(NewEvidence("seed", "Instant Pot Duo 6qt", "https://www.ebay.com/itm/1", "ebay", 45.0, true))
        store.add(NewEvidence("seed", "Instant Pot Duo 6qt used", "https://www.ebay.com/itm/2", "ebay", 55.0, true))
        store.add(NewEvidence("seed", "LOT of 3 Instant Pots", "https://www.ebay.com/itm/3", "ebay", 140.0, true))
        store.add(NewEvidence("seed", "Instant Pot Duo 6 qt", "https://www.mercari.com/us/item/m4", "mercari", 60.0, false))
        store.setVerdict("e3", Verdict.REJECT, "lot of 3")

        val result = buildDeepResearchResult(run(store, matches = listOf("e1", "e2", "e3", "e4", "e42")), seed())

        val research = result.research
        assertEquals(listOf("e1", "e2", "e4").size, research.comps.size)
        assertTrue(research.comps.none { it.price == 140.0 })
        // Median of sold comps only: 45 and 55.
        assertEquals(50.0, research.averageSoldPrice, 0.001)
        assertEquals(50.0, result.suggestedValue!!, 0.001)
        assertEquals(50.0, research.suggestedPrices["ebay"]!!, 0.001)
        // Mercari has only an active listing, so its own median is that listing.
        assertEquals(60.0, research.suggestedPrices["mercari"]!!, 0.001)
        assertEquals(
            "lot of 3",
            research.deepResearch!!
                .rejected
                .single()
                .reason,
        )
        assertTrue(research.confidencePercent in 1..85)
    }

    @Test
    fun statedPriceCountsOnlyWhenTheTextShowsIt() {
        val store = EvidenceStore()
        store.add(NewEvidence("web_search", "Duo 6qt on OfferUp", "https://offerup.com/item/1", "offerup", snippet = "Asking \$38 firm"))
        store.add(NewEvidence("web_search", "Duo 6qt on Mercari", "https://www.mercari.com/us/item/2", "mercari", snippet = "Great shape"))
        store.setVerdict("e1", Verdict.MATCH, "same", statedPrice = 38.0)
        store.setVerdict("e2", Verdict.MATCH, "same", statedPrice = 99.0)

        val comps = compsFrom(store, listOf("e1", "e2"))

        assertEquals(1, comps.size)
        assertEquals(38.0, comps.single().price, 0.001)
        assertFalse(comps.single().sold)
    }

    @Test
    fun nearMatchesAndNonMarketplaceResultsAreNotComps() {
        val store = EvidenceStore()
        store.add(NewEvidence("seed", "Duo 8 qt", "https://www.ebay.com/itm/8", "ebay", 70.0, true))
        store.add(NewEvidence("seed", "Review of the Duo", "https://blog.example/review", null, 0.0))
        store.setVerdict("e1", Verdict.NEAR_MATCH, "8 qt, not 6 qt")

        val result = buildDeepResearchResult(run(store, matches = listOf("e1", "e2")), seed())

        assertTrue(result.research.comps.isEmpty())
        assertEquals(0.0, result.research.averageSoldPrice, 0.001)
        assertNull(result.suggestedValue)
        assertTrue(
            result.research.deepResearch!!
                .rejected
                .single()
                .nearMatch,
        )
        assertTrue(result.research.confidencePercent <= 30)
    }

    @Test
    fun traceAndUsageAreKeptForTheMarketTab() {
        val store = EvidenceStore()
        val trace =
            listOf(
                TraceStep(StepKind.SEED, "Ran the standard 6 searches"),
                TraceStep(StepKind.MODEL, "Planned 2 steps"),
                TraceStep(StepKind.TOOL, "Searching Mercari for \"duo\""),
            )
        val result = buildDeepResearchResult(run(store, emptyList(), trace, StopReason.FINISHED_AT_LIMIT), seed())
        val info = result.research.deepResearch!!
        assertEquals(listOf("Ran the standard 6 searches", "Searching Mercari for \"duo\""), info.steps)
        assertTrue(info.stoppedAtLimit)
        assertEquals("Three sold listings agree.", info.summary)
        assertEquals(3, info.toolCalls)
    }

    private fun seed() = SearchEvidence(providerKey = "searchapi", soldCapable = true)

    @Test
    fun matchesThatCantBePricedAreListedWithTheReason() {
        // Phone test: "no listings match" headline while the summary described a match.
        val store = EvidenceStore()
        store.add(NewEvidence("web_search", "Sony remote with Netflix and Prime", "https://www.mercari.com/us/item/m1", "mercari", snippet = "Great shape"))
        store.add(NewEvidence("web_search", "Sony RMT-TX100U at a retailer", "https://shop.example/rmt-tx100u", null, 14.0))
        store.add(NewEvidence("web_search", "Sony RMT-TX102U", "https://offerup.com/item/detail/2", "offerup", 9.0))
        store.setVerdict("e1", Verdict.MATCH, "same four shortcuts")
        store.setVerdict("e2", Verdict.MATCH, "same model")
        store.setVerdict("e3", Verdict.MATCH, "same layout")

        val finish =
            JsonObject().apply {
                add(
                    "matches",
                    JsonArray().apply {
                        add("e1")
                        add("e2")
                    },
                )
                addProperty("summary", "One remote looks the same.")
                addProperty("confidence", 20)
                addProperty("missing_detail", "the model number on the back label (RMT-TX100U or RMT-TX102U)")
            }
        val result = buildDeepResearchResult(run(store, matches = emptyList()).copy(finish = finish), seed())

        val info = result.research.deepResearch!!
        assertTrue(result.research.comps.isEmpty())
        assertEquals(
            listOf(
                "No price shown in the listing's text",
                "Not a resale marketplace listing, so it can't set a resale price",
                "Judged a match but not used in the final answer",
            ),
            info.unusableMatches!!.map { it.reason },
        )
        assertEquals("the model number on the back label (RMT-TX100U or RMT-TX102U)", info.missingDetail)
    }

    @Test
    fun withNoExactMatchComparedListingsSetTheEstimateAndSaySo() {
        // Rich's Jan 2 Intel NUC run: 43 listings set aside and no price. Similar listings, each
        // judged worth more, the same or less, now give an estimate with how each differs.
        val store = EvidenceStore()
        store.add(NewEvidence("seed", "Intel NUC DN2820FYK Celeron", "https://www.mercari.com/us/item/m1", "mercari", 60.0))
        store.add(NewEvidence("seed", "Intel NUC8i5BEH i5 16GB", "https://offerup.com/item/detail/2", "offerup", 200.0))
        store.add(NewEvidence("seed", "8GB RAM for Intel D54250WYK", "https://www.ebay.com/itm/3", "ebay", 18.0))
        store.add(NewEvidence("seed", "Intel NUC lot of 3", "https://www.mercari.com/us/item/m4", "mercari", 300.0))
        store.add(NewEvidence("seed", "Intel NUC7i5BNH i5 8GB", "https://www.mercari.com/us/item/m6", "mercari", 200.0))
        store.setVerdict("e1", Verdict.NEAR_MATCH, "older Celeron NUC")
        store.setVerdict("e2", Verdict.NEAR_MATCH, "newer NUC8")
        store.setVerdict("e3", Verdict.REJECT, "RAM only")
        store.setVerdict("e4", Verdict.NEAR_MATCH, "lot")
        store.setVerdict("e5", Verdict.NEAR_MATCH, "newer NUC7")
        val compared =
            listOf("e1" to "less", "e2" to "more", "e3" to "same", "e4" to "same", "e5" to "more", "e9" to "same", "e1" to "bogus")

        val result = buildDeepResearchResult(run(store, matches = emptyList(), compared = compared), seed())

        val info = result.research.deepResearch!!.compared!!
        // The rejected RAM stick, the lot, the unknown id and the bad value don't count.
        assertEquals(
            listOf("https://www.mercari.com/us/item/m1", "https://offerup.com/item/detail/2", "https://www.mercari.com/us/item/m6"),
            info.listings.map { it.url },
        )
        assertEquals(130.0, info.estimate!!, 0.001)
        assertEquals(60.0, info.low!!, 0.001)
        assertEquals(200.0, info.high!!, 0.001)
        assertEquals(130.0, result.suggestedValue!!, 0.001)
        // The estimate stays out of the sold-price figures, which only exact matches set.
        assertEquals(0.0, result.research.averageSoldPrice, 0.001)
        assertNull(result.research.deepResearch!!.variantRange)

        // An exact match prices the item; the similar listings stay beside it as a check on it
        // (Rich's NUC rerun: two exact asks, and the 12 similar NUCs were dropped).
        store.add(NewEvidence("seed", "Intel NUC D54250WYK", "https://www.ebay.com/itm/9", "ebay", 120.0, true))
        store.setVerdict("e6", Verdict.MATCH, "same")
        val matched = buildDeepResearchResult(run(store, matches = listOf("e6"), compared = compared), seed())
        assertEquals(
            3,
            matched.research.deepResearch!!
                .compared!!
                .listings.size,
        )
        assertEquals(
            130.0,
            matched.research.deepResearch!!
                .compared!!
                .estimate!!,
            0.001,
        )
        assertEquals(120.0, matched.suggestedValue!!, 0.001)
    }

    @Test
    fun withNoModelSavedAModelJudgedWorthMoreOrLessIsntTakenAsIs() {
        val store = EvidenceStore()
        store.add(NewEvidence("seed", "Sony RM-YD059 remote", "https://www.mercari.com/us/item/m1", "mercari", 20.0))
        store.add(NewEvidence("seed", "Sony RMF-TX500U voice remote", "https://www.mercari.com/us/item/m2", "mercari", 60.0))
        store.setVerdict("e1", Verdict.NEAR_MATCH, "close model")
        store.setVerdict("e2", Verdict.NEAR_MATCH, "voice model")
        val result =
            buildDeepResearchResult(run(store, matches = emptyList(), compared = listOf("e1" to "same", "e2" to "more")), seed(), itemHasModel = false)
        assertEquals(listOf("https://www.mercari.com/us/item/m1"), result.research.comps.map { it.sourceUrl })
    }

    @Test
    fun comparedListingsWorthTheSameWinAndOneSidedOnesGiveNoEstimate() {
        fun listing(
            price: Double,
            value: com.shelfsnap.app.data.model.ComparedValue,
        ) = com.shelfsnap.app.data.model
            .ComparedListing("t", "u$price", "ebay", price, false, value, "")
        val same = com.shelfsnap.app.data.model.ComparedValue.SAME
        val more = com.shelfsnap.app.data.model.ComparedValue.MORE
        val less = com.shelfsnap.app.data.model.ComparedValue.LESS
        assertEquals(100.0, estimateFrom(listOf(listing(90.0, same), listing(110.0, same), listing(300.0, more)))!!.first, 0.001)
        assertNull(estimateFrom(listOf(listing(200.0, more), listing(250.0, more), listing(260.0, more))))
        assertNull(estimateFrom(listOf(listing(200.0, less), listing(100.0, more), listing(150.0, same))))
        // One listing worth the same, or one on each side with nothing else, is too thin.
        assertNull(estimateFrom(listOf(listing(90.0, same), listing(300.0, more))))
        assertNull(estimateFrom(listOf(listing(60.0, less), listing(200.0, more))))
        assertEquals(132.5, estimateFrom(listOf(listing(60.0, less), listing(200.0, more), listing(210.0, more)))!!.first, 0.001)
    }

    private fun run(
        store: EvidenceStore,
        matches: List<String>,
        trace: List<TraceStep> = emptyList(),
        reason: StopReason = StopReason.FINISHED,
        compared: List<Pair<String, String>> = emptyList(),
    ) = AgentRunResult(
        stopReason = reason,
        finish =
            JsonObject().apply {
                add("matches", JsonArray().apply { matches.forEach { add(it) } })
                add(
                    "compared",
                    JsonArray().apply {
                        compared.forEach { (id, value) ->
                            add(
                                JsonObject().apply {
                                    addProperty("id", id)
                                    addProperty("value", value)
                                    addProperty("difference", "differs")
                                },
                            )
                        }
                    },
                )
                addProperty("summary", "Three sold listings agree.")
                addProperty("confidence", 70)
            },
        evidence = store,
        trace = trace,
        costUsd = 0.03,
        modelTurns = 4,
        toolCalls = 3,
        pageReads = 1,
        durationMs = 1_000L,
    )
}
