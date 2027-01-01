package com.twobits.appkit.value

import com.twobits.agent.PriceStats
import com.twobits.items.TextModel
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlin.math.roundToInt

/** A value with the listings it came from. */
@Serializable
data class SourcedValue(
    val value: Double,
    val low: Double,
    val high: Double,
    /** "9 sold and 3 for-sale listings on eBay and Mercari, middle $17". */
    val basis: String,
    val sources: List<MarketListing>,
    val checkedAt: Long,
    /** True when the listings are close variants, not this exact item. */
    val close: Boolean = false,
)

/**
 * Prices an item from marketplace listings: searches, lets the AI pick which listings are the
 * same item (the AI never gives the number), and works the value out in code from those
 * listings' prices. Sold listings count when there are enough; otherwise asking prices do.
 */
class ValueLookup(
    private val listings: MarketListings,
    private val model: TextModel,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    /** The value, or null with the reason when no listing matched. */
    suspend fun lookUp(
        item: ItemFacts,
        markets: List<Market> = Market.DEFAULT,
    ): Pair<SourcedValue?, String> {
        val found = listings.search(item.searchWords, markets)
        if (found.listings.isEmpty()) return null to "No listings found. ${found.notes.joinToString("; ")}"
        return pick(item, found)
    }

    /** One AI pass over listings already found: which are the same item, and the value from them. */
    suspend fun pick(
        item: ItemFacts,
        found: ListingSearch,
    ): Pair<SourcedValue?, String> {
        val reply = model.complete(INSTRUCTIONS, prompt(item, found.listings), emptyList(), MAX_TOKENS)
        val matched = parseMatches(reply).mapNotNull { found.listings.getOrNull(it - 1) }
        return value(matched, clock()) to found.notes.joinToString("; ")
    }

    companion object {
        private const val MAX_TOKENS = 800
        private const val MIN_SOLD = 3
        private val json = Json { ignoreUnknownKeys = true }
        val sourcesSerializer = ListSerializer(MarketListing.serializer())

        const val INSTRUCTIONS =
            "You check marketplace listings against one item. Pick only listings for the same item: same maker, model, " +
                "edition or pressing, and size or grade where those matter. Leave out lots, parts, accessories, reproductions " +
                "and other models. Reply with JSON only: {\"matches\":[1,4],\"why\":\"one short sentence\"}."

        fun prompt(
            item: ItemFacts,
            listings: List<MarketListing>,
        ): String =
            "Item: ${item.description}\nListings:\n" +
                listings
                    .mapIndexed { i, l ->
                        "${i + 1}. [${l.market}${if (l.sold) ", sold" else ", for sale"}] ${l.title} | $${"%.2f".format(l.price)}" +
                            (l.condition?.let { " | $it" } ?: "")
                    }.joinToString("\n")

        fun parseMatches(reply: String): List<Int> {
            val start = reply.indexOf('{')
            val end = reply.lastIndexOf('}')
            if (start < 0 || end <= start) return emptyList()
            val root = runCatching { json.parseToJsonElement(reply.substring(start, end + 1)).jsonObject }.getOrNull() ?: return emptyList()
            return (root["matches"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.let { p -> p.intOrNull ?: p.contentOrNull?.toIntOrNull() } }.distinct()
        }

        /** The value from the matched listings: sold ones when there are enough, else all of them. */
        fun value(
            matched: List<MarketListing>,
            now: Long,
        ): SourcedValue? {
            val sold = matched.filter { it.sold }
            val basisSet = if (sold.size >= MIN_SOLD) sold else matched
            val stats = PriceStats.of(basisSet.map { it.price }) ?: return null
            val markets = basisSet.map { it.market }.distinct().joinToString(" and ")
            val soldCount = basisSet.count { it.sold }
            val askingCount = basisSet.size - soldCount
            val counts =
                listOfNotNull(
                    if (soldCount > 0) "$soldCount sold" else null,
                    if (askingCount > 0) "$askingCount for-sale" else null,
                ).joinToString(" and ")
            return SourcedValue(
                value = round(stats.median),
                low = round(stats.low),
                high = round(stats.high),
                basis = "$counts ${if (basisSet.size == 1) "listing" else "listings"} on $markets, middle $${stats.median.roundToInt()}",
                sources = basisSet,
                checkedAt = now,
            )
        }

        private fun round(value: Double) = Math.round(value * 100) / 100.0

        private fun JsonArray?.orEmpty() = this ?: JsonArray(emptyList())
    }
}

/** What the lookup needs to know about an item. */
data class ItemFacts(
    /** Name, key fields and condition, for the AI to match listings against. */
    val description: String,
    /** The words typed into each marketplace's search. */
    val searchWords: String,
)
