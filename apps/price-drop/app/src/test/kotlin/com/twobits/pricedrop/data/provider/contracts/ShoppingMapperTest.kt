package com.twobits.pricedrop.data.provider.contracts

import com.google.gson.JsonParser
import com.twobits.pricedrop.domain.product.PromotionApplicability
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShoppingMapperTest {
    @Test
    fun `Serper listing normalizes into minor-unit offer`() {
        val item =
            JsonParser
                .parseString(
                    """
                    {
                      "title": "Sony WH-1000XM6 Black",
                      "price": "${'$'}448.00",
                      "source": "Example Store",
                      "link": "https://example.test/sony",
                      "productId": "serper-100",
                      "thumbnail": "https://example.test/sony.png",
                      "upc": "027242930124",
                      "coupon": "Save 10% at checkout"
                    }
                    """.trimIndent(),
                ).asJsonObject

        val candidate = checkNotNull(ShoppingMapper.map(item, "serper", "BYOK"))

        assertEquals(44_800L, candidate.offer?.totalPrice?.amountMinor)
        assertEquals("USD", candidate.offer?.totalPrice?.currency)
        assertEquals("027242930124", candidate.identity.upc)
        assertEquals(
            PromotionApplicability.POSSIBLY_APPLICABLE,
            candidate.offer
                ?.promotions
                ?.single()
                ?.applicability,
        )
        assertTrue(candidate.rawProviderData.isEmpty())
    }

    @Test
    fun `SearchAPI listing retains identifiers and numeric extracted price`() {
        val item =
            JsonParser
                .parseString(
                    """
                    {
                      "title": "Camera Body",
                      "extracted_price": 1299.95,
                      "currency": "USD",
                      "seller": "Camera Shop",
                      "product_link": "https://example.test/camera",
                      "mpn": "CAM-100"
                    }
                    """.trimIndent(),
                ).asJsonObject

        val candidate = checkNotNull(ShoppingMapper.map(item, "searchapi", "BYOK"))

        assertEquals(129_995L, candidate.offer?.itemPrice?.amountMinor)
        assertEquals("CAM-100", candidate.identity.manufacturerPartNumber)
        assertNull(candidate.identity.asin)
    }

    @Test
    fun `empty shipping is unknown, not free`() {
        val candidate = checkNotNull(ShoppingMapper.map(json("""{"title": "Drive", "extracted_price": 194.99, "seller": "Store", "link": "https://example.test/a"}"""), "searchapi", "BYOK"))

        assertNull(candidate.offer?.shippingPrice)
        assertEquals(19_499L, candidate.offer?.totalPrice?.amountMinor)
    }

    @Test
    fun `stated shipping is added to the delivered total`() {
        val paid = checkNotNull(ShoppingMapper.map(json("""{"title": "Drive", "extracted_price": 100.0, "seller": "Store", "link": "https://example.test/b", "delivery": "${'$'}5.99 delivery"}"""), "searchapi", "BYOK"))
        val free = checkNotNull(ShoppingMapper.map(json("""{"title": "Drive", "extracted_price": 100.0, "seller": "Store", "link": "https://example.test/c", "shipping": "Free shipping"}"""), "searchapi", "BYOK"))

        assertEquals(599L, paid.offer?.shippingPrice?.amountMinor)
        assertEquals(10_599L, paid.offer?.totalPrice?.amountMinor)
        assertEquals(0L, free.offer?.shippingPrice?.amountMinor)
        val walmartFree = checkNotNull(ShoppingMapper.map(json("""{"title": "Drive", "extracted_price": 100.0, "seller_name": "Walmart", "link": "https://example.test/f", "is_free_shipping": true}"""), "searchapi-retail", "BYOK"))
        assertEquals(0L, walmartFree.offer?.shippingPrice?.amountMinor)
        assertEquals("Walmart", walmartFree.offer?.merchant?.name)
    }

    @Test
    fun `delivery dates are not shipping costs`() {
        assertNull(ShoppingMapper.shippingFrom("Delivery by Tue"))
        assertNull(ShoppingMapper.shippingFrom("Only ${'$'}5 left"))
        assertEquals(0.0, ShoppingMapper.shippingFrom("Free 2-day delivery")!!, 0.001)
    }

    @Test
    fun `seller object and retailer fallback name the merchant`() {
        val withSeller =
            checkNotNull(
                ShoppingMapper.map(
                    json("""{"title": "Drive", "extracted_price": 194.99, "link": "https://example.test/d", "seller": {"id": "bby", "name": "Best Buy"}, "model_number": "WD40EFZZ"}"""),
                    "searchapi-retail",
                    "BYOK",
                ),
            )
        val firstParty =
            checkNotNull(
                ShoppingMapper.map(json("""{"title": "Drive", "extracted_price": 194.99, "link": "https://example.test/e"}"""), "searchapi-retail", "BYOK", fallbackMerchant = "Target"),
            )

        assertEquals("Best Buy", withSeller.offer?.merchant?.name)
        assertEquals("WD40EFZZ", withSeller.identity.manufacturerPartNumber)
        assertEquals("Target", firstParty.offer?.merchant?.name)
    }

    private fun json(text: String) = JsonParser.parseString(text).asJsonObject

    @Test
    fun `a result's store link wins over Google's own product page`() {
        // Rich's Dec 29 AirPods research read 10 Google pages as listings.
        val viaRedirect =
            json(
                """{"title": "AirPods Pro 3", "extracted_price": 229.0, "seller": "Best Buy",
                "product_link": "https://www.google.com/shopping/product/123",
                "link": "https://www.google.com/url?url=https%3A%2F%2Fwww.bestbuy.com%2Fsite%2Fairpods-pro-3%2F123.p&sa=U"}""",
            )
        val googleOnly = json("""{"title": "AirPods Pro 3", "extracted_price": 229.0, "seller": "Target", "product_link": "https://www.google.com/shopping/product/456"}""")

        assertEquals("https://www.bestbuy.com/site/airpods-pro-3/123.p", ShoppingMapper.map(viaRedirect, "searchapi", "BYOK")?.offer?.productUrl)
        assertEquals("https://www.google.com/shopping/product/456", ShoppingMapper.map(googleOnly, "searchapi", "BYOK")?.offer?.productUrl)
    }
}
