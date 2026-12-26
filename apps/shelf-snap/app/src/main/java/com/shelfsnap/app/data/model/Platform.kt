package com.shelfsnap.app.data.model

/**
 * Online selling platforms Shelf Snap can research prices on and cross-list to.
 *
 * [key] is the stable identifier persisted in the database and used as a map key
 * (kept lowercase to match the original design tokens). [displayName] is shown in
 * the UI. [queryHint] is appended to web searches to bias results toward that
 * platform's marketplace. [sellUrl] opens the platform's listing-creation page —
 * Android App Links route this to the native app when installed, web browser otherwise.
 * [listingTips] are short platform-specific tips shown in the List tab.
 */
enum class Platform(
    val key: String,
    val displayName: String,
    val queryHint: String,
    val sellUrl: String,
    val listingTips: String,
    val titleCharLimit: Int,
    /**
     * False for a marketplace Deep research searches for prices but the List tab doesn't offer to
     * list on (see [SEARCH_ONLY_MARKETPLACES]).
     */
    val crossList: Boolean = true,
) {
    EBAY(
        "ebay",
        "eBay",
        "ebay sold listing",
        "https://www.ebay.com/sl/sell",
        "Title capped at 80 characters · Fill Item Specifics for better search placement · 12 photos max — use all slots · Accept offers to move inventory faster",
        80,
    ),
    MERCARI(
        "mercari",
        "Mercari",
        "mercari",
        "https://www.mercari.com/sell/",
        "Casual, friendly tone converts better · Keep photos bright and square · Bundle discount attracts buyers · Free shipping increases views",
        40,
    ),
    OFFERUP(
        "offerup",
        "OfferUp",
        "offerup",
        "https://offerup.com/sell/",
        "Short punchy title works best · Local pickup preferred — note your city · Price to sell: buyers expect to negotiate down 10–20%",
        50,
    ),
    FB_MARKETPLACE(
        "fbmarket",
        "FB Marketplace",
        "facebook marketplace",
        "https://www.facebook.com/marketplace/create/item/",
        "Fill every field for search ranking · Condition: New, Used – Like New, Used – Good, or Used – Fair · " +
            "5–10 clear photos, multiple angles · Reply within 30 min — conversational tone wins",
        100,
    ),
    CRAIGSLIST(
        "craigslist",
        "Craigslist",
        "craigslist",
        "https://post.craigslist.org/",
        "Include dimensions for furniture · Cash or Venmo only · Repost every 48 hours to stay at the top of search results",
        200,
    ),

    // Price research only (not offered in the List tab): added Dec 25 after a look at other resale
    // sites. Cloud readers price them from search results; the in-app browser opens their pages.
    POSHMARK("poshmark", "Poshmark", "poshmark", "https://poshmark.com/create-listing", "", 80, crossList = false),
    ETSY("etsy", "Etsy", "etsy", "https://www.etsy.com/sell", "", 140, crossList = false),
    SWAPPA("swappa", "Swappa", "swappa", "https://swappa.com/sell", "", 80, crossList = false),
    ;

    companion object {
        /** Resolves a persisted [key] back to a [Platform], or null if unknown. */
        fun fromKey(key: String): Platform? = entries.firstOrNull { it.key == key }
    }
}

/** Builds a platform-specific listing text block ready to paste into the sell form. */
fun Platform.formatListingText(item: Item): String {
    val fullTitle =
        listOf(item.brand, item.model)
            .filter { it.isNotBlank() }
            .joinToString(" ")
            .ifBlank { item.category }
    val price = item.marketResearch.suggestedPrices[key] ?: item.estimatedValue
    val condLabel =
        item.condition.name
            .lowercase()
            .replaceFirstChar { it.uppercase() }
    return when (this) {
        Platform.EBAY -> {
            buildString {
                appendLine(fullTitle.take(80))
                appendLine()
                appendLine("Item Specifics:")
                if (item.brand.isNotBlank()) appendLine("Brand: ${item.brand}")
                if (item.model.isNotBlank()) appendLine("Model: ${item.model}")
                appendLine("Condition: $condLabel")
                if (item.size.isNotBlank()) appendLine("Size: ${item.size}")
                if (item.color.isNotBlank()) appendLine("Color: ${item.color}")
                if (item.description.isNotBlank()) {
                    appendLine()
                    appendLine(item.description)
                }
                if (item.tags.isNotEmpty()) appendLine(item.tags.joinToString(", "))
                append("Price: \$${" %.2f".format(price).trim()}")
            }
        }

        Platform.MERCARI -> {
            buildString {
                appendLine(fullTitle)
                if (item.description.isNotBlank()) appendLine(item.description)
                if (item.size.isNotBlank()) appendLine("Size: ${item.size}")
                if (item.color.isNotBlank()) appendLine("Color: ${item.color}")
                if (item.tags.isNotEmpty()) appendLine(item.tags.joinToString(" ") { "#$it" })
                append("\$${" %.2f".format(price).trim()}")
            }
        }

        Platform.FB_MARKETPLACE -> {
            buildString {
                appendLine("\$${" %.2f".format(price).trim()} — $fullTitle")
                appendLine("Condition: ${item.condition.toFacebookCondition()}")
                if (item.description.isNotBlank()) appendLine(item.description)
                if (item.size.isNotBlank()) appendLine("Size: ${item.size}")
                if (item.color.isNotBlank()) appendLine("Color: ${item.color}")
                if (item.tags.isNotEmpty()) appendLine("Tags: ${item.tags.take(3).joinToString(", ")}")
                append("Comment or message to claim!")
            }
        }

        Platform.OFFERUP -> {
            buildString {
                appendLine(fullTitle.take(50))
                appendLine()
                appendLine("• Condition: $condLabel")
                if (item.size.isNotBlank()) appendLine("• Size: ${item.size}")
                if (item.color.isNotBlank()) appendLine("• Color: ${item.color}")
                if (item.description.isNotBlank()) {
                    appendLine()
                    appendLine(item.description)
                }
                if (item.tags.isNotEmpty()) appendLine(item.tags.joinToString(" ") { "#$it" })
                append("Asking \$${" %.2f".format(price).trim()} — local pickup preferred")
            }
        }

        Platform.CRAIGSLIST -> {
            buildString {
                appendLine(fullTitle)
                appendLine()
                if (item.description.isNotBlank()) appendLine(item.description)
                appendLine("Condition: $condLabel")
                if (item.size.isNotBlank()) appendLine("Size / Dimensions: ${item.size}")
                if (item.color.isNotBlank()) appendLine("Color: ${item.color}")
                if (item.tags.isNotEmpty()) appendLine("Keywords: ${item.tags.joinToString(", ")}")
                appendLine()
                appendLine("Asking \$${" %.2f".format(price).trim()} — cash or Venmo.")
                append("Email for info / to arrange pickup.")
            }
        }

        // Search-only marketplaces aren't offered in the List tab; a plain block if ever asked.
        Platform.POSHMARK, Platform.ETSY, Platform.SWAPPA -> {
            buildString {
                appendLine(fullTitle.take(titleCharLimit))
                if (item.description.isNotBlank()) appendLine(item.description)
                append("\$${" %.2f".format(price).trim()}")
            }
        }
    }
}

/**
 * Maps to Facebook's own fixed condition dropdown (New / Used – Like New / Used – Good /
 * Used – Fair) — the app's generic condition label doesn't match what buyers see in FB's
 * listing form. There is no FB tier below Fair, so [Condition.POOR] falls back to it.
 */
private fun Condition.toFacebookCondition(): String =
    when (this) {
        Condition.EXCELLENT -> "Used – Like New"
        Condition.GOOD -> "Used – Good"
        Condition.FAIR -> "Used – Fair"
        Condition.POOR -> "Used – Fair"
    }

/**
 * Marketplaces Shelf Snap searches but doesn't list on (Poshmark, Etsy, Swappa). Their terms bar
 * automated reading, so cloud readers never open their pages. The in-app browser does, on Rich's
 * rule that any page a phone browser shows should work there (Dec 26).
 */
val SEARCH_ONLY_MARKETPLACES: Set<String> =
    Platform.entries
        .filter { !it.crossList }
        .map { it.key }
        .toSet()
