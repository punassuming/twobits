package com.shelfsnap.app.data.remote.agent

import com.shelfsnap.app.data.model.Citation
import com.shelfsnap.app.data.model.DeepResearchInfo
import com.shelfsnap.app.data.model.MarketComp
import com.shelfsnap.app.data.model.MarketResearch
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
): PriceResearchResult {
    val finish = run.finish
    val cited =
        finish
            ?.getAsJsonArray("matches")
            ?.mapNotNull { it.takeIf { e -> e.isJsonPrimitive }?.asString }
            .orEmpty()
    val matches = compsFrom(run.evidence, cited, retrievedAt)
    val comps =
        if (itemHasModel) {
            matches
        } else {
            (matches + otherModelComps(run.evidence, retrievedAt, itemBrand)).distinctBy { it.sourceUrl }.take(MAX_COMPS)
        }
    val pricing = RobustPriceStats.of(comps.filter { it.sold }.map { it.price }) ?: RobustPriceStats.of(comps.map { it.price })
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
                        unusableMatches = unusableMatches(run.evidence, cited, comps, retrievedAt),
                        missingDetail = finish.stringField("missing_detail").take(MAX_SUMMARY_CHARS).ifBlank { null },
                        variantRange = if (comps.isEmpty()) variantRange(run.evidence) else null,
                    ),
        )
    return PriceResearchResult(
        research = research,
        suggestedValue = pricing?.median,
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
 * True when a listing title says it's made to fit [brand]'s products rather than made by [brand]:
 * "compatible with", "replacement for" or "aftermarket" anywhere, or "for Sony" or "universal" in
 * a title that doesn't open with the brand. "Logitech Harmony 650 Universal Remote" is Logitech's own
 * (Codex on #263).
 */
internal fun looksThirdParty(
    title: String,
    brand: String = "",
): Boolean {
    if (THIRD_PARTY_WORDS.containsMatchIn(title)) return true
    val name = brand.trim()
    if (name.isEmpty()) return false
    val quoted = Regex.escape(name)
    // A title that opens with the brand is the brand's own: "Sony OEM Remote RMF-TX810U for
    // Select Sony TVs".
    if (Regex("""(?i)^\W*$quoted\b""").containsMatchIn(title)) return false
    return UNIVERSAL.containsMatchIn(title) || Regex("""(?i)\bfor\s+(?:all\s+|any\s+)?$quoted\b""").containsMatchIn(title)
}

private val THIRD_PARTY_WORDS = Regex("""(?i)\b(compatible with|replacement for|fits all|third[- ]party|aftermarket)\b""")
private val UNIVERSAL = Regex("""(?i)\buniversal\b""")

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
): List<MarketComp> {
    val verdicts = evidence.verdicts()
    return evidence
        .all()
        .filter { verdicts[it.id]?.verdict == Verdict.NEAR_MATCH }
        .filterNot { looksLikeBundle(it.title + "\n" + verdicts[it.id]?.note.orEmpty()) }
        // A universal or "compatible with" item isn't another model of the brand at all: on Dec 27
        // a universal remote "for Sony TV" was counted in a Sony remote's price (Rich's 1.34.14 run).
        .filterNot { looksThirdParty(it.title, itemBrand) }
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
private const val MIN_VARIANT_PRICES = 2
private const val MAX_CITATIONS = 8
private const val MAX_SUMMARY_CHARS = 400
