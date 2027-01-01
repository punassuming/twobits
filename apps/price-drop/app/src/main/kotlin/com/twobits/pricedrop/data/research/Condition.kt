package com.twobits.pricedrop.data.research

import com.twobits.pricedrop.data.model.CONDITION_NEW
import com.twobits.pricedrop.data.model.CONDITION_OPEN_BOX
import com.twobits.pricedrop.data.model.CONDITION_REFURBISHED
import com.twobits.pricedrop.data.model.CONDITION_USED
import com.twobits.webresearch.ListingPageData

private val REFURBISHED_WORDS = Regex("\\b(refurbished|refurb|renewed|remanufactured|reconditioned)\\b", RegexOption.IGNORE_CASE)
private val OPEN_BOX_WORDS = Regex("\\bopen[- ]box\\b", RegexOption.IGNORE_CASE)
private val USED_WORDS = Regex("\\b(used|pre-?owned|second[- ]hand)\\b", RegexOption.IGNORE_CASE)

/**
 * What the page at [url] sells: new, used, refurbished or open box (Dec 30 plan, section 4).
 *
 * The page's own listing data decides first, then words in its title, then the site: a listing
 * on a used marketplace counts as used unless the page says it's new.
 */
internal fun conditionOf(
    url: String,
    data: ListingPageData?,
    title: String = data?.title.orEmpty(),
): String {
    when (data?.condition?.lowercase()) {
        "new" -> return CONDITION_NEW
        "used", "damaged" -> return CONDITION_USED
        "refurbished" -> return CONDITION_REFURBISHED
    }
    return when {
        REFURBISHED_WORDS.containsMatchIn(title) -> CONDITION_REFURBISHED
        OPEN_BOX_WORDS.containsMatchIn(title) -> CONDITION_OPEN_BOX
        USED_WORDS.containsMatchIn(title) -> CONDITION_USED
        storeProductPage(url)?.used == true -> CONDITION_USED
        else -> CONDITION_NEW
    }
}

/** [condition] as the app stores it, new when blank or unknown. */
internal fun normalCondition(condition: String?): String =
    when (condition?.trim()?.lowercase()) {
        CONDITION_USED, "damaged" -> CONDITION_USED
        CONDITION_REFURBISHED -> CONDITION_REFURBISHED
        CONDITION_OPEN_BOX -> CONDITION_OPEN_BOX
        else -> CONDITION_NEW
    }

/** A row's words for a condition: "Used", "Refurbished", "Open box"; blank for new. */
internal fun conditionLabel(condition: String?): String =
    when (normalCondition(condition)) {
        CONDITION_USED -> "Used"
        CONDITION_REFURBISHED -> "Refurbished"
        CONDITION_OPEN_BOX -> "Open box"
        else -> ""
    }

/**
 * The merchant name research records the lowest used asking price under, so used prices show as
 * one line of their own on the chart next to the stores (Dec 30 plan, section 4).
 */
internal const val USED_LINE_MERCHANT = "Used, lowest"
