package com.shelfsnap.app.data.remote.search

import com.shelfsnap.app.data.model.Platform
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MarketplaceKeyTest {
    @Test
    fun `every marketplace key resolves to a real Platform`() {
        val urls =
            listOf(
                "https://www.ebay.com/itm/123",
                "https://www.mercari.com/us/item/m456/",
                "https://offerup.com/item/detail/789",
                "https://www.facebook.com/marketplace/item/321",
                "https://sfbay.craigslist.org/sby/ele/d/thing/999.html",
            )

        urls.forEach { url ->
            val key = marketplaceKeyFromUrl(url)
            assertNotNull("Expected a marketplace key for $url", key)
            // A key that Platform can't resolve is silently dropped when comps are built, so an
            // unresolvable key is the same as no evidence at all.
            assertNotNull("Platform.fromKey could not resolve '$key' (from $url)", Platform.fromKey(key!!))
        }
    }

    @Test
    fun `facebook urls map to the fbmarket platform key`() {
        // Regression: this returned "facebook", which Platform.fromKey rejects, so every
        // Facebook Marketplace comparable was discarded before it reached the UI.
        assertEquals("fbmarket", marketplaceKeyFromUrl("https://www.facebook.com/marketplace/item/321"))
    }

    @Test
    fun `mercari's japanese site is not treated as a mercari posting`() {
        // Regression: a bare "mercari." substring check matched jp.mercari.com (a real
        // subdomain of mercari.com) and mercari.jp (a different domain entirely) just as
        // readily as mercari.com itself, silently mixing yen-priced JP listings into comps.
        listOf(
            "https://jp.mercari.com/item/m12345678901",
            "https://mercari.jp/item/m12345678901",
        ).forEach { url -> assertNull("$url should not resolve as a US mercari posting", marketplaceKeyFromUrl(url)) }
        assertEquals("mercari", marketplaceKeyFromUrl("https://www.mercari.com/us/item/m456/"))
    }

    @Test
    fun `non marketplace urls are not treated as postings`() {
        listOf(
            "https://example.com/blog/how-to-price-used-electronics",
            "https://www.intel.com/content/www/us/en/products/nuc.html",
            "https://reddit.com/r/homelab/comments/abc",
        ).forEach { assertNull("$it should not count as a posting", marketplaceKeyFromUrl(it)) }
    }

    @Test
    fun `search category and brand pages are not postings`() {
        // All of these came back as "postings" in a phone test's debug log.
        listOf(
            "https://offerup.com/c/vehicles/electronics/",
            "https://www.mercari.com/us/brand/sony-5937/",
            "https://www.facebook.com/marketplace/category/electronics",
            "https://sfbay.craigslist.org/search/ela?query=sony",
            "https://www.ebay.com/sch/i.html?_nkw=sony",
        ).forEach { assertNull("$it should not count as a posting", marketplaceKeyFromUrl(it)) }
    }

    @Test
    fun `only the US eBay site counts`() {
        assertNull(marketplaceKeyFromUrl("https://france.ebay.com/itm/1234567890"))
        assertNull(marketplaceKeyFromUrl("https://www.ebay.co.uk/itm/1234567890"))
        assertEquals("ebay", marketplaceKeyFromUrl("https://m.ebay.com/itm/1234567890"))
        assertEquals("ebay", marketplaceHostKey("https://france.ebay.com/itm/1234567890"))
    }

    @Test
    fun `listing pages with location segments still count`() {
        assertEquals("fbmarket", marketplaceKeyFromUrl("https://www.facebook.com/marketplace/phoenix/item/123456789/"))
        assertEquals("craigslist", marketplaceKeyFromUrl("https://phoenix.craigslist.org/evl/ele/d/mesa-sony-headphones/7712345678.html"))
        assertEquals("mercari", marketplaceKeyFromUrl("https://www.mercari.com/item/m12345678901/"))
    }

    @Test
    fun `only SearchAPI reports structured listing support`() {
        assertEquals(
            listOf(SearchProvider.SEARCHAPI),
            SearchProvider.entries.filter { it.suppliesStructuredListings },
        )
    }

    @Test
    fun `craigslist view pages count and search pages do not`() {
        assertEquals("craigslist", marketplaceKeyFromUrl("https://www.craigslist.org/view/d/sony-tv-remote/7812345678"))
        assertNull(marketplaceKeyFromUrl("https://www.craigslist.org/search/sss?query=sony+remote"))
    }

    @Test
    fun `google redirect links unwrap only when the address is readable`() {
        val listing = "https://www.mercari.com/us/item/m40688750954/"
        // Older form: the address is plain text in q.
        val plain = "https://www.google.com/url?q=" + java.net.URLEncoder.encode(listing, "UTF-8") + "&sa=U"
        assertEquals(listing, unwrapSearchRedirect(plain))
        // Newer form: an encrypted token. It stays as it is and is still known as a redirect.
        val goto = "https://www.google.com/goto?url=CAESVQHrOzAVxxxxyyyyzzzz"
        assertEquals(goto, unwrapSearchRedirect(goto))
        assertTrue(isSearchRedirect(goto))
        assertNull(marketplaceKeyFromUrl(goto))
    }

    @Test
    fun `a listing-path site scope places a redirect that could not be resolved`() {
        assertEquals("mercari", listingScopeKey("\"Sony\" remote site:mercari.com/us/item"))
        assertEquals("fbmarket", listingScopeKey("remote site:facebook.com/marketplace/item"))
        assertEquals("ebay", listingScopeKey("remote site:ebay.com/itm sold"))
        // A bare domain also returns search pages, so it places nothing.
        assertNull(listingScopeKey("remote site:craigslist.org"))
        assertNull(listingScopeKey("remote"))
    }

    @Test
    fun `other links are left as they are`() {
        val listing = "https://www.ebay.com/itm/325577253687"
        assertEquals(listing, unwrapSearchRedirect(listing))
        assertEquals("https://www.google.com/search?q=x", unwrapSearchRedirect("https://www.google.com/search?q=x"))
        assertEquals("https://www.google.com/goto?url=%%%", unwrapSearchRedirect("https://www.google.com/goto?url=%%%"))
    }

    @Test
    fun `search-only marketplaces count single listings only`() {
        assertEquals("poshmark", marketplaceKeyFromUrl("https://poshmark.com/listing/Sony-Voice-Remote-65a1b2c3d4e5f6a7b8c9d0e1"))
        assertEquals("etsy", marketplaceKeyFromUrl("https://www.etsy.com/listing/1865915630/sony-wm-fx301-walkman"))
        assertEquals("etsy", marketplaceKeyFromUrl("https://www.etsy.com/uk/listing/4519220196"))
        assertEquals("swappa", marketplaceKeyFromUrl("https://swappa.com/listing/view/LADD68662"))
        assertEquals("swappa", marketplaceKeyFromUrl("https://swappa.com/en/listing/view/LAHO37065"))
        assertNull(marketplaceKeyFromUrl("https://poshmark.com/brand/Sony"))
        assertNull(marketplaceKeyFromUrl("https://www.etsy.com/shop/VintageAudio"))
        assertNull(marketplaceKeyFromUrl("https://swappa.com/en/prices/apple-iphone-14"))
        assertTrue(isSearchOnlyMarketplace("https://www.etsy.com/listing/1865915630/sony"))
        assertFalse(isSearchOnlyMarketplace("https://www.mercari.com/us/item/m40688750954/"))
        assertEquals("swappa", listingScopeKey("\"Sony\" remote site:swappa.com/listing/view"))
    }

    @Test
    fun `tracking tags come off a result link and the rest of it stays`() {
        val posh = "https://poshmark.com/listing/Sony-Remote-6a9eb6e4"
        assertEquals(posh, stripTrackingParams("$posh?srsltid=AY6E961XSne"))
        assertEquals("$posh?size=L#top", stripTrackingParams("$posh?utm_source=g&size=L&gclid=x#top"))
        assertEquals("https://www.ebay.com/itm/1?var=2", stripTrackingParams("https://www.ebay.com/itm/1?_trksid=p1&var=2&_trkparms=a"))
        assertEquals("https://www.mercari.com/us/item/m1/", stripTrackingParams("https://www.mercari.com/us/item/m1/"))
        assertEquals("https://example.com/#a?srsltid=x", stripTrackingParams("https://example.com/#a?srsltid=x"))
        assertEquals(posh, cleanResultUrl("https://www.google.com/url?q=" + java.net.URLEncoder.encode("$posh?srsltid=abc", "UTF-8")))
    }

    @Test
    fun `serper results come back without google's tracking tag`() {
        val json = """{"organic":[{"title":"Sony remote","link":"https://poshmark.com/listing/Sony-Remote-1?srsltid=AY6E96","snippet":"$27"}]}"""
        assertEquals("https://poshmark.com/listing/Sony-Remote-1", parseSerperResults(json, 5).single().url)
    }
}
