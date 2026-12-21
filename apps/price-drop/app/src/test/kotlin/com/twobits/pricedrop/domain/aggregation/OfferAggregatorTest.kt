package com.twobits.pricedrop.domain.aggregation

import com.twobits.pricedrop.domain.product.Availability
import com.twobits.pricedrop.domain.product.ItemCondition
import com.twobits.pricedrop.domain.product.Merchant
import com.twobits.pricedrop.domain.product.Money
import com.twobits.pricedrop.domain.product.ProductOffer
import com.twobits.pricedrop.domain.product.ProviderRef
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant

class OfferAggregatorTest {
    @Test
    fun `offers with a known delivered total come before ones missing shipping`() {
        val unknownShipping = offer("Marketplace", 180.0, shipping = null)
        val delivered = offer("Best Buy", 194.99, shipping = 0.0)
        val deliveredDearer = offer("Newegg", 199.0, shipping = 5.0)

        val sorted = OfferAggregator().deduplicate(listOf(unknownShipping, deliveredDearer, delivered))

        assertEquals(listOf("Best Buy", "Newegg", "Marketplace"), sorted.map { it.merchant.name })
    }

    @Test
    fun `a duplicate listing keeps the copy that lists its shipping`() {
        val withShipping = offer("Newegg", 100.0, shipping = 5.0)
        val withoutShipping = offer("Newegg", 100.0, shipping = null)

        val kept = OfferAggregator().deduplicate(listOf(withoutShipping, withShipping))

        assertEquals(1, kept.size)
        assertEquals(10_500L, kept.single().totalPrice.amountMinor)
    }

    private fun offer(
        store: String,
        price: Double,
        shipping: Double?,
    ): ProductOffer {
        val item = Money(Math.round(price * 100), "USD")
        val ship = shipping?.let { Money(Math.round(it * 100), "USD") }
        return ProductOffer(
            merchant = Merchant(store.lowercase(), store),
            itemPrice = item,
            shippingPrice = ship,
            totalPrice = Money(item.amountMinor + (ship?.amountMinor ?: 0L), "USD"),
            availability = Availability.IN_STOCK,
            condition = ItemCondition.NEW,
            productUrl = "https://example.test/$store",
            observedAt = Instant.EPOCH,
            provider = ProviderRef("fixture", "BYOK"),
        )
    }
}
