package com.shelfsnap.app.data.model

/**
 * A single comparable listing found during market research, used to justify a
 * suggested price. Always carries a [sourceUrl] so the estimate can cite its source.
 */
data class MarketComp(
    val platformKey: String,
    val title: String,
    val price: Double,
    /** True if this is a completed/sold listing (stronger price signal than active). */
    val sold: Boolean,
    /** Human-readable recency, e.g. "3 days ago" or "Active". */
    val date: String,
    val sourceUrl: String = "",
    /** The listing's own condition words, e.g. "Pre-owned"; null when the source didn't say. */
    val condition: String? = null,
    /** Shipping the buyer pays, in [currency]; 0.0 for free shipping, null when unknown. */
    val shipping: Double? = null,
    /** ISO currency of [price] and [shipping]; null when the source didn't say (treated as USD). */
    val currency: String? = null,
    /** When the sale completed, epoch millis; null for active listings or an unknown date. */
    val soldAtEpoch: Long? = null,
    /** When this research saw the listing, epoch millis; null for research saved before this existed. */
    val observedAtEpoch: Long? = null,
    /** True for a page you added from the research tray with "Use this page"; null otherwise. */
    val addedByYou: Boolean? = null,
    /**
     * True for a close model counted because the item has no model saved: with no model to match,
     * every model of the same kind counts (Rich, Dec 26), and you can drop any from the tray.
     */
    val otherModel: Boolean? = null,
)

/**
 * The result of researching an item's resale value: comparable listings, a
 * per-platform suggested price, and the citations that back the estimate.
 *
 * [suggestedPrices] is keyed by [Platform.key]. [confidencePercent] reflects how
 * much signal the comps provide (more sold comps across more platforms → higher).
 */
data class MarketResearch(
    val comps: List<MarketComp> = emptyList(),
    val suggestedPrices: Map<String, Double> = emptyMap(),
    val averageSoldPrice: Double = 0.0,
    val lowPrice: Double = 0.0,
    val highPrice: Double = 0.0,
    val confidencePercent: Int = 0,
    /** Source URLs / descriptions cited for the estimate. */
    val citations: List<Citation> = emptyList(),
    /** When the research was last refreshed (epoch millis), or 0 if never. */
    val retrievedAt: Long = 0L,
    /** SearchProvider key of the web-search backend used, or "" when search was disabled. */
    val searchProviderKey: String = "",
    /** Number of web results that fed the estimate; 0 with no error = search found nothing. */
    val searchResultCount: Int = 0,
    /** Non-null when the web search itself failed (auth, network, HTTP error). */
    val searchError: String? = null,
    /**
     * True when web search ran but returned no proven completed sale, so every price found is
     * an asking price. eBay put sold listings behind sign-in in mid-2026 and the search
     * providers lost sold data with it. Drives the Market tab's explanation and its
     * asking-price labels. Defaults false so research saved before this existed doesn't show
     * the hint spuriously.
     */
    val soldDataUnavailable: Boolean = false,
    /** Transparency detail (queries, timings, pages read); null for older saved research. */
    val debug: MarketResearchDebug? = null,
    /** How the Deep research agent reached this result; null for the standard pipeline. */
    val deepResearch: DeepResearchInfo? = null,
)

/**
 * The record of one Deep research run, shown as "How I priced this" on the Market tab. The
 * prices themselves are computed by code from [MarketResearch.comps]; this keeps the steps, the
 * listings the agent set aside and why, and what the run cost.
 */
data class DeepResearchInfo(
    /** Plain lines in order, e.g. "Searching Mercari for 'Instant Pot Duo 6 qt'". */
    val steps: List<String> = emptyList(),
    /** Results the agent judged not to be this item, with its reason. */
    val rejected: List<RejectedListing> = emptyList(),
    /** The agent's own one- or two-sentence explanation. */
    val summary: String = "",
    val costUsd: Double = 0.0,
    val modelTurns: Int = 0,
    val toolCalls: Int = 0,
    val pageReads: Int = 0,
    /** True when a cap ended the run and the answer used the evidence gathered so far. */
    val stoppedAtLimit: Boolean = false,
    /** Set when the agent couldn't finish and today's one-step estimate is shown instead. */
    val fallbackReason: String? = null,
    /**
     * Listings the agent called a match that code couldn't price from: no price it could confirm,
     * or not a resale marketplace listing. Null in research saved before this existed.
     */
    val unusableMatches: List<RejectedListing>? = null,
    /** What would pin down the exact item, in the agent's words, e.g. the model number on the back. */
    val missingDetail: String? = null,
    /**
     * When nothing matched exactly: the price spread of close variants with a confirmed price,
     * as a rough guide. Never used as the suggested price. Null when there are fewer than two.
     */
    val variantRange: VariantPriceRange? = null,
    /** How many listings were found, checked, priced and dropped and why. Null in older research. */
    val tally: ListingTally? = null,
    /**
     * When nothing matched exactly: similar listings of the same kind of item, each judged worth
     * more, about the same or less than this one from its specs, and the estimate code works out
     * from them. Null when the agent compared none, and in older research.
     */
    val compared: ComparedEstimate? = null,
)

/** How a similar listing compares with the seller's item, from its specs, age, condition and contents. */
enum class ComparedValue(
    val key: String,
) {
    MORE("more"),
    SAME("same"),
    LESS("less"),
    ;

    companion object {
        fun fromKey(key: String?): ComparedValue? = entries.firstOrNull { it.key.equals(key?.trim(), ignoreCase = true) }
    }
}

/** A similar listing the estimate compares against: its price, and how it differs from the item. */
data class ComparedListing(
    val title: String,
    val url: String,
    val platformKey: String,
    val price: Double,
    val sold: Boolean,
    val value: ComparedValue,
    /** What decides the comparison, in the agent's words, e.g. "has 8GB RAM and 256GB SSD". */
    val difference: String,
)

/**
 * An estimate for an item with no exact match, from similar listings compared with it (Rich, Jan 2:
 * "record and reference all the different ones ... based on specifications and details, adjust
 * the price accordingly"). Code sets every number from the listings' confirmed prices: the middle
 * of the ones worth about the same, or else halfway between the ones worth less and the ones worth
 * more. Null [estimate] when the listings only bound the price from one side.
 */
data class ComparedEstimate(
    val listings: List<ComparedListing>,
    val estimate: Double? = null,
    val low: Double? = null,
    val high: Double? = null,
)

/**
 * Where a run's listings went, for the line that says why so few gave a price. Rich's Dec 28 run
 * found 132 listings and priced 2, and nothing on the Market tab said what became of the rest.
 */
data class ListingTally(
    val found: Int,
    /** Listings the agent (or a page check) gave a verdict. */
    val checked: Int,
    /** Listings the price uses. */
    val priced: Int,
    /** Matches whose page the site says is gone (sold or removed) or isn't a live listing. */
    val gone: Int = 0,
    /** Matches with no price that code could confirm. */
    val noPrice: Int = 0,
    /** Matches with a price that the answer didn't use, or that aren't on a resale marketplace. */
    val unusedMatches: Int = 0,
    /** Close variants the price doesn't use. */
    val variants: Int = 0,
    /** Listings judged to be a different item. */
    val otherItems: Int = 0,
    /** Pages that couldn't be opened: a bot check, a sign-in wall or nothing back. */
    val unreadable: Int = 0,
)

/** Prices of close variants (near matches), shown only as a rough guide. */
data class VariantPriceRange(
    val low: Double,
    val high: Double,
    val median: Double,
    val count: Int,
)

/** A search result the agent set aside, e.g. "lot of 3" or "8 qt, not 6 qt". */
data class RejectedListing(
    val title: String,
    val url: String,
    val platformKey: String? = null,
    val reason: String = "",
    /** True for a close variant or bundle rather than a different item. */
    val nearMatch: Boolean = false,
    /** The listing's price when code could confirm one, so the tray can add it with a tap. */
    val price: Double? = null,
    /**
     * The listing as the price would count it (price, sold status, date), so adding it from the
     * tray keeps what the research proved; for a listing you dropped, the listing as it was.
     */
    val asComp: MarketComp? = null,
)

/** A cited source backing a price estimate. */
data class Citation(
    val label: String,
    val url: String = "",
)

/** One web-search query that was run during research, with how many results it returned. */
data class MarketQuery(
    /** Short provenance label, e.g. "Jina AI" or "Brave Search". */
    val label: String,
    val query: String,
    /** Raw result count the provider returned for this query, before filtering to real postings. */
    val resultCount: Int = 0,
    /**
     * Of [resultCount], how many resolved to an actual marketplace posting (a recognizable
     * platform key). Equal to [resultCount] unless results came back that didn't resolve to a
     * marketplace platform — seeing e.g. "8 found, 0 recognized" pinpoints a classification
     * gap (wrong platform, an unscoped query, a site indexed differently than the query
     * assumed) instead of looking identical to a query that truly returned nothing.
     */
    val legitResultCount: Int = 0,
    /** Provider-specific failure for this attempt; null for successful empty results. */
    val error: String? = null,
    /**
     * A few of the result links that weren't recognized as listings (search or category pages,
     * other countries' sites), so "8 found, none recognized" can be checked. Null in older research.
     */
    val unrecognizedUrls: List<String>? = null,
    /** What a page read behind this query showed, e.g. the eBay sold page's load and first item titles. Null for searches. */
    val pageNote: String? = null,
)

/**
 * One Jina Reader page-open attempt during the verification phase, with whether it confirmed a
 * real listing and — when it didn't — why, so an empty comps list is diagnosable instead of a
 * black box. Every attempt is recorded, not just confirmed ones, mirroring [MarketQuery] not
 * hiding failed queries either.
 */
data class PageReadOutcome(
    /** Display name of the marketplace this candidate page belongs to, e.g. "Mercari". */
    val marketplace: String,
    val url: String,
    val verified: Boolean,
    /** Null when [verified]; a short human-readable reason otherwise, e.g. a blocked page or a matched dead-page phrase. */
    val reason: String? = null,
    /** True when the page couldn't be read at all (blocked, sign-in wall, empty), as opposed to read and found not to be a live listing. */
    val unreadable: Boolean = false,
    /** The price the page's own listing data gave (in-app browser only), or null. */
    val pagePrice: Double? = null,
    /** What the reader saw, e.g. "loaded in 3.1 s · HTTP 403 · 812 chars", when it can say. */
    val detail: String? = null,
)

/**
 * Behind-the-scenes detail for a research run, surfaced in the Market tab's "Debug info"
 * panel for transparency: which queries ran, how the providers performed, and timings.
 * Nullable on [MarketResearch] so research saved before this existed stays loadable.
 */
data class MarketResearchDebug(
    val queries: List<MarketQuery> = emptyList(),
    /** Number of distinct listing pages opened/read via the Jina Reader. */
    val pagesRead: Int = 0,
    /** Every Jina Reader page-open attempt (verified or rejected, with why) — see [PageReadOutcome]. */
    val pageOutcomes: List<PageReadOutcome> = emptyList(),
    /** Every outbound API call this run made: search queries + page reads + the AI synthesis call. */
    val totalApiCalls: Int = 0,
    /** Distinct services called, e.g. ["Serper.dev", "Jina AI Search", "Jina Reader", "OpenAI"]. */
    val servicesUsed: List<String> = emptyList(),
    /** Web-search phase duration in millis. */
    val searchMs: Long = 0L,
    /** Page-reading (Jina Reader) phase duration in millis. */
    val readMs: Long = 0L,
    /** LLM synthesis phase duration in millis. */
    val synthesisMs: Long = 0L,
    /** Total research duration in millis. */
    val totalMs: Long = 0L,
    /** First 800 chars of the synthesis system prompt for transparency. */
    val synthesisPrompt: String? = null,
    /**
     * Calls and tokens per service for this run, e.g. Serper.dev 5 calls, OpenAI 3 calls with
     * 9,800 tokens in. Nullable because research saved before this existed reads it as null.
     */
    val serviceUsage: List<ServiceUsage>? = null,
    /** The app version that ran the research, so an export says which build it came from. Null in older research. */
    val appVersion: String? = com.shelfsnap.app.BuildConfig.VERSION_NAME,
)

/** What one service was asked to do in a research run. Tokens are 0 for services without them. */
data class ServiceUsage(
    val name: String,
    val calls: Int,
    val failedCalls: Int = 0,
    val inputTokens: Int = 0,
    val outputTokens: Int = 0,
)

/**
 * A listing of an item on a selling platform. [status] tracks the lifecycle so the
 * inventory can show Listed/Sold badges.
 *
 * [title], [description], [condition], and [shipping] hold platform-specific listing copy
 * generated at cross-list time (DRAFT status) and optionally AI-refined before publishing.
 * All nullable with defaults for backward-compat with saved JSON that predates these fields.
 */
data class PlatformListing(
    val platformKey: String,
    val status: ListingStatus,
    val price: Double,
    val listingUrl: String? = null,
    val title: String? = null,
    val description: String? = null,
    val condition: String? = null,
    val shipping: String? = null,
)

enum class ListingStatus {
    DRAFT,
    ACTIVE,
    SOLD,
    EXPIRED,
    UNLISTED,
}
