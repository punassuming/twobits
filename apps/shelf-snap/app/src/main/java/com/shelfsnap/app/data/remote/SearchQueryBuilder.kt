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
    /**
     * When the item has a model number: the same marketplaces searched without it (brand and what
     * the item is), so close variants and listings that don't name the model come through too.
     * Empty when there's no model number, since [core] is already the generic search then.
     */
    val generic: List<String> = emptyList(),
    /** The search-only marketplaces (Poshmark, Etsy, Swappa), with the same words as [core]. */
    val extraSites: List<String> = emptyList(),
) {
    val all: List<String> get() = core + structuredExtra + extraSites + generic + broadening

    /** The searches that run before any broadening: the core ones and the extras. */
    val mandatory: List<String> get() = core + structuredExtra + extraSites + generic

    /**
     * This plan without [extraSites] and [generic] when running everything would cost more than
     * [maxUsd] at [usdPerSearch] (per search, across every service that runs them). Deep research
     * counts the first searches against its run's cost cap, and SearchAPI's price would otherwise
     * leave the research itself no room (Codex on #256).
     */
    fun withinSearchBudget(
        usdPerSearch: Double,
        maxUsd: Double?,
    ): SearchQueryPlan {
        if (maxUsd == null || usdPerSearch <= 0.0) return this
        return if (mandatory.size * usdPerSearch <= maxUsd) this else copy(extraSites = emptyList(), generic = emptyList())
    }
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
    /**
     * The model number when the item has one (letters and digits, one word), e.g. D54250WYK. The
     * marketplace searches then quote it alone, after the brand: a listing for a model number
     * seldom has the item's other title words too, and the brand and model as one quoted phrase
     * plus "Mini PC Computer" found nothing on 6 of 8 sites (Rich's Jan 2 Intel NUC run).
     */
    val modelNumber: String? = null,
    val brand: String = "",
    /** The product line the title names beside the model number, e.g. NUC, for the generic searches. */
    val productLine: String? = null,
) {
    /** The text every marketplace query starts with, e.g. `Intel "D54250WYK"` or `"Sony" voice remote`. */
    val descriptor: String
        get() =
            if (modelNumber != null) {
                listOfNotNull(brand.takeIf { it.isNotBlank() }, "\"$modelNumber\"").joinToString(" ")
            } else {
                listOfNotNull(identity.takeIf { it.isNotBlank() }?.let { "\"$it\"" }, keywords.joinToString(" ").ifBlank { null })
                    .joinToString(" ")
            }
}

private const val MAX_KEYWORDS_WITH_MODEL = 3
private const val MAX_KEYWORDS_WITHOUT_MODEL = 5
private const val MIN_MODEL_NUMBER_LENGTH = 3

/** The shortest model number the marketplace searches quote on its own. */
private const val MIN_BARE_MODEL_LENGTH = 5

/** Two capitals are mostly a kind of thing (PC, TV, HD), not a product line. */
private const val MIN_PRODUCT_LINE_LENGTH = 3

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
        "size",
        "sized",
    )

/**
 * Colours. A listing title often leaves the colour out, so one in the query hides matches: Rich's
 * Dec 27 run searched `TV Remote Control Black Streaming` for a Sony remote.
 */
private val COLOR_WORDS =
    setOf(
        "black",
        "white",
        "silver",
        "gray",
        "grey",
        "gold",
        "red",
        "blue",
        "green",
        "yellow",
        "pink",
        "purple",
        "orange",
        "brown",
        "beige",
        "tan",
        "navy",
        "charcoal",
        "graphite",
        "titanium",
        "ivory",
    )

/**
 * Category words too broad to say what an item is. Rich, Dec 25: "Sony electric is way too
 * generic". They never make up a search's what-it-is words.
 */
internal val BROAD_CATEGORY_WORDS =
    setOf(
        "electronics",
        "electronic",
        "electric",
        "electrical",
        "item",
        "items",
        "misc",
        "miscellaneous",
        "stuff",
        "goods",
        "household",
        "home",
        "accessory",
        "accessories",
        "tech",
        "gadget",
        "gadgets",
        "device",
        "devices",
        "other",
    )

/**
 * True when [words], less the [brand], model numbers, broad category words and noise, still say
 * what the item is: "Sony voice remote" does, "Sony electronics" doesn't.
 */
internal fun saysWhatItIs(
    words: String,
    brand: String = "",
): Boolean {
    val skip = tokens(brand).map { it.lowercase() }.toSet()
    return tokens(words).any { token ->
        val lower = token.lowercase()
        lower !in skip && lower !in BROAD_CATEGORY_WORDS && lower !in NOISE_WORDS && !isTooShort(lower) && !looksLikeModelNumber(token)
    }
}

private fun tokens(text: String): List<String> =
    TOKEN
        .findAll(text)
        .map { it.value.trimEnd('.', '-', '/') }
        .filter { it.isNotBlank() }
        .toList()

/** One Latin letter says nothing, but one Chinese or Japanese character can be a whole word (靴, shoes). */
private fun isTooShort(token: String): Boolean = token.length < 2 && token.all { it.code < LATIN_LIMIT }

private const val LATIN_LIMIT = 0x0250

/**
 * A token that looks like a model or part number: letters and digits together, e.g. WH-1000XM4,
 * and not a measurement or size like 20V, 128GB, 18-55mm or 32x30.
 */
internal fun looksLikeModelNumber(token: String): Boolean = token.length >= MIN_MODEL_NUMBER_LENGTH && token.any { it.isDigit() } && token.any { it.isLetter() } && !looksLikeSpec(token)

/**
 * A measurement, capacity or size rather than a model: 20V, 128GB, 5qt, 24.1MP, 18-55mm, 4K,
 * 1080p, 32x30, W32L30. A number ending in X stays a model: 5600X (Codex on #263). Found trying jeans, a drill, a phone and a camera: the first
 * letters-and-digits word in the text became the model ("Levi's 32x30", "DeWalt 20V").
 */
internal fun looksLikeSpec(token: String): Boolean {
    val t = token.uppercase()
    return SPEC.matches(t) || SPEC_ONE_LETTER.matches(t) || SIZE_PAIR.matches(t) || WAIST_LENGTH.matches(t)
}

private const val NUMBER = """\d+(?:[.,]\d+)?"""
private val SPEC =
    Regex(
        """(?:$NUMBER-)?$NUMBER(?:GB|TB|MB|KB|MM|CM|IN|INCH|FT|KW|WH|MAH|AH|HZ|KHZ|MHZ|GHZ|MP|OZ|LB|LBS|KG|QT|ML|GAL|PC|PCS|CT|PK|PIN|TH|ST|ND|RD|MPH|RPM|DB)""",
    )

// One-letter units only after a short number: 20V, 5G, 4K, 750W. A longer number with one letter
// is a model: 5600G, 5600X (Codex on #263). Video resolutions are the exception.
private val SPEC_ONE_LETTER = Regex("""(?:\d{1,3}-)?\d{1,3}(?:[.,]\d+)?[VWAKPGTLM]|(?:480|720|1080|1440|2160|4320)P""")

private val SIZE_PAIR = Regex("""$NUMBER\s*[X×]\s*$NUMBER(?:\s*[X×]\s*$NUMBER)?""")
private val WAIST_LENGTH = Regex("""W\d{2}L\d{2}""")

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
    for ((index, source) in textSources.withIndex()) {
        // A colour in the title can name the item ("Pokémon Gold", a gold ring); one in the
        // description or tags is the colour of this one (Codex on #263).
        val skipColors = index > 0
        for (token in tokens(source)) {
            if (keywords.size >= limit) break
            val lower = token.lowercase()
            // A number in the title often is the model or edition (Levi's 501, Lego 75192, iPhone
            // 13, Air Jordan 1); one in the description is mostly a count or a measurement.
            val number = lower.all { it.isDigit() }
            if (number && index > 0) continue
            if (lower in used || lower in NOISE_WORDS || (skipColors && lower in COLOR_WORDS) || lower in BROAD_CATEGORY_WORDS || (!number && isTooShort(lower))) continue
            used += lower
            keywords += token
        }
        if (keywords.size >= limit) break
    }
    if (identity.isBlank() && keywords.isEmpty() && item.category.isNotBlank()) {
        keywords += item.category
    }
    // Only a model the item names, long enough to pick out one product: a short code ("PS5",
    // "S23") or one found in the description ("USB3") alone says too little about the item.
    val modelNumber =
        model.takeIf {
            tokens(it).size == 1 && looksLikeModelNumber(it) && it.count(Char::isLetterOrDigit) >= MIN_BARE_MODEL_LENGTH
        }
    return SearchTerms(
        identity = identity,
        keywords = keywords,
        modelNumber = modelNumber,
        brand = brand,
        productLine = modelNumber?.let { productLineWord(item.title, it, brand) },
    )
}

/**
 * The product line [title] names nearest [modelNumber]: a word written in capitals (NUC) or with a
 * capital inside it (iPhone, ThinkPad), that isn't the brand or a model or spec. Null when the
 * title has none. It keeps the generic searches in the item's own product family: without it,
 * "Intel Mini PC" matched any mini PC with an Intel chip.
 */
internal fun productLineWord(
    title: String,
    modelNumber: String,
    brand: String = "",
): String? {
    val words = tokens(title)
    val at = words.indexOfFirst { it.equals(modelNumber, ignoreCase = true) }.takeIf { it >= 0 } ?: return null
    val brandWords = tokens(brand).map { it.lowercase() }.toSet()
    return words
        .withIndex()
        .filter { (index, word) ->
            index != at &&
                word.all { it.isLetter() } &&
                word.length >= MIN_PRODUCT_LINE_LENGTH &&
                word.lowercase() !in brandWords &&
                word.lowercase() !in NOISE_WORDS &&
                (word.all { it.isUpperCase() } || word.drop(1).any { it.isUpperCase() } && word.any { it.isLowerCase() })
        }.minByOrNull { (index, _) -> kotlin.math.abs(index - at) }
        ?.value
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
            "$descriptor site:$CRAIGSLIST_LISTINGS",
            "$descriptor site:facebook.com/marketplace/item",
        ).map { it.trim() }
    val extraSites = SEARCH_ONLY_SITES.map { "$descriptor site:$it".trim() }
    val structuredExtra = listOf("$descriptor site:ebay.com/itm for sale".trim())

    val broadening = mutableListOf<String>()
    if (item.tags.isNotEmpty()) {
        val tagHint = item.tags.take(3).joinToString(" ")
        broadening.add("$descriptor $tagHint price".trim())
    }
    broadening.add(listOf(descriptor, item.category, "resale price used").filter { it.isNotBlank() }.distinct().joinToString(" "))
    // Specific plus generic: with a model number, each marketplace other than eBay also gets the
    // brand and what-it-is words alone, for more listings to compare (Rich, Dec 25).
    val genericWords = genericDescriptor(item, terms)
    val generic =
        if (genericWords == null) {
            emptyList()
        } else {
            GENERIC_SITES.map { "$genericWords site:$it" }
        }
    return SearchQueryPlan(core = core, structuredExtra = structuredExtra, broadening = broadening.distinct(), generic = generic, extraSites = extraSites)
}

/**
 * Craigslist's listing pages: its paths have no fixed prefix, but every listing has `/d/` in it.
 * A bare `site:craigslist.org` returned 5 search pages out of 8 results (Rich's Dec 27 run).
 */
internal const val CRAIGSLIST_LISTINGS = "craigslist.org inurl:/d/"

/** `site:` scopes for the search-only marketplaces' listing pages. */
private val SEARCH_ONLY_SITES = listOf("poshmark.com/listing", "etsy.com/listing", "swappa.com/listing/view")

/** The marketplaces the generic search covers: every core one but eBay, whose use stays as it is. */
private val GENERIC_SITES =
    listOf(
        "mercari.com/us/item",
        "offerup.com/item",
        CRAIGSLIST_LISTINGS,
        "facebook.com/marketplace/item",
        "poshmark.com/listing",
        "etsy.com/listing",
        "swappa.com/listing/view",
    )

/**
 * Brand and what-it-is words without the model number, e.g. `"Sony" voice remote`, or null when
 * the item has no model number (the core search is generic already) or nothing else to search by.
 */
internal fun genericDescriptor(
    item: Item,
    terms: SearchTerms = buildSearchTerms(item),
): String? {
    val brand = item.brand.trim()
    val identityTokens = tokens(terms.identity).map { it.lowercase() }.toSet()
    val brandTokens = tokens(brand).map { it.lowercase() }.toSet()
    val modelTokens = identityTokens - brandTokens
    if (modelTokens.isEmpty()) return null
    val categoryTokens = tokens(item.category).map { it.lowercase() }.toSet()
    val line = terms.productLine
    val words =
        (listOfNotNull(line) + terms.keywords.filter { !it.equals(line, ignoreCase = true) })
            .filter { it.lowercase() !in modelTokens && it.lowercase() !in categoryTokens }
            .take(MAX_KEYWORDS_WITH_MODEL)
    if (words.isEmpty() || !saysWhatItIs(words.joinToString(" "), brand)) return null
    return listOfNotNull(brand.takeIf { it.isNotBlank() }?.let { "\"$it\"" }, words.joinToString(" ")).joinToString(" ")
}

/**
 * The words in an item's title that name the product, less brand, model numbers, numbers, noise
 * and colours: "Apple iPhone 13 Pro 128GB" gives iPhone and Pro.
 */
internal fun productWords(item: Item): Set<String> {
    val skip = tokens(item.brand).map { it.lowercase() }.toSet()
    return tokens(item.title)
        .filter { token ->
            val lower = token.lowercase()
            lower !in skip &&
                lower !in NOISE_WORDS &&
                lower !in COLOR_WORDS &&
                lower !in BROAD_CATEGORY_WORDS &&
                token.length >= MIN_PRODUCT_WORD &&
                token.any { it.isLetter() } &&
                !looksLikeSpec(token)
        }.map { it.lowercase() }
        .toSet()
}

private const val MIN_PRODUCT_WORD = 3

/**
 * eBay's own sold-listings search page for [terms], read in the in-app browser the way Hoardr
 * reads it. A search engine's "site:ebay.com/itm sold" returns live listings, mostly parts and
 * accessories that name the model as a fit (Rich's Jan 2 Intel NUC run); eBay's page lists sales.
 */
internal fun ebaySoldSearchUrl(terms: SearchTerms): String? {
    val words = terms.soldSearchWords().ifBlank { return null }
    return "https://www.ebay.com/sch/i.html?_nkw=" + java.net.URLEncoder.encode(words, Charsets.UTF_8.name()) + "&LH_Sold=1&LH_Complete=1"
}

/** The plain words of the sold search: brand and model number, or the usual quoted phrase and words unquoted. */
internal fun SearchTerms.soldSearchWords(): String =
    if (modelNumber != null) {
        listOf(brand, modelNumber).filter { it.isNotBlank() }.joinToString(" ")
    } else {
        descriptor.replace("\"", "")
    }.trim()

/**
 * The sold listings on an eBay sold-search page, from its links, at most [max]: item pages only,
 * each once, whose words name the model number when the item has one, or share a word with the
 * search otherwise. Ads and placeholders such as "Shop on eBay" share none and drop out.
 */
internal fun ebaySoldResults(
    links: List<com.twobits.webresearch.PageLink>,
    terms: SearchTerms,
    max: Int = EBAY_SOLD_RESULTS,
): List<com.shelfsnap.app.data.remote.search.WebSearchResult> {
    val model = terms.modelNumber?.let(::compactModel)
    val line = terms.productLine?.lowercase()
    val wanted =
        tokens(terms.soldSearchWords())
            .map { it.lowercase() }
            .filter { it !in NOISE_WORDS && !isTooShort(it) && it !in tokens(terms.brand).map { b -> b.lowercase() } }
            .toSet()
    return links
        .mapNotNull { link ->
            val path = ebayItemPath(link.url) ?: return@mapNotNull null
            val title = link.text.trim().ifBlank { return@mapNotNull null }
            val titleWords = tokens(title).map { it.lowercase() }
            val exact = model != null && compactModel(title).contains(model)
            // A sale of the same product line without the model in its title ("Intel NUC Core
            // i5 8GB") is kept too, for Deep research to judge and compare: on Rich's NUC rerun
            // the sold page held 21 links and the model-only rule kept none. It isn't called a
            // sale, so it never prices the item as a sold match.
            val sameLine = line != null && line in titleWords
            val fits =
                when {
                    model != null -> exact || sameLine
                    else -> wanted.isEmpty() || titleWords.any { it in wanted }
                }
            if (!fits) return@mapNotNull null
            exact to
                com.shelfsnap.app.data.remote.search.WebSearchResult(
                    title = title,
                    url = "https://www.ebay.com$path",
                    snippet = if (exact) "Sold on eBay" else SAME_LINE_SOLD_SNIPPET,
                    platformKey = "ebay",
                    sold = if (exact) true else null,
                    date = if (exact) "Completed sale" else "",
                )
        }.distinctBy { it.second.url }
        // The sales that name the model first: they're the ones that can price the item as is.
        .sortedByDescending { it.first }
        .map { it.second }
        .take(max)
}

/**
 * A few words on what the eBay sold page held, for Debug info: how it loaded, how many item links
 * it had and the first few of their titles, so a read that kept none can be checked.
 */
internal fun ebaySoldPageNote(
    diagnosis: String?,
    links: List<com.twobits.webresearch.PageLink>?,
): String {
    val items = links.orEmpty().filter { ebayItemPath(it.url) != null && it.text.isNotBlank() }
    val sample = items.take(EBAY_SOLD_NOTE_TITLES).joinToString("; ") { "\"" + it.text.trim().take(EBAY_SOLD_NOTE_TITLE_CHARS) + "\"" }
    return listOfNotNull(
        diagnosis?.takeIf { it.isNotBlank() },
        if (links == null) "no links read (blocked, a check or an error page)" else "${items.size} item links of ${links.size}",
        sample.ifBlank { null },
    ).joinToString(" · ")
}

/** The snippet of a sale on eBay's sold page that doesn't name the model: a similar item, not this one. */
internal const val SAME_LINE_SOLD_SNIPPET = "On eBay's sold listings, a similar item of the same line that doesn't name this model"

private const val EBAY_SOLD_NOTE_TITLES = 3
private const val EBAY_SOLD_NOTE_TITLE_CHARS = 60

/** An eBay item page's path ("/itm/123"), the same whatever tracking the address carries, or null. */
internal fun ebayItemPath(url: String): String? {
    val uri = runCatching { java.net.URI(url) }.getOrNull() ?: return null
    val host = uri.host?.lowercase() ?: return null
    if (!(host == "ebay.com" || host.endsWith(".ebay.com"))) return null
    val path = uri.path.orEmpty()
    return path.takeIf { it.startsWith("/itm/") }?.trimEnd('/')
}

/** A model number's letters and digits alone, lowercase, so "D54250-WYK" and "d54250wyk" compare equal. */
private fun compactModel(text: String): String = text.lowercase().filter { it.isLetterOrDigit() }

internal const val EBAY_SOLD_RESULTS = 8
