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

    private fun resolved(
        id: String,
        classification: MatchClassification,
    ) = ResolvedProduct(
        canonicalProductId = id,
        candidate = ProductCandidate(provider = PROVIDER, title = id, sourceUrl = "https://example.com/$id"),
        assessment = MatchAssessment(0.9, classification, emptyList(), emptyList()),
        offers = listOf(offer("Best Buy", 194.99)),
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
