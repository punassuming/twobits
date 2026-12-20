package com.twobits.pricedrop.domain.tracking

import com.twobits.pricedrop.domain.product.Availability
import com.twobits.pricedrop.domain.product.ItemCondition
import com.twobits.pricedrop.domain.product.MatchAssessment
import com.twobits.pricedrop.domain.product.MatchClassification
import com.twobits.pricedrop.domain.product.Merchant
import com.twobits.pricedrop.domain.product.Money
import com.twobits.pricedrop.domain.product.ProductCandidate
import com.twobits.pricedrop.domain.product.ProductOffer
import com.twobits.pricedrop.domain.product.ProviderRef
import com.twobits.pricedrop.domain.product.ResolvedProduct
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class TrackedOfferTest {
    @Test
    fun `another product that ranked first is not this item`() {
        val other = resolved("pd_other", MatchClassification.POSSIBLE_VARIANT)

        assertNull(TrackedOffer.matchWatchedProduct(listOf(other), "pd_watched"))
    }

    @Test
    fun `canonical id wins, then a high-confidence match`() {
        val byId = resolved("pd_watched", MatchClassification.POSSIBLE_VARIANT)
        val confident = resolved("pd_reworded", MatchClassification.HIGH_CONFIDENCE)

        assertEquals(byId, TrackedOffer.matchWatchedProduct(listOf(confident, byId), "pd_watched"))
        assertEquals(confident, TrackedOffer.matchWatchedProduct(listOf(confident), "pd_watched"))
    }

    @Test
    fun `pinned store gets its own offer even when another store is cheaper`() {
        val offers = listOf(offer("Walmart", 180.0), offer("Best Buy", 194.99))

        assertEquals(19_499L, TrackedOffer.offerFor(offers, "best-buy")!!.totalPrice.amountMinor)
        assertEquals(18_000L, TrackedOffer.offerFor(offers, TrackedOffer.ANY_STORE)!!.totalPrice.amountMinor)
        assertNull(TrackedOffer.offerFor(offers, "target"))
    }

    @Test
    fun `first pin keeps the last recorded store when it still has an offer`() {
        val offers = listOf(offer("Walmart", 180.0), offer("Best Buy", 194.99))

        assertEquals("best-buy", TrackedOffer.initialStore(offers, "Best Buy"))
        assertEquals("walmart", TrackedOffer.initialStore(offers, "Gone Store"))
        assertEquals("walmart", TrackedOffer.initialStore(offers, null))
        assertNull(TrackedOffer.initialStore(emptyList(), null))
    }

    @Test
    fun `legacy host price only counts for its own store`() {
        assertTrue(TrackedOffer.hostMatchesStore("amazon.com", "amazon"))
        assertTrue(TrackedOffer.hostMatchesStore("amazon.com", ""))
        assertTrue(TrackedOffer.hostMatchesStore("amazon.com", TrackedOffer.ANY_STORE))
        assertFalse(TrackedOffer.hostMatchesStore("amazon.com", "best-buy"))
    }

    @Test
    fun `an older point read from a host keeps its store when the merchant name differs`() {
        val offers = listOf(offer("Walmart", 180.0), offer("Amazon", 194.99))

        assertEquals("amazon", TrackedOffer.initialStore(offers, "amazon.com"))
        assertEquals("amazon", TrackedOffer.initialStore(offers, "www.amazon.com"))
        assertEquals(19_499L, TrackedOffer.offerFor(offers, "amazon-com")!!.totalPrice.amountMinor)
    }

    @Test
    fun `store names, keys and hosts compare as one store`() {
        assertTrue(TrackedOffer.sameStore("Best Buy", "bestbuy.com"))
        assertTrue(TrackedOffer.sameStore("best-buy", "Best Buy"))
        assertTrue(TrackedOffer.sameStore("Walmart.com", "walmart"))
        assertFalse(TrackedOffer.sameStore("Target", "Walmart"))
        assertFalse(TrackedOffer.sameStore("", ""))
    }

    @Test
    fun `a price from a newly chosen store is not a drop`() {
        assertTrue(TrackedOffer.crossesStores("Walmart", "Best Buy", "best-buy"))
        assertFalse(TrackedOffer.crossesStores("Best Buy", "Best Buy", "best-buy"))
        assertFalse(TrackedOffer.crossesStores("amazon.com", "Amazon", "amazon"))
        assertFalse(TrackedOffer.crossesStores("Walmart", "Best Buy", TrackedOffer.ANY_STORE))
        assertFalse(TrackedOffer.crossesStores(null, "Best Buy", "best-buy"))
    }

    @Test
    fun `offers of a trusted equivalent model count for the tracked store`() {
        val original = resolved("pd_watched", MatchClassification.EXACT, listOf(offer("Walmart", 180.0)))
        val equivalent = resolved("pd_equivalent", MatchClassification.HIGH_CONFIDENCE, listOf(offer("Best Buy", 194.99)))
        val unrelated = resolved("pd_other", MatchClassification.POSSIBLE_VARIANT, listOf(offer("Target", 150.0)))

        val offers = TrackedOffer.offersFor(listOf(original, equivalent, unrelated), original)

        assertEquals(listOf("Walmart", "Best Buy"), offers.map { it.merchant.name })
        assertEquals(19_499L, TrackedOffer.offerFor(offers, "best-buy")!!.totalPrice.amountMinor)
    }

    private fun resolved(
        id: String,
        classification: MatchClassification,
        offers: List<ProductOffer> = listOf(offer("Best Buy", 194.99)),
    ) = ResolvedProduct(
        canonicalProductId = id,
        candidate = ProductCandidate(provider = PROVIDER, title = id, sourceUrl = "https://example.com/$id"),
        assessment = MatchAssessment(0.9, classification, emptyList(), emptyList()),
        offers = offers,
    )

    private fun offer(
        store: String,
        price: Double,
    ): ProductOffer {
        val money = Money((price * 100).toLong(), "USD")
        return ProductOffer(
            merchant = Merchant(TrackedOffer.storeKey(store), store),
            itemPrice = money,
            totalPrice = money,
            availability = Availability.IN_STOCK,
            condition = ItemCondition.NEW,
            productUrl = "https://example.com/$store",
            observedAt = Instant.EPOCH,
            provider = PROVIDER,
        )
    }

    private companion object {
        val PROVIDER = ProviderRef("searchapi", "byok")
    }
}
