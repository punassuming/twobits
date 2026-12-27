package com.shelfsnap.app.data.remote

import com.shelfsnap.app.data.model.Condition
import com.shelfsnap.app.data.model.Item
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchQueryBuilderTest {
    @Test
    fun brandOnlyItemUsesTheTitleAndDescriptionNotJustTheBrand() {
        // The phone test searched for `"Sony" good condition Electronics` and nothing else.
        val item =
            Item(
                brand = "Sony",
                title = "Sony WH-1000XM4 Wireless Noise Cancelling Headphones",
                description = "Over-ear Bluetooth headphones in black with the charging case and cable.",
                category = "Electronics",
                condition = Condition.GOOD,
            )

        val terms = buildSearchTerms(item)

        assertEquals("Sony WH-1000XM4", terms.identity)
        assertEquals(listOf("Wireless", "Noise", "Cancelling"), terms.keywords)
        val plan = buildSearchQueryPlan(item)
        assertEquals("\"Sony WH-1000XM4\" Wireless Noise Cancelling site:ebay.com/itm sold", plan.core.first())
        assertTrue(plan.all.none { it.contains("good condition") })
    }

    @Test
    fun brandWithoutAnyModelNumberTakesMoreWordsFromTheItem() {
        val item =
            Item(
                brand = "Sony",
                title = "Sony portable radio",
                description = "Silver AM/FM radio with a carry handle, works great.",
                category = "Electronics",
            )

        val terms = buildSearchTerms(item)

        assertEquals("Sony", terms.identity)
        assertEquals(listOf("portable", "radio", "AM/FM", "carry", "handle"), terms.keywords)
    }

    @Test
    fun brandAndModelStayQuotedAndAddAFewWords() {
        val item = Item(brand = "Instant Pot", model = "Duo 6 qt", title = "Instant Pot Duo 6 qt pressure cooker", category = "Kitchen")

        val terms = buildSearchTerms(item)

        assertEquals("\"Instant Pot Duo 6 qt\" pressure cooker", terms.descriptor)
    }

    @Test
    fun itemWithNoBrandOrModelSearchesOnItsDescriptionWords() {
        val item = Item(description = "Hand-carved walnut jewelry box with a velvet lining, in good condition.", category = "Home")

        val descriptor = buildSearchTerms(item).descriptor

        assertEquals("Hand-carved walnut jewelry box velvet", descriptor)
        assertFalse(descriptor.contains("\""))
    }

    @Test
    fun emptyItemFallsBackToItsCategory() {
        assertEquals("Toys", buildSearchTerms(Item(category = "Toys")).descriptor)
    }

    @Test
    fun everyMarketplaceGetsOneListingScopedQuery() {
        val plan = buildSearchQueryPlan(Item(brand = "Lego", model = "75192"))

        assertEquals(
            listOf(
                "ebay.com/itm sold",
                "mercari.com/us/item",
                "offerup.com/item",
                "craigslist.org inurl:/d/",
                "facebook.com/marketplace/item",
            ),
            plan.core.map { it.substringAfter("site:") },
        )
        assertEquals(
            listOf("poshmark.com/listing", "etsy.com/listing", "swappa.com/listing/view"),
            plan.extraSites.map { it.substringAfter("site:") },
        )
        assertEquals(listOf("\"Lego 75192\" site:ebay.com/itm for sale"), plan.structuredExtra)
    }

    @Test
    fun aModelNumberGetsAGenericSearchOnEveryMarketplaceButEbay() {
        // Rich, Dec 25: specific plus generic, for more listings to compare.
        val item = Item(brand = "Sony", title = "Sony WH-1000XM4 Wireless Noise Cancelling Headphones")
        val plan = buildSearchQueryPlan(item)
        assertEquals(
            listOf(
                "\"Sony\" Wireless Noise Cancelling site:mercari.com/us/item",
                "\"Sony\" Wireless Noise Cancelling site:offerup.com/item",
                "\"Sony\" Wireless Noise Cancelling site:craigslist.org inurl:/d/",
                "\"Sony\" Wireless Noise Cancelling site:facebook.com/marketplace/item",
                "\"Sony\" Wireless Noise Cancelling site:poshmark.com/listing",
                "\"Sony\" Wireless Noise Cancelling site:etsy.com/listing",
                "\"Sony\" Wireless Noise Cancelling site:swappa.com/listing/view",
            ),
            plan.generic,
        )
        assertTrue(plan.all.containsAll(plan.generic))
    }

    @Test
    fun theExtrasAreDroppedWhenTheFirstRoundWouldCostTooMuch() {
        // Codex on #256: with SearchAPI at $0.004 a search, every extra search left Deep research
        // no room under its $0.06 cap.
        val plan = buildSearchQueryPlan(Item(brand = "Sony", title = "Sony WH-1000XM4 Wireless Noise Cancelling Headphones"))
        assertEquals(16, plan.mandatory.size)
        assertEquals(plan, plan.withinSearchBudget(usdPerSearch = 0.001, maxUsd = 0.03))
        val trimmed = plan.withinSearchBudget(usdPerSearch = 0.004, maxUsd = 0.03)
        assertTrue(trimmed.generic.isEmpty() && trimmed.extraSites.isEmpty())
        assertEquals(plan.core, trimmed.core)
        // The standard research has no cap and runs everything.
        assertEquals(plan, plan.withinSearchBudget(usdPerSearch = 0.004, maxUsd = null))
    }

    @Test
    fun withoutAModelNumberTheCoreSearchIsTheGenericOne() {
        val item = Item(brand = "Sony", title = "Smart TV Remote Control Netflix")
        assertTrue(buildSearchQueryPlan(item).generic.isEmpty())
        // Nothing but brand and model: no words to search by without the model.
        assertTrue(buildSearchQueryPlan(Item(brand = "Lego", model = "75192")).generic.isEmpty())
    }

    @Test
    fun accentedWordsStayWhole() {
        // Codex on #243: an ASCII-only pattern split "Pokémon" into "Pok" and "mon".
        val item = Item(brand = "Nintendo", title = "Pokémon Écarlate jeu Switch", category = "Video games")

        val terms = buildSearchTerms(item)

        assertEquals("Nintendo", terms.identity)
        assertEquals(listOf("Pokémon", "Écarlate", "jeu", "Switch"), terms.keywords)
    }

    @Test
    fun japaneseTitleStillGivesSearchWords() {
        val item = Item(title = "ソニー テレビ リモコン", description = "動作確認済み", category = "Electronics")

        val descriptor = buildSearchTerms(item).descriptor

        assertEquals("ソニー テレビ リモコン 動作確認済み", descriptor)
    }

    @Test
    fun accentedModelNumberIsFound() {
        val item = Item(brand = "Café", title = "Café Espresso CE-2000ü machine")

        assertEquals("Café CE-2000ü", buildSearchTerms(item).identity)
    }

    @Test
    fun coloursStayOutOfTheSearchWords() {
        // Rich's Dec 27 run searched "TV Remote Control Black Streaming".
        val item = Item(brand = "Sony", title = "Sony TV Remote Control", description = "Black remote with streaming buttons")
        val keywords = buildSearchTerms(item).keywords
        assertTrue("Black" !in keywords)
        assertTrue("streaming" in keywords)
    }

    @Test
    fun aColourInTheTitleCanNameTheItem() {
        // Codex on #263: "Pokémon Gold" is a game, not a gold one.
        assertTrue("Gold" in buildSearchTerms(Item(title = "Pokémon Gold", category = "Video games")).keywords)
    }
}
