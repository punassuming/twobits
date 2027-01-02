package com.twobits.appkit

import com.twobits.appkit.barcode.BarcodeLookup
import com.twobits.appkit.value.Market
import com.twobits.appkit.value.MarketListing
import com.twobits.appkit.value.MarketListings
import com.twobits.appkit.value.ValueLookup
import com.twobits.appkit.value.ValueResearch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ValueLookupTest {
    private fun listing(
        price: Double,
        sold: Boolean,
        market: String = "eBay",
    ) = MarketListing("https://www.ebay.com/itm/$price", market, "Kind of Blue CD", price, "Used", sold)

    @Test
    fun `sold listings set the value when there are three or more, else every matched listing does`() {
        val sold = listOf(listing(12.0, true), listing(17.0, true), listing(20.0, true), listing(40.0, false))
        val value = ValueLookup.value(sold, 1L)!!
        assertEquals(17.0, value.value, 0.0)
        assertEquals(12.0, value.low, 0.0)
        assertEquals(20.0, value.high, 0.0)
        assertEquals("3 sold listings on eBay, middle $17", value.basis)
        val mixed = listOf(listing(10.0, true), listing(14.0, false, "Mercari"))
        assertEquals("1 sold and 1 for-sale listings on eBay and Mercari, middle $12", ValueLookup.value(mixed, 1L)!!.basis)
        assertNull(ValueLookup.value(emptyList(), 1L))
    }

    @Test
    fun `the AI's picks are read from its reply, and the prompt numbers each listing`() {
        assertEquals(listOf(1, 3), ValueLookup.parseMatches("Sure: {\"matches\":[1,\"3\",1],\"why\":\"same pressing\"}"))
        assertEquals(emptyList<Int>(), ValueLookup.parseMatches("none"))
        val prompt =
            ValueLookup.prompt(
                com.twobits.appkit.value
                    .ItemFacts("Kind of Blue; Format: CD", "Miles Davis Kind of Blue CD"),
                listOf(listing(12.0, true)),
            )
        assertTrue(prompt.contains("1. [eBay, sold] Kind of Blue CD | $12.00 | Used"))
    }

    @Test
    fun `a market knows its listing pages`() {
        assertTrue(Market.EBAY.isListing("https://www.ebay.com/itm/12345"))
        assertFalse(Market.EBAY.isListing("https://www.ebay.com/sch/i.html?_nkw=x"))
        assertTrue(Market.MERCARI.isListing("https://www.mercari.com/us/item/m123/"))
        assertEquals("https://www.ebay.com/sch/i.html?_nkw=kind+of+blue&LH_Sold=1&LH_Complete=1", Market.EBAY_SOLD.searchPageFor("kind of blue"))
    }

    @Test
    fun `barcode answers are read from each catalogue`() {
        val json = Json { ignoreUnknownKeys = true }
        val mb =
            json
                .parseToJsonElement(
                    """{"releases":[{"title":"Kind of Blue","date":"1997-03-25","artist-credit":[{"name":"Miles Davis"}],"media":[{"format":"CD"}]}]}""",
                ).jsonObject
        val music = BarcodeLookup.parseMusicBrainz("074646935522", mb)!!
        assertEquals("Miles Davis", music.by)
        assertEquals("1997", music.year)
        assertEquals("CD", music.format)
        val upc = json.parseToJsonElement("""{"items":[{"title":"Fleer 1986 Basketball","brand":"Fleer","category":"Toys > Trading Cards"}]}""").jsonObject
        assertEquals("Trading Cards", BarcodeLookup.parseUpcItemDb("123", upc)!!.format)
        val book =
            json
                .parseToJsonElement("""{"ISBN:9780140449136":{"title":"The Odyssey","authors":[{"name":"Homer"}],"publish_date":"2003"}}""")
                .jsonObject
        assertEquals("Homer", BarcodeLookup.parseOpenLibrary("9780140449136", book)!!.by)
        assertTrue(BarcodeLookup.isIsbn("9780140449136"))
        assertNull(BarcodeLookup.parseMusicBrainz("1", json.parseToJsonElement("""{"releases":[]}""").jsonObject))
    }

    @Test
    fun `only dollar prices count toward a value`() {
        assertTrue(
            com.twobits.appkit.value.MarketListings
                .isUsd(null),
        )
        assertTrue(
            com.twobits.appkit.value.MarketListings
                .isUsd(" usd "),
        )
        assertTrue(
            !com.twobits.appkit.value.MarketListings
                .isUsd("GBP"),
        )
    }

    @Test
    fun `a search page link counts only when its words share one with the search`() {
        val words = "JBL PartyBox Encore speaker"
        assertTrue(MarketListings.sharesWord("JBL PartyBox Encore Essential Bluetooth Party Speaker", words))
        assertTrue(MarketListings.sharesWord("partybox-encore (used)", words))
        assertFalse(MarketListings.sharesWord("Shop on eBay", words))
        assertTrue(MarketListings.sharesWord("Anything at all", ""))
    }

    @Test
    fun `close variants set a value only when no listing is the same item, and at least two, and say so`() {
        val exact = listOf(listing(180.0, true), listing(190.0, true), listing(200.0, true))
        val close = listOf(listing(150.0, true), listing(160.0, true))
        val fromExact = ValueResearch.valueFrom(exact, close, 1L)!!
        assertFalse(fromExact.close)
        assertEquals(190.0, fromExact.value, 0.0)
        val fromClose = ValueResearch.valueFrom(emptyList(), close, 1L)!!
        assertTrue(fromClose.close)
        assertTrue(fromClose.basis.startsWith("close variants, not this exact item: "))
        assertNull(ValueResearch.valueFrom(emptyList(), close.take(1), 1L))
    }
}
