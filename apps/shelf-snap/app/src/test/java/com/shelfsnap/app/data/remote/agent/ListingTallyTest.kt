package com.shelfsnap.app.data.remote.agent

import com.shelfsnap.app.data.model.Condition
import com.shelfsnap.app.data.model.Item
import com.shelfsnap.app.data.model.ListingTally
import com.shelfsnap.app.data.model.MarketComp
import com.shelfsnap.app.data.model.PageReadOutcome
import com.shelfsnap.app.data.model.RejectedListing
import com.shelfsnap.app.data.remote.titleLooksRelated
import com.twobits.agent.EvidenceStore
import com.twobits.agent.NewEvidence
import com.twobits.agent.Verdict
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ListingTallyTest {
    @Test
    fun everyListingIsCountedOnceWithWhyItWasDropped() {
        val store = EvidenceStore()
        store.add(NewEvidence("seed", "Remote A", "https://www.mercari.com/us/item/m1", "mercari", 12.0))
        store.add(NewEvidence("seed", "Remote B", "https://www.mercari.com/us/item/m2", "mercari"))
        store.add(NewEvidence("seed", "Remote C", "https://offerup.com/item/detail/3", "offerup"))
        store.add(NewEvidence("seed", "Remote D", "https://offerup.com/item/detail/4", "offerup"))
        store.add(NewEvidence("seed", "Voice remote", "https://www.mercari.com/us/item/m5", "mercari"))
        store.add(NewEvidence("seed", "DVD remote", "https://www.facebook.com/marketplace/item/6/", "fbmarket"))
        store.add(NewEvidence("seed", "Unchecked", "https://www.etsy.com/listing/7/x", "etsy"))
        store.add(NewEvidence("seed", "Remote H", "https://www.mercari.com/us/item/m8", "mercari", 14.0))
        store.setVerdict("e1", Verdict.MATCH, "same")
        store.setVerdict("e2", Verdict.REJECT, "$PAGE_CHECK_NOTE the site says the listing is gone (sold or removed)")
        store.setVerdict("e3", Verdict.MATCH, "same")
        store.setVerdict("e4", Verdict.MATCH, "same")
        store.setVerdict("e5", Verdict.NEAR_MATCH, "voice variant")
        store.setVerdict("e6", Verdict.REJECT, "DVD player remote")
        store.setVerdict("e8", Verdict.MATCH, "same")
        val comps = listOf(MarketComp(platformKey = "mercari", title = "Remote A", price = 12.0, sold = false, date = "Active", sourceUrl = "https://www.mercari.com/us/item/m1"))
        val unusable =
            listOf(
                RejectedListing("Remote C", "https://offerup.com/item/detail/3", "offerup", "No price shown in the listing's text"),
                RejectedListing("Remote H", "https://www.mercari.com/us/item/m8", "mercari", "Judged a match but not used in the final answer", price = 14.0),
            )
        val reads = listOf(PageReadOutcome("OfferUp", "https://offerup.com/item/detail/4", verified = false, reason = "bot check", unreadable = true))

        val tally = listingTally(store, comps, unusable, reads)

        assertEquals(ListingTally(found = 8, checked = 7, priced = 1, gone = 1, noPrice = 1, unusedMatches = 1, variants = 1, otherItems = 1, unreadable = 1), tally)
        assertEquals(
            "Of 8 listings found, 7 were checked and 1 gave the price. Set aside: 1 gone (sold or removed), 1 with no price shown, " +
                "1 priced match not used, " +
                "1 that couldn't be opened, 1 close variant, 1 other item. 1 wasn't checked.",
            tally.describe(),
        )
    }

    @Test
    fun aListingCitedForThePriceCountsAsCheckedWithoutAVerdict() {
        // Codex on #264: the model can cite a listing in finish without a record_evidence verdict.
        val store = EvidenceStore()
        store.add(NewEvidence("seed", "Remote A", "https://www.mercari.com/us/item/m1", "mercari", 12.0))
        val comps = listOf(MarketComp(platformKey = "mercari", title = "Remote A", price = 12.0, sold = false, date = "Active", sourceUrl = "https://www.mercari.com/us/item/m1"))

        val tally = listingTally(store, comps, emptyList(), emptyList())

        assertEquals(ListingTally(found = 1, checked = 1, priced = 1), tally)
        assertEquals("Of 1 listing found, 1 was checked and 1 gave the price.", tally.describe())
    }

    @Test
    fun unrelatedResultsAreNotOpened() {
        val item = Item(id = 1, title = "Sony TV Remote Control Black with Streaming App Buttons", brand = "Sony", condition = Condition.GOOD)

        assertTrue(titleLooksRelated("Universal TV Remote Control Samsung Sony Streaming", item))
        assertTrue(titleLooksRelated("Sony RM-YD102 Remotes lot", item))
        assertFalse(titleLooksRelated("Sony ICD-UX570 - LALW82621 - Swappa", item))
        assertFalse(titleLooksRelated("PlayStation 5 Pro (2024) - 2TB, White - LAKJ87413 - Swappa", item))
        // An item with nothing to match lets every title through.
        assertTrue(titleLooksRelated("Anything", Item(id = 2, title = "Sony", brand = "Sony", condition = Condition.GOOD)))
    }
}
