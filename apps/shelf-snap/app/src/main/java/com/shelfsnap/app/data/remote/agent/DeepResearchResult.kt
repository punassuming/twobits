package com.shelfsnap.app.data.remote.agent

import com.shelfsnap.app.data.model.Citation
import com.shelfsnap.app.data.model.ComparedEstimate
import com.shelfsnap.app.data.model.ComparedListing
import com.shelfsnap.app.data.model.ComparedValue
import com.shelfsnap.app.data.model.DeepResearchInfo
import com.shelfsnap.app.data.model.ListingTally
import com.shelfsnap.app.data.model.MarketComp
import com.shelfsnap.app.data.model.MarketResearch
import com.shelfsnap.app.data.model.PageReadOutcome
import com.shelfsnap.app.data.model.Platform
import com.shelfsnap.app.data.model.RejectedListing
import com.shelfsnap.app.data.model.RobustPriceStats
import com.shelfsnap.app.data.model.VariantPriceRange
import com.shelfsnap.app.data.remote.PriceResearchResult
import com.shelfsnap.app.data.remote.SearchEvidence
import com.shelfsnap.app.data.remote.confidenceFromComps
import com.shelfsnap.app.data.remote.search.GONE_LISTING_MARK
import com.shelfsnap.app.data.remote.search.conditionFromSnippet
import com.shelfsnap.app.data.remote.search.parseListingDate
import com.twobits.agent.AgentRunResult
import com.twobits.agent.Evidence
import com.twobits.agent.EvidenceStore
import com.twobits.agent.PriceStats
import com.twobits.agent.StepKind
import com.twobits.agent.StopReason
import com.twobits.agent.Verdict
import com.twobits.agent.dollarAmounts
import com.twobits.agent.textMentionsPrice

/**
 * Turns a finished agent run into the Market tab's research. Code, not the model, decides every
 * number here:
 *
 * - comps are the ids the model cited in `finish` that a tool really returned and that weren't
 *   marked a reject or near match;
 * - a comp's price is the price the source gave, or a price the model read from the listing's own
 *   text only when that text really shows it;
 * - the suggested price is the median of the sold comps (all comps when none sold), the range
 *   is their middle half, and each platform's price is the median of its own comps;
 * - confidence uses the same ceiling by comp count as the standard pipeline, which only lowers it.
 */
internal fun buildDeepResearchResult(
    run: AgentRunResult,
    seed: SearchEvidence,
    retrievedAt: Long = System.currentTimeMillis(),
    /** False when the item has no model saved: then close models count too (Rich, Dec 26). */
    itemHasModel: Boolean = true,
    /** The item's brand, to tell another model of it from a third-party item made to fit it. */
    itemBrand: String = "",
    /** The item's own name words, e.g. "iPhone", so "Case for iPhone 13" reads as an accessory. */
    itemWords: Set<String> = emptySet(),
    /** Every page opened in the run, before and during Deep research. */
    reads: List<PageReadOutcome> = seed.pageOutcomes,
): PriceResearchResult {
    val finish = run.finish
    val cited =
        finish
            ?.getAsJsonArray("matches")
            ?.mapNotNull { it.takeIf { e -> e.isJsonPrimitive }?.asString }
            .orEmpty()
    val matches = compsFrom(run.evidence, cited, retrievedAt)
    val entries = comparedEntries(finish)
    val comps =
        if (itemHasModel) {
            matches
        } else {
            // A close model the agent judged worth more or less than the item isn't its price as is.
            val unlike = entries.filter { it.value != ComparedValue.SAME }.mapNotNull { run.evidence.get(it.id)?.url }.toSet()
            (matches + otherModelComps(run.evidence, retrievedAt, itemBrand, itemWords).filter { it.sourceUrl !in unlike })
                .distinctBy { it.sourceUrl }
                .take(MAX_COMPS)
        }
    val unusable = unusableMatches(run.evidence, cited, comps, retrievedAt)
    // With no exact match, similar listings compared with the item set the suggested value (Rich,
    // Jan 2). It stays out of the sold-price figures, which only exact matches set. With exact
    // matches they're still kept and shown beside them, so the price can be checked against them
    // (his NUC rerun: two exact asks, and the 12 similar NUCs were dropped).
    val compared =
        comparedEstimate(
            evidence = run.evidence,
            entries = entries,
            observedAt = retrievedAt,
            itemBrand = itemBrand,
            itemWords = itemWords,
            // Gone listings: a page mark, or a read that found the page isn't a live listing.
            exclude = comps.map { it.sourceUrl }.toSet() + run.evidence.goneUrls() + reads.filter { !it.verified && !it.unreadable }.map { it.url },
        )
    val fromCompared = compared?.takeIf { comps.isEmpty() }?.estimate
    val pricing =
        RobustPriceStats.of(comps.filter { it.sold }.map { it.price }) ?: RobustPriceStats.of(comps.map { it.price })
    val modelConfidence = finish?.get("confidence")?.takeIf { it.isJsonPrimitive }?.let { runCatching { it.asInt }.getOrNull() } ?: 0
    val research =
        MarketResearch(
            comps = comps,
            suggestedPrices = perPlatformPrices(comps),
            averageSoldPrice = pricing?.median ?: 0.0,
            lowPrice = pricing?.low ?: 0.0,
            highPrice = pricing?.high ?: 0.0,
            confidencePercent = confidenceFromComps(comps, modelConfidence),
            citations = comps.filter { it.sourceUrl.isNotBlank() }.map { Citation(label = it.title, url = it.sourceUrl) }.take(MAX_CITATIONS),
            retrievedAt = retrievedAt,
            searchProviderKey = seed.providerKey,
            searchResultCount = run.evidence.all().size,
            searchError = seed.error.takeIf { run.evidence.all().isEmpty() },
            soldDataUnavailable = run.evidence.all().isNotEmpty() && !seed.soldCapable && comps.none { it.sold },
            deepResearch =
                deepResearchInfo(run, finish.stringField("summary"), comps.map { it.sourceUrl }.toSet(), retrievedAt)
                    .copy(
                        unusableMatches = unusable,
                        tally = listingTally(run.evidence, comps, unusable, reads),
                        missingDetail = finish.stringField("missing_detail").take(MAX_SUMMARY_CHARS).ifBlank { null },
                        variantRange = if (comps.isEmpty() && fromCompared == null) variantRange(run.evidence) else null,
                        compared = compared,
                    ),
        )
    return PriceResearchResult(
        research = research,
        suggestedValue = pricing?.median ?: fromCompared,
        hasWebEvidence = run.evidence.all().isNotEmpty(),
    )
}

private fun com.google.gson.JsonObject?.stringField(name: String): String =
    this
        ?.get(name)
        ?.takeIf { it.isJsonPrimitive }
        ?.asString
        .orEmpty()

/**
 * Listings the agent judged a match that didn't become comps, with why. Without this a run could
 * say "no listings match" while the agent's summary described a match (phone test, Sony remote).
 */
internal fun unusableMatches(
    evidence: EvidenceStore,
    cited: List<String>,
    comps: List<MarketComp>,
    observedAt: Long = System.currentTimeMillis(),
): List<RejectedListing> {
    // A listing its page says is gone isn't a match waiting for a price: the tray shows it as gone
    // (Rich's 1.34.14 run listed a gone Mercari remote under both).
    val used = comps.map { it.sourceUrl }.toSet() + evidence.goneUrls()
    val citedIds = cited.map { it.trim() }.toSet()
    val verdicts = evidence.verdicts()
    val candidates = (evidence.validMatches(cited) + evidence.all().filter { verdicts[it.id]?.verdict == Verdict.MATCH }).distinctBy { it.id }
    return candidates
        .filter { it.url !in used }
        .map { record ->
            val reason =
                when {
                    record.platform?.let { Platform.fromKey(it) } == null -> "Not a resale marketplace listing, so it can't set a resale price"
                    confirmedPrice(record, verdicts[record.id]?.statedPrice) == null && singleAmountInText(record) == null ->
                        "No price shown in the listing's text"
                    record.id !in citedIds -> "Judged a match but not used in the final answer"
                    else -> "Not used"
                }
            val asComp = listingComp(record, verdicts[record.id]?.statedPrice, observedAt)
            RejectedListing(title = record.title, url = record.url, platformKey = record.platform, reason = reason, price = asComp?.price, asComp = asComp)
        }
}

/**
 * Where every listing went: priced, gone, no price, a close variant, another item, unreadable,
 * or never checked. Each listing counts once, in the first of those that holds for it.
 */
internal fun listingTally(
    evidence: EvidenceStore,
    comps: List<MarketComp>,
    unusable: List<RejectedListing>,
    reads: List<PageReadOutcome>,
): ListingTally {
    val records = evidence.all()
    val verdicts = evidence.verdicts()
    val used = comps.map { it.sourceUrl }.toSet()
    val blocked = reads.filter { it.unreadable }.map { it.url }.toSet() - reads.filter { it.verified }.map { it.url }.toSet()
    val gone = evidence.goneUrls() + reads.filter { !it.verified && !it.unreadable }.map { it.url }
    // Only matches code couldn't price count as "no price"; the rest of the unused matches had one.
    val noPrice = unusable.filter { it.price == null }.map { it.url }.toSet()
    val unused = unusable.filter { it.price != null }.map { it.url }.toSet()
    var counts = ListingTally(found = records.distinctBy { it.url }.size, checked = 0, priced = 0)
    records.distinctBy { it.url }.forEach { record ->
        val verdict = verdicts[record.id]
        // A listing cited for the price was checked even when the model gave no separate verdict
        // for it (Codex on #264).
        if (verdict != null || record.url in used) counts = counts.copy(checked = counts.checked + 1)
        counts =
            when {
                record.url in used -> counts.copy(priced = counts.priced + 1)
                verdict == null -> counts
                record.url in blocked -> counts.copy(unreadable = counts.unreadable + 1)
                verdict.note.startsWith(PAGE_CHECK_NOTE) || record.url in gone -> counts.copy(gone = counts.gone + 1)
                record.url in noPrice -> counts.copy(noPrice = counts.noPrice + 1)
                record.url in unused -> counts.copy(unusedMatches = counts.unusedMatches + 1)
                verdict.verdict == Verdict.NEAR_MATCH -> counts.copy(variants = counts.variants + 1)
                verdict.verdict == Verdict.REJECT -> counts.copy(otherItems = counts.otherItems + 1)
                else -> counts
            }
    }
    return counts
}

/** What a [ListingTally] says, in plain words: e.g. "Of 132 listings found, 14 were checked…". */
internal fun ListingTally.describe(): String {
    val dropped =
        listOfNotNull(
            gone.takeIf { it > 0 }?.let { "$it gone (sold or removed)" },
            noPrice.takeIf { it > 0 }?.let { "$it with no price shown" },
            unusedMatches.takeIf { it > 0 }?.let { "$it priced match${if (it == 1) "" else "es"} not used" },
            unreadable.takeIf { it > 0 }?.let { "$it that couldn't be opened" },
            variants.takeIf { it > 0 }?.let { "$it close variant${plural(it)}" },
            otherItems.takeIf { it > 0 }?.let { "$it other item${plural(it)}" },
        )
    val head = "Of $found listing${plural(found)} found, $checked ${if (checked == 1) "was" else "were"} checked and $priced gave the price."
    val setAside = if (dropped.isEmpty()) "" else " Set aside: ${dropped.joinToString(", ")}."
    val unchecked = (found - checked).takeIf { it > 0 }?.let { " $it ${if (it == 1) "wasn't" else "weren't"} checked." }.orEmpty()
    return head + setAside + unchecked
}

private fun plural(n: Int) = if (n == 1) "" else "s"

/** How code marks a verdict it set from a page read, so the tally can count it as gone. */
internal const val PAGE_CHECK_NOTE = "Page check:"

/**
 * The spread of near-match prices code can confirm, for a run with no exact match. A phone test
 * set aside 11 close Sony remotes and showed no figure at all; this gives the seller a rough guide
 * without calling it the item's price.
 */
internal fun variantRange(evidence: EvidenceStore): VariantPriceRange? {
    val verdicts = evidence.verdicts()
    val prices =
        evidence
            .all()
            .filter { verdicts[it.id]?.verdict == Verdict.NEAR_MATCH && it.platform?.let(Platform::fromKey) != null }
            // The prompt allows near_match for a bundle too; a bundle's price isn't one item's.
            .filterNot { looksLikeBundle(it.title + "\n" + verdicts[it.id]?.note.orEmpty()) }
            .mapNotNull { confirmedPrice(it, verdicts[it.id]?.statedPrice) ?: singleAmountInText(it) }
    if (prices.size < MIN_VARIANT_PRICES) return null
    val stats = RobustPriceStats.of(prices) ?: return null
    return VariantPriceRange(low = stats.low, high = stats.high, median = stats.median, count = prices.size)
}

/**
 * The price a near match's own text shows, when exactly one amount there reads as the listing's
 * price: in the title, leading the snippet or a part of it ("$18 · Sony RMF-TX800U"), or after a
 * word like "price" or "asking". Amounts next to shipping, fees, tax or discounts never count.
 * The model often states a price only for matches.
 */
internal fun singleAmountInText(record: Evidence): Double? {
    val inTitle = dollarAmounts(record.title).filterNot { ancillaryIn(record.title, it) }
    val inSnippet =
        LISTING_PRICE
            .findAll(record.snippet)
            .mapNotNull { it.groupValues[1].replace(",", "").toDoubleOrNull() }
            .filterNot { ancillaryIn(record.snippet, it) }
            .toList()
    // Every other amount in the text that isn't a charge: a range ("$10–$50") or a second
    // price means there's no single listing price to take.
    val allInSnippet = dollarAmounts(record.snippet).filterNot { ancillaryIn(record.snippet, it) }
    if ((inTitle + allInSnippet).distinct().size > 1) return null
    return (inTitle + inSnippet)
        .distinct()
        .singleOrNull()
        ?.takeIf { it > 0.0 }
}

private fun ancillaryIn(
    text: String,
    amount: Double,
): Boolean =
    (ANCILLARY_AMOUNT.findAll(text) + ANCILLARY_AFTER.findAll(text))
        .any { match -> match.groupValues[1].replace(",", "").toDoubleOrNull() == amount }

private const val AMOUNT = """\$\s?(\d{1,3}(?:,\d{3})+(?:\.\d{1,2})?|\d+(?:\.\d{1,2})?)"""

// "$18 · …" at the start of the snippet or of one of its parts, or "price: $18", "asking $18".
private val LISTING_PRICE =
    Regex("""(?:^|[·|•]\s*|\b(?:price|priced|asking|listed (?:at|for)|sold for|buy it now)\b[:\s]*)""" + AMOUNT, RegexOption.IGNORE_CASE)

private val ANCILLARY_AMOUNT =
    Regex(
        // Charges, and reference prices that aren't the asking price ("MSRP $80", "was $35").
        """\b(?:shipping|ship|delivery|postage|fee|fees|tax|off|save|coupon|msrp|rrp|retail|retails|original|originally|orig|""" +
            """was|list price|reg|regular|compare at|value|new for|paid)\b[^$]{0,12}""" + AMOUNT,
        RegexOption.IGNORE_CASE,
    )

// "$5 shipping", "$4 in fees", "$2 off": the charge named after the amount ("$15 + shipping" is a price).
private val ANCILLARY_AFTER =
    Regex(AMOUNT + """\s*(?:for\s+|in\s+)?(?:shipping|ship|delivery|postage|fee|fees|tax|off)\b""", RegexOption.IGNORE_CASE)

/** Pages the in-app browser read as gone (sold or removed). */
private fun EvidenceStore.goneUrls(): Set<String> = all().filter { it.snippet.contains(GONE_LISTING_MARK) }.map { it.url }.toSet()

/**
 * True when a listing title says it's made to fit [brand]'s products, or copies them, rather than
 * being made by [brand]. Tried on remotes, drill batteries, mixer bowls, phone cases, building
 * sets and handbags:
 * - "replica", "knockoff", "dupe", "aftermarket", "third-party" or "non-OEM" anywhere;
 * - the brand next to "compatible", "inspired", "style" or "type" ("DeWalt compatible battery",
 *   "Coach inspired bag"), or after "compatible with", "fits", "for use with", "replacement for"
 *   or "for" ("Battery for DeWalt", "Replacement bowl fits KitchenAid");
 * - with the brand not named, "universal", "compatible" or "replacement", or "for" before one of
 *   the item's own words, [productWords] ("Case for iPhone 13 Pro").
 * A title that names the brand before any "for" or "fits" is otherwise the brand's own:
 * "Logitech Harmony 650 Universal Remote", "Genuine Sony RMF-TX810U for Sony TV" (Codex on #263).
 */
internal fun looksThirdParty(
    title: String,
    brand: String = "",
    productWords: Set<String> = emptySet(),
): Boolean {
    if (ALWAYS_THIRD_PARTY.containsMatchIn(title)) return true
    val name = brand.trim()
    val connector = FIT_CONNECTOR.find(title)?.range?.first ?: Int.MAX_VALUE
    if (name.isNotEmpty()) {
        val quoted = Regex.escape(name)
        if (Regex("""(?i)\b$quoted[\s-]+(?:compatible|inspired|style|type)\b""").containsMatchIn(title)) return true
        val brandAt = Regex("""(?i)\b$quoted\b""").find(title)?.range?.first
        // The brand named before any "for" or "fits" is the maker: "Genuine Sony remote for Sony
        // TVs" (Codex on #263). Named only after it, the brand is what the item fits.
        if (brandAt != null) return brandAt > connector
    }
    if (name.isEmpty() && productWords.isEmpty()) return false
    if (MADE_TO_FIT.containsMatchIn(title)) return true
    return productWords.any { word -> Regex("""(?i)\bfor\s+${Regex.escape(word)}\b""").containsMatchIn(title) }
}

/**
 * True when a listing title is for an accessory or part (case, charger, strap, cushion, box only)
 * that isn't one of the item's own [itemWords]: a phone case isn't another model of a phone.
 * The accessory has to be what the title is about, its first or last words ("Screen protector
 * iPhone 13", "iPhone 13 Pro leather case"), not a detail in the middle ("iPhone 13 Battery
 * Health 92%", Codex on #263), and not named as included or missing.
 */
internal fun looksLikeAccessory(
    title: String,
    itemWords: Set<String> = emptySet(),
): Boolean {
    val trimmed = title.trim().trimEnd { !it.isLetterOrDigit() }
    return ACCESSORY
        .findAll(trimmed)
        .filter { match -> match.range.first == trimmed.indexOfFirst { it.isLetterOrDigit() } || match.range.last == trimmed.lastIndex }
        // "Remote with batteries" is a remote: an accessory that comes with the item doesn't count.
        .filterNot { match ->
            COMES_WITH.containsMatchIn(trimmed.substring(0, match.range.first)) ||
                INCLUDED_AFTER.containsMatchIn(trimmed.substring(match.range.last + 1))
        }.map { it.value.lowercase() }
        .any { phrase ->
            val own = itemWords.map(::singular).toSet()
            phrase.split(' ').none { singular(it) in own }
        }
}

private val ACCESSORY =
    Regex(
        """(?i)\b(cases?|covers?|skins?|sleeves?|screen protectors?|chargers?|charging cables?|cables?|cords?|adapters?|straps?|""" +
            """mounts?|holders?|docks?|batter(?:y|ies)|cushions?|slipcovers?|lens caps?|manuals?|box only|empty box|stickers?|decals?|""" +
            """replacement parts?)\b""",
    )

/** A word's singular, so "batteries" and "battery" compare equal (Codex on #263). */
internal fun singular(word: String): String {
    val w = word.lowercase()
    return when {
        w.endsWith("ies") && w.length > 4 -> w.dropLast(3) + "y"
        w.endsWith("ches") || w.endsWith("shes") || w.endsWith("sses") || w.endsWith("xes") -> w.dropLast(2)
        w.endsWith("s") && !w.endsWith("ss") && w.length > 3 -> w.dropLast(1)
        else -> w
    }
}

// "with batteries", "no battery", "without charger": the accessory is named as present or missing,
// not sold (Codex on #263).
private val COMES_WITH =
    Regex("""(?i)(?:\bwith|\bw/o?|\bincludes?|\bincluding|\bincl\.?|\band|\bno|\bwithout|\bminus|\bmissing|\+|&|,)\s*(?:\S+\s+){0,2}$""")

// "Remote, batteries included" (Codex on #263).
private val INCLUDED_AFTER =
    Regex("""(?i)^\s*(?:are\s+|is\s+)?(?:not\s+)?(?:included|incl\.?|inc\.?|sold\s+separately|missing)(?:\b|$)""")

/**
 * A listing sold broken or for parts, whose price says little about a working one. "As-is" and
 * "broken" alone are left out: "tested working, sold as-is" is a sale term (Codex on #263).
 */
private val FOR_PARTS_ONLY = Regex("""(?i)\b(for parts|parts only|for repair|not working|doesn'?t work|does not work)\b""")

private val ALWAYS_THIRD_PARTY = Regex("""(?i)\b(replica|knock[- ]?off|dupe|aftermarket|third[- ]party|non[- ]oem)\b""")

// "for" that says what an item fits, not "for sale" or "for parts".
private val FIT_CONNECTOR =
    Regex("""(?i)\b(?:compatible\s+with|fits|for\s+use\s+with|replacement\s+for|for(?!\s+(?:sale|parts|repair|men|women|kids|boys|girls)\b))\b""")
private val MADE_TO_FIT = Regex("""(?i)\b(universal|compatible|replacement)\b""")

/** True when a title or verdict reason says several items are sold together. */
internal fun looksLikeBundle(text: String): Boolean = BUNDLE_WORDS.containsMatchIn(text)

private val BUNDLE_WORDS =
    Regex(
        // Quantity words only. "x2" and "2x" are lowercase and joined, so model and spec text
        // like "iPhone X 64 GB" or "1080x720" isn't read as a quantity; "pair" is left out
        // because remotes and headphones "pair" with things.
        """(?i:\b(lot|lots|bundle|bundled|set of|bulk|pack of|\d+\s*(pack|pk|pcs|pieces|count|ct|units)|(two|three|four|five|six)[- ]pack)\b)|\bx[2-9]\b|\b[2-9]x\b""",
    )

/** The cited, accepted records as comps, each with a price code could confirm. */
internal fun compsFrom(
    evidence: EvidenceStore,
    cited: List<String>,
    observedAt: Long = System.currentTimeMillis(),
): List<MarketComp> =
    evidence
        .validMatches(cited)
        .mapNotNull { record -> listingComp(record, evidence.verdict(record.id)?.statedPrice, observedAt) }
        .distinctBy { it.sourceUrl }
        .take(MAX_COMPS)

/**
 * A marketplace record as a comp, when code can confirm its price: the source's price, the
 * model's stated price when the text shows it, or one amount in its own text that reads as the
 * listing price (never a shipping or fee amount). Unknown sold status counts as an active listing:
 * only a source that says "sold" makes a sale.
 */
internal fun listingComp(
    record: Evidence,
    statedPrice: Double?,
    observedAt: Long,
    otherModel: Boolean = false,
): MarketComp? {
    val platform = record.platform?.takeIf { Platform.fromKey(it) != null } ?: return null
    val price = confirmedPrice(record, statedPrice) ?: singleAmountInText(record) ?: return null
    val sold = record.sold ?: false
    return MarketComp(
        platformKey = platform,
        title = record.title,
        price = price,
        sold = sold,
        date = record.date.ifBlank { if (sold) "Completed sale" else "Active listing" },
        sourceUrl = record.url,
        condition = record.condition.ifBlank { null } ?: conditionFromSnippet(record.snippet),
        soldAtEpoch = if (sold) parseListingDate(record.date) else null,
        observedAtEpoch = observedAt,
        otherModel = otherModel.takeIf { it },
    )
}

/**
 * Close models as comps, for an item with no model saved. Rich's Dec 26 run set aside 25 Sony
 * remotes as "close but not the same" and gave no price, though the item names no model to match:
 * with no model, every single-unit listing of the same kind counts, and he drops the odd one from
 * the tray. Bundles, rejects and listings code can't price still stay out.
 */
internal fun otherModelComps(
    evidence: EvidenceStore,
    observedAt: Long = System.currentTimeMillis(),
    itemBrand: String = "",
    itemWords: Set<String> = emptySet(),
): List<MarketComp> {
    val verdicts = evidence.verdicts()
    return evidence
        .all()
        .filter { verdicts[it.id]?.verdict == Verdict.NEAR_MATCH }
        .filterNot { looksLikeBundle(it.title + "\n" + verdicts[it.id]?.note.orEmpty()) }
        // A universal or "compatible with" item isn't another model of the brand at all: on Dec 27
        // a universal remote "for Sony TV" was counted in a Sony remote's price (Rich's 1.34.14 run).
        .filterNot { looksThirdParty(it.title, itemBrand, itemWords) }
        // Another model of the same thing, not an accessory for it or one sold broken.
        .filterNot { looksLikeAccessory(it.title, itemWords) || FOR_PARTS_ONLY.containsMatchIn(it.title) }
        .mapNotNull { record -> listingComp(record, verdicts[record.id]?.statedPrice, observedAt, otherModel = true) }
        .distinctBy { it.sourceUrl }
}

/** The source's own price, or the model's stated price when the record's text really shows it. */
internal fun confirmedPrice(
    record: Evidence,
    statedPrice: Double?,
): Double? {
    record.price?.takeIf { it.isFinite() && it > 0.0 }?.let { return it }
    val stated = statedPrice ?: return null
    return stated.takeIf { textMentionsPrice(record.title + "\n" + record.snippet, it) }
}

internal fun perPlatformPrices(comps: List<MarketComp>): Map<String, Double> =
    comps
        .groupBy { it.platformKey }
        .mapNotNull { (platform, list) ->
            val stats = PriceStats.of(list.filter { it.sold }.map { it.price }) ?: PriceStats.of(list.map { it.price })
            stats?.let { platform to it.median }
        }.toMap()

private fun deepResearchInfo(
    run: AgentRunResult,
    summary: String,
    used: Set<String>,
    observedAt: Long,
): DeepResearchInfo {
    val verdicts = run.evidence.verdicts()
    val rejected =
        run.evidence.all().mapNotNull { record ->
            val verdict = verdicts[record.id] ?: return@mapNotNull null
            if (verdict.verdict == Verdict.MATCH || record.url in used) return@mapNotNull null
            val asComp = listingComp(record, verdict.statedPrice, observedAt)
            RejectedListing(
                title = record.title,
                url = record.url,
                platformKey = record.platform,
                reason = verdict.note,
                nearMatch = verdict.verdict == Verdict.NEAR_MATCH,
                price = asComp?.price,
                asComp = asComp,
            )
        }
    return DeepResearchInfo(
        steps = run.trace.filter { it.kind != StepKind.MODEL }.map { it.label },
        rejected = rejected,
        summary = summary.take(MAX_SUMMARY_CHARS),
        costUsd = run.costUsd,
        modelTurns = run.modelTurns,
        toolCalls = run.toolCalls,
        pageReads = run.pageReads,
        stoppedAtLimit = run.stopReason == StopReason.FINISHED_AT_LIMIT,
    )
}

private const val MAX_COMPS = 15
private const val MAX_COMPARED = 20
private const val MAX_DIFFERENCE_CHARS = 120
private const val MIN_VARIANT_PRICES = 2
private const val MAX_CITATIONS = 8
private const val MAX_SUMMARY_CHARS = 400

/** One listing the agent compared with the item in `finish`: its id, worth more, same or less, and why. */
internal data class ComparedEntry(
    val id: String,
    val value: ComparedValue,
    val difference: String,
)

/** The `compared` entries of the agent's finish, each with an id and a value it knows. */
internal fun comparedEntries(finish: com.google.gson.JsonObject?): List<ComparedEntry> =
    finish
        ?.get("compared")
        ?.takeIf { it.isJsonArray }
        ?.asJsonArray
        ?.mapNotNull { element ->
            val obj = element.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
            val id = obj.stringField("id").trim().ifBlank { return@mapNotNull null }
            val value = ComparedValue.fromKey(obj.stringField("value")) ?: return@mapNotNull null
            ComparedEntry(id, value, obj.stringField("difference").trim().take(MAX_DIFFERENCE_CHARS))
        }.orEmpty()

/**
 * The listings the agent compared with the item, each with a price code can confirm, and the
 * estimate they give. A listing the agent rejected, a lot or bundle, a part, an accessory, a
 * third-party item and one sold broken never counts, and neither does one in [exclude] (a comp or
 * a gone listing). The estimate is the middle of the ones worth about the same when there are two
 * or more; otherwise halfway between the middle of the ones worth less and the middle of the ones
 * worth more, when both are there, the lower is below the higher and three listings are priced.
 */
internal fun comparedEstimate(
    evidence: EvidenceStore,
    entries: List<ComparedEntry>,
    observedAt: Long = System.currentTimeMillis(),
    itemBrand: String = "",
    itemWords: Set<String> = emptySet(),
    exclude: Set<String> = emptySet(),
): ComparedEstimate? {
    val verdicts = evidence.verdicts()
    val listings =
        entries
            .mapNotNull { entry ->
                val record = evidence.get(entry.id) ?: return@mapNotNull null
                val verdict = verdicts[record.id]
                if (verdict?.verdict == Verdict.REJECT || record.url in exclude) return@mapNotNull null
                val text = record.title + "\n" + verdict?.note.orEmpty()
                if (looksLikeBundle(text) || looksThirdParty(record.title, itemBrand, itemWords)) return@mapNotNull null
                if (looksLikeAccessory(record.title, itemWords) || FOR_PARTS_ONLY.containsMatchIn(record.title)) return@mapNotNull null
                val comp = listingComp(record, verdict?.statedPrice, observedAt) ?: return@mapNotNull null
                ComparedListing(
                    title = record.title,
                    url = record.url,
                    platformKey = comp.platformKey,
                    price = comp.price,
                    sold = comp.sold,
                    value = entry.value,
                    difference = entry.difference,
                )
            }.distinctBy { it.url }
            .take(MAX_COMPARED)
    if (listings.isEmpty()) return null
    val estimate = estimateFrom(listings)
    return ComparedEstimate(listings = listings, estimate = estimate?.first, low = estimate?.second, high = estimate?.third)
}

/** The estimate, low and high from compared listings, as [comparedEstimate] describes, or null. */
internal fun estimateFrom(listings: List<ComparedListing>): Triple<Double, Double, Double>? {
    // Sold prices within a group when it has enough of them, as the comps do.
    fun prices(value: ComparedValue): List<Double> {
        val group = listings.filter { it.value == value }
        val sold = group.filter { it.sold }
        return (if (sold.size >= MIN_SAME_PRICES) sold else group).map { it.price }
    }
    val samePrices = prices(ComparedValue.SAME)
    if (samePrices.size >= MIN_SAME_PRICES) {
        val same = RobustPriceStats.of(samePrices) ?: return null
        return Triple(same.median, same.low, same.high)
    }
    // Without two worth the same, it takes one on each side and three in all: one listing alone,
    // or a plain average of two, is too thin to put in the value field.
    if (listings.size < MIN_BRACKET_PRICES) return null
    val less = RobustPriceStats.of(prices(ComparedValue.LESS))?.median ?: return null
    val more = RobustPriceStats.of(prices(ComparedValue.MORE))?.median ?: return null
    if (less >= more) return null
    return Triple((less + more) / 2.0, less, more)
}

private const val MIN_SAME_PRICES = 2
private const val MIN_BRACKET_PRICES = 3
