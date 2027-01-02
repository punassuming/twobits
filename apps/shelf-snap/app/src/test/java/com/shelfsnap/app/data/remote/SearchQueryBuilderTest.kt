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
        // A model number found only in the title isn't quoted alone; the item's words stay.
        assertEquals(null, terms.modelNumber)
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

    @Test
    fun aMeasurementOrSizeIsNotTakenForTheModel() {
        // Tried across categories: the first letters-and-digits word became the model.
        val jeans = Item(brand = "Levi's", title = "Levi's 501 Original Fit Jeans", description = "Dark denim, size 32x30, button fly", category = "Clothing")
        assertEquals("Levi's", buildSearchTerms(jeans).identity)
        assertTrue("501" in buildSearchTerms(jeans).keywords)
        val drill = Item(brand = "DeWalt", title = "DeWalt 20V MAX Cordless Drill", description = "DCD771 with battery and charger", category = "Tools")
        assertEquals("DeWalt DCD771", buildSearchTerms(drill).identity)
        val phone = Item(brand = "Apple", title = "iPhone 13 Pro 128GB", description = "Unlocked", category = "Phones")
        assertEquals("Apple", buildSearchTerms(phone).identity)
        assertEquals(listOf("iPhone", "13", "Pro", "128GB", "Unlocked"), buildSearchTerms(phone).keywords)
        val camera = Item(brand = "Canon", title = "Canon EOS Rebel T7 DSLR Camera", description = "with 18-55mm lens", category = "Cameras")
        assertEquals("Canon", buildSearchTerms(camera).identity)
        listOf("20V", "128GB", "18-55mm", "32x30", "W32L30", "4K", "1080p", "5qt", "24.1MP").forEach { assertTrue(it, looksLikeSpec(it)) }
        listOf("WH-1000XM4", "DCD771", "RMF-TX500U", "A2483", "5600X", "5600G", "B550M").forEach { assertTrue(it, looksLikeModelNumber(it)) }
    }

    @Test
    fun aNumberInTheTitleStaysInTheSearch() {
        // Lego set numbers and editions are digits only.
        val lego = Item(brand = "Lego", title = "Lego Star Wars Millennium Falcon 75192", description = "Complete with 2 manuals", category = "Toys")
        val words = buildSearchTerms(lego).keywords
        assertTrue("75192" in words)
        assertTrue("2" !in words)
    }

    @Test
    fun productWordsNameTheItem() {
        assertEquals(setOf("iphone", "pro"), productWords(Item(brand = "Apple", title = "Apple iPhone 13 Pro 128GB Graphite")))
    }

    @Test
    fun aModelNumberIsSearchedAloneAndTheProductLineStaysInTheGenericSearch() {
        // Rich's Jan 2 run: "Intel D54250WYK" plus "Mini PC Computer" found nothing on 6 of 8 sites,
        // and the generic "Intel" Mini PC Computer matched any mini PC, with NUC dropped.
        val item =
            Item(
                brand = "Intel",
                model = "D54250WYK",
                title = "Intel Mini PC Computer D54250WYK NUC Black Silver",
                category = "Electronics",
            )
        val terms = buildSearchTerms(item)
        assertEquals("NUC", terms.productLine)
        val plan = buildSearchQueryPlan(item)
        assertEquals("Intel \"D54250WYK\" site:mercari.com/us/item", plan.core[1])
        assertTrue(plan.generic.first().startsWith("\"Intel\" NUC "))
        assertEquals("Intel D54250WYK", terms.soldSearchWords())
    }

    @Test
    fun aShortModelCodeKeepsTheItemWords() {
        val terms = buildSearchTerms(Item(brand = "Sony", model = "PS5", title = "Sony PS5 console disc edition"))
        assertEquals(null, terms.modelNumber)
        assertTrue(terms.descriptor.startsWith("\"Sony PS5\" "))
        assertEquals(null, productLineWord("Intel NUC Mini PC D54250WYK", "D54250WYK", "Intel")?.takeIf { it == "PC" })
        assertEquals("NUC", productLineWord("Intel NUC Mini PC D54250WYK", "D54250WYK", "Intel"))
    }

    @Test
    fun aModelWithSpacesKeepsTheQuotedPhrase() {
        val item = Item(brand = "Instant Pot", model = "Duo 6 qt", title = "Instant Pot Duo 6 qt pressure cooker")
        val terms = buildSearchTerms(item)
        assertEquals(null, terms.modelNumber)
        assertTrue(terms.descriptor.startsWith("\"Instant Pot Duo 6 qt\""))
    }

    @Test
    fun theProductLineIsTheCapitalizedWordNearestTheModel() {
        assertEquals("NUC", productLineWord("Intel Mini PC Computer D54250WYK NUC", "D54250WYK", "Intel"))
        assertEquals("ThinkPad", productLineWord("Lenovo ThinkPad T480 laptop", "T480", "Lenovo"))
        assertEquals(null, productLineWord("Sony WH-1000XM4 wireless headphones", "WH-1000XM4", "Sony"))
    }

    @Test
    fun eBaySoldResultsKeepItemPagesThatNameTheModel() {
        val terms = buildSearchTerms(Item(brand = "Intel", model = "D54250WYK", title = "Intel NUC D54250WYK"))
        val links =
            listOf(
                com.twobits.webresearch.PageLink("https://www.ebay.com/itm/123456?hash=x", "Shop on eBay"),
                // The same product line without the model: kept after the model's sales, for the research to judge.
                com.twobits.webresearch.PageLink("https://www.ebay.com/itm/333", "Intel NUC Kit Core i5-4250U 8GB"),
                com.twobits.webresearch.PageLink("https://www.ebay.com/itm/111?var=2", "Intel NUC D54250WYKH Core i5 8GB"),
                com.twobits.webresearch.PageLink("https://www.ebay.com/itm/111", "Intel NUC D54250WYKH Core i5 8GB"),
                com.twobits.webresearch.PageLink("https://www.ebay.com/sch/i.html?_nkw=nuc", "Intel NUC D54250WYK search"),
                com.twobits.webresearch.PageLink("https://www.ebay.com/itm/222", "Dell OptiPlex 3060 Micro"),
            )
        val results = ebaySoldResults(links, terms)
        assertEquals(listOf("https://www.ebay.com/itm/111", "https://www.ebay.com/itm/333"), results.map { it.url })
        // Only the model's own sale is called one; the similar item can't price this one as sold.
        assertEquals(listOf(true, null), results.map { it.sold })
        assertEquals(SAME_LINE_SOLD_SNIPPET, results[1].snippet)
        assertTrue(ebaySoldSearchUrl(terms)!!.contains("LH_Sold=1"))
    }

    @Test
    fun anEbayItemPathIgnoresTrackingAndOtherSites() {
        assertEquals("/itm/111", ebayItemPath("https://www.ebay.com/itm/111?hash=abc&var=2"))
        assertEquals("/itm/111", ebayItemPath("https://ebay.com/itm/111/"))
        assertEquals(null, ebayItemPath("https://www.ebay.com/sch/i.html?_nkw=nuc"))
        assertEquals(null, ebayItemPath("https://www.mercari.com/us/item/m1"))
    }

    @Test
    fun theEbaySoldPageNoteSaysWhatThePageHeld() {
        val links =
            listOf(
                com.twobits.webresearch.PageLink("https://www.ebay.com/itm/1", "Intel NUC Kit"),
                com.twobits.webresearch.PageLink("https://www.ebay.com/help", "Help"),
                com.twobits.webresearch.PageLink("https://www.ebay.com/itm/2", " "),
            )
        assertEquals("1.2 s · 1 item links of 3 · \"Intel NUC Kit\"", ebaySoldPageNote("1.2 s", links))
        assertEquals("no links read (blocked, a check or an error page)", ebaySoldPageNote(null, null))
    }
}
