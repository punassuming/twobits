package com.twobits.pricedrop.data.research

import com.twobits.pricedrop.data.model.DiscountType
import com.twobits.pricedrop.data.model.WatchedProduct
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CouponSitesTest {
    private val chair = WatchedProduct(title = "Dowinx B61A Gaming Chair with Footrest", brand = "Dowinx", productUrl = "https://www.newegg.com/p/123")

    @Test
    fun pagesSearchByProductAndOpenTheStorePage() {
        val pages = couponSitePages(chair)

        assertEquals(listOf(CouponSite.DEALNEWS, CouponSite.SLICKDEALS, CouponSite.GOODSHOP), pages.map { it.site })
        assertEquals("https://www.dealnews.com/search?q=Dowinx+B61A+Gaming+Chair+with+Footrest", pages[0].url)
        assertTrue(pages[1].url.startsWith("https://slickdeals.net/newsearch.php?q=Dowinx+B61A"))
        assertEquals("https://www.goodshop.com/coupons/newegg.com", pages[2].url)
    }

    @Test
    fun aModelIsSearchedWithItsBrand() {
        assertEquals("Sony RMF-TX520U", couponSearchTerms(WatchedProduct(title = "Sony remote", brand = "Sony", model = "RMF-TX520U"), ""))
        assertEquals("best-buy", storeKey(WatchedProduct(title = "TV", seller = "Best Buy")))
    }

    @Test
    fun aDealPostsCodeIsKeptWhenItNamesTheProduct() {
        val text =
            """
            Dowinx B61A Gaming Chair for $103 with code AK13
            Redragon K689 Mechanical Keyboard for $37 with code DWF736
            Free shipping on everything, no code needed
            """.trimIndent()

        val codes = codesOnPage(CouponSite.DEALNEWS, text, chair)

        assertEquals(listOf("AK13"), codes.map { it.code })
    }

    @Test
    fun aStorePagesCodesAreKeptUnlessTheyNameAnotherStore() {
        val text =
            """
            ${'$'}120 off everything at Newegg.com
            FLSVA724
            Show Coupon Code
            Coupon Code for 30% Off Special Offers at T-Mobile
            ACCOFFER30
            Show Coupon Code
            15% Off select monitors
            COFFEMA
            Show Coupon Code
            """.trimIndent()

        val codes = codesOnPage(CouponSite.GOODSHOP, text, chair)

        assertEquals(listOf("FLSVA724", "COFFEMA"), codes.map { it.code })
        assertEquals(DiscountType.FIXED, codes[0].discountType)
        assertEquals(120.0, codes[0].discountValue, 0.001)
        assertEquals(DiscountType.PERCENT, codes[1].discountType)
    }

    @Test
    fun anUnrelatedDealWithTheSameCodeDoesNotHideAMatchingOne() {
        // Codex on #266.
        val text = "Redragon K689 Keyboard for $37 with code SAVE20\nDowinx B61A Gaming Chair for $103 with code SAVE20"

        assertEquals(listOf("SAVE20"), codesOnPage(CouponSite.SLICKDEALS, text, chair).map { it.code })
    }

    @Test
    fun aDealForAnotherModelIsNotKept() {
        // Codex on #266.
        val headphones = WatchedProduct(title = "Sony WH-1000XM5 Wireless Headphones", brand = "Sony", model = "WH-1000XM5")
        val text = "Sony WH-1000XM4 Wireless Headphones with code SAVE20\nSony WH1000XM5 Wireless Headphones with code XM5DEAL"

        assertEquals(listOf("XM5DEAL"), codesOnPage(CouponSite.DEALNEWS, text, headphones).map { it.code })
    }

    @Test
    fun aLongDealLineIsCheckedWhole() {
        // Codex on #266: the model, or another store, can come after the first 140 characters.
        val headphones = WatchedProduct(title = "Sony WH-1000XM5 Wireless Headphones", brand = "Sony", model = "WH-1000XM5")
        val padding = "Top rated noise cancelling over-ear headphones with thirty hours of battery and quick charge, ".repeat(2)
        val text = "Use code LONG20 on ${padding}Sony WH-1000XM5"

        val codes = codesOnPage(CouponSite.DEALNEWS, text, headphones)

        assertEquals(listOf("LONG20"), codes.map { it.code })
        assertEquals(140, codes.single().shortContext.length)
        val storeLine = "15% off ${padding}at T-Mobile\nTMO15\nShow Coupon Code"
        assertTrue(codesOnPage(CouponSite.GOODSHOP, storeLine, chair).isEmpty())
    }

    @Test
    fun plainWordsAreNotCodes() {
        assertFalse(looksLikeCode("FREE"))
        assertFalse(looksLikeCode("2026"))
        assertFalse(looksLikeCode("Save20"))
        assertTrue(looksLikeCode("SAVE20"))
        assertTrue(codesOnPage(CouponSite.SLICKDEALS, "Dowinx B61A chair, promo code below", chair).isEmpty())
    }
}
