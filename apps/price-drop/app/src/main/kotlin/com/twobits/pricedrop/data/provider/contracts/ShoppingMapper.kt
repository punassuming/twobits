package com.twobits.pricedrop.data.provider.contracts

import com.google.gson.JsonObject
import com.twobits.pricedrop.data.remote.PriceParser
import com.twobits.pricedrop.data.research.isSearchEnginePage
import com.twobits.pricedrop.data.research.storePageUrl
import com.twobits.pricedrop.domain.product.Availability
import com.twobits.pricedrop.domain.product.ItemCondition
import com.twobits.pricedrop.domain.product.Merchant
import com.twobits.pricedrop.domain.product.Money
import com.twobits.pricedrop.domain.product.ProductCandidate
import com.twobits.pricedrop.domain.product.ProductIdentity
import com.twobits.pricedrop.domain.product.ProductOffer
import com.twobits.pricedrop.domain.product.Promotion
import com.twobits.pricedrop.domain.product.PromotionApplicability
import com.twobits.pricedrop.domain.product.ProviderRef
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant

internal object ShoppingMapper {
    fun map(
        item: JsonObject,
        providerId: String,
        executionMode: String,
        fallbackMerchant: String? = null,
    ): ProductCandidate? {
        val title = item.string("title") ?: return null
        val url = storeLink(item) ?: return null
        val source = sellerName(item) ?: fallbackMerchant ?: "Unknown merchant"
        val currency = item.string("currency")?.uppercase() ?: "USD"
        val price = item.number("extracted_price") ?: PriceParser.parse(item.string("price"))
        val provider = ProviderRef(providerId, executionMode)
        val offer =
            price?.let {
                val money = Money(it.toMinor(), currency)
                // Shopping results often leave shipping empty. Unknown is not free: shippingPrice
                // stays null so the offer is never compared as a delivered total.
                val shipping =
                    item.number("extracted_shipping")
                        ?: shippingFrom(item.string("shipping", "delivery"))
                        ?: 0.0.takeIf { item.isTrue("is_free_shipping") }
                val shippingMoney = shipping?.let { s -> Money(s.toMinor(), currency) }
                ProductOffer(
                    merchant = Merchant(normalizeMerchant(source), source),
                    listingId = item.string("product_id", "id"),
                    seller = source,
                    itemPrice = money,
                    shippingPrice = shippingMoney,
                    totalPrice = if (shipping != null) Money((it + shipping).toMinor(), currency) else money,
                    availability = availability(item.string("delivery", "availability")),
                    condition = condition(item.string("condition")),
                    productUrl = url,
                    observedAt = Instant.now(),
                    promotions = promotions(item, provider),
                    provider = provider,
                )
            }
        return ProductCandidate(
            provider = provider,
            providerProductId = item.string("product_id", "id"),
            title = title,
            identity =
                ProductIdentity(
                    brand = item.string("brand"),
                    model = item.string("model"),
                    // Retailer engines call the manufacturer's part number "model_number".
                    manufacturerPartNumber = item.string("mpn", "manufacturer_part_number", "model_number"),
                    gtin = item.string("gtin"),
                    upc = item.string("upc"),
                    ean = item.string("ean"),
                    asin = item.string("asin"),
                ),
            imageUrls = listOfNotNull(item.string("imageUrl", "image", "thumbnail")),
            offer = offer,
            sourceUrl = url,
        )
    }

    /**
     * The store's own page for a result, when the result gives one: Google Shopping's
     * `product_link` is Google's page about the product, which shows no store price, while `link`
     * often leads to the store, sometimes through a Google redirect. Google's page is kept only
     * when it is all there is (Rich's Dec 29 AirPods run read 10 Google pages as listings).
     */
    internal fun storeLink(item: JsonObject): String? {
        val links = LINK_FIELDS.mapNotNull { item.string(it) }.map { storePageUrl(it) }
        return links.firstOrNull { !isSearchEnginePage(it) } ?: links.firstOrNull()
    }

    private val LINK_FIELDS = listOf("link", "product_link", "url", "offers_link")

    private fun JsonObject.string(vararg names: String): String? =
        names.firstNotNullOfOrNull { name ->
            get(name)
                ?.takeIf { it.isJsonPrimitive }
                ?.asString
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
        }

    private fun JsonObject.number(name: String): Double? = get(name)?.takeIf { it.isJsonPrimitive }?.let { runCatching { it.asDouble }.getOrNull() }

    private fun Double.toMinor(): Long =
        BigDecimal
            .valueOf(this)
            .movePointRight(2)
            .setScale(0, RoundingMode.HALF_UP)
            .longValueExact()

    private fun JsonObject.isTrue(name: String): Boolean = get(name)?.takeIf { it.isJsonPrimitive }?.let { runCatching { it.asBoolean }.getOrNull() } == true

    /** A seller given as text, or as an object with a name (Best Buy's and Walmart's engines). */
    private fun sellerName(item: JsonObject): String? =
        item.string("seller", "source", "seller_name")
            ?: item
                .get("seller")
                ?.takeIf { it.isJsonObject }
                ?.asJsonObject
                ?.string("name")

    /** Reads "Free delivery", "+$5.99 shipping" or "$5.99 delivery"; null when the text doesn't say. */
    internal fun shippingFrom(text: String?): Double? {
        val t = text?.lowercase()?.trim().orEmpty()
        if (t.isEmpty()) return null
        if (Regex("\\bfree\\b").containsMatchIn(t) && ("ship" in t || "deliver" in t)) return 0.0
        if ("ship" !in t && "deliver" !in t) return null
        return Regex("\\$\\s*([0-9]+(?:\\.[0-9]{1,2})?)")
            .find(t.replace(",", ""))
            ?.groupValues
            ?.getOrNull(1)
            ?.toDoubleOrNull()
    }

    private fun normalizeMerchant(value: String): String = value.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-')

    private fun availability(value: String?): Availability =
        when {
            value == null -> Availability.UNKNOWN
            value.contains("out", ignoreCase = true) -> Availability.OUT_OF_STOCK
            value.contains("preorder", ignoreCase = true) -> Availability.PREORDER
            else -> Availability.IN_STOCK
        }

    private fun condition(value: String?): ItemCondition =
        when {
            value == null -> ItemCondition.UNKNOWN
            value.contains("refurb", ignoreCase = true) || value.contains("renew", ignoreCase = true) -> ItemCondition.REFURBISHED
            value.contains("used", ignoreCase = true) -> ItemCondition.USED
            value.contains("new", ignoreCase = true) -> ItemCondition.NEW
            else -> ItemCondition.UNKNOWN
        }

    private fun promotions(
        item: JsonObject,
        provider: ProviderRef,
    ): List<Promotion> =
        sequenceOf("coupon", "promotion", "discount")
            .mapNotNull { field -> item.string(field) }
            .distinct()
            .map { description ->
                Promotion(
                    description = description,
                    applicability = PromotionApplicability.POSSIBLY_APPLICABLE,
                    confidence = 0.5,
                    source = provider,
                )
            }.toList()
}
