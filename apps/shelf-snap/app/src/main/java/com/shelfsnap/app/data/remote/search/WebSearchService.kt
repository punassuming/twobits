package com.shelfsnap.app.data.remote.search

import com.shelfsnap.app.data.model.SEARCH_ONLY_MARKETPLACES
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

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
    /** The listing's own condition words when the upstream gives them, e.g. "Pre-owned". */
    val condition: String? = null,
    /** Shipping the buyer pays when the upstream gives it; 0.0 for free shipping, null when unknown. */
    val shipping: Double? = null,
    /** ISO currency of [price] when the upstream shows one. */
    val currency: String? = null,
)

/**
 * Reads a sold or ended date such as "Sold Dec 12, 2026" or "Ended: Nov 3, 2026" as epoch millis
 * (start of that day, UTC), or null when the text holds no such date.
 */
fun parseListingDate(text: String?): Long? {
    val match = LISTING_DATE.find(text.orEmpty()) ?: return null
    val (monthText, dayText, yearText) = match.destructured
    val month = MONTHS.indexOf(monthText.take(3).lowercase()).takeIf { it >= 0 } ?: return null
    return runCatching {
        java.time.LocalDate
            .of(yearText.toInt(), month + 1, dayText.toInt())
            .atStartOfDay(java.time.ZoneOffset.UTC)
            .toInstant()
            .toEpochMilli()
    }.getOrNull()
}

/** Reads a shipping cost such as "+$12.99 shipping" or "Free shipping"; null when the text doesn't say. */
fun parseShippingCost(text: String?): Double? {
    val t = text?.lowercase().orEmpty()
    if (t.isBlank()) return null
    if ("free" in t) return 0.0
    return SHIPPING_AMOUNT
        .find(t.replace(",", ""))
        ?.groupValues
        ?.getOrNull(1)
        ?.toDoubleOrNull()
}

/** Pulls "Condition: Pre-owned" style text out of a snippet, for sources that only give prose. */
fun conditionFromSnippet(snippet: String?): String? =
    CONDITION_IN_SNIPPET
        .find(snippet.orEmpty())
        ?.groupValues
        ?.getOrNull(1)
        // Page text can run on after "Condition:" with no line break; keep the first phrase.
        ?.substringBefore(". ")
        ?.trim()
        ?.take(MAX_CONDITION_CHARS)
        ?.trim()
        ?.takeIf { it.isNotEmpty() }

private const val MAX_CONDITION_CHARS = 40

private val MONTHS = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")
private val LISTING_DATE =
    Regex("""\b(Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Oct|Nov|Dec)[a-z]*\.?\s+(\d{1,2}),?\s+(\d{4})\b""", RegexOption.IGNORE_CASE)
private val SHIPPING_AMOUNT = Regex("""\$\s*([0-9]+(?:\.[0-9]{1,2})?)""")
private val CONDITION_IN_SNIPPET = Regex("""Condition:\s*([^·|\n]+)""", RegexOption.IGNORE_CASE)

/**
 * The address a search engine's redirect link points to, or [url] unchanged.
 *
 * Google's older `/url?q=` form carries the address as plain text, which is read here. The newer
 * `/goto?url=CAES…` form (rolled out from mid-2026) carries the address encrypted, so it can't be
 * read on the device: the search provider's own resolve endpoint turns it into the address
 * ([SerperSearchService], [SearchApiService]), and [listingScopeKey] keeps a result that still
 * couldn't be resolved.
 */
fun unwrapSearchRedirect(url: String): String {
    if (!isSearchRedirect(url)) return url
    val uri = runCatching { java.net.URI(url) }.getOrNull() ?: return url
    val params =
        uri.rawQuery
            .orEmpty()
            .split('&')
            .mapNotNull { part ->
                val key = part.substringBefore('=', "")
                val value = part.substringAfter('=', "")
                if (key.isBlank() || value.isBlank()) null else key to value
            }.toMap()
    val raw = REDIRECT_PARAMS.firstNotNullOfOrNull { params[it] } ?: return url
    val decoded = runCatching { java.net.URLDecoder.decode(raw, "UTF-8") }.getOrDefault(raw)
    return decoded.takeIf { it.startsWith("http://") || it.startsWith("https://") } ?: url
}

/**
 * [url] without the tracking tags that search engines and ads add to a link (Google's `srsltid`,
 * `utm_*`, click ids and the like). Google gives the same listing a different `srsltid` in each
 * search, so without this one listing counted as two (Rich's Dec 29 run counted a Poshmark
 * listing twice) and its page was opened twice. Every other part of the address is kept as it is.
 */
fun stripTrackingParams(url: String): String {
    val queryStart = url.indexOf('?')
    if (queryStart < 0) return url
    val fragmentStart = url.indexOf('#').let { if (it < 0) url.length else it }
    if (fragmentStart < queryStart) return url
    val parts = url.substring(queryStart + 1, fragmentStart).split('&').filter { it.isNotEmpty() }
    val kept = parts.filterNot { isTrackingParam(it.substringBefore('=')) }
    if (kept.size == parts.size) return url
    val query = if (kept.isEmpty()) "" else "?" + kept.joinToString("&")
    return url.substring(0, queryStart) + query + url.substring(fragmentStart)
}

private fun isTrackingParam(name: String): Boolean {
    val key = name.lowercase()
    return key in TRACKING_PARAMS || key.startsWith("utm_")
}

/** A search result's own address: a redirect link unwrapped, then [stripTrackingParams]. */
fun cleanResultUrl(url: String): String = stripTrackingParams(unwrapSearchRedirect(url))

/** True for a search engine's redirect link (`google.com/url?…`, `/goto?…`, `/aclk?…`). */
fun isSearchRedirect(url: String): Boolean {
    val uri = runCatching { java.net.URI(url) }.getOrNull() ?: return false
    val host = uri.host?.lowercase() ?: return false
    val isGoogle = host == "google.com" || host.endsWith(".google.com") || GOOGLE_HOST.matches(host)
    return isGoogle && uri.path in REDIRECT_PATHS
}

/**
 * The marketplace a `site:` scope limits a search to, when that scope is a listing path (so every
 * result is a listing page on that marketplace). Used for a result whose redirect link couldn't be
 * decoded: the query itself says where it is. A bare domain like `site:craigslist.org` also returns
 * search pages, so it gives no key.
 */
fun listingScopeKey(query: String): String? {
    val scope =
        SITE_SCOPE
            .find(query)
            ?.groupValues
            ?.get(1)
            ?.lowercase()
            ?.removePrefix("www.")
            ?.trimEnd('/') ?: return null
    return LISTING_SCOPES[scope]
}

private val SITE_SCOPE = Regex("""\bsite:(\S+)""")
private val LISTING_SCOPES =
    mapOf(
        "ebay.com/itm" to "ebay",
        "mercari.com/us/item" to "mercari",
        "offerup.com/item" to "offerup",
        "facebook.com/marketplace/item" to "fbmarket",
        "poshmark.com/listing" to "poshmark",
        "etsy.com/listing" to "etsy",
        "swappa.com/listing/view" to "swappa",
    )

private val GOOGLE_HOST = Regex("""(www\.)?google\.[a-z.]{2,8}""")
private val REDIRECT_PATHS = setOf("/url", "/goto", "/aclk")
private val REDIRECT_PARAMS = listOf("url", "q", "u", "adurl")
private val TRACKING_PARAMS =
    setOf(
        "srsltid",
        "gclid",
        "gclsrc",
        "gbraid",
        "wbraid",
        "dclid",
        "fbclid",
        "msclkid",
        "yclid",
        "igshid",
        "mc_cid",
        "mc_eid",
        "_gl",
        "_trkparms",
        "_trksid",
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
        matchesDomain("poshmark.com") -> "poshmark"
        matchesDomain("etsy.com") -> "etsy"
        matchesDomain("swappa.com") -> "swappa"
        else -> null
    }
}

private val US_EBAY_HOSTS = setOf("ebay.com", "www.ebay.com", "m.ebay.com")
private val MERCARI_ITEM = Regex("""^(/us)?/item/[^/]+/?$""")
private val OFFERUP_ITEM = Regex("""^/item/(detail/)?[^/]+/?$""")
private val FACEBOOK_ITEM = Regex("""^/marketplace/(?:[^/]+/)?item/\d+/?$""")

// Post pages: the classic `/<area>/<cat>/d/<slug>/<id>.html` and the newer `/view/d/<slug>/<id>`
// that a phone test's search results used. Search pages (`/search/…`) stay out.
private val CRAIGSLIST_ITEM = Regex("""/\d+\.html$|^/view/d/[^/]+/[A-Za-z0-9]+/?$""")

// Search-only marketplaces (see SEARCH_ONLY_MARKETPLACES): one listing each, not a shop, brand
// or category page. Etsy and Swappa may put a language or region first (`/uk/listing/…`).
private val POSHMARK_ITEM = Regex("""^/listing/[^/]+/?$""")
private val ETSY_ITEM = Regex("""^(?:/[a-z]{2}(?:-[a-z]{2})?)?/listing/\d+(?:/[^/]*)?/?$""")
private val SWAPPA_ITEM = Regex("""^(?:/[a-z]{2})?/listing/view/[a-z0-9]+/?$""")

/** True when [url] is on a marketplace Shelf Snap searches but doesn't list on (Poshmark, Etsy, Swappa). */
fun isSearchOnlyMarketplace(url: String): Boolean = marketplaceHostKey(url) in SEARCH_ONLY_MARKETPLACES

/**
 * Whether [provider] opens this listing page. The in-app browser opens any page a phone's browser
 * shows (Rich, Dec 26: "Expect that all phone browsers should work"); cloud readers skip Poshmark,
 * Etsy and Swappa, whose terms bar automated reading. eBay pages have their own rule.
 */
internal fun readerOpensPage(
    provider: ReaderProvider?,
    url: String,
    platformKey: String?,
): Boolean = provider == ReaderProvider.IN_APP || (platformKey !in SEARCH_ONLY_MARKETPLACES && !isSearchOnlyMarketplace(url))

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
        "poshmark" -> POSHMARK_ITEM.matches(p)
        "etsy" -> ETSY_ITEM.matches(p)
        "swappa" -> SWAPPA_ITEM.matches(p)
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

    /**
     * A second, later try at Google redirect links that [search] couldn't resolve yet (Google
     * releases them about 30 seconds after the search). Returns addresses by link; empty when the
     * provider has no way to resolve them.
     */
    suspend fun resolveLater(
        links: List<String>,
        apiKey: String,
    ): Map<String, String> = emptyMap()

    /**
     * Drops the provider's open connections, so the next search opens a fresh one. Called after
     * a search times out: a connection that went dead (the phone changed networks, say) can hold
     * every search sent over it until each one times out.
     */
    fun resetConnections() {}
}

/**
 * The HTTP client every search provider uses. A Dec 28 phone run sent ten Serper searches at once
 * and all ten timed out at exactly 20 s, then so did the next two: the shape of one dead HTTP/2
 * connection that every search shared. A ping every few seconds finds such a connection and closes
 * it, so later searches open a new one instead of waiting out the timeout.
 *
 * The call timeout is a hard ceiling on the whole call: the read timeout only caps the gap between
 * reads, and a Jina response that kept trickling in once stretched the search phase to 72 s.
 *
 * @param callTimeoutSeconds hard ceiling on a whole call; null leaves the call uncapped.
 */
internal fun searchHttpClient(callTimeoutSeconds: Long? = SEARCH_CALL_TIMEOUT_SECONDS): OkHttpClient =
    OkHttpClient
        .Builder()
        .connectTimeout(SEARCH_CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .readTimeout(SEARCH_READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .pingInterval(SEARCH_PING_SECONDS, TimeUnit.SECONDS)
        .apply { callTimeoutSeconds?.let { callTimeout(it, TimeUnit.SECONDS) } }
        .build()

/** Closes [client]'s idle connections; ones in use close once their call ends or fails. */
internal fun resetSearchConnections(client: OkHttpClient) {
    client.connectionPool.evictAll()
}

/** How long a search may run before it counts as timed out, in seconds. */
const val SEARCH_CALL_TIMEOUT_SECONDS = 20L
private const val SEARCH_CONNECT_TIMEOUT_SECONDS = 15L
private const val SEARCH_READ_TIMEOUT_SECONDS = 20L
private const val SEARCH_PING_SECONDS = 5L
