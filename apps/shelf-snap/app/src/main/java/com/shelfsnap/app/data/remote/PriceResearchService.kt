package com.shelfsnap.app.data.remote

import android.content.Context
import android.util.Log
import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.shelfsnap.app.BuildConfig
import com.shelfsnap.app.data.local.localAiFailureMessage
import com.shelfsnap.app.data.model.Citation
import com.shelfsnap.app.data.model.Item
import com.shelfsnap.app.data.model.MarketComp
import com.shelfsnap.app.data.model.MarketQuery
import com.shelfsnap.app.data.model.MarketResearch
import com.shelfsnap.app.data.model.MarketResearchDebug
import com.shelfsnap.app.data.model.PageReadOutcome
import com.shelfsnap.app.data.model.Platform
import com.shelfsnap.app.data.model.RobustPriceStats
import com.shelfsnap.app.data.model.ServiceUsage
import com.shelfsnap.app.data.remote.agent.NOTHING_READ
import com.shelfsnap.app.data.remote.agent.parseWorkerResults
import com.shelfsnap.app.data.remote.agent.searchCostUsd
import com.shelfsnap.app.data.remote.search.GONE_LISTING_MARK
import com.shelfsnap.app.data.remote.search.PageReaderResolver
import com.shelfsnap.app.data.remote.search.PageReaderService
import com.shelfsnap.app.data.remote.search.ReaderProvider
import com.shelfsnap.app.data.remote.search.SEARCH_CALL_TIMEOUT_SECONDS
import com.shelfsnap.app.data.remote.search.SearchProvider
import com.shelfsnap.app.data.remote.search.WebSearchResolver
import com.shelfsnap.app.data.remote.search.WebSearchResult
import com.shelfsnap.app.data.remote.search.WebSearchService
import com.shelfsnap.app.data.remote.search.WebViewPageReader
import com.shelfsnap.app.data.remote.search.cleanResultUrl
import com.shelfsnap.app.data.remote.search.conditionFromSnippet
import com.shelfsnap.app.data.remote.search.isSearchRedirect
import com.shelfsnap.app.data.remote.search.listingScopeKey
import com.shelfsnap.app.data.remote.search.marketplaceKeyFromUrl
import com.shelfsnap.app.data.remote.search.parseListingDate
import com.shelfsnap.app.data.remote.search.readerOpensPage
import com.shelfsnap.app.util.ApiKeyValidator
import com.twobits.core.localmodels.DEFAULT_MAX_CONTEXT_TOKENS
import com.twobits.core.localmodels.LocalLlmModel
import com.twobits.debuglog.DebugLogEntry
import com.twobits.debuglog.DebugLogEntryType
import com.twobits.debuglog.DebugLogStore
import com.twobits.localai.LocalInferenceMemoryGuard
import com.twobits.localai.withLocalLlmEngine
import com.twobits.webresearch.BOT_CHECK_PHRASES
import com.twobits.webresearch.pageDataPrice
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import javax.inject.Singleton

/** Outcome of a price-research run; [error] is non-null on failure. */
data class PriceResearchResult(
    val research: MarketResearch = MarketResearch(),
    /** Suggested overall asking price (USD), or null if not produced. */
    val suggestedValue: Double? = null,
    val error: String? = null,
    /** True when live web-search evidence was available; false means AI training data only. */
    val hasWebEvidence: Boolean = false,
)

/** What the web-search step produced: results plus the provider and any failure. */
data class SearchEvidence(
    val results: List<WebSearchResult> = emptyList(),
    /** [SearchProvider.key] used, or "" when search was disabled. */
    val providerKey: String = "",
    /** Non-null when the search call itself failed. */
    val error: String? = null,
    /** [SearchProvider.key]s whose every search failed in this run, even on a second try. */
    val downProviderKeys: Set<String> = emptySet(),
    /** Per-query provenance log for the Market tab's Debug panel. */
    val queries: List<MarketQuery> = emptyList(),
    /** How many result pages were opened via the Jina Reader for richer evidence. */
    val pagesRead: Int = 0,
    /**
     * Total Jina Reader calls actually made, including ones that didn't pass
     * [looksLikeConfirmedListing] and so aren't counted in [pagesRead]. This is the real
     * page-read API call count; [pagesRead] is an evidence-quality count, not a call count.
     */
    val readAttempts: Int = 0,
    /**
     * Total real marketplace postings found across every search query, summed as each query
     * lands (pre-dedup). Not the same number as `results.size` — that's the final deduped,
     * round-robin-capped evidence set. This field exists so a progress display can report the
     * same running number throughout a run instead of switching metrics partway through.
     */
    val legitResultsFound: Int = 0,
    /**
     * Total Jina Reader read slots targeted this run (marketplace count × READS_PER_MARKETPLACE),
     * 0 when reading didn't run. Paired with [pagesRead] for an "X/Y verified" display.
     */
    val pagesTarget: Int = 0,
    /** Web-search phase duration (millis). */
    val searchMs: Long = 0L,
    /** Page-reading phase duration (millis). */
    val readMs: Long = 0L,
    /**
     * True when this run really got completed-sale data: at least one result a provider proved
     * sold. False means every price found is an asking price. A provider's type is not enough:
     * SearchAPI's eBay sold filter stopped working in mid-2026 and now returns active listings.
     */
    val soldCapable: Boolean = false,
    /** Every Jina Reader page-open attempt, verified or rejected-with-reason. See [PageReadOutcome]. */
    val pageOutcomes: List<PageReadOutcome> = emptyList(),
)

private data class SearchAttempt(
    val provider: SearchProvider,
    val query: String,
    val results: List<WebSearchResult> = emptyList(),
    val error: String? = null,
)

/**
 * False when [title] shares none of the words that name [item] (see [productWords]) and doesn't
 * hold its model, so the result is about something else. Lenient by design: one shared word, even
 * as the start of a longer one ("remotes"), is enough, and an item with no such words lets every
 * title in.
 */
internal fun titleLooksRelated(
    title: String,
    item: Item,
): Boolean {
    val words = productWords(item)
    if (words.isEmpty()) return true
    val text = title.lowercase()
    val model = item.model.trim().lowercase()
    // At the start of a word: "remotes" names a remote, but "Swappa" doesn't name an app.
    return (model.isNotEmpty() && model in text) || words.any { Regex("\\b" + Regex.escape(it.removeSuffix("s"))).containsMatchIn(text) }
}

/** True when there was at least one search and every one of them failed. */
private fun List<SearchAttempt>.allFailed(): Boolean = isNotEmpty() && all { it.error != null }

/**
 * A plain sentence for a run whose every search failed, by provider, or null when any search got
 * an answer (an answer with no results isn't an outage). The Market tab showed only "timeout" on
 * the Dec 28 run, which said neither which service failed nor what to do.
 *
 * @param attempts each search's provider and its error, null when it got an answer.
 */
internal fun searchOutageMessage(attempts: List<Pair<SearchProvider, String?>>): String? {
    if (attempts.isEmpty() || attempts.any { it.second == null }) return null
    val byProvider = attempts.groupBy({ it.first }, { it.second.orEmpty() })
    val timedOut = byProvider.filterValues { errors -> errors.all(::isTimeoutError) }.keys
    val names = byProvider.keys.map { it.displayName }
    val who = names.joinToString(" and ")
    val count = attempts.size
    val searches = if (count == 1) "search" else "all $count searches"
    val what =
        when {
            timedOut.size == byProvider.size -> "$who didn't answer $searches in time (each waits $SEARCH_CALL_TIMEOUT_SECONDS s)."
            else -> {
                val reason =
                    byProvider.values
                        .flatten()
                        .firstOrNull { !isTimeoutError(it) }
                        .orEmpty()
                "$who turned down $searches ($reason)."
            }
        }
    val next =
        if (byProvider.size == 1) {
            "No other search service is on. Try again, or turn on another one in Settings → Services."
        } else {
            "Try again, or check these services in Settings → Services."
        }
    return "$what $next"
}

/** True for the error OkHttp gives when a call runs out of time. */
private fun isTimeoutError(error: String): Boolean = error.equals("timeout", ignoreCase = true) || error.contains("timed out", ignoreCase = true)

/**
 * Pages shorter than this are bot checks, sign-in walls or empty shells, not listings: eBay pages
 * read through Jina came back at 155 characters in a phone test, every time.
 */
private const val MIN_READABLE_PAGE_CHARS = 300

/** Unrecognized result links kept per query for the Debug info. */
private const val MAX_UNRECOGNIZED_URLS = 3

/**
 * True when a page reader's text is too short to be the listing itself (blocked or signed out).
 * A page whose own listing data gave a price was read, however little text it shows.
 */
internal fun isUnreadablePage(text: String): Boolean =
    pageDataPrice(text) == null &&
        !text.trimStart().startsWith(GONE_LISTING_MARK) &&
        (text.trim().length < MIN_READABLE_PAGE_CHARS || looksLikeBotCheck(text))

/**
 * A short page with a bot check's words and no listing price: the site blocked the read. Now that
 * the in-app browser opens eBay pages (Dec 26), eBay's "Pardon Our Interruption" page counts as
 * blocked, not as a listing read with no price.
 */
internal fun looksLikeBotCheck(text: String): Boolean =
    text.trim().length < BOT_CHECK_PAGE_CHARS &&
        pageDataPrice(text) == null &&
        text.lowercase().let { page -> BOT_CHECK_PHRASES.any { it in page } }

private const val BOT_CHECK_PAGE_CHARS = 2_000

/**
 * Fills in [WebSearchResult.platformKey] from the URL when the provider didn't supply one.
 *
 * Serper/Jina/Brave return bare title+url+snippet, so without this every result from them
 * looks like a non-marketplace page — they could never satisfy a per-provider posting quota
 * nor contribute a comparable listing. Structured providers already set the key, so theirs
 * is left alone.
 */
internal fun WebSearchResult.withBackfilledPlatform(query: String = ""): WebSearchResult {
    // Any provider can hand back a search engine's redirect link; use the listing's own address.
    // When the link can't be decoded, a listing-path site: scope still says which marketplace
    // the result is on, so it isn't thrown away as "not a listing".
    val direct = cleanResultUrl(url)
    val key = platformKey ?: marketplaceKeyFromUrl(direct) ?: listingScopeKey(query)?.takeIf { isSearchRedirect(direct) }
    return copy(url = direct, platformKey = key)
}

/**
 * Produces resale price guidance for an item.
 *
 * Pipeline:
 *  1. (optional) gather comparable-listing evidence via the user's [WebSearchService]
 *     (Brave / DuckDuckGo), gated by a search API key.
 *  2. ask the OpenAI Chat Completions API to synthesize the evidence (plus the item's
 *     own attributes) into per-platform suggested prices, comparable comps, and cited
 *     sources as structured JSON.
 *
 * Web search is best-effort: if it's disabled or fails, the model still produces an
 * estimate from its own knowledge, and the result is labelled accordingly.
 */
@Singleton
class PriceResearchService
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val searchResolver: WebSearchResolver,
        private val pageReaderResolver: PageReaderResolver,
        private val debugLogStore: DebugLogStore,
    ) {
        private val client =
            OkHttpClient
                .Builder()
                .connectTimeout(30, TimeUnit.SECONDS)
                .readTimeout(60, TimeUnit.SECONDS)
                .build()

        private val gson = Gson()
        private val json = "application/json; charset=utf-8".toMediaType()

        /**
         * Researches [item]'s resale value.
         *
         * @param openAiKey OpenAI API key (required for BYOK; pass the RevenueCat user ID for Pro).
         * @param searchProviders list of (provider, key) pairs used to gather evidence; empty disables web search.
         * @param readerProvider which backend opens the top result pages for richer evidence.
         * @param readerKey [readerProvider]'s API key; null/blank skips page reading.
         * @param model OpenAI model to use for price synthesis; defaults to [MODEL].
         * @param openAiBaseUrl Override to route LLM calls through the TwoBits Worker proxy.
         * @param openAiAuthHeader Override auth header (defaults to "Bearer $openAiKey").
         * @param workerSearchUrl When non-null, web evidence is gathered via the Worker's
         *   managed search endpoint instead of calling Jina/Brave directly.
         * @param workerAuthHeader Auth header for [workerSearchUrl] calls.
         * @param onProgress Fired as search queries, page reads, and synthesis happen, so the
         *   UI can show live status instead of an opaque spinner. Purely informational — a slow
         *   or absent collector never affects the research itself. May be invoked from multiple
         *   concurrent coroutines (queries and marketplace reads run in parallel); each call
         *   carries a full snapshot so the collector can just replace its state.
         */
        suspend fun research(
            item: Item,
            openAiKey: String,
            searchProviders: List<Pair<SearchProvider, String>> = emptyList(),
            readerProvider: ReaderProvider? = null,
            readerKey: String? = null,
            model: String = MODEL,
            openAiBaseUrl: String = "https://api.openai.com",
            openAiAuthHeader: String = "Bearer $openAiKey",
            workerSearchUrl: String? = null,
            workerAuthHeader: String? = null,
            onProgress: (ResearchProgress) -> Unit = {},
        ): PriceResearchResult =
            withContext(Dispatchers.IO) {
                val totalStart = System.currentTimeMillis()
                // Skip key validation when routing through the Worker proxy.
                if (openAiBaseUrl == "https://api.openai.com" && !ApiKeyValidator.isValid(openAiKey)) {
                    return@withContext PriceResearchResult(error = ERROR_INVALID_KEY)
                }

                // Step 1 — best-effort web evidence (search, then optionally read pages).
                val evidence =
                    gatherSeedEvidence(item, searchProviders, readerProvider, readerKey, workerSearchUrl, workerAuthHeader, onProgress)

                // Step 2 — synthesize via the model.
                synthesizeFromEvidence(
                    item = item,
                    evidence = evidence,
                    model = model,
                    openAiBaseUrl = openAiBaseUrl,
                    openAiAuthHeader = openAiAuthHeader,
                    readerProvider = readerProvider,
                    totalStart = totalStart,
                    onProgress = onProgress,
                )
            }

        /**
         * Runs today's fixed searches (and page reads) for [item] and returns what they found. The
         * Deep research agent uses this as its seed, so it starts from at least today's evidence.
         * Uses the worker's managed search when [workerSearchUrl] and [workerAuthHeader] are set.
         */
        suspend fun gatherSeedEvidence(
            item: Item,
            searchProviders: List<Pair<SearchProvider, String>> = emptyList(),
            readerProvider: ReaderProvider? = null,
            readerKey: String? = null,
            workerSearchUrl: String? = null,
            workerAuthHeader: String? = null,
            onProgress: (ResearchProgress) -> Unit = {},
            // Deep research counts these searches against its run's cost cap: the extras are
            // dropped when the first round would cost more than this.
            maxSearchUsd: Double? = null,
        ): SearchEvidence =
            withContext(Dispatchers.IO) {
                if (workerSearchUrl != null && workerAuthHeader != null) {
                    gatherWorkerEvidence(item, workerSearchUrl, workerAuthHeader, onProgress, maxSearchUsd)
                } else {
                    gatherEvidence(item, searchProviders, readerProvider, readerKey, onProgress, maxSearchUsd)
                }
            }

        /**
         * Today's one-shot synthesis: one model call turns [evidence] into comps and prices. Also the
         * Deep research fallback when the agent's model call fails partway.
         */
        suspend fun synthesizeFromEvidence(
            item: Item,
            evidence: SearchEvidence,
            model: String = MODEL,
            openAiBaseUrl: String = "https://api.openai.com",
            openAiAuthHeader: String,
            readerProvider: ReaderProvider? = null,
            totalStart: Long = System.currentTimeMillis(),
            // False when Deep research falls back to this call and logs the run's totals itself.
            logRunSummary: Boolean = true,
            onProgress: (ResearchProgress) -> Unit = {},
        ): PriceResearchResult =
            withContext(Dispatchers.IO) {
                onProgress(
                    ResearchProgress(
                        phase = ResearchProgress.Phase.SYNTHESIZING,
                        detail = "Reviewing evidence and estimating a price",
                        queriesRun = evidence.queries.size,
                        // Same running total shown throughout the search phase — not
                        // evidence.results.size, which is the final deduped/capped set and
                        // would otherwise make the "found" count jump to a different number
                        // right as this phase starts.
                        resultsFound = evidence.legitResultsFound,
                        pagesConfirmed = evidence.pagesRead,
                        pagesTarget = evidence.pagesTarget,
                    ),
                )

                // Step 2 — synthesize via the model.
                val synthesisStart = System.currentTimeMillis()
                val synthesisPromptSnippet = buildSystemPrompt(item).take(800)
                var httpStatus: Int? = null
                var tokens = 0 to 0
                val result =
                    runCatching {
                        val requestBody = buildRequest(item, evidence, model)
                        val endpoint = if (isResponsesModel(model)) "v1/responses" else "v1/chat/completions"
                        val request =
                            Request
                                .Builder()
                                .url("$openAiBaseUrl/$endpoint")
                                .addHeader("Authorization", openAiAuthHeader)
                                .addHeader("X-TwoBits-App", "shelfsnap")
                                .addHeader("X-TwoBits-Op", "price-research")
                                .addHeader("Content-Type", "application/json")
                                .post(gson.toJson(requestBody).toRequestBody(json))
                                .build()

                        client.newCall(request).execute().use { response ->
                            val body = response.body?.string().orEmpty()
                            httpStatus = response.code
                            tokens = parseOpenAiUsage(body)
                            if (!response.isSuccessful) {
                                Log.w(TAG, "Pricing request failed: HTTP ${response.code}")
                                return@use PriceResearchResult(error = friendlyHttpError(response.code))
                            }
                            parseResponse(body, evidence, isResponsesModel(model))
                        }
                    }.getOrElse { e ->
                        Log.w(TAG, "Pricing request threw ${e.javaClass.simpleName}")
                        PriceResearchResult(error = friendlyNetworkError(e))
                    }
                val now = System.currentTimeMillis()
                // The synthesis call was the one research call missing from the debug log, so
                // a run that only reached search looked the same as one that priced the item.
                debugLogStore.record(
                    DebugLogEntry(
                        timestampMs = now,
                        type = DebugLogEntryType.AI_CALL,
                        op = "market-research-synthesize",
                        endpoint = openAiBaseUrl,
                        model = model,
                        requestSummary = "${evidence.results.size} results · ${tokens.first} tokens in, ${tokens.second} out",
                        success = result.error == null,
                        httpStatus = httpStatus,
                        responseSnippet = result.error ?: "${result.research.comps.size} comps",
                        durationMs = now - synthesisStart,
                    ),
                )
                val usage =
                    UsageTally().apply {
                        addEvidence(evidence, readerProvider?.readerLabel)
                        add("OpenAI", failed = if (result.error != null) 1 else 0, inputTokens = tokens.first, outputTokens = tokens.second)
                    }
                if (logRunSummary) recordRunSummary("market-research-summary", usage.list(), now - totalStart)

                // Attach transparency detail to a successful run.
                if (result.error == null) {
                    // Every outbound call this run actually made: one per search query, one per
                    // reader page (attempted, not just confirmed — a rejected read still cost a
                    // call), and the synthesis call itself.
                    val totalApiCalls = evidence.queries.size + evidence.readAttempts + 1
                    val servicesUsed =
                        (
                            evidence.queries.map { it.label } +
                                listOfNotNull(
                                    if (evidence.readAttempts > 0) "${readerProvider?.displayName ?: "Page"} Reader" else null,
                                ) +
                                listOf("OpenAI")
                        ).distinct()
                    Log.i(
                        TAG,
                        "Research complete: $totalApiCalls API calls (${servicesUsed.joinToString()}) in ${now - totalStart}ms",
                    )
                    val debug =
                        MarketResearchDebug(
                            appVersion = BuildConfig.VERSION_NAME,
                            queries = evidence.queries,
                            pagesRead = evidence.pagesRead,
                            pageOutcomes = evidence.pageOutcomes,
                            totalApiCalls = totalApiCalls,
                            servicesUsed = servicesUsed,
                            searchMs = evidence.searchMs,
                            readMs = evidence.readMs,
                            synthesisMs = now - synthesisStart,
                            totalMs = now - totalStart,
                            synthesisPrompt = synthesisPromptSnippet,
                            serviceUsage = usage.list(),
                        )
                    result.copy(research = result.research.copy(debug = debug))
                } else {
                    result
                }
            }

        /**
         * Local counterpart to [research]: identical web-search evidence gathering (the same
         * [gatherEvidence] used for BYOK/Pro — search is plain HTTP against SearchAPI/Serper/
         * Jina/Brave, entirely decoupled from which LLM does the synthesis), but the synthesis
         * step runs on an on-device Gemma model via [LiteRtLmEngine] instead of calling OpenAI.
         *
         * The evidence payload is trimmed harder than [buildRequest]'s (fewer results, shorter
         * snippets) since on-device models here run with a much smaller context window than
         * gpt-5-mini — sending the same ~12-result/2200-char-snippet payload risked silently
         * truncating mid-JSON and producing an unparseable response instead of a real estimate.
         */
        suspend fun researchLocal(
            item: Item,
            modelFile: File,
            searchProviders: List<Pair<SearchProvider, String>> = emptyList(),
            readerProvider: ReaderProvider? = null,
            readerKey: String? = null,
            onProgress: (ResearchProgress) -> Unit = {},
        ): PriceResearchResult =
            withContext(Dispatchers.IO) {
                val totalStart = System.currentTimeMillis()
                val evidence = gatherEvidence(item, searchProviders, readerProvider, readerKey, onProgress)

                onProgress(
                    ResearchProgress(
                        phase = ResearchProgress.Phase.SYNTHESIZING,
                        detail = "Reviewing evidence and estimating a price",
                        queriesRun = evidence.queries.size,
                        resultsFound = evidence.legitResultsFound,
                        pagesConfirmed = evidence.pagesRead,
                        pagesTarget = evidence.pagesTarget,
                    ),
                )

                val synthesisStart = System.currentTimeMillis()
                val systemPrompt = buildSystemPrompt(item)
                // Recorded — and awaited — immediately before the risky native call below, not
                // after: a native crash or low-memory kill in LiteRT-LM's synthesis step ends the
                // process with zero chance for any Kotlin try/catch to run, so this entry already
                // being safely on disk is the only way to later see, from the AI call log alone,
                // that a local synthesis was in flight when it died — evidence-gathering (queries,
                // page reads) already succeeded by this point and would show as OK right before
                // it. The "market-research-engine-loaded" entry below then splits that window in
                // two: a death before it is the model load, a death after it is the synthesis
                // call itself. Same pattern as LocalVisionService's vision-analyze-start.
                debugLogStore.record(
                    DebugLogEntry(
                        timestampMs = synthesisStart,
                        type = DebugLogEntryType.AI_CALL,
                        op = "market-research-start",
                        startMarker = true,
                        endpoint = "on-device",
                        model = modelFile.name,
                        requestSummary = LocalInferenceMemoryGuard.snapshot(context)?.summary() ?: "mem=unknown",
                        success = true,
                    ),
                )
                val result =
                    runCatching {
                        val (localMaxResults, localMaxSnippetChars) = localEvidenceLimits(modelFile.name)
                        val userMessage =
                            gson.toJson(
                                buildUserPayload(
                                    item,
                                    evidence,
                                    maxResults = localMaxResults,
                                    maxSnippetChars = localMaxSnippetChars,
                                ),
                            )
                        withLocalLlmEngine(context, modelFile, systemInstruction = systemPrompt) { engine ->
                            debugLogStore.record(
                                DebugLogEntry(
                                    timestampMs = System.currentTimeMillis(),
                                    type = DebugLogEntryType.AI_CALL,
                                    op = "market-research-engine-loaded",
                                    startMarker = true,
                                    endpoint = "on-device",
                                    model = modelFile.name,
                                    requestSummary =
                                        "${engine.loadSummary} · " +
                                            (LocalInferenceMemoryGuard.snapshot(context)?.summary() ?: "mem=unknown"),
                                    success = true,
                                    durationMs = System.currentTimeMillis() - synthesisStart,
                                ),
                            )
                            val text = engine.generate(userMessage)
                            debugLogStore.record(
                                DebugLogEntry(
                                    timestampMs = System.currentTimeMillis(),
                                    type = DebugLogEntryType.AI_CALL,
                                    op = "market-research-synthesize",
                                    endpoint = "on-device",
                                    model = modelFile.name,
                                    success = true,
                                    responseSnippet = "${text.length} chars",
                                    durationMs = System.currentTimeMillis() - synthesisStart,
                                ),
                            )
                            parseContentJson(text, evidence)
                        }
                    }.getOrElse { e ->
                        Log.w(TAG, "Local price research failed: ${e.javaClass.simpleName}: ${e.message}")
                        debugLogStore.record(
                            DebugLogEntry(
                                timestampMs = System.currentTimeMillis(),
                                type = DebugLogEntryType.AI_CALL,
                                op = "market-research-synthesize",
                                endpoint = "on-device",
                                model = modelFile.name,
                                success = false,
                                responseSnippet = "${e.javaClass.simpleName}: ${e.message}",
                                stackTrace = e.stackTraceToString(),
                            ),
                        )
                        PriceResearchResult(
                            error = localAiFailureMessage(e, genericMessage = "On-device market research failed. Try Pro or BYOK instead."),
                        )
                    }
                val now = System.currentTimeMillis()
                val localUsage =
                    UsageTally().apply {
                        addEvidence(evidence, readerProvider?.readerLabel)
                        add("On-device model", failed = if (result.error != null) 1 else 0)
                    }
                recordRunSummary("market-research-summary", localUsage.list(), now - totalStart)

                if (result.error == null) {
                    val debug =
                        MarketResearchDebug(
                            appVersion = BuildConfig.VERSION_NAME,
                            queries = evidence.queries,
                            pagesRead = evidence.pagesRead,
                            pageOutcomes = evidence.pageOutcomes,
                            totalApiCalls = evidence.queries.size + evidence.readAttempts,
                            servicesUsed =
                                (
                                    evidence.queries.map { it.label } +
                                        listOfNotNull(
                                            if (evidence.readAttempts > 0) "${readerProvider?.displayName ?: "Page"} Reader" else null,
                                        ) +
                                        listOf("On-device Gemma")
                                ).distinct(),
                            searchMs = evidence.searchMs,
                            readMs = evidence.readMs,
                            synthesisMs = now - synthesisStart,
                            totalMs = now - totalStart,
                            synthesisPrompt = systemPrompt.take(800),
                            serviceUsage = localUsage.list(),
                        )
                    result.copy(research = result.research.copy(debug = debug))
                } else {
                    result
                }
            }

        /**
         * One more try at Google redirect links still unresolved after all the searches ran: by
         * then Google has usually released them. A phone run on Dec 24 still showed one
         * `google.com/goto` link under Craigslist, whose search isn't scoped to listing pages, so
         * nothing else could place it.
         */
        private suspend fun resolveLeftoverRedirects(
            attempts: List<SearchAttempt>,
            services: List<Pair<WebSearchService, String>>,
        ): List<SearchAttempt> {
            val resolved = mutableMapOf<String, String>()
            services.forEach { (service, key) ->
                val leftover =
                    attempts
                        .filter { it.provider == service.provider }
                        .flatMap { it.results }
                        .map { it.url }
                        .filter(::isSearchRedirect)
                        .distinct()
                if (leftover.isNotEmpty()) {
                    resolved.putAll(runCatching { service.resolveLater(leftover, key) }.getOrDefault(emptyMap()))
                }
            }
            if (resolved.isEmpty()) return attempts
            return attempts.map { attempt ->
                attempt.copy(
                    results =
                        attempt.results.map { result ->
                            resolved[result.url]?.let { result.copy(url = it, platformKey = null).withBackfilledPlatform(attempt.query) } ?: result
                        },
                )
            }
        }

        private suspend fun gatherEvidence(
            item: Item,
            providers: List<Pair<SearchProvider, String>>,
            readerProvider: ReaderProvider?,
            readerKey: String?,
            onProgress: (ResearchProgress) -> Unit,
            maxSearchUsd: Double? = null,
        ): SearchEvidence {
            val services =
                providers.mapNotNull { (provider, key) ->
                    searchResolver.resolve(provider)?.let { it to key }
                }
            if (services.isEmpty()) return SearchEvidence()

            val basePlan = buildSearchQueryPlan(item)
            val seen = mutableSetOf<String>()
            val merged = mutableListOf<WebSearchResult>()
            val queryLog = mutableListOf<MarketQuery>()
            var lastError: String? = null
            val primaryProviderKey =
                services
                    .first()
                    .first.provider.key

            // Phase 1 — search. SearchAPI and Serper both honor site: reliably (SearchAPI
            // additionally maps eBay onto a real completed-sales engine), so whichever of them
            // is enabled — either or both — runs the marketplace-targeted core queries (eBay,
            // Mercari, OfferUp, Craigslist, Facebook Marketplace). Jina would just re-run the
            // identical core query for a worse result (it silently drops site: and returns eBay
            // error pages), so it skips core when a site:-honoring provider is available and
            // spends its calls on the
            // broadening queries instead — genuinely different evidence rather than a redundant
            // search. Without SearchAPI or Serper enabled, every non-Brave provider runs core
            // itself, since it's the only evidence source for that marketplace at all.
            //
            // Whichever providers run core, all of them keep going through the broadening
            // queries only until they've found enough real marketplace postings. The original
            // implementation fired the full (query × provider) cartesian product concurrently:
            // with 5 queries and 3 providers that is 15 billed calls, every provider answering
            // the *same* query, merged set capped at MAX_SEARCH_RESULTS anyway — most of what
            // was paid for was discarded. An earlier attempt at fixing this applied the same
            // early-stop quota to every query including the marketplace-targeted ones — but
            // "ebay." matches broadly, so a provider often satisfied the whole quota off the
            // *first* query and never even tried Mercari or OfferUp, leaving every result from
            // one marketplace; core queries are now unconditional for whichever provider(s)
            // are responsible for them. Providers are queried in parallel with each other
            // (independent vendors, so wall-clock still collapses to the slowest single
            // provider) but each provider's own queries run in sequence so its quota can
            // short-circuit the broadening tail.
            //
            // Brave is the exception, but only when a site:-honoring provider is actually
            // available: it has no site: advantage and no dedicated engine, so it isn't worth
            // its cost/latency once SearchAPI/Serper already found enough. In that case it runs
            // as a genuine fallback — held back until the rest finish, then fired (generic,
            // unfiltered queries only) only if they came up thin. Without a site:-honoring
            // provider at all, Brave is a primary source same as everyone else (no "better
            // option" to defer to), so it joins the immediate group and runs core too.
            val hasSiteFilterProvider = services.any { it.first.provider.honorsSiteFilter }
            val (braveServices, otherServices) = services.partition { it.first.provider == SearchProvider.BRAVE }
            val immediateServices = if (hasSiteFilterProvider) otherServices else services
            val deferredBraveServices = if (hasSiteFilterProvider) braveServices else emptyList()
            // Every service that runs the first round pays for each of its searches.
            val usdPerSearch =
                immediateServices
                    .filter { (service, _) -> service.provider.honorsSiteFilter || !hasSiteFilterProvider }
                    .sumOf { (service, _) -> searchCostUsd(service.provider) }
            val queryPlan = basePlan.withinSearchBudget(usdPerSearch, maxSearchUsd)
            // Queries run concurrently (within a provider's core queries, and across providers),
            // so these need to be safe for concurrent increment — plain vars would race.
            val queriesRun = AtomicInteger(0)
            val resultsFound = AtomicInteger(0)
            val onQueryDone: (SearchProvider, String, Int) -> Unit = { provider, query, resultCount ->
                queriesRun.incrementAndGet()
                resultsFound.addAndGet(resultCount)
                onProgress(
                    ResearchProgress(
                        phase = ResearchProgress.Phase.SEARCHING,
                        detail = "${provider.displayName} — ${queryTargetLabel(query)}",
                        queriesRun = queriesRun.get(),
                        resultsFound = resultsFound.get(),
                    ),
                )
            }
            val searchStart = System.currentTimeMillis()
            val immediateAttempts: List<List<SearchAttempt>> =
                coroutineScope {
                    immediateServices
                        .map { (service, key) ->
                            val runsCore = service.provider.honorsSiteFilter || !hasSiteFilterProvider
                            // structuredExtra (eBay's for-sale query) is only relevant to a
                            // provider whose eBay query would otherwise be sold-only by a hard
                            // API filter — that's SearchAPI alone. Every other provider's eBay
                            // query in `core` is plain Google and already returns both.
                            val core =
                                when {
                                    !runsCore -> emptyList()
                                    service.provider.suppliesStructuredListings -> queryPlan.mandatory
                                    else -> queryPlan.core + queryPlan.extraSites + queryPlan.generic
                                }
                            async {
                                runProviderQueries(
                                    service = service,
                                    key = key,
                                    core = core,
                                    broadening = queryPlan.broadening,
                                    onQueryDone = onQueryDone,
                                )
                            }
                        }.map { it.await() }
                }
            // Distinct URLs, not raw occurrences: the same listing can come back from more than
            // one provider or query (SearchAPI and Serper both surfacing the same eBay item,
            // say), and counting each repeat toward the threshold could suppress Brave even
            // though the actual amount of distinct evidence is still thin.
            val immediateLegitPostings =
                immediateAttempts
                    .flatten()
                    .flatMap { it.results }
                    .filter { it.platformKey != null }
                    .map { it.url }
                    .distinct()
                    .size
            // A provider whose every search failed is down for this run (a Dec 28 phone run had
            // all twelve Serper searches time out). The marketplace searches it was responsible
            // for move to a provider that is still answering, rather than being lost.
            val downProviders =
                immediateServices
                    .zip(immediateAttempts)
                    .filter { (_, attempts) -> attempts.allFailed() }
                    .map { (service, _) -> service.first.provider }
                    .toSet()
            immediateServices.filter { it.first.provider in downProviders }.forEach { it.first.resetConnections() }
            val siteProvidersDown =
                hasSiteFilterProvider &&
                    services.filter { it.first.provider.honorsSiteFilter }.all { it.first.provider in downProviders }
            val fullCore = queryPlan.core + queryPlan.extraSites + queryPlan.generic

            // What the recovery searches below may spend: the seed allowance less the searches
            // that got an answer. Providers bill answered searches, so failed ones aren't counted.
            fun affordable(
                provider: SearchProvider,
                queries: List<String>,
                spent: List<List<SearchAttempt>>,
            ): List<String> {
                val cost = searchCostUsd(provider)
                if (maxSearchUsd == null || cost <= 0.0) return queries
                val used = spent.flatten().filter { it.error == null }.sumOf { searchCostUsd(it.provider) }
                return queries.take(((maxSearchUsd - used) / cost + SEARCH_BUDGET_ROUNDING).toInt().coerceIn(0, queries.size))
            }
            val backupAttempts: List<List<SearchAttempt>> =
                if (siteProvidersDown) {
                    coroutineScope {
                        immediateServices
                            .filter { (service, _) -> !service.provider.honorsSiteFilter && service.provider !in downProviders }
                            .map { (service, key) ->
                                async {
                                    val queries = affordable(service.provider, fullCore, immediateAttempts)
                                    runProviderQueries(service, key, core = queries, broadening = emptyList(), onQueryDone = onQueryDone)
                                }
                            }.map { it.await() }
                    }
                } else {
                    emptyList()
                }
            val braveAttempts: List<List<SearchAttempt>> =
                if (deferredBraveServices.isNotEmpty() && (siteProvidersDown || immediateLegitPostings < BRAVE_FALLBACK_THRESHOLD)) {
                    coroutineScope {
                        deferredBraveServices
                            .map { (service, key) ->
                                async {
                                    // With the site: providers down, Brave is the main search, and
                                    // its marketplace and broadening searches share what's left.
                                    val (core, broadening) =
                                        if (siteProvidersDown) {
                                            val allowed = affordable(service.provider, fullCore + queryPlan.broadening, immediateAttempts + backupAttempts).size
                                            fullCore.take(allowed) to queryPlan.broadening.take((allowed - fullCore.size).coerceAtLeast(0))
                                        } else {
                                            emptyList<String>() to queryPlan.broadening
                                        }
                                    runProviderQueries(service = service, key = key, core = core, broadening = broadening, onQueryDone = onQueryDone)
                                }
                            }.map { it.await() }
                    }
                } else {
                    emptyList()
                }
            // No other provider answered either: try the ones that were down once more, on a fresh
            // connection, with one search first so a provider that is really down costs one wait.
            val retryAttempts: List<List<SearchAttempt>> =
                if (downProviders.isNotEmpty() && (immediateAttempts + backupAttempts + braveAttempts).all { it.allFailed() }) {
                    // The providers retry at once, so what's left is shared out before any starts:
                    // each takes the searches it can pay for from what the ones before it left.
                    val spentSoFar = mutableListOf<List<SearchAttempt>>().apply { addAll(immediateAttempts + backupAttempts + braveAttempts) }
                    val plans =
                        immediateServices
                            .zip(immediateAttempts)
                            .filter { (service, _) -> service.first.provider in downProviders }
                            .map { (service, attempts) ->
                                val queries = affordable(service.first.provider, attempts.map { it.query }, spentSoFar)
                                // Counted as if answered, so the next provider's share leaves room for these.
                                spentSoFar.add(queries.map { SearchAttempt(service.first.provider, it) })
                                service to queries
                            }
                    coroutineScope {
                        plans
                            .map { (service, queries) -> async { retryOnFreshConnection(service.first, service.second, queries, onQueryDone) } }
                            .map { it.await() }
                    }
                } else {
                    emptyList()
                }
            val perProviderAttempts: List<List<SearchAttempt>> = immediateAttempts + backupAttempts + braveAttempts + retryAttempts
            val allAttempts = resolveLeftoverRedirects(perProviderAttempts.flatten(), services)
            for (attempt in allAttempts) {
                queryLog.add(
                    MarketQuery(
                        label = attempt.provider.displayName,
                        query = attempt.query,
                        resultCount = attempt.results.size,
                        legitResultCount = attempt.results.count { it.platformKey != null },
                        error = attempt.error,
                        unrecognizedUrls =
                            attempt.results
                                .filter { it.platformKey == null }
                                .map { it.url }
                                .take(MAX_UNRECOGNIZED_URLS)
                                .ifEmpty { null },
                    ),
                )
            }
            // Merge across providers preferring real marketplace postings, so the capped
            // evidence set isn't crowded out by blog posts and unrelated shop pages that
            // happened to be returned first. Real postings are interleaved round-robin across
            // marketplaces rather than concatenated in provider/query order: a single provider
            // can return a full page of eBay results before its Mercari/OfferUp queries even
            // run, and concatenating would let that fill the entire MAX_SEARCH_RESULTS cap
            // before another marketplace's results are ever considered — meaning that
            // marketplace's query was billed but its evidence never reached the model at all.
            // Round-robin guarantees every marketplace with at least one result keeps a slot.
            val allResults = allAttempts.flatMap { it.results }
            val (withPlatform, withoutPlatform) = allResults.partition { it.platformKey != null }
            val byMarketplace = withPlatform.groupBy { it.platformKey }.values.map { it.iterator() }
            val ranked = mutableListOf<WebSearchResult>()
            while (byMarketplace.any { it.hasNext() }) {
                for (it in byMarketplace) {
                    if (it.hasNext()) ranked.add(it.next())
                }
            }
            ranked.addAll(withoutPlatform)
            for (r in ranked) {
                if (merged.size >= MAX_SEARCH_RESULTS) break
                if (seen.add(r.url)) merged.add(r)
            }
            if (merged.isEmpty()) {
                lastError =
                    searchOutageMessage(allAttempts.map { it.provider to it.error })
                        ?: allAttempts.firstNotNullOfOrNull { it.error }
                        ?: queryLog.firstOrNull()?.let { "No results from ${it.label}" }
            }
            // eBay's own sold listings, read in the in-app browser: the search engines' eBay
            // "sold" query returns live listings, mostly parts that name the model as a fit (Rich's
            // Jan 2 Intel NUC run). They go first, so the eBay page reads below open sales.
            val sameLineUrls = mutableSetOf<String>()
            if (readerProvider == ReaderProvider.IN_APP) {
                val soldPage = ebaySoldFromBrowser(item, queryLog)
                // A sale a web search already found keeps its snippet and price, becomes sold and
                // moves to the front, so the eBay page reads open it first (Codex on #279).
                val soldPaths = soldPage.filter { it.sold == true }.mapNotNull { ebayItemPath(it.url) }.toSet()
                // Similar items of the same line are for Deep research to judge, never a page read
                // here: a read would price one, and the standard pipeline would take it as a comp.
                sameLineUrls += soldPage.filter { it.sold != true }.map { it.url }
                val alreadyFound = merged.filter { ebayItemPath(it.url) in soldPaths }
                if (alreadyFound.isNotEmpty()) {
                    merged.removeAll(alreadyFound)
                    merged.addAll(0, alreadyFound.map { it.copy(sold = true, platformKey = it.platformKey ?: "ebay") })
                }
                val foundPaths = alreadyFound.mapNotNull { ebayItemPath(it.url) }.toSet()
                val fresh = soldPage.filter { it.url !in seen && ebayItemPath(it.url) !in foundPaths }
                // They make room only by pushing out results with no marketplace and no price,
                // never a priced one: the page gives their prices only once each is opened.
                val room = MAX_SEARCH_RESULTS - merged.size + merged.count { it.platformKey == null && it.price == null }
                val kept = fresh.take(room.coerceAtLeast(0))
                kept.forEach { seen.add(it.url) }
                merged.addAll(0, kept)
                while (merged.size > MAX_SEARCH_RESULTS) {
                    val drop = merged.indexOfLast { it.platformKey == null && it.price == null }
                    if (drop < 0) break
                    merged.removeAt(drop)
                }
            }
            val searchMs = System.currentTimeMillis() - searchStart

            // Phase 2 — open result pages via the active reader provider so the model reads the
            // actual listing (price, condition, sold status), not just a search snippet. Reads target
            // READS_PER_MARKETPLACE *confirmed* matches per distinct marketplace present in the
            // results, not just the first N candidates: the Reader returns page text on any
            // HTTP 200, including "listing removed"/bot-block pages, so a read that doesn't look
            // like a real listing (see [looksLikeConfirmedListing]) doesn't consume a slot —
            // the next-ranked candidate for that marketplace is tried instead, until the
            // marketplace's confirmed quota is hit or its candidates run out. Marketplaces are
            // worked concurrently with each other (independent URLs, so wall-clock collapses to
            // the slowest single marketplace) but each marketplace's own candidates are tried in
            // sequence so a bad read can be followed by the next one.
            var pagesRead = 0
            var readMs = 0L
            var readAttempts = 0
            var pagesTarget = 0
            var pageOutcomes: List<PageReadOutcome> = emptyList()
            val candidatesByMarketplace: Map<String?, List<Int>> =
                merged.indices
                    // A Google redirect that couldn't be resolved can't be opened as a listing.
                    .filter { merged[it].platformKey != null && !isSearchRedirect(merged[it].url) }
                    // Cloud readers skip Poshmark, Etsy and Swappa; the in-app browser opens them.
                    .filter { readerOpensPage(readerProvider, merged[it].url, merged[it].platformKey) }
                    // A result that names nothing of the item isn't worth a read: Rich's Dec 28 run
                    // opened a voice recorder and a PlayStation for a TV remote.
                    .filter { titleLooksRelated(merged[it].title, item) }
                    .filter { merged[it].url !in sameLineUrls }
                    .groupBy { merged[it].platformKey }
            // Resolved together (not just the service) so the debug log below can label calls
            // by the active provider without a nullable smart-cast dance in the nested closures.
            val activeReader: Pair<PageReaderService, ReaderProvider>? =
                readerProvider?.let { pageReaderResolver.resolve(it) to it }
            if (activeReader != null && !readerKey.isNullOrBlank() && candidatesByMarketplace.isNotEmpty()) {
                val (reader, activeReaderProvider) = activeReader
                val readStart = System.currentTimeMillis()
                pagesTarget = candidatesByMarketplace.size * READS_PER_MARKETPLACE
                val pagesConfirmed = AtomicInteger(0)
                val pagesAttempted = AtomicInteger(0)
                val perMarketplaceResults: List<Pair<List<Pair<Int, String>>, List<PageReadOutcome>>> =
                    coroutineScope {
                        candidatesByMarketplace.values
                            .map { candidates ->
                                async {
                                    // Every candidate for this marketplace is read concurrently
                                    // now, not tried one at a time — a browser-rendered eBay
                                    // read alone can take several seconds, so serializing
                                    // multiple full-page-render round trips added real latency.
                                    // Whichever candidates confirm first atomically claim one of
                                    // this marketplace's READS_PER_MARKETPLACE slots; results
                                    // beyond quota are still read (a small, bounded amount of
                                    // extra API usage) but their PageReadOutcome is still
                                    // recorded even though they aren't kept as evidence.
                                    val marketplaceConfirmedCount = AtomicInteger(0)
                                    val results =
                                        coroutineScope {
                                            candidates
                                                .map { i ->
                                                    async {
                                                        val marketplaceName =
                                                            Platform.fromKey(merged[i].platformKey ?: "")?.displayName ?: "listing"
                                                        val readStartedAtMs = System.currentTimeMillis()
                                                        val text = reader.read(merged[i].url, readerKey) ?: ""
                                                        val detail = reader.lastDiagnosis(merged[i].url)
                                                        debugLogStore.record(
                                                            DebugLogEntry(
                                                                timestampMs = System.currentTimeMillis(),
                                                                type = DebugLogEntryType.SERVICE_CALL,
                                                                op = "${activeReaderProvider.key}-read",
                                                                endpoint = "${activeReaderProvider.key}-reader",
                                                                requestSummary = merged[i].url,
                                                                success = text.isNotEmpty(),
                                                                responseSnippet = detail ?: "${text.length} chars",
                                                                durationMs = System.currentTimeMillis() - readStartedAtMs,
                                                            ),
                                                        )
                                                        pagesAttempted.incrementAndGet()
                                                        // Nothing came back at all (a timeout, say): a later read may work,
                                                        // so it gets the same reason as an agent read that got nothing.
                                                        val rejectionReason = if (text.isBlank()) NOTHING_READ else confirmedListingRejectionReason(text)
                                                        val isMatch = rejectionReason == null
                                                        val claimed =
                                                            isMatch && marketplaceConfirmedCount.incrementAndGet() <= READS_PER_MARKETPLACE
                                                        if (claimed) pagesConfirmed.incrementAndGet()
                                                        onProgress(
                                                            ResearchProgress(
                                                                phase = ResearchProgress.Phase.VERIFYING,
                                                                detail =
                                                                    if (isMatch) {
                                                                        "$marketplaceName verified"
                                                                    } else {
                                                                        "$marketplaceName — trying next listing"
                                                                    },
                                                                queriesRun = queriesRun.get(),
                                                                resultsFound = resultsFound.get(),
                                                                pagesConfirmed = pagesConfirmed.get(),
                                                                pagesTarget = pagesTarget,
                                                            ),
                                                        )
                                                        (if (claimed) i to text else null) to
                                                            PageReadOutcome(
                                                                marketplace = marketplaceName,
                                                                url = merged[i].url,
                                                                verified = isMatch,
                                                                reason = rejectionReason,
                                                                unreadable = isUnreadablePage(text),
                                                                pagePrice = pageDataPrice(text),
                                                                detail = detail,
                                                            )
                                                    }
                                                }.map { it.await() }
                                        }
                                    results.mapNotNull { it.first } to results.map { it.second }
                                }
                            }.map { it.await() }
                    }
                val confirmedReads = perMarketplaceResults.flatMap { it.first }
                pageOutcomes = perMarketplaceResults.flatMap { it.second }
                for ((i, text) in confirmedReads) {
                    merged[i] =
                        merged[i].copy(
                            snippet = (merged[i].snippet + "\n" + text).take(MAX_SNIPPET_CHARS),
                            // The in-app browser's price from the page's own listing data.
                            price = merged[i].price ?: pageDataPrice(text),
                        )
                    pagesRead++
                }
                readAttempts = pagesAttempted.get()
                readMs = System.currentTimeMillis() - readStart
            }

            return SearchEvidence(
                results = merged,
                providerKey = primaryProviderKey,
                error = if (merged.isEmpty()) lastError else null,
                downProviderKeys =
                    perProviderAttempts
                        .flatten()
                        .groupBy { it.provider }
                        .filterValues { it.allFailed() }
                        .keys
                        .mapTo(mutableSetOf()) { it.key },
                queries = queryLog,
                pagesRead = pagesRead,
                pageOutcomes = pageOutcomes,
                readAttempts = readAttempts,
                legitResultsFound = resultsFound.get(),
                pagesTarget = pagesTarget,
                searchMs = searchMs,
                readMs = readMs,
                soldCapable = merged.any { it.sold == true },
            )
        }

        /**
         * Reads eBay's sold-listings search page in the in-app browser and returns its sold
         * listings for [item], logging the search in [queryLog]. Empty when the page didn't open.
         */
        private suspend fun ebaySoldFromBrowser(
            item: Item,
            queryLog: MutableList<MarketQuery>,
        ): List<WebSearchResult> {
            val reader = pageReaderResolver.resolve(ReaderProvider.IN_APP) as? WebViewPageReader ?: return emptyList()
            val terms = buildSearchTerms(item)
            val url = ebaySoldSearchUrl(terms) ?: return emptyList()
            val links = runCatching { reader.searchPageLinks(url) }.getOrNull()
            val results = links?.let { ebaySoldResults(it, terms) }.orEmpty()
            val note = ebaySoldPageNote(reader.lastDiagnosis(url), links)
            synchronized(queryLog) {
                queryLog.add(
                    MarketQuery(
                        label = ReaderProvider.IN_APP.readerLabel,
                        query = "eBay sold listings: ${terms.soldSearchWords()}",
                        resultCount = links?.size ?: 0,
                        legitResultCount = results.size,
                        pageNote = note,
                    ),
                )
            }
            return results
        }

        /**
         * Runs [core] (always, unconditionally, concurrently) then [broadening] (sequentially,
         * until [LEGIT_POSTINGS_PER_PROVIDER] real marketplace postings are found) against a
         * single provider. Core queries target different marketplaces and none of them is
         * gated on another's outcome, so waiting for eBay to finish before even starting Mercari
         * only added latency — a provider with 6 core queries at, say, 8s each spent 48s in
         * this phase for no reason. Broadening stays sequential: each one's necessity depends on
         * the running legitPostings total, which only exists once the previous query is done.
         */
        private suspend fun runProviderQueries(
            service: WebSearchService,
            key: String,
            core: List<String>,
            broadening: List<String>,
            onQueryDone: (SearchProvider, String, Int) -> Unit = { _, _, _ -> },
        ): List<SearchAttempt> {
            suspend fun runOne(query: String): SearchAttempt {
                val startedAtMs = System.currentTimeMillis()
                val attempt =
                    runCatching { service.search(query, key) }
                        .fold(
                            onSuccess = { results ->
                                debugLogStore.record(
                                    DebugLogEntry(
                                        timestampMs = System.currentTimeMillis(),
                                        type = DebugLogEntryType.SERVICE_CALL,
                                        op = "web-search",
                                        endpoint = service.provider.key,
                                        requestSummary = query,
                                        success = true,
                                        responseSnippet = "${results.size} results",
                                        durationMs = System.currentTimeMillis() - startedAtMs,
                                    ),
                                )
                                SearchAttempt(
                                    provider = service.provider,
                                    query = query,
                                    results = results.map { it.withBackfilledPlatform(query) },
                                )
                            },
                            onFailure = { e ->
                                // A stopped run isn't a failed search: let the stop go through.
                                if (e is CancellationException) throw e
                                Log.w(TAG, "Web search failed for query '$query': ${e.javaClass.simpleName}: ${e.message}")
                                debugLogStore.record(
                                    DebugLogEntry(
                                        timestampMs = System.currentTimeMillis(),
                                        type = DebugLogEntryType.SERVICE_CALL,
                                        op = "web-search",
                                        endpoint = service.provider.key,
                                        requestSummary = query,
                                        success = false,
                                        responseSnippet = describeSearchFailure(e),
                                        durationMs = System.currentTimeMillis() - startedAtMs,
                                        stackTrace = e.stackTraceToString(),
                                    ),
                                )
                                SearchAttempt(
                                    provider = service.provider,
                                    query = query,
                                    error = e.message ?: e.javaClass.simpleName,
                                )
                            },
                        )
                onQueryDone(service.provider, query, attempt.results.count { it.platformKey != null })
                return attempt
            }

            val coreAttempts =
                coroutineScope {
                    core.map { async { runOne(it) } }.map { it.await() }
                }
            val attempts = coreAttempts.toMutableList()
            var legitPostings = coreAttempts.sumOf { attempt -> attempt.results.count { it.platformKey != null } }
            // When every marketplace search failed, the provider is down: its broadening searches
            // would only fail the same way, one after another (40 s on the Dec 28 run).
            var failuresInRow = if (coreAttempts.allFailed()) MAX_FAILURES_IN_ROW else 0
            for (query in broadening) {
                if (legitPostings >= LEGIT_POSTINGS_PER_PROVIDER || failuresInRow >= MAX_FAILURES_IN_ROW) break
                val attempt = runOne(query)
                attempts.add(attempt)
                legitPostings += attempt.results.count { it.platformKey != null }
                failuresInRow = if (attempt.error != null) failuresInRow + 1 else 0
            }
            return attempts
        }

        /**
         * One more try at a provider whose every search failed, after dropping its connections:
         * [queries] runs again only when the first of them now answers, so a provider that is
         * really down costs one more wait, not one per search.
         */
        private suspend fun retryOnFreshConnection(
            service: WebSearchService,
            key: String,
            queries: List<String>,
            onQueryDone: (SearchProvider, String, Int) -> Unit,
        ): List<SearchAttempt> {
            val probe = queries.firstOrNull() ?: return emptyList()
            service.resetConnections()
            val first = runProviderQueries(service, key, core = listOf(probe), broadening = emptyList(), onQueryDone = onQueryDone)
            if (first.allFailed()) return first
            return first + runProviderQueries(service, key, core = queries.drop(1), broadening = emptyList(), onQueryDone = onQueryDone)
        }

        /**
         * Best-effort check that a Jina Reader response is real listing content rather than a
         * dead link — the Reader returns HTTP 200 (and therefore non-null text) for expired
         * pages and most bot-block/CAPTCHA interstitials too, since those are still valid page
         * loads from its point of view. There's no structured signal to check instead short of
         * a second LLM call per page, so this is a heuristic, not a guarantee: a short response
         * is treated as a failed read, and a small set of phrases disqualifies an otherwise
         * long-enough response. The denylist deliberately excludes "no longer available" /
         * "item is unavailable" wording: those phrases are just as common on a genuinely ended
         * or sold listing that still shows full price/condition detail — exactly the evidence
         * this pipeline wants most — as on an actually-removed one, so treating them as
         * disqualifying would throw away good evidence more often than it catches bad pages.
         */
        private fun looksLikeConfirmedListing(text: String): Boolean = confirmedListingRejectionReason(text) == null

        /**
         * Same heuristic as [looksLikeConfirmedListing], but returns *why* a page failed
         * instead of collapsing it to a boolean — surfaced per-attempt in [PageReadOutcome] so
         * a run that confirmed 0/8 pages shows whether that's short/bot-blocked pages, a
         * specific dead-page phrase, or a genuine mix, rather than just "0 confirmed".
         */
        internal fun confirmedListingRejectionReason(text: String): String? {
            if (text.trimStart().startsWith(GONE_LISTING_MARK)) return "the site says the listing is gone (sold or removed)"
            if (looksLikeBotCheck(text)) return "the site showed a bot check instead of the listing; open it to see it"
            if (isUnreadablePage(text)) {
                return "couldn't read the page: blocked or behind a sign-in (${text.trim().length} chars)"
            }
            val lower = text.lowercase()
            val matchedPhrase = DEAD_PAGE_PHRASES.firstOrNull { lower.contains(it) }
            return matchedPhrase?.let { "page text matched dead-page phrase \"$it\"" }
        }

        /**
         * A per-provider OkHttp `callTimeout` firing (see [searchHttpClient]'s 20s
         * ceiling) surfaces here as `InterruptedIOException("timeout")` caused by
         * `IOException("Canceled")` — OkHttp's own internal shape for "the call's time budget
         * ran out", not a crash or a network-level read timeout. Accurate, but unreadable in the
         * Debug Log next to `durationMs`, which already shows how long the call actually ran —
         * recognized here and described in plain terms instead of the raw exception class/message.
         */
        private fun describeSearchFailure(e: Throwable): String {
            val cause = e.cause
            return if (e is InterruptedIOException && e.message == "timeout" && cause is IOException && cause.message == "Canceled") {
                "Timed out — provider didn't respond in time"
            } else {
                "${e.javaClass.simpleName}: ${e.message}"
            }
        }

        /**
         * Short human-readable label for a query's target marketplace, derived from the
         * site:/domain text buildSearchQueryPlan bakes into it. Used for the progress toast in
         * place of the raw query string, which is a long, quote-and-operator-heavy string meant
         * for a search API's `q` parameter, not a UI label.
         */
        private fun queryTargetLabel(query: String): String =
            when {
                query.contains("ebay.com", ignoreCase = true) && query.contains("for sale", ignoreCase = true) -> "eBay (for sale)"
                query.contains("ebay.com", ignoreCase = true) -> "eBay (sold)"
                query.contains("mercari.com", ignoreCase = true) -> "Mercari"
                query.contains("offerup.com", ignoreCase = true) -> "OfferUp"
                query.contains("craigslist.org", ignoreCase = true) -> "Craigslist"
                query.contains("facebook.com/marketplace", ignoreCase = true) -> "Facebook Marketplace"
                else -> "broader search"
            }

        /**
         * Variant of [gatherEvidence] that calls the Worker's managed Jina search endpoint
         * instead of the user's own Jina/Brave key.
         */
        private suspend fun gatherWorkerEvidence(
            item: Item,
            workerUrl: String,
            authHeader: String,
            onProgress: (ResearchProgress) -> Unit,
            maxSearchUsd: Double? = null,
        ): SearchEvidence {
            // The Worker routes every query through SearchAPI (see the "searchapi" provider in
            // the request body below), which does honor completed-sales targeting. MIN_RESULTS_EARLY_STOP
            // below must not apply until every core marketplace (eBay sold + for-sale, Mercari,
            // OfferUp, Craigslist, Facebook Marketplace) has had a chance to run — otherwise a
            // single marketplace hitting the threshold first (very likely for eBay's sold query,
            // which is first in the list) silently skips every other marketplace's query for
            // Pro users, undermining the whole point of the multi-marketplace coverage.
            val queryPlan = buildSearchQueryPlan(item).withinSearchBudget(searchCostUsd(SearchProvider.SEARCHAPI), maxSearchUsd)
            val queries = queryPlan.all
            // The extras (search-only marketplaces, generic searches) are part of the first round,
            // not optional broadening, so the early stop waits for them too (Codex on #256).
            val coreQueryCount = queryPlan.mandatory.size
            val seen = mutableSetOf<String>()
            val merged = mutableListOf<WebSearchResult>()
            val queryLog = mutableListOf<MarketQuery>()
            var lastError: String? = null

            val searchStart = System.currentTimeMillis()
            var queriesRun = 0
            var resultsFound = 0
            for ((index, query) in queries.withIndex()) {
                if (merged.size >= MAX_SEARCH_RESULTS) break
                val startedAtMs = System.currentTimeMillis()
                runCatching {
                    // "searchapi" honors site: operators (Jina silently ignores them), so the
                    // platform-targeted queries below actually return marketplace listings.
                    val bodyJson = """{"query":${gson.toJson(query)},"provider":"searchapi","limit":8}"""
                    val req =
                        Request
                            .Builder()
                            .url(workerUrl)
                            .addHeader("Authorization", authHeader)
                            .addHeader("X-TwoBits-App", "shelfsnap")
                            .addHeader("Content-Type", "application/json")
                            .post(bodyJson.toRequestBody(json))
                            .build()
                    client.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) throw IOException("Worker search ${resp.code}")
                        parseWorkerResults(resp.body?.string().orEmpty())
                    }
                }.fold(
                    onSuccess = { results ->
                        debugLogStore.record(
                            DebugLogEntry(
                                timestampMs = System.currentTimeMillis(),
                                type = DebugLogEntryType.SERVICE_CALL,
                                op = "web-search",
                                endpoint = "worker-managed-search",
                                requestSummary = query,
                                success = true,
                                responseSnippet = "${results.size} results",
                                durationMs = System.currentTimeMillis() - startedAtMs,
                            ),
                        )
                        queryLog.add(MarketQuery(label = "Managed search", query = query, resultCount = results.size))
                        results.forEach { r ->
                            if (seen.add(r.url) && merged.size < MAX_SEARCH_RESULTS) merged.add(r)
                        }
                        resultsFound += results.count { it.platformKey != null }
                    },
                    onFailure = {
                        Log.w(TAG, "Worker search failed for query '$query': ${it.message}")
                        lastError = it.message ?: it.javaClass.simpleName
                        debugLogStore.record(
                            DebugLogEntry(
                                timestampMs = System.currentTimeMillis(),
                                type = DebugLogEntryType.SERVICE_CALL,
                                op = "web-search",
                                endpoint = "worker-managed-search",
                                requestSummary = query,
                                success = false,
                                responseSnippet = describeSearchFailure(it),
                                durationMs = System.currentTimeMillis() - startedAtMs,
                                stackTrace = it.stackTraceToString(),
                            ),
                        )
                        queryLog.add(
                            MarketQuery(
                                label = "Managed search",
                                query = query,
                                resultCount = 0,
                                error = lastError,
                            ),
                        )
                    },
                )
                queriesRun++
                onProgress(
                    ResearchProgress(
                        phase = ResearchProgress.Phase.SEARCHING,
                        detail = "Managed search — ${queryTargetLabel(query)}",
                        queriesRun = queriesRun,
                        resultsFound = resultsFound,
                    ),
                )
                val pastCoreQueries = index + 1 >= coreQueryCount
                if (pastCoreQueries && merged.size >= MIN_RESULTS_EARLY_STOP) break
            }
            val searchMs = System.currentTimeMillis() - searchStart

            return SearchEvidence(
                results = merged,
                providerKey = "searchapi",
                error = if (merged.isEmpty()) lastError else null,
                queries = queryLog,
                legitResultsFound = resultsFound,
                searchMs = searchMs,
                soldCapable = merged.any { it.sold == true },
            )
        }

        private fun recordRunSummary(
            op: String,
            usage: List<ServiceUsage>,
            durationMs: Long,
        ) = debugLogStore.record(runSummaryEntry(op, usage, durationMs))

        private fun buildSystemPrompt(item: Item): String {
            val platformKeys = Platform.entries.joinToString(", ") { it.key }
            return """
                You are a reselling price-research assistant. Using the item details and any
                web-search evidence provided, estimate fair resale prices for second-hand
                marketplaces and cite your sources. Respond ONLY with valid JSON in this schema:
                {
                  "suggestedValue": <number, overall asking price in USD>,
                  "averageSoldPrice": <number>,
                  "lowPrice": <number>,
                  "highPrice": <number>,
                  "confidencePercent": <integer 0-100>,
                  "suggestedPrices": { "<platformKey>": <number>, ... },
                  "comps": [
                    { "platform": "<platformKey>", "title": "<listing title>",
                      "price": <number>, "sold": <true|false>, "date": "<recency>",
                      "url": "<copy the exact url from one of the search results above that is this listing — leave blank only if no exact match exists>" }
                  ],
                  "citations": [ { "label": "<source>", "url": "<url>" } ]
                }
                Valid platformKey values: $platformKeys.
                Both sold (completed) and active (for-sale) listings are provided as evidence.
                Base averageSoldPrice on sold listings only. Active listings are useful context
                for suggestedValue/lowPrice/highPrice and may appear as comps with "sold": false.
                If evidence is thin, lower the confidence and say so via fewer comps.
                URL RULE: Only include a comp if its url matches exactly one of the provided
                search result urls above. Do not synthesize or guess URLs. Leave url blank
                if no exact match from the evidence.
                IMPORTANT: Only use snippets that contain an actual price (e.g. '${'$'}XX.XX') from
                a genuine marketplace listing, sold or active. Ignore blog posts, buying guides,
                and general articles. If fewer than 3 snippets contain real marketplace prices,
                set confidencePercent ≤ 30.
                """.trimIndent()
        }

        /**
         * Shared payload builder for both the OpenAI request body ([buildRequest]) and the local
         * Gemma prompt ([researchLocal]). [maxResults]/[maxSnippetChars] let the local path send a
         * smaller evidence set than the cloud path's, since on-device context windows are much
         * smaller than gpt-5-mini's.
         */
        private fun buildUserPayload(
            item: Item,
            evidence: SearchEvidence,
            maxResults: Int = Int.MAX_VALUE,
            maxSnippetChars: Int = Int.MAX_VALUE,
        ): JsonObject =
            JsonObject().apply {
                addProperty("category", item.category)
                addProperty("brand", item.brand)
                addProperty("model", item.model)
                addProperty("condition", item.condition.name)
                addProperty("size", item.size)
                addProperty("color", item.color)
                addProperty("quantity", item.quantity)
                addProperty("originalPrice", item.originalPrice)
                addProperty("description", item.description)
                add("tags", JsonArray().apply { item.tags.forEach { add(it) } })
                add(
                    "searchEvidence",
                    JsonArray().apply {
                        evidence.results.take(maxResults).forEach { r ->
                            add(
                                JsonObject().apply {
                                    addProperty("title", r.title)
                                    addProperty("url", r.url)
                                    addProperty("snippet", r.snippet.take(maxSnippetChars))
                                    r.platformKey?.let { addProperty("platform", it) }
                                    r.price?.let { addProperty("price", it) }
                                    r.sold?.let { addProperty("sold", it) }
                                    if (r.date.isNotBlank()) addProperty("date", r.date)
                                },
                            )
                        }
                    },
                )
            }

        private fun buildRequest(
            item: Item,
            evidence: SearchEvidence,
            model: String = MODEL,
        ): JsonObject {
            val systemPrompt = buildSystemPrompt(item)
            val userPayload = buildUserPayload(item, evidence)

            val messages =
                JsonArray().apply {
                    add(
                        JsonObject().apply {
                            addProperty("role", "system")
                            addProperty("content", systemPrompt)
                        },
                    )
                    add(
                        JsonObject().apply {
                            addProperty("role", "user")
                            addProperty("content", gson.toJson(userPayload))
                        },
                    )
                }

            return JsonObject().apply {
                addProperty("model", model)
                if (isResponsesModel(model)) {
                    add("input", messages)
                    // Reasoning tokens count against max_output_tokens; leave headroom so the
                    // model can still emit the full JSON payload after thinking.
                    addProperty("max_output_tokens", 1500)
                    add("reasoning", JsonObject().apply { addProperty("effort", "low") })
                    // gpt-5 reasoning models reject temperature values other than the default.
                } else {
                    add("messages", messages)
                    addProperty("max_tokens", 900)
                    addProperty("temperature", 0.2)
                }
            }
        }

        private fun isResponsesModel(model: String): Boolean = model.startsWith("gpt-5") || model.startsWith("gpt-6")

        private fun parseResponse(
            responseJson: String,
            evidence: SearchEvidence,
            isResponsesApi: Boolean = false,
        ): PriceResearchResult =
            runCatching {
                val root = JsonParser.parseString(responseJson).asJsonObject
                val content =
                    if (isResponsesApi) {
                        extractResponsesText(root)
                    } else {
                        root
                            .getAsJsonArray("choices")
                            .get(0)
                            .asJsonObject
                            .getAsJsonObject("message")
                            .get("content")
                            .asString
                    }
                parseContentJson(content, evidence)
            }.getOrElse {
                Log.w(TAG, "Failed to parse pricing response: ${it.javaClass.simpleName}")
                PriceResearchResult(error = ERROR_PARSE)
            }

        /**
         * Parses the model's raw JSON text (already unwrapped from whichever API envelope
         * produced it — OpenAI's Chat/Responses payload, or a local model's plain text) into a
         * [PriceResearchResult]. Shared by [parseResponse] (cloud) and [researchLocal] (on-device).
         */
        private fun parseContentJson(
            rawContent: String,
            evidence: SearchEvidence,
        ): PriceResearchResult =
            runCatching {
                val content =
                    rawContent
                        .removePrefix("```json")
                        .removePrefix("```")
                        .removeSuffix("```")
                        .trim()
                val obj = JsonParser.parseString(content).asJsonObject

                val modelComps =
                    obj.getAsJsonArray("comps")?.mapNotNull { el ->
                        val c = el.asJsonObject
                        val platformKey = c.get("platform")?.asString ?: return@mapNotNull null
                        if (Platform.fromKey(platformKey) == null) return@mapNotNull null
                        MarketComp(
                            platformKey = platformKey,
                            title = c.get("title")?.asString ?: "",
                            price = c.get("price")?.asDouble ?: 0.0,
                            sold = c.get("sold")?.asBoolean ?: false,
                            date = c.get("date")?.asString ?: "",
                            sourceUrl = c.get("url")?.asString ?: "",
                        )
                    } ?: emptyList()
                val comps = mergeVerifiedComparableListings(modelComps, evidence)
                val comparableStats = comparableStats(comps)

                val suggestedPrices =
                    obj
                        .getAsJsonObject("suggestedPrices")
                        ?.entrySet()
                        ?.filter { Platform.fromKey(it.key) != null }
                        ?.associate { it.key to it.value.asDouble }
                        ?: emptyMap()

                // Citations must be sources that actually back the estimate: the listings behind
                // the comps, plus whatever the model deliberately cited. Previously *every* raw
                // search result was appended, so unrelated pages the model had already rejected
                // (a toner cartridge under an Intel NUC) still rendered under "Sources".
                val modelCitations =
                    obj.getAsJsonArray("citations")?.mapNotNull { el ->
                        val c = el.asJsonObject
                        val label = c.get("label")?.asString ?: return@mapNotNull null
                        Citation(label = label, url = c.get("url")?.asString ?: "")
                    } ?: emptyList()
                val compUrls = comps.map { it.sourceUrl }.filter { it.isNotBlank() }.toSet()
                // Prefer the comp's own title over the raw search-result title for the same
                // URL: the comp's title is either model-extracted from the actual page text
                // (verifiedModelComps) or a structured provider's clean listing title, while
                // the raw result title is whatever the search engine indexed for that page —
                // often a mangled/duplicated search-results-page <title> (e.g. "General For
                // Sale For Sale...") rather than the specific listing's own title.
                val compTitleByUrl = comps.associate { it.sourceUrl to it.title }.filterValues { it.isNotBlank() }
                val compCitations =
                    evidence.results
                        .filter { it.url in compUrls }
                        .map { Citation(label = compTitleByUrl[it.url] ?: it.title, url = it.url) }
                val citations =
                    (compCitations + modelCitations.filter { it.url.isBlank() || it.url in compUrls })
                        .distinctBy { it.url.ifBlank { it.label } }
                        .take(MAX_CITATIONS)

                val research =
                    MarketResearch(
                        comps = comps,
                        suggestedPrices = suggestedPrices,
                        averageSoldPrice = comparableStats?.median ?: obj.get("averageSoldPrice")?.asDouble ?: 0.0,
                        lowPrice = comparableStats?.low ?: obj.get("lowPrice")?.asDouble ?: 0.0,
                        highPrice = comparableStats?.high ?: obj.get("highPrice")?.asDouble ?: 0.0,
                        confidencePercent = confidenceFromComps(comps, obj.get("confidencePercent")?.asInt ?: 0),
                        citations = citations,
                        retrievedAt = System.currentTimeMillis(),
                        searchProviderKey = evidence.providerKey,
                        searchResultCount = evidence.results.size,
                        searchError = evidence.error,
                        soldDataUnavailable = evidence.results.isNotEmpty() && !evidence.soldCapable,
                    )
                PriceResearchResult(
                    research = research,
                    suggestedValue = obj.get("suggestedValue")?.asDouble,
                    hasWebEvidence = evidence.results.isNotEmpty(),
                )
            }.getOrElse {
                Log.w(TAG, "Failed to parse pricing response: ${it.javaClass.simpleName}")
                PriceResearchResult(error = ERROR_PARSE)
            }

        /**
         * Median and middle-half range of the sold comps, or of the asking prices when nothing
         * sold. The Market tab labels which; the median keeps one outlier or a lot listing from
         * dragging the headline the way a mean did.
         */
        private fun comparableStats(comps: List<MarketComp>): RobustPriceStats? {
            val prices =
                comps
                    .filter { it.sold }
                    .map { it.price }
                    .ifEmpty { comps.map { it.price } }
            return RobustPriceStats.of(prices)
        }

        /**
         * Pulls the assistant text out of a Responses API payload. The `output` array
         * usually starts with a `reasoning` item for gpt-5 models, so the message item
         * must be located by type rather than by index.
         */
        private fun extractResponsesText(root: JsonObject): String {
            val output = root.getAsJsonArray("output")
            val message =
                output
                    .firstOrNull { el ->
                        el.asJsonObject.get("type")?.asString == "message"
                    }?.asJsonObject ?: error("No message item in Responses output")
            return message
                .getAsJsonArray("content")
                .mapNotNull { part ->
                    val obj = part.asJsonObject
                    if (obj.get("type")?.asString == "output_text") obj.get("text")?.asString else null
                }.joinToString("")
        }

        companion object {
            private const val TAG = "PriceResearchService"

            /**
             * OpenAI model used for price synthesis. A small/cheap reasoning model is
             * sufficient since the heavy lifting is the supplied search evidence. Kept
             * here so it can be swapped in one place as newer mini models ship.
             */
            private const val MODEL = "gpt-6-luna"

            private const val MAX_CITATIONS = 8
            private const val MAX_SEARCH_RESULTS = 16
            private const val MIN_RESULTS_EARLY_STOP = 5

            /**
             * How many real marketplace postings each provider should produce before it stops
             * being asked further queries. Providers are billed per call, so the goal is enough
             * corroborating postings per source to be worth its cost — not every query against
             * every provider, which mostly re-fetched the same listings.
             */
            private const val LEGIT_POSTINGS_PER_PROVIDER = 4

            /**
             * Minimum combined real marketplace postings from the non-Brave providers before
             * Brave is skipped as an unnecessary fallback call. Below this, the site:-honoring
             * providers (and Jina's broadening queries) didn't turn up enough to be confident,
             * so Brave's generic search is worth the extra call and latency.
             */
            private const val BRAVE_FALLBACK_THRESHOLD = LEGIT_POSTINGS_PER_PROVIDER

            /** Allows for floating-point error when counting how many searches an allowance pays for. */
            private const val SEARCH_BUDGET_ROUNDING = 1e-6

            /** Failed searches in a row after which a provider's remaining searches are skipped. */
            private const val MAX_FAILURES_IN_ROW = 2

            /**
             * How many result pages the Jina Reader opens per distinct marketplace present in
             * the evidence set (eBay, Mercari, OfferUp, Craigslist, Facebook Marketplace), so
             * verification spreads across marketplaces instead of all landing on whichever one
             * ranked highest overall.
             */
            private const val READS_PER_MARKETPLACE = 2

            /**
             * Phrases indicating the Reader loaded a dead listing or a bot-block page rather
             * than real content, checked case-insensitively. Not exhaustive — each marketplace
             * phrases this differently and phrasing drifts over time — so this catches the
             * common cases rather than guaranteeing detection.
             */
            private val DEAD_PAGE_PHRASES =
                listOf(
                    "listing has been removed",
                    "page not found",
                    "item not found",
                    "verify you are human",
                    "verify you're human",
                    "enable javascript and cookies",
                    "access denied",
                    "attention required",
                )

            /** Cap on each evidence snippet after appending read page text (keeps prompt small). */
            private const val MAX_SNIPPET_CHARS = 2_200

            /**
             * On-device models here run with a far smaller context window than gpt-5-mini, so
             * [researchLocal] sends fewer results ([LOCAL_MAX_RESULTS]) with shorter snippets
             * ([LOCAL_MAX_SNIPPET_CHARS]) than the cloud path's [MAX_SEARCH_RESULTS]/
             * [MAX_SNIPPET_CHARS] — the same evidence payload that fits gpt-5-mini easily risked
             * overflowing the local model's context and truncating mid-JSON.
             */
            private const val LOCAL_MAX_RESULTS = 6
            private const val LOCAL_MAX_SNIPPET_CHARS = 400

            /**
             * Floors for the scaling below. Below these the evidence payload stops being worth
             * sending at all, and refusing is better than asking a model to price an item from
             * nothing.
             */
            private const val LOCAL_MIN_RESULTS = 2
            private const val LOCAL_MIN_SNIPPET_CHARS = 150

            /**
             * [LOCAL_MAX_RESULTS]/[LOCAL_MAX_SNIPPET_CHARS] were sized for a 4096-token window and
             * then applied to every local model regardless of what it could hold. Qwen 3 0.6B ships
             * a 1280-token bundle, so the same payload plus this path's JSON-schema system prompt
             * overruns it — and an overrun is a native abort that takes the whole app down, not an
             * error. Scaling keeps the tuned values exactly as they are for a full-size window and
             * only shrinks them for a model that genuinely cannot hold them.
             */
            private fun localEvidenceLimits(modelFileName: String): Pair<Int, Int> {
                val budget = LocalLlmModel.forFileName(modelFileName)?.maxContextTokens ?: DEFAULT_MAX_CONTEXT_TOKENS
                if (budget >= DEFAULT_MAX_CONTEXT_TOKENS) return LOCAL_MAX_RESULTS to LOCAL_MAX_SNIPPET_CHARS
                val scale = budget.toDouble() / DEFAULT_MAX_CONTEXT_TOKENS
                return maxOf(LOCAL_MIN_RESULTS, (LOCAL_MAX_RESULTS * scale).toInt()) to
                    maxOf(LOCAL_MIN_SNIPPET_CHARS, (LOCAL_MAX_SNIPPET_CHARS * scale).toInt())
            }

            internal const val ERROR_INVALID_KEY =
                "Invalid or missing OpenAI API key. Check Settings."
            internal const val ERROR_RATE_LIMITED =
                "Rate limited by OpenAI. Wait a moment and try again."
            internal const val ERROR_UNAVAILABLE =
                "Pricing service is temporarily unavailable. Try again shortly."
            internal const val ERROR_MODEL_NOT_FOUND =
                "Selected model isn't available. Try a different model in Settings → AI."
            internal const val ERROR_TIMEOUT =
                "Price research timed out. Check your connection and try again."
            internal const val ERROR_NETWORK =
                "Network error. Check your connection and try again."
            internal const val ERROR_PARSE =
                "Couldn't read the pricing response. Please try again."
            internal const val ERROR_UNKNOWN = "Something went wrong. Please try again."

            internal fun friendlyHttpError(code: Int): String =
                when {
                    code == 401 || code == 403 -> ERROR_INVALID_KEY
                    code == 404 -> ERROR_MODEL_NOT_FOUND
                    code == 429 -> ERROR_RATE_LIMITED
                    code in 500..599 -> ERROR_UNAVAILABLE
                    else -> ERROR_UNAVAILABLE
                }

            internal fun friendlyNetworkError(e: Throwable): String =
                when (e) {
                    is SocketTimeoutException -> ERROR_TIMEOUT
                    is IOException -> ERROR_NETWORK
                    else -> ERROR_UNKNOWN
                }
        }
    }

internal fun mergeVerifiedComparableListings(
    modelComps: List<MarketComp>,
    evidence: SearchEvidence,
    observedAt: Long = System.currentTimeMillis(),
): List<MarketComp> {
    val evidenceUrls =
        evidence.results
            .map { it.url }
            .filter { it.isNotBlank() }
            .toSet()
    val evidenceByUrl = evidence.results.filter { it.url.isNotBlank() }.associateBy { it.url }
    val verifiedModelComps =
        modelComps
            .filter { comp ->
                comp.price.isFinite() && comp.price > 0.0 && comp.sourceUrl in evidenceUrls
            }.map { comp ->
                // The model may only call a listing sold when its source does: a provider-proven
                // sale, or page text that itself says sold. Otherwise it is an asking price.
                val source = evidenceByUrl[comp.sourceUrl]
                val sold = comp.sold && source?.let(::evidenceShowsSale) == true
                comp.copy(
                    sold = sold,
                    condition = comp.condition ?: source?.condition ?: conditionFromSnippet(source?.snippet),
                    shipping = comp.shipping ?: source?.shipping,
                    currency = comp.currency ?: source?.currency,
                    soldAtEpoch = if (sold) parseListingDate(comp.date) ?: parseListingDate(source?.date) else null,
                    observedAtEpoch = observedAt,
                )
            }
    val structuredComps =
        evidence.results.mapNotNull { result ->
            val platformKey = result.platformKey ?: return@mapNotNull null
            // Admit both sold (completed) and active (for-sale) evidence — the active queries
            // added alongside sold ones would otherwise be fetched and billed but never surface
            // as comps. `result.sold == null` means indeterminate (BYOK's snippet-only path
            // couldn't tell either way) rather than confirmed-active, so it's excluded here same
            // as before; only genuinely `true`/`false` results become comps.
            if (Platform.fromKey(platformKey) == null || result.sold == null) return@mapNotNull null
            val price = result.price?.takeIf { it.isFinite() && it > 0.0 } ?: return@mapNotNull null
            MarketComp(
                platformKey = platformKey,
                title = result.title,
                price = price,
                sold = result.sold,
                date = result.date.ifBlank { if (result.sold) "Completed sale" else "Active listing" },
                sourceUrl = result.url,
                condition = result.condition ?: conditionFromSnippet(result.snippet),
                shipping = result.shipping,
                currency = result.currency,
                soldAtEpoch = if (result.sold) parseListingDate(result.date) else null,
                observedAtEpoch = observedAt,
            )
        }
    return (structuredComps + verifiedModelComps)
        .distinctBy { it.sourceUrl }
        .take(MAX_COMPARABLES)
}

private val SOLD_WORD = Regex("\\b(sold|completed)\\b", RegexOption.IGNORE_CASE)

private fun evidenceShowsSale(result: WebSearchResult): Boolean =
    when (result.sold) {
        true -> true
        false -> false
        null -> SOLD_WORD.containsMatchIn(result.title) || SOLD_WORD.containsMatchIn(result.snippet)
    }

/**
 * Caps a model's confidence by what the comps support: at most [MAX_AI_ONLY_CONFIDENCE_PERCENT]
 * with no comps, and a ceiling that rises with sold comps and platforms. It only ever lowers
 * the model's figure; thin or asking-only evidence is never a reason to sound surer.
 */
internal fun confidenceFromComps(
    comps: List<MarketComp>,
    modelConfidence: Int,
): Int {
    val model = modelConfidence.coerceIn(0, MAX_CONFIDENCE_PERCENT)
    if (comps.isEmpty()) return model.coerceAtMost(MAX_AI_ONLY_CONFIDENCE_PERCENT)
    return model.coerceAtMost(confidenceCeiling(comps))
}

/** The most confidence these comps allow: sold prices and more platforms raise it. */
internal fun confidenceCeiling(comps: List<MarketComp>): Int {
    val soldCount = comps.count { it.sold }
    val platformCount = comps.map { it.platformKey }.distinct().size
    return (30 + soldCount.coerceAtMost(5) * 9 + platformCount.coerceAtMost(3) * 5).coerceAtMost(85)
}

private const val MAX_CONFIDENCE_PERCENT = 100

private const val MAX_COMPARABLES = 12

internal const val MAX_AI_ONLY_CONFIDENCE_PERCENT = 30
