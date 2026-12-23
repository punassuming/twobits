package com.shelfsnap.app.data.remote

import com.shelfsnap.app.data.model.Item

/**
 * The search queries one research run sends, split by role. See [buildSearchQueryPlan].
 *
 * [core] has one query per marketplace and always runs: it's the only evidence for that site.
 * [structuredExtra] is eBay's for-sale side, only for providers with
 * [com.shelfsnap.app.data.remote.search.SearchProvider.suppliesStructuredListings]. [broadening]
 * only fills gaps and can be skipped once a provider has enough evidence.
 */
internal data class SearchQueryPlan(
    val core: List<String>,
    val structuredExtra: List<String>,
    val broadening: List<String>,
) {
    val all: List<String> get() = core + structuredExtra + broadening
}

/**
 * What to search for, worked out from the whole item and not just one field.
 *
 * [identity] is the quoted part (brand and model, or a model number found in the title or
 * description); [keywords] are a few plain words that say what the item is.
 */
internal data class SearchTerms(
    val identity: String,
    val keywords: List<String>,
) {
    /** The text every marketplace query starts with, e.g. `"Sony WH-1000XM4" wireless headphones`. */
    val descriptor: String
        get() =
            listOfNotNull(identity.takeIf { it.isNotBlank() }?.let { "\"$it\"" }, keywords.joinToString(" ").ifBlank { null })
                .joinToString(" ")
}

private const val MAX_KEYWORDS_WITH_MODEL = 3
private const val MAX_KEYWORDS_WITHOUT_MODEL = 5
private const val MIN_MODEL_NUMBER_LENGTH = 3

/**
 * Any letter or digit in any script, with accents kept: an ASCII-only pattern split "Pokémon"
 * into "Pok" and "mon" and dropped Japanese titles entirely.
 */
private val TOKEN = Regex("""[\p{L}\p{N}][\p{L}\p{M}\p{N}+]*(?:[-./][\p{L}\p{M}\p{N}+]+)*""")

/**
 * Words that say nothing about which product it is: grammar words, condition and seller talk.
 * The phone test that prompted this used `"Sony" good condition Electronics`, which no listing
 * title contains, so condition words stay out of the query entirely.
 */
private val NOISE_WORDS =
    setOf(
        "a",
        "an",
        "the",
        "and",
        "or",
        "with",
        "without",
        "for",
        "of",
        "in",
        "on",
        "to",
        "from",
        "by",
        "at",
        "as",
        "this",
        "that",
        "these",
        "those",
        "it",
        "its",
        "is",
        "are",
        "was",
        "were",
        "be",
        "been",
        "has",
        "have",
        "had",
        "very",
        "some",
        "any",
        "all",
        "one",
        "no",
        "not",
        "only",
        "but",
        "also",
        "plus",
        "into",
        "item",
        "items",
        "comes",
        "includes",
        "including",
        "included",
        "features",
        "featuring",
        "offers",
        "condition",
        "good",
        "great",
        "excellent",
        "fair",
        "poor",
        "used",
        "like",
        "new",
        "brand",
        "mint",
        "works",
        "working",
        "work",
        "tested",
        "functional",
        "fully",
        "perfect",
        "perfectly",
        "nice",
        "clean",
        "minor",
        "light",
        "signs",
        "sign",
        "wear",
        "worn",
        "scratch",
        "scratches",
        "scuffs",
        "scuff",
        "wear-and-tear",
        "original",
        "photos",
        "pictures",
        "shown",
        "see",
        "please",
        "pre-owned",
        "preowned",
        "gently",
        "lightly",
        "well",
        "excellent-condition",
        "appears",
        "looks",
        "shows",
        "visible",
        "overall",
        "vintage-style",
        "genuine",
        "authentic",
        "quality",
        "high",
        "great-condition",
        "unit",
        "product",
    )

private fun tokens(text: String): List<String> =
    TOKEN
        .findAll(text)
        .map { it.value.trimEnd('.', '-', '/') }
        .filter { it.isNotBlank() }
        .toList()

/** One Latin letter says nothing, but one Chinese or Japanese character can be a whole word (靴, shoes). */
private fun isTooShort(token: String): Boolean = token.length < 2 && token.all { it.code < LATIN_LIMIT }

private const val LATIN_LIMIT = 0x0250

/** A token that looks like a model or part number: letters and digits together, e.g. WH-1000XM4. */
private fun looksLikeModelNumber(token: String): Boolean = token.length >= MIN_MODEL_NUMBER_LENGTH && token.any { it.isDigit() } && token.any { it.isLetter() }

/**
 * Works out what to search for from brand, model, title, description and tags.
 *
 * Brand and model stay the quoted core when both are known. When the model is blank (the
 * phone test had brand "Sony" and nothing else in the query) a model number found in the title
 * or description fills it, and the title and description add a few words that say what the item
 * is, so the search isn't just the brand name.
 */
internal fun buildSearchTerms(item: Item): SearchTerms {
    val brand = item.brand.trim()
    val model = item.model.trim()
    val textSources = listOf(item.title, item.description, item.tags.joinToString(" "))
    val foundModelNumber =
        if (model.isBlank()) {
            textSources.asSequence().flatMap { tokens(it).asSequence() }.firstOrNull(::looksLikeModelNumber)
        } else {
            null
        }
    val identityParts = listOf(brand, model.ifBlank { foundModelNumber.orEmpty() }).filter { it.isNotBlank() }
    val identity = identityParts.joinToString(" ")
    val hasModel = model.isNotBlank() || foundModelNumber != null

    val used = identityParts.flatMap { tokens(it) }.map { it.lowercase() }.toMutableSet()
    val limit = if (hasModel) MAX_KEYWORDS_WITH_MODEL else MAX_KEYWORDS_WITHOUT_MODEL
    val keywords = mutableListOf<String>()
    for (source in textSources) {
        for (token in tokens(source)) {
            if (keywords.size >= limit) break
            val lower = token.lowercase()
            if (lower in used || lower in NOISE_WORDS || isTooShort(lower) || lower.all { it.isDigit() }) continue
            used += lower
            keywords += token
        }
        if (keywords.size >= limit) break
    }
    if (identity.isBlank() && keywords.isEmpty() && item.category.isNotBlank()) {
        keywords += item.category
    }
    return SearchTerms(identity = identity, keywords = keywords)
}

/**
 * Builds the queries for one research run.
 *
 * Every marketplace gets one `site:` query built from [buildSearchTerms]. eBay's core query is
 * sold-biased; [SearchQueryPlan.structuredExtra] adds eBay's for-sale side for providers that
 * can tell the two apart (SearchAPI). Broadening queries run only when the core ones come back
 * thin.
 */
internal fun buildSearchQueryPlan(item: Item): SearchQueryPlan {
    val terms = buildSearchTerms(item)
    val descriptor = terms.descriptor
    // Craigslist and Facebook Marketplace are real limitations: Craigslist deletes listings once
    // they sell, and Facebook item pages sit behind a login, so search engines index few of
    // either. They're included because they're the only chance at evidence from those sites.
    val core =
        listOf(
            "$descriptor site:ebay.com/itm sold",
            "$descriptor site:mercari.com/us/item",
            "$descriptor site:offerup.com/item",
            "$descriptor site:craigslist.org",
            "$descriptor site:facebook.com/marketplace/item",
        ).map { it.trim() }
    val structuredExtra = listOf("$descriptor site:ebay.com/itm for sale".trim())

    val broadening = mutableListOf<String>()
    if (item.tags.isNotEmpty()) {
        val tagHint = item.tags.take(3).joinToString(" ")
        broadening.add("$descriptor $tagHint price".trim())
    }
    broadening.add(listOf(descriptor, item.category, "resale price used").filter { it.isNotBlank() }.distinct().joinToString(" "))
    return SearchQueryPlan(core = core, structuredExtra = structuredExtra, broadening = broadening.distinct())
}
