package com.shelfsnap.app.data.remote.search

/** A single result returned by a [WebSearchService]. */
data class WebSearchResult(
    val title: String,
    val url: String,
    val snippet: String,
    /** Marketplace key when the upstream returned a structured listing. */
    val platformKey: String? = null,
    /** Parsed listing price supplied by the upstream, not inferred by the model. */
    val price: Double? = null,
    /** Completed-sale state supplied by the upstream; null when it is unknown. */
    val sold: Boolean? = null,
    /** Upstream recency/completion label when available. */
    val date: String = "",
)

/**
 * Maps a result URL to a supported marketplace [com.shelfsnap.app.data.model.Platform.key],
 * or null when the URL isn't a marketplace listing at all (blogs, retailer pages, forums).
 *
 * This is the shared "is this a real posting?" bar. Providers that return structured listing
 * data (SearchAPI) set [WebSearchResult.platformKey] themselves; the generic providers
 * (Serper/Jina/Brave) return bare title+url+snippet, so the evidence gatherer backfills the
 * key from the URL — otherwise their results could never become comparable listings no
 * matter how relevant they were.
 *
 * Returns real `Platform.key` values ("fbmarket", not "facebook") so
 * [com.shelfsnap.app.data.model.Platform.fromKey] resolves them; an unresolvable key causes
 * the comp to be silently discarded downstream.
 *
 * Matches are anchored to the parsed host (exact domain or a proper subdomain of it), not a
 * bare substring — `url.contains("mercari.")` used to match `jp.mercari.com` and `mercari.jp`
 * (mercari.com's own Japanese site) just as readily as `mercari.com`, so every Mercari "match"
 * silently included JP listings priced in yen. `jp.mercari.com` is explicitly excluded on top
 * of the domain check since it's a real subdomain of mercari.com, not caught by anchoring alone.
 *
 * The host alone is not enough: a phone test counted Mercari brand pages, OfferUp and Craigslist
 * search pages, a Facebook Marketplace category page and france.ebay.com as "postings". So the
 * path must also look like one listing ([isListingPath]) and eBay must be the US site.
 */
fun marketplaceKeyFromUrl(url: String): String? {
    val uri = runCatching { java.net.URI(url) }.getOrNull() ?: return null
    val key = marketplaceHostKey(url) ?: return null
    val host = uri.host?.lowercase() ?: return null
    if (key == "ebay" && host !in US_EBAY_HOSTS) return null
    return key.takeIf { isListingPath(it, uri.path.orEmpty()) }
}

/**
 * Which marketplace a URL's host belongs to, any page on it (search, category, brand pages and
 * eBay's other country sites included). Use [marketplaceKeyFromUrl] to decide whether a result
 * is a posting; this is only for "which site is this" checks.
 */
fun marketplaceHostKey(url: String): String? {
    val host = runCatching { java.net.URI(url).host }.getOrNull()?.lowercase() ?: return null

    fun matchesDomain(domain: String) = host == domain || host.endsWith(".$domain")
    return when {
        matchesDomain("ebay.com") -> "ebay"
        matchesDomain("mercari.com") && !host.startsWith("jp.") -> "mercari"
        matchesDomain("offerup.com") -> "offerup"
        matchesDomain("facebook.com") -> "fbmarket"
        matchesDomain("craigslist.org") -> "craigslist"
        else -> null
    }
}

private val US_EBAY_HOSTS = setOf("ebay.com", "www.ebay.com", "m.ebay.com")
private val MERCARI_ITEM = Regex("""^(/us)?/item/[^/]+/?$""")
private val OFFERUP_ITEM = Regex("""^/item/(detail/)?[^/]+/?$""")
private val FACEBOOK_ITEM = Regex("""^/marketplace/(?:[^/]+/)?item/\d+/?$""")
private val CRAIGSLIST_ITEM = Regex("""/\d+\.html$""")

/** Whether [path] on marketplace [key] is a single listing rather than a search or category page. */
internal fun isListingPath(
    key: String,
    path: String,
): Boolean {
    val p = path.lowercase()
    return when (key) {
        "ebay" -> p.startsWith("/itm/") && p.length > "/itm/".length
        "mercari" -> MERCARI_ITEM.matches(p)
        "offerup" -> OFFERUP_ITEM.matches(p)
        "fbmarket" -> FACEBOOK_ITEM.matches(p)
        "craigslist" -> CRAIGSLIST_ITEM.containsMatchIn(p)
        else -> false
    }
}

/** Which web-search backend to use for market research. */
enum class SearchProvider(
    val key: String,
    val displayName: String,
) {
    /** No web search — pricing relies on the model's own knowledge only. */
    NONE("none", "None (AI only)"),
    BRAVE("brave", "Brave Search"),
    JINA("jina", "Jina AI Search"),
    SEARCHAPI("searchapi", "SearchAPI.io"),
    SERPER("serper", "Serper.dev"),
    ;

    /**
     * Whether this backend returns structured listing fields (price, condition) rather than bare
     * web snippets. Only SearchAPI maps eBay queries onto a dedicated eBay engine; the rest are
     * plain-Google quality. Structured does not mean sold: since mid-2026 that engine's sold
     * filter returns active listings, so sold status comes from each result's own proof.
     */
    val suppliesStructuredListings: Boolean
        get() = this == SEARCHAPI

    /**
     * Whether this backend reliably honors `site:` operators, which is what makes the
     * marketplace-targeted core queries ("… site:ebay.com/itm") return real marketplace
     * postings instead of unrelated pages. SearchAPI and Serper both pass the query straight
     * through to a real Google engine; Jina's s.jina.ai silently drops `site:` and returns
     * eBay error pages, and Brave has no stated `site:` guarantee either. Either or both of
     * SearchAPI/Serper can be enabled as the primary marketplace searcher(s).
     */
    val honorsSiteFilter: Boolean
        get() = this == SEARCHAPI || this == SERPER

    companion object {
        fun fromKey(key: String): SearchProvider = entries.firstOrNull { it.key == key } ?: NONE
    }
}

/**
 * Abstraction over a web-search backend used to gather comparable-listing evidence
 * for price research. Implementations are selected at runtime by the user's chosen
 * [SearchProvider]; both Brave and Jina require an API key.
 */
interface WebSearchService {
    /** The provider this implementation serves. */
    val provider: SearchProvider

    /**
     * Runs [query] and returns up to [limit] results.
     *
     * @param apiKey provider API key, or blank when the provider needs none.
     * @throws java.io.IOException on network/transport failure so callers can map
     *         it to a friendly message.
     */
    suspend fun search(
        query: String,
        apiKey: String,
        limit: Int = 8,
    ): List<WebSearchResult>
}
