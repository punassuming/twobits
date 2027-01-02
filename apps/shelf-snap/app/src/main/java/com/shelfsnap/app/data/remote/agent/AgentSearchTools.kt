package com.shelfsnap.app.data.remote.agent

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.shelfsnap.app.data.model.PageReadOutcome
import com.shelfsnap.app.data.model.Platform
import com.shelfsnap.app.data.model.SEARCH_ONLY_MARKETPLACES
import com.shelfsnap.app.data.remote.CRAIGSLIST_LISTINGS
import com.shelfsnap.app.data.remote.isUnreadablePage
import com.shelfsnap.app.data.remote.saysWhatItIs
import com.shelfsnap.app.data.remote.search.PageReaderService
import com.shelfsnap.app.data.remote.search.SearchProvider
import com.shelfsnap.app.data.remote.search.WebSearchResult
import com.shelfsnap.app.data.remote.search.WebSearchService
import com.shelfsnap.app.data.remote.search.cleanResultUrl
import com.shelfsnap.app.data.remote.search.conditionFromSnippet
import com.shelfsnap.app.data.remote.search.isSearchOnlyMarketplace
import com.shelfsnap.app.data.remote.search.isSearchRedirect
import com.shelfsnap.app.data.remote.search.marketplaceHostKey
import com.shelfsnap.app.data.remote.search.marketplaceKeyFromUrl
import com.shelfsnap.app.data.remote.search.stripTrackingParams
import com.shelfsnap.app.data.remote.withBackfilledPlatform
import com.twobits.agent.AgentTool
import com.twobits.agent.Evidence
import com.twobits.agent.NewEvidence
import com.twobits.agent.Schema
import com.twobits.agent.ToolContext
import com.twobits.agent.ToolOutcome
import com.twobits.agent.ToolSpec
import com.twobits.agent.compactEvidenceJson
import com.twobits.agent.dollarAmounts
import com.twobits.agent.stringArg
import com.twobits.webresearch.pageDataPrice
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException

/**
 * eBay stays as it is: the agent's seed still runs today's eBay queries, but the agent itself
 * does not search eBay again or open eBay pages. eBay's API licence limits using eBay content to
 * suggest prices (section 9.5), and Rich is asking eBay about it before anything new is built on
 * eBay data. Flip only after that answer.
 */
internal const val AGENT_EBAY_FOLLOW_UPS_ALLOWED = false

/**
 * eBay listing pages can be opened with the in-app browser, on Rich's word after hearing the terms
 * risk (Dec 26): "if we can read it from a web page in our browser, we should use that data". Cloud
 * readers still don't open them; eBay serves them a block page. The agent's own eBay searches stay
 * off ([AGENT_EBAY_FOLLOW_UPS_ALLOWED]).
 */
internal const val EBAY_PAGES_IN_APP_BROWSER = true

/** One search backend the agent's search tools can use: an own-key provider or the Pro worker. */
interface AgentSearchBackend {
    /** Provider key; two failures in a run turn it off for that run. */
    val providerKey: String
    val label: String

    /** Estimated USD per call, for the run's cost cap. */
    val costUsd: Double

    /** True when `site:` filters are honoured, so marketplace searches return real listings. */
    val honorsSiteFilter: Boolean

    suspend fun search(query: String): List<WebSearchResult>

    /**
     * [search] within [allowance]: the search's price is taken from it first, and a search it
     * can't pay for fails with [OverSearchAllowance] instead of running.
     */
    suspend fun search(
        query: String,
        allowance: SearchAllowance,
    ): List<WebSearchResult> {
        if (!allowance.reserve(costUsd)) throw OverSearchAllowance()
        return search(query)
    }

    /** A later try at Google redirect links the search couldn't resolve; addresses by link. */
    suspend fun resolveLater(links: List<String>): Map<String, String> = emptyMap()
}

/** What one tool call may spend on searches, shared by the searches it runs at once. */
class SearchAllowance(
    private val maxUsd: Double,
) {
    private var spent = 0.0

    val spentUsd: Double get() = synchronized(this) { spent }

    /** Takes [usd] from the allowance; false, taking nothing, when that would go past it. */
    fun reserve(usd: Double): Boolean =
        synchronized(this) {
            if (spent + usd > maxUsd + ALLOWANCE_ROUNDING_USD) return false
            spent += usd
            true
        }

    private companion object {
        const val ALLOWANCE_ROUNDING_USD = 1e-9
    }
}

/** A search left out because the call's allowance couldn't pay for it. */
class OverSearchAllowance : IOException("This call's search allowance is spent")

/** A search provider the user enabled with their own key. */
class OwnKeySearchBackend(
    private val service: WebSearchService,
    private val apiKey: String,
) : AgentSearchBackend {
    override val providerKey: String get() = service.provider.key
    override val label: String get() = service.provider.displayName
    override val costUsd: Double get() = searchCostUsd(service.provider)
    override val honorsSiteFilter: Boolean get() = service.provider.honorsSiteFilter

    override suspend fun search(query: String): List<WebSearchResult> = service.search(query, apiKey, RESULTS_PER_SEARCH)

    override suspend fun resolveLater(links: List<String>): Map<String, String> = service.resolveLater(links, apiKey)
}

/**
 * Several own-key providers behind one backend: searches go to the first, and when a search fails
 * there they move on to the next, for that search and every later one. On the Dec 28 phone run the
 * agent searched only Serper, which had stopped answering, though the run had other providers.
 * The key and cost are the provider in use, so the harness charges and counts failures against
 * the one that ran; it turns the backend off only once every provider has failed.
 */
class FailoverSearchBackend(
    private val backends: List<AgentSearchBackend>,
) : AgentSearchBackend {
    init {
        require(backends.isNotEmpty()) { "FailoverSearchBackend needs at least one backend" }
    }

    private val current =
        java.util.concurrent.atomic
            .AtomicInteger(0)

    private val active get() = backends[current.get().coerceAtMost(backends.lastIndex)]

    override val providerKey: String get() = active.providerKey
    override val label: String get() = active.label
    override val costUsd: Double get() = active.costUsd
    override val honorsSiteFilter: Boolean get() = active.honorsSiteFilter

    override suspend fun search(query: String): List<WebSearchResult> = failOver { it.search(query) }

    /**
     * Each provider tried takes its own price from [allowance], so a batch planned at a cheap
     * provider's price can't overspend once its searches move to a dearer one (Codex on #265).
     */
    override suspend fun search(
        query: String,
        allowance: SearchAllowance,
    ): List<WebSearchResult> = failOver { it.search(query, allowance) }

    private suspend fun failOver(search: suspend (AgentSearchBackend) -> List<WebSearchResult>): List<WebSearchResult> {
        var index = current.get()
        while (true) {
            val backend = backends[index.coerceAtMost(backends.lastIndex)]
            try {
                return search(backend)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: OverSearchAllowance) {
                // Not the provider's failure: no other provider is any cheaper to try.
                throw e
            } catch (e: IOException) {
                if (index >= backends.lastIndex) throw e
                // Searches running at the same time may all fail here; only the first moves on.
                current.compareAndSet(index, index + 1)
                index = maxOf(index + 1, current.get())
            }
        }
    }

    /**
     * Every provider gets a try at the links the ones before it left: a link can come from any of
     * them, and only the provider that returned it can resolve it (Codex on #265).
     */
    override suspend fun resolveLater(links: List<String>): Map<String, String> {
        val found = mutableMapOf<String, String>()
        for (backend in backends) {
            val left = links.filter { it !in found }
            if (left.isEmpty()) break
            found.putAll(runCatching { backend.resolveLater(left) }.getOrDefault(emptyMap()))
        }
        return found
    }
}

/** The Pro worker's managed search (`/v1/shelfsnap/search`, SearchAPI behind it). */
class WorkerSearchBackend(
    private val url: String,
    private val authHeader: String,
    private val client: OkHttpClient,
) : AgentSearchBackend {
    override val providerKey = "worker-search"
    override val label = "Managed search"
    override val costUsd = searchCostUsd(SearchProvider.SEARCHAPI)
    override val honorsSiteFilter = true

    override suspend fun search(query: String): List<WebSearchResult> =
        withContext(Dispatchers.IO) {
            val body =
                JsonObject().apply {
                    addProperty("query", query)
                    addProperty("provider", "searchapi")
                    addProperty("limit", RESULTS_PER_SEARCH)
                }
            val request =
                Request
                    .Builder()
                    .url(url)
                    .addHeader("Authorization", authHeader)
                    .addHeader("X-TwoBits-App", "shelfsnap")
                    .addHeader("Content-Type", "application/json")
                    .post(body.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                    .build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw IOException("Managed search failed: HTTP ${response.code}")
                parseWorkerResults(response.body?.string().orEmpty())
            }
        }
}

/** Parses the worker's `{results:[{title,url,description,platform,price,sold,date}]}` body. */
internal fun parseWorkerResults(body: String): List<WebSearchResult> {
    val root = JsonParser.parseString(body.ifBlank { "{}" }).asJsonObject
    return root.getAsJsonArray("results")?.mapNotNull { element ->
        val r = element.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
        WebSearchResult(
            title = r.get("title")?.asString.orEmpty(),
            url = stripTrackingParams(r.get("url")?.asString.orEmpty()),
            snippet = r.get("description")?.asString.orEmpty(),
            platformKey = r.get("platform")?.takeIf { it.isJsonPrimitive }?.asString,
            price = r.get("price")?.takeIf { it.isJsonPrimitive }?.let { runCatching { it.asDouble }.getOrNull() },
            sold = r.get("sold")?.takeIf { it.isJsonPrimitive }?.let { runCatching { it.asBoolean }.getOrNull() },
            date =
                r
                    .get("date")
                    ?.takeIf { it.isJsonPrimitive }
                    ?.asString
                    .orEmpty(),
            condition = r.get("condition")?.takeIf { it.isJsonPrimitive }?.asString,
            shipping = r.get("shipping")?.takeIf { it.isJsonPrimitive }?.let { runCatching { it.asDouble }.getOrNull() },
        )
    } ?: emptyList()
}

/** Turns a search result into evidence; marketplace keys are filled from the URL when missing. */
internal fun WebSearchResult.toEvidence(source: String): NewEvidence = toEvidenceAt(source, cleanResultUrl(url))

private fun WebSearchResult.toEvidenceAt(
    source: String,
    url: String,
): NewEvidence =
    NewEvidence(
        source = source,
        title = title,
        url = url,
        platform = platformKey ?: marketplaceKeyFromUrl(url),
        price = price?.takeIf { it.isFinite() && it > 0.0 },
        sold = sold,
        date = date,
        condition = condition ?: conditionFromSnippet(snippet).orEmpty(),
        snippet = snippet,
    )

/**
 * True when [reads] already hold [NO_PRICE_READS_BEFORE_SKIP] or more pages of [marketplace] that
 * opened as live listings and showed no price, and none of its live pages showed one. Two, not
 * one, so a single odd page doesn't close a marketplace for the run.
 */
internal fun marketplaceShowsNoPrices(
    marketplace: String,
    reads: List<PageReadOutcome>,
): Boolean {
    val live = reads.filter { it.marketplace == marketplace && it.verified && !it.unreadable }
    return live.none { it.pagePrice != null } && live.count { it.pagePrice == null } >= NO_PRICE_READS_BEFORE_SKIP
}

internal const val NO_PRICE_READS_BEFORE_SKIP = 2

/** True when [query] or a result points at eBay, which the agent doesn't search (see above). */
internal fun mentionsEbay(text: String): Boolean = text.contains("ebay", ignoreCase = true)

/** Shared search-and-record step for both search tools. */
private suspend fun searchAndRecord(
    backend: AgentSearchBackend,
    toolName: String,
    query: String,
    context: ToolContext,
    place: String = "the web",
    shownQuery: String = query,
    allowance: SearchAllowance? = null,
): ToolOutcome {
    val found =
        (if (allowance != null) backend.search(query, allowance) else backend.search(query))
            .filter { it.url.isNotBlank() }
            .filter { AGENT_EBAY_FOLLOW_UPS_ALLOWED || (it.platformKey ?: marketplaceHostKey(it.url)) != "ebay" }
            .take(RESULTS_PER_SEARCH)
    val records =
        found.map { result ->
            val backfilled = result.withBackfilledPlatform(query)
            // The same listing can come back as an unresolved Google link (each search gets a new
            // token) after an earlier search found its real address: reuse that record, but only
            // when the marketplace and the listing text match too. Sellers often share a title.
            context.evidence
                .all()
                .takeIf { isSearchRedirect(result.url) && backfilled.platformKey != null }
                ?.firstOrNull { sameListing(it, backfilled) }
                ?: context.evidence.add(backfilled.toEvidence(toolName))
        }
    val result =
        JsonObject().apply {
            addProperty("query", query)
            add("results", compactEvidenceJson(records))
        }
    val count = "${records.size} result${if (records.size == 1) "" else "s"}"
    return ToolOutcome.Ok(result, "Searched $place for \"${shortLabel(shownQuery)}\": $count")
}

/** True when [record] (with a real address) is the listing an unresolved [result] points at. */
private fun sameListing(
    record: Evidence,
    result: WebSearchResult,
): Boolean =
    !isSearchRedirect(record.url) &&
        record.platform == result.platformKey &&
        record.title.equals(result.title, ignoreCase = true) &&
        listingText(record.snippet).startsWith(listingText(result.snippet).take(SAME_LISTING_TEXT_CHARS))

/** A snippet's text without spacing or case differences, for comparing listings. */
private fun listingText(snippet: String): String = snippet.lowercase().replace(Regex("\\s+"), " ").trim()

private const val SAME_LISTING_TEXT_CHARS = 80

/**
 * Shortens text for a step label at a word boundary, with an ellipsis when cut. The phone test
 * showed steps ending in "site:me" and "site:fa" because the label was cut mid-word and included
 * the site: filter.
 */
internal fun shortLabel(
    text: String,
    max: Int = QUERY_LABEL_CHARS,
): String {
    val clean = text.trim().replace(Regex("\\s+"), " ")
    if (clean.length <= max) return clean
    val cut = clean.take(max).substringBeforeLast(' ').ifBlank { clean.take(max) }
    return cut.trimEnd(',', '.', ';', ':', '-') + "…"
}

/** `web_search(query)`: a general web search for spec checks, other names and prices. */
class WebSearchTool(
    private val backend: AgentSearchBackend,
) : AgentTool {
    override val spec =
        ToolSpec(
            name = "web_search",
            description =
                "General web search. Returns titles, short snippets, prices when known and evidence ids. " +
                    "Use it to confirm specs, find other names for the item, or find listings on other sites.",
            parameters = Schema.obj(mapOf("query" to Schema.string("Search words, up to about 12")), listOf("query")),
        )
    override val providerKey get() = backend.providerKey
    override val costUsd get() = backend.costUsd

    override fun progressLabel(args: JsonObject): String = "Searching the web for \"${shortLabel(args.stringArg("query").orEmpty())}\""

    override suspend fun call(
        args: JsonObject,
        context: ToolContext,
    ): ToolOutcome {
        val query = args.stringArg("query") ?: return ToolOutcome.Failed("query is required", retryable = true)
        if (!AGENT_EBAY_FOLLOW_UPS_ALLOWED && mentionsEbay(query)) return ebayRefusal()
        return searchAndRecord(backend, spec.name, query, context)
    }
}

/** `marketplace_search(platform, query)`: a `site:` search on one resale marketplace. */
class MarketplaceSearchTool(
    private val backend: AgentSearchBackend,
) : AgentTool {
    private val platforms = AGENT_MARKETPLACES.keys.toList()

    override val spec =
        ToolSpec(
            name = "marketplace_search",
            description =
                "Search one resale marketplace for listings of the item. Results carry evidence ids, and a " +
                    "price and sold flag when the source gives them. Try a shorter or different query when " +
                    "results are off.",
            parameters =
                Schema.obj(
                    mapOf(
                        "platform" to Schema.string("Marketplace to search", platforms),
                        "query" to Schema.string("Item words without site: operators, e.g. 'Instant Pot Duo 6 qt'"),
                    ),
                    listOf("platform", "query"),
                ),
        )
    override val providerKey get() = backend.providerKey
    override val costUsd get() = backend.costUsd

    override fun progressLabel(args: JsonObject): String {
        val platform = Platform.fromKey(args.stringArg("platform").orEmpty())?.displayName ?: "a marketplace"
        return "Searching $platform for \"${shortLabel(args.stringArg("query").orEmpty())}\""
    }

    override suspend fun call(
        args: JsonObject,
        context: ToolContext,
    ): ToolOutcome {
        val query = args.stringArg("query") ?: return ToolOutcome.Failed("query is required", retryable = true)
        if (!AGENT_EBAY_FOLLOW_UPS_ALLOWED && mentionsEbay(query)) return ebayRefusal()
        val site =
            AGENT_MARKETPLACES[platformKeyFor(args.stringArg("platform"))]
                ?: return ToolOutcome.Failed("platform must be one of ${platforms.joinToString()}", retryable = true)
        val place = Platform.fromKey(platformKeyFor(args.stringArg("platform")).orEmpty())?.displayName ?: "a marketplace"
        return searchAndRecord(backend, spec.name, "$query site:$site", context, place = place, shownQuery = query)
    }
}

/**
 * `search_all_marketplaces(query)`: the standard marketplace searches again with new words, in one
 * call. A phone run on Dec 24 found the model number RMF-TX520U, then searched only two places
 * with it; this runs every marketplace the agent may search.
 */
class SearchAllMarketplacesTool(
    private val backend: AgentSearchBackend,
    /** The item's brand: a generic query has to say more than this (and a model number). */
    private val brand: String = "",
    /**
     * The most one call may spend. Searches past it are left out, generic ones and the
     * search-only marketplaces first, so a pricier search service still leaves the run room.
     */
    private val maxCallUsd: Double = Double.MAX_VALUE,
) : AgentTool {
    override val spec =
        ToolSpec(
            name = "search_all_marketplaces",
            description =
                "Run the marketplace searches again on every marketplace with new words, usually a model " +
                    "number you just found. Give generic_query too: the brand and what the item is without the " +
                    "model number, so close variants and listings that don't name the model come through. One " +
                    "call searches all of them with both. Results carry evidence ids.",
            parameters =
                Schema.obj(
                    mapOf(
                        "query" to Schema.string("Specific item words without site: operators, e.g. 'Sony RMF-TX520U'"),
                        "generic_query" to
                            Schema.string(
                                "Brand and what the item is, without the model number, e.g. 'Sony voice remote'. Never just the " +
                                    "brand and a broad category such as 'Sony electronics'.",
                            ),
                    ),
                    listOf("query"),
                ),
        )
    override val providerKey get() = backend.providerKey

    /** The most a call runs: both searches on every marketplace, as far as [maxCallUsd] allows. */
    internal val maxCostUsd get() = backend.costUsd * maxSearches(AGENT_MARKETPLACES.size * 2)

    // The harness reads a tool's cost right after its call returns, so this is what the last call
    // ran: seven searches when no generic query was given, not fourteen (Codex on #256). Calls that
    // overlap can't tell their charges apart, so each of them is charged the most a call runs.
    private val chargeLock = Any()
    private var running = 0
    private var overlapped = false
    private var lastChargeUsd = 0.0

    override val costUsd get() = synchronized(chargeLock) { lastChargeUsd }

    private fun maxSearches(wanted: Int): Int = if (backend.costUsd <= 0.0) wanted else minOf(wanted, (maxCallUsd / backend.costUsd + SEARCH_COST_ROUNDING).toInt()).coerceAtLeast(1)

    override fun progressLabel(args: JsonObject): String = "Searching every marketplace for \"${shortLabel(args.stringArg("query").orEmpty())}\""

    override suspend fun call(
        args: JsonObject,
        context: ToolContext,
    ): ToolOutcome {
        synchronized(chargeLock) {
            running++
            if (running > 1) overlapped = true
        }
        val allowance = SearchAllowance(maxCallUsd)
        try {
            return searchAll(args, context, allowance)
        } finally {
            synchronized(chargeLock) {
                lastChargeUsd = if (overlapped) maxOf(maxCostUsd, allowance.spentUsd) else allowance.spentUsd
                running--
                if (running == 0) overlapped = false
            }
        }
    }

    private suspend fun searchAll(
        args: JsonObject,
        context: ToolContext,
        allowance: SearchAllowance,
    ): ToolOutcome {
        val query = args.stringArg("query")?.takeIf { it.isNotBlank() } ?: return ToolOutcome.Failed("query is required", retryable = true)
        if (!AGENT_EBAY_FOLLOW_UPS_ALLOWED && mentionsEbay(query)) return ebayRefusal()
        val generic =
            args
                .stringArg("generic_query")
                ?.trim()
                ?.takeIf { it.isNotBlank() && !it.equals(query.trim(), ignoreCase = true) }
                ?.takeIf { AGENT_EBAY_FOLLOW_UPS_ALLOWED || !mentionsEbay(it) }
                // "Sony electronics" says nothing the specific search doesn't: the generic search
                // has to name what the item is (Rich, Dec 25).
                ?.takeIf { saysWhatItIs(it, brand) }
        // Specific searches first, the main marketplaces before the search-only ones, then the
        // generic searches in the same order, as many as this call may spend.
        val order = AGENT_MARKETPLACES.entries.sortedBy { (key, _) -> if (key in SEARCH_ONLY_MARKETPLACES) 1 else 0 }
        val planned =
            listOfNotNull(query, generic)
                .flatMap { words -> order.map { (key, site) -> Triple(key, site, words) } }
                .let { it.take(maxSearches(it.size)) }
        // The marketplaces are searched at once: one at a time took 65 s on the Dec 25 phone run,
        // since each search can wait on Google to release its result links.
        val outcomes =
            coroutineScope {
                planned
                    .map { (key, site, words) ->
                        async {
                            val place = Platform.fromKey(key)?.displayName ?: key
                            key to runCatching { searchAndRecord(backend, spec.name, "$words site:$site", context, place = place, shownQuery = words, allowance = allowance) }.getOrNull()
                        }
                    }.awaitAll()
            }
        val failures = outcomes.count { it.second == null }
        val byMarketplace = linkedMapOf<String, List<Evidence>>()
        outcomes.forEach { (key, outcome) ->
            val ids =
                (outcome as? ToolOutcome.Ok)
                    ?.result
                    ?.asJsonObject
                    ?.getAsJsonArray("results")
                    ?.mapNotNull { it.asJsonObject.get("id")?.asString }
                    .orEmpty()
            val records = ids.mapNotNull { context.evidence.get(it) }
            byMarketplace[key] = (byMarketplace[key].orEmpty() + records).distinctBy { it.id }
        }
        if (failures == outcomes.size) return ToolOutcome.Failed("Every marketplace search failed", retryable = true)
        val found = byMarketplace.values.sumOf { it.size }
        val searched = planned.map { it.third }.distinct()
        val shown = searched.joinToString(" and ") { "\"${shortLabel(it)}\"" }
        val result = searchAllResult(shown, byMarketplace)
        val count = "$found result${if (found == 1) "" else "s"}"
        return ToolOutcome.Ok(result, "Searched every marketplace for $shown: $count")
    }
}

/**
 * The combined result, kept under [SEARCH_ALL_MAX_CHARS] so the harness never cuts it off
 * mid-record (it truncates tool results at 8,000 characters): snippets get shorter first,
 * then each marketplace keeps fewer results, so every marketplace still shows some.
 */
internal fun searchAllResult(
    query: String,
    byMarketplace: Map<String, List<Evidence>>,
): JsonObject {
    fun build(
        snippetChars: Int,
        perMarketplace: Int,
    ): JsonObject =
        JsonObject().apply {
            addProperty("query", query)
            add(
                "searches",
                JsonArray().apply {
                    byMarketplace.forEach { (key, records) ->
                        add(
                            JsonObject().apply {
                                addProperty("marketplace", key)
                                add("results", compactEvidenceJson(records.take(perMarketplace), snippetChars))
                                if (records.size > perMarketplace) addProperty("more_not_shown", records.size - perMarketplace)
                            },
                        )
                    }
                },
            )
        }
    val most = byMarketplace.values.maxOfOrNull { it.size } ?: 0
    val tries = SEARCH_ALL_SNIPPET_CHARS.map { it to most } + (most - 1 downTo 1).map { 0 to it }
    return tries
        .asSequence()
        .map { (chars, per) -> build(chars, per) }
        .firstOrNull { it.toString().length <= SEARCH_ALL_MAX_CHARS }
        ?: build(0, 1)
}

private const val SEARCH_ALL_MAX_CHARS = 7_500
private val SEARCH_ALL_SNIPPET_CHARS = listOf(200, 120, 60, 0)

/** `read_page(id)`: opens one listing through the user's page reader and records what it says. */
class ReadPageTool(
    private val reader: PageReaderService,
    private val readerKey: String,
    private val readerLabel: String,
    private val rejectionReason: (String) -> String?,
    /** Each page read, readable or not, for the Debug info's page list. */
    private val onOutcome: (PageReadOutcome) -> Unit = {},
    /** What one read costs; the in-app browser reads on the phone for nothing. */
    private val readCostUsd: Double = READ_COST_USD,
    /** True when eBay pages may be opened: only with the in-app browser ([EBAY_PAGES_IN_APP_BROWSER]). */
    private val readsEbay: Boolean = false,
    /** True for the in-app browser, which opens Poshmark, Etsy and Swappa pages too; cloud readers don't. */
    private val inAppBrowser: Boolean = false,
    /** An earlier read in this run that showed the page isn't a live listing, by address. */
    private val earlierFailedRead: (String) -> PageReadOutcome? = { null },
    /**
     * True when this run's earlier reads of [marketplace]'s live listings showed no price, as
     * [marketplaceShowsNoPrices] decides: its pages are then judged from their snippets, not opened.
     */
    private val noPricesOn: (marketplace: String) -> Boolean = { false },
) : AgentTool {
    override val spec =
        ToolSpec(
            name = "read_page",
            description =
                "Open one result by evidence id to read the listing itself: price, condition, sold status and " +
                    "what is included. Use it on the few results that decide the price.",
            parameters = Schema.obj(mapOf("id" to Schema.string("Evidence id, e.g. e7")), listOf("id")),
        )
    override val providerKey get() = "reader"
    override val costUsd get() = readCostUsd
    override val countsAsPageRead get() = true

    override fun progressLabel(args: JsonObject): String = "Opening a listing to check it"

    override suspend fun call(
        args: JsonObject,
        context: ToolContext,
    ): ToolOutcome {
        val id = args.stringArg("id") ?: return ToolOutcome.Failed("id is required", retryable = true)
        val record = context.evidence.get(id) ?: return ToolOutcome.Failed("No evidence with id $id", retryable = false)
        if (isSearchRedirect(record.url)) {
            // Google's encrypted link that the search provider couldn't resolve: no page to open.
            // Skipped, not failed, so no read slot is spent and the reader isn't turned off.
            return ToolOutcome.Skipped("That result's link couldn't be resolved to the listing page; judge it from its snippet")
        }
        if (!readsEbay && record.platform == "ebay") return ebayRefusal()
        if (!inAppBrowser && (record.platform in SEARCH_ONLY_MARKETPLACES || isSearchOnlyMarketplace(record.url))) {
            // A rule, not a failure: it costs nothing and doesn't count against the reader.
            return ToolOutcome.Skipped("${platformName(record)} pages aren't opened; judge the listing from its title, snippet and price.")
        }
        if (record.pageVerified) {
            // Already read in this run (by the first pass or an earlier read_page): opening it
            // again shows the same page and spends a read slot.
            return ToolOutcome.Skipped("That page was already read in this run and is a live listing. Judge it from what it showed.")
        }
        earlierFailedRead(record.url)?.let { earlier ->
            // Rich's Dec 28 run opened three gone Mercari pages and a gone Poshmark page twice.
            return ToolOutcome.Skipped("That page was already opened in this run: ${earlier.reason}. Judge it from that.")
        }
        val marketplace = platformName(record)
        if (noPricesOn(marketplace)) {
            // Rich's Jan 2 run opened ten Facebook Marketplace pages and none showed a price. A
            // rule, not a failure: no read slot is spent and the reader isn't turned off.
            return ToolOutcome.Skipped("$marketplace pages in this run show no price; judge this listing from its title and snippet.")
        }
        val text = reader.read(record.url, readerKey, PAGE_CHARS)
        val detail = reader.lastDiagnosis(record.url)
        if (text == null) {
            onOutcome(PageReadOutcome(marketplace, record.url, verified = false, reason = NOTHING_READ, unreadable = true, detail = detail))
            return ToolOutcome.Failed("$readerLabel could not open that page", retryable = true)
        }
        val reason = rejectionReason(text)
        val unreadable = isUnreadablePage(text)
        val pagePrice = pageDataPrice(text)
        onOutcome(PageReadOutcome(marketplace, record.url, verified = reason == null, reason = reason, unreadable = unreadable, pagePrice = pagePrice, detail = detail))
        val label = shortLabel(record.title, max = TITLE_LABEL_CHARS)
        if (unreadable) {
            // A blocked or sign-in page says nothing about the listing. Keep the search snippet
            // as it was: replacing it with the wall's text threw away the price the snippet showed.
            return ToolOutcome.Ok(unreadableResult(record), "Couldn't read the $marketplace listing \"$label\"")
        }
        // Keep the search snippet and add the page text, so a price shown in either can be
        // confirmed (see confirmedPrice).
        context.evidence.update(id) {
            // A price from the page's own listing data is as good as a search engine's price field.
            it.copy(snippet = it.snippet + "\n" + text, pageVerified = reason == null, price = it.price ?: pagePrice.takeIf { reason == null })
        }
        return ToolOutcome.Ok(pageResult(record, text.take(EXCERPT_CHARS), text, reason), "Opened the $marketplace listing \"$label\"")
    }

    private fun unreadableResult(record: Evidence): JsonObject =
        JsonObject().apply {
            addProperty("id", record.id)
            addProperty("live_listing", false)
            addProperty("problem", "The page couldn't be read (blocked or behind a sign-in). Judge it from its search snippet.")
        }

    private fun pageResult(
        record: Evidence,
        excerpt: String,
        text: String,
        reason: String?,
    ): JsonObject =
        JsonObject().apply {
            addProperty("id", record.id)
            addProperty("live_listing", reason == null)
            reason?.let { addProperty("problem", it) }
            add("dollar_amounts_in_page", JsonArray().apply { dollarAmounts(text).take(MAX_AMOUNTS).forEach { add(it) } })
            addProperty("mentions_sold", Regex("\\bsold\\b", RegexOption.IGNORE_CASE).containsMatchIn(text))
            addProperty("excerpt", excerpt)
        }

    private fun platformName(record: Evidence): String = record.platform?.let { Platform.fromKey(it)?.displayName } ?: "web"
}

/** The reason on a read that got no page back at all, which may work a second time. */
internal const val NOTHING_READ = "the reader returned nothing"

private fun ebayRefusal() =
    ToolOutcome.Failed(
        "eBay searches and page reads are not available to you. Use the eBay results already in the evidence.",
        retryable = false,
    )

/** USD per search call, from the worker's own per-call costs. */
internal fun searchCostUsd(provider: SearchProvider): Double =
    when (provider) {
        SearchProvider.SEARCHAPI -> 0.004
        SearchProvider.BRAVE -> 0.002
        SearchProvider.SERPER, SearchProvider.JINA -> 0.001
        SearchProvider.NONE -> 0.0
    }

/** The marketplace key for what the model wrote, accepting everyday names like "facebook". */
internal fun platformKeyFor(name: String?): String? {
    val key = name?.trim()?.lowercase() ?: return null
    return PLATFORM_ALIASES[key] ?: key
}

private val PLATFORM_ALIASES =
    mapOf(
        "facebook" to "fbmarket",
        "facebook marketplace" to "fbmarket",
        "fb" to "fbmarket",
        "fb marketplace" to "fbmarket",
    )

/**
 * Marketplaces the agent may search, by [Platform] key, with the `site:` scope for each. The
 * scopes match the standard searches' (listing pages only): a bare domain returned brand,
 * category and search pages that can't be priced from.
 */
internal val AGENT_MARKETPLACES: Map<String, String> =
    linkedMapOf(
        "mercari" to "mercari.com/us/item",
        "offerup" to "offerup.com/item",
        "fbmarket" to "facebook.com/marketplace/item",
        "craigslist" to CRAIGSLIST_LISTINGS,
        "poshmark" to "poshmark.com/listing",
        "etsy" to "etsy.com/listing",
        "swappa" to "swappa.com/listing/view",
    )

private const val RESULTS_PER_SEARCH = 8

/** Keeps a cap that is an exact multiple of a search's price from losing one search to rounding. */
private const val SEARCH_COST_ROUNDING = 1e-9
private const val QUERY_LABEL_CHARS = 60
private const val TITLE_LABEL_CHARS = 48
internal const val READ_COST_USD = 0.001
private const val PAGE_CHARS = 6_000
private const val EXCERPT_CHARS = 1_200
private const val MAX_AMOUNTS = 6
