package com.shelfsnap.app.data.remote.agent

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.shelfsnap.app.data.model.DeepResearchInfo
import com.shelfsnap.app.data.model.Item
import com.shelfsnap.app.data.model.MarketResearchDebug
import com.shelfsnap.app.data.model.PageReadOutcome
import com.shelfsnap.app.data.model.ServiceUsage
import com.shelfsnap.app.data.remote.PriceResearchResult
import com.shelfsnap.app.data.remote.PriceResearchService
import com.shelfsnap.app.data.remote.ResearchProgress
import com.shelfsnap.app.data.remote.SearchEvidence
import com.shelfsnap.app.data.remote.UsageTally
import com.shelfsnap.app.data.remote.productWords
import com.shelfsnap.app.data.remote.runSummaryEntry
import com.shelfsnap.app.data.remote.search.PageReaderResolver
import com.shelfsnap.app.data.remote.search.ReaderProvider
import com.shelfsnap.app.data.remote.search.SearchProvider
import com.shelfsnap.app.data.remote.search.WebSearchResolver
import com.shelfsnap.app.data.remote.search.isSearchRedirect
import com.shelfsnap.app.data.remote.search.marketplaceKeyFromUrl
import com.shelfsnap.app.data.remote.search.readerOpensPage
import com.shelfsnap.app.data.remote.search.stripTrackingParams
import com.twobits.agent.AgentBudget
import com.twobits.agent.AgentEvent
import com.twobits.agent.AgentRunRequest
import com.twobits.agent.AgentRunResult
import com.twobits.agent.AgentTool
import com.twobits.agent.EvidenceStore
import com.twobits.agent.ModelAdapter
import com.twobits.agent.ModelPrice
import com.twobits.agent.OpenAiResponsesAdapter
import com.twobits.agent.OpenAiResponsesConfig
import com.twobits.agent.StepKind
import com.twobits.agent.ToolContext
import com.twobits.agent.ToolOutcome
import com.twobits.agent.TraceStep
import com.twobits.agent.Verdict
import com.twobits.agent.research.DeepResearchEngine
import com.twobits.agent.research.DeepResearchSteps
import com.twobits.agent.research.RunLogLine
import com.twobits.agent.research.citedMatchIds
import com.twobits.agent.research.toRunLogLine
import com.twobits.agent.research.withCodeReads
import com.twobits.debuglog.DebugLogEntry
import com.twobits.debuglog.DebugLogEntryType
import com.twobits.debuglog.DebugLogStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/** Everything one Deep research run needs, resolved from settings by the repository. */
data class DeepResearchRequest(
    val item: Item,
    val model: String,
    val openAiAuthHeader: String,
    val openAiBaseUrl: String = "https://api.openai.com",
    /** Pro: app, operation and run-token headers for the worker. */
    val extraHeaders: Map<String, String> = emptyMap(),
    val searchProviders: List<Pair<SearchProvider, String>> = emptyList(),
    val readerProvider: ReaderProvider? = null,
    val readerKey: String? = null,
    val workerSearchUrl: String? = null,
    val workerAuthHeader: String? = null,
    val budget: AgentBudget = SHELF_SNAP_PRICE_BUDGET,
    /** Set to run the model on the phone instead: its downloaded model file. */
    val onDeviceModel: java.io.File? = null,
)

/** The design's caps for a Shelf Snap price run: 8 turns, 12 tool calls, 4 page reads, $0.06, 90 s. */
val SHELF_SNAP_PRICE_BUDGET =
    AgentBudget(maxTurns = 8, maxToolCalls = 12, maxPageReads = 4, maxCostUsd = 0.06, maxDurationMs = 90_000L)

/**
 * Deep research for Shelf Snap prices: today's fixed searches run first as the seed, then a
 * tool-using model judges each result, searches again where results are thin or off, opens the
 * listings that decide the price and finishes by citing evidence ids. Code computes the prices
 * (see [buildDeepResearchResult]). When the model can't finish, today's one-step estimate over the
 * seed evidence is shown instead, so a run is never worse than the standard pipeline.
 */
@Singleton
class ShelfSnapPriceAgent
    @Inject
    constructor(
        @dagger.hilt.android.qualifiers.ApplicationContext private val context: android.content.Context,
        private val priceResearchService: PriceResearchService,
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

        /** Test seam: the model adapter for a request. */
        internal var adapterFactory: (DeepResearchRequest) -> ModelAdapter = { request ->
            request.onDeviceModel?.let { onDeviceAdapter(it) } ?: OpenAiResponsesAdapter(
                OpenAiResponsesConfig(
                    model = request.model,
                    authHeader = request.openAiAuthHeader,
                    baseUrl = request.openAiBaseUrl,
                    extraHeaders = request.extraHeaders,
                ),
                client,
            )
        }

        /**
         * The phone's model has no tool-call API, so tools go as JSON in plain text
         * ([com.twobits.agent.TextToolAdapter]). A start marker is written before each engine load, as
         * every on-device call does, so a native crash still shows in the debug log.
         */
        private fun onDeviceAdapter(modelFile: java.io.File): ModelAdapter =
            com.twobits.agent.TextToolAdapter(
                com.twobits.agent.TextCompletion { system, conversation, _ ->
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        debugLogStore.record(
                            com.twobits.debuglog.DebugLogEntry(
                                timestampMs = System.currentTimeMillis(),
                                type = com.twobits.debuglog.DebugLogEntryType.AI_CALL,
                                op = "price-agent-start",
                                startMarker = true,
                                endpoint = "on-device",
                                model = modelFile.name,
                                requestSummary = "${conversation.length} chars",
                                success = true,
                            ),
                        )
                        com.twobits.localai.withLocalLlmEngine(context, modelFile, systemInstruction = system) { engine -> engine.generate(conversation) }
                    }
                },
            )

        suspend fun research(
            request: DeepResearchRequest,
            onProgress: (ResearchProgress) -> Unit = {},
        ): PriceResearchResult = DeepResearchEngine(adapterFactory(request)).run(ShelfSnapRun(request, onProgress))

        /**
         * Shelf Snap's parts of a Deep research run on the shared engine: today's fixed searches
         * as the seed, the marketplace tools, the follow-up reads of unpriced matches, and the
         * price range code works out from the cited listings.
         */
        private inner class ShelfSnapRun(
            private val request: DeepResearchRequest,
            private val progress: (ResearchProgress) -> Unit,
        ) : DeepResearchSteps<SearchEvidence, PriceResearchResult> {
            private val startedAt = System.currentTimeMillis()
            private val usage = UsageTally()
            private val agentReads = java.util.Collections.synchronizedList(mutableListOf<PageReadOutcome>())

            override suspend fun seed(): SearchEvidence =
                priceResearchService
                    .gatherSeedEvidence(
                        item = request.item,
                        searchProviders = request.searchProviders,
                        readerProvider = request.readerProvider,
                        readerKey = request.readerKey,
                        workerSearchUrl = request.workerSearchUrl,
                        workerAuthHeader = request.workerAuthHeader,
                        onProgress = progress,
                        maxSearchUsd = request.budget.maxCostUsd * SEED_SEARCH_SHARE,
                    ).also { usage.addEvidence(it, readerLabel(request)) }

            override fun startEvidence(
                seed: SearchEvidence,
                evidence: EvidenceStore,
            ) {
                seed.results.forEach { evidence.add(it.toEvidence(SEED_SOURCE)) }
                markSeedReads(evidence, seed.pageOutcomes)
            }

            override fun searchIsDown(seed: SearchEvidence): Boolean = searchIsDownFor(seed)

            override fun beforeModel(seed: SearchEvidence) {
                progress(ResearchProgress(ResearchProgress.Phase.SYNTHESIZING, "Checking each result against your item"))
            }

            override fun modelRequest(
                seed: SearchEvidence,
                evidence: EvidenceStore,
            ): AgentRunRequest = agentRequest(request, seed, evidence, agentReads)

            override fun onProgress(
                label: String,
                seed: SearchEvidence,
            ) {
                progress(progressFor(label, seed))
            }

            override fun onEvent(event: AgentEvent) = logEvent(event, request, usage)

            override suspend fun afterFinish(
                seed: SearchEvidence,
                run: AgentRunResult,
            ): AgentRunResult {
                relinkJudgedRedirects(request, run.evidence)
                return readUnpricedMatches(request, run, usage, agentReads, seed, progress)
            }

            override fun result(
                seed: SearchEvidence,
                run: AgentRunResult,
            ): PriceResearchResult =
                buildDeepResearchResult(
                    run,
                    seed,
                    itemHasModel = request.item.model.isNotBlank(),
                    itemBrand = request.item.brand,
                    itemWords = productWords(request.item),
                    reads = seed.pageOutcomes + synchronized(agentReads) { agentReads.toList() },
                )

            override suspend fun fallback(
                seed: SearchEvidence,
                run: AgentRunResult?,
            ): PriceResearchResult = fallback(request, seed, run, usage)

            override fun complete(
                answer: PriceResearchResult,
                seed: SearchEvidence,
                run: AgentRunResult?,
            ): PriceResearchResult {
                val totals = usage.list()
                debugLogStore.record(runSummaryEntry("price-agent-summary", totals, System.currentTimeMillis() - startedAt))
                // With search down the model never ran, so there's no run to add to Debug info.
                if (run == null) return answer
                return answer.withDebug(seed, run, request, startedAt, totals, synchronized(agentReads) { agentReads.toList() })
            }
        }

        /**
         * One more try, at the end, at Google redirect links the model judged a match or near
         * match: by then Google has usually released them, and a listing on its real address can
         * set a price. Others aren't worth the call.
         */
        private suspend fun relinkJudgedRedirects(
            request: DeepResearchRequest,
            evidence: EvidenceStore,
        ) {
            val verdicts = evidence.verdicts()
            val pending =
                evidence.all().filter { record ->
                    isSearchRedirect(record.url) && verdicts[record.id]?.verdict.let { it == Verdict.MATCH || it == Verdict.NEAR_MATCH }
                }
            if (pending.isEmpty()) return
            val backend = searchBackend(request) ?: return
            val resolved = runCatching { backend.resolveLater(pending.map { it.url }) }.getOrDefault(emptyMap())
            pending.forEach { record ->
                resolved[record.url]?.let { address -> evidence.relink(record.id, address, marketplaceKeyFromUrl(address)) }
            }
        }

        /**
         * Opens, in code, the cited matches that still have no price, so the page reader can
         * price them. On the Dec 25 Sony remote run all 6 matches came from a later
         * model-number search and the model never opened one, so the in-app browser, which had
         * only read the first searches' results, was never pointed at the listings that mattered.
         * Matches come before near matches; at most [MAX_CODE_READS] pages. The in-app browser
         * reads on the phone for nothing; a paid reader gets only what's left of the run's page
         * reads and cost cap. Returns the run with these reads counted in its totals.
         */
        private suspend fun readUnpricedMatches(
            request: DeepResearchRequest,
            run: AgentRunResult,
            usage: UsageTally,
            agentReads: MutableList<PageReadOutcome>,
            seed: SearchEvidence,
            onProgress: (ResearchProgress) -> Unit,
        ): AgentRunResult {
            val readerProvider = request.readerProvider ?: return run
            val readerKey = request.readerKey?.takeIf { it.isNotBlank() } ?: return run
            if (request.workerSearchUrl != null) return run
            val free = readerProvider == ReaderProvider.IN_APP
            val readCost = if (free) 0.0 else READ_COST_USD
            val allowed =
                if (free) {
                    MAX_CODE_READS_IN_APP
                } else {
                    val byReads = request.budget.maxPageReads - run.pageReads
                    val byCost = ((request.budget.maxCostUsd - run.costUsd) / readCost).toInt()
                    minOf(MAX_CODE_READS, byReads, byCost)
                }
            if (allowed <= 0) return run
            val evidence = run.evidence
            val cited = run.citedMatchIds()
            val alreadyRead = synchronized(agentReads) { agentReads.map { it.url }.toSet() }
            val verdicts = evidence.verdicts()
            // A match whose page an earlier read found gone is set aside with that reason, not
            // opened again. One that was only blocked (a bot check, a sign-in wall) isn't opened
            // again either, but keeps its verdict, so its search result's price still counts.
            evidence.all().forEach { record ->
                val verdict = verdicts[record.id]?.verdict
                if (verdict == Verdict.MATCH || verdict == Verdict.NEAR_MATCH || record.id in cited) {
                    failedRead(record.url, seed, agentReads)
                        ?.takeIf { !it.unreadable }
                        ?.let { evidence.setVerdict(record.id, Verdict.REJECT, "$PAGE_CHECK_NOTE ${it.reason}") }
                }
            }
            val candidates =
                evidence
                    .all()
                    .filter { record ->
                        val verdict = verdicts[record.id]?.verdict
                        (record.id in cited || verdict == Verdict.MATCH || verdict == Verdict.NEAR_MATCH) &&
                            !isSearchRedirect(record.url) &&
                            record.url !in alreadyRead &&
                            failedRead(record.url, seed, agentReads) == null &&
                            !record.pageVerified &&
                            (record.platform != "ebay" || ebayPagesReadable(readerProvider)) &&
                            readerOpensPage(readerProvider, record.url, record.platform) &&
                            confirmedPrice(record, verdicts[record.id]?.statedPrice) == null &&
                            singleAmountInText(record) == null
                    }.sortedBy { if (it.id in cited || verdicts[it.id]?.verdict == Verdict.MATCH) 0 else 1 }
                    .take(allowed)
            if (candidates.isEmpty()) return run
            onProgress(ResearchProgress(ResearchProgress.Phase.VERIFYING, "Opening ${candidates.size} matched listings to read their prices"))
            val reader = pageReaderResolver.resolve(readerProvider)
            val context = ToolContext(evidence)
            coroutineScope {
                candidates
                    .map { record ->
                        async {
                            val started = System.currentTimeMillis()
                            var read: PageReadOutcome? = null
                            val tool =
                                ReadPageTool(
                                    reader = reader,
                                    readerKey = readerKey,
                                    readerLabel = readerProvider.readerLabel,
                                    rejectionReason = priceResearchService::confirmedListingRejectionReason,
                                    readsEbay = ebayPagesReadable(readerProvider),
                                    inAppBrowser = readerProvider == ReaderProvider.IN_APP,
                                    onOutcome = {
                                        read = it
                                        agentReads.add(it)
                                    },
                                    readCostUsd = readCost,
                                    earlierFailedRead = { url -> failedRead(url, seed, agentReads) },
                                )
                            val outcome = runCatching { tool.call(JsonObject().apply { addProperty("id", record.id) }, context) }.getOrNull()
                            val failed = outcome !is ToolOutcome.Ok
                            usage.add(readerProvider.readerLabel, failed = if (failed) 1 else 0)
                            // No model turn follows these reads, so a page that was read and shown
                            // not to be a live listing (removed, dead) is set aside here, not priced.
                            read
                                ?.takeIf { !it.verified && !it.unreadable }
                                ?.let { evidence.setVerdict(record.id, Verdict.REJECT, "$PAGE_CHECK_NOTE ${it.reason ?: "not a live listing"}") }
                            val detail = read?.detail
                            debugLogStore.record(
                                DebugLogEntry(
                                    timestampMs = System.currentTimeMillis(),
                                    type = DebugLogEntryType.SERVICE_CALL,
                                    op = "price-agent-read-match",
                                    endpoint = readerProvider.readerLabel,
                                    requestSummary = record.url,
                                    success = !failed,
                                    responseSnippet = detail?.take(LOG_SUMMARY_CHARS),
                                    durationMs = System.currentTimeMillis() - started,
                                ),
                            )
                        }
                    }.awaitAll()
            }
            val reads = candidates.size
            // The model finished before these reads, so it couldn't cite a match that only now has
            // a price (Dec 25: four Mercari matches read at $17-$42 showed as "judged a match but
            // not used"). A match whose own page now gives its price joins the cited matches.
            val nowPriced =
                candidates
                    .map { it.id }
                    .filter { id ->
                        val record = evidence.get(id) ?: return@filter false
                        val verdict = evidence.verdict(id)
                        verdict?.verdict == Verdict.MATCH && confirmedPrice(record, verdict.statedPrice) != null
                    }
            return run.withCodeReads(reads, readCost, nowPriced)
        }

        private fun readerLabel(request: DeepResearchRequest): String? = request.readerProvider?.readerLabel

        /** Which service a tool's calls go to, as the debug log and Debug info name it. */
        private fun serviceFor(
            event: AgentEvent.ToolRun,
            request: DeepResearchRequest,
        ): String =
            when {
                event.tool == "read_page" -> readerLabel(request) ?: "Page reader"
                event.providerKey == "worker-search" -> "Pro search"
                else -> SearchProvider.fromKey(event.providerKey.orEmpty()).displayName
            }

        /** Counts each model turn and tool run and writes it to the debug log as it happens. */
        private fun logEvent(
            event: AgentEvent,
            request: DeepResearchRequest,
            usage: UsageTally,
        ) {
            val line = event.toRunLogLine("price-agent", LOG_SUMMARY_CHARS)
            val failed = if (line.success) 0 else 1
            when (event) {
                is AgentEvent.ModelCall -> {
                    usage.add(DEEP_RESEARCH_SERVICE, failed = failed, inputTokens = event.usage.inputTokens, outputTokens = event.usage.outputTokens)
                    debugLogStore.record(logEntry(line, DebugLogEntryType.AI_CALL, request.openAiBaseUrl, request.model))
                }

                is AgentEvent.ToolRun -> {
                    val service = serviceFor(event, request)
                    usage.add(service, failed = failed)
                    debugLogStore.record(logEntry(line, DebugLogEntryType.SERVICE_CALL, service))
                }
            }
        }

        private fun logEntry(
            line: RunLogLine,
            type: DebugLogEntryType,
            endpoint: String,
            model: String? = null,
        ) = DebugLogEntry(
            timestampMs = System.currentTimeMillis(),
            type = type,
            op = line.op,
            endpoint = endpoint,
            model = model,
            requestSummary = line.summary,
            success = line.success,
            responseSnippet = line.detail,
            durationMs = line.durationMs,
        )

        private fun agentRequest(
            request: DeepResearchRequest,
            seed: SearchEvidence,
            evidence: EvidenceStore,
            agentReads: MutableList<PageReadOutcome>,
        ): AgentRunRequest =
            AgentRunRequest(
                systemPrompt = priceAgentSystemPrompt(),
                userMessage = priceAgentUserMessage(request.item, evidence.all(), request.budget),
                tools = buildTools(request, agentReads, seed),
                finishSpec = PRICE_FINISH_SPEC,
                budget = request.budget,
                modelPrice = modelPriceFor(request.model),
                evidence = evidence,
                seedTrace = seedTrace(seed),
                seedCostUsd = seedCostUsd(seed, request),
                judgesEvidence = true,
            )

        private fun buildTools(
            request: DeepResearchRequest,
            agentReads: MutableList<PageReadOutcome>,
            seed: SearchEvidence,
        ): List<AgentTool> {
            val backend = searchBackend(request, seed.downProviderKeys) ?: return emptyList()
            val tools =
                mutableListOf<AgentTool>(
                    MarketplaceSearchTool(backend),
                    SearchAllMarketplacesTool(backend, brand = request.item.brand, maxCallUsd = request.budget.maxCostUsd * SEARCH_ALL_SHARE),
                    WebSearchTool(backend),
                )
            val readerProvider = request.readerProvider
            val readerKey = request.readerKey
            if (request.workerSearchUrl == null && readerProvider != null && !readerKey.isNullOrBlank()) {
                tools.add(
                    ReadPageTool(
                        reader = pageReaderResolver.resolve(readerProvider),
                        readerKey = readerKey,
                        readerLabel = readerProvider.readerLabel,
                        rejectionReason = priceResearchService::confirmedListingRejectionReason,
                        onOutcome = { agentReads.add(it) },
                        readCostUsd = if (readerProvider == ReaderProvider.IN_APP) 0.0 else READ_COST_USD,
                        readsEbay = ebayPagesReadable(readerProvider),
                        inAppBrowser = readerProvider == ReaderProvider.IN_APP,
                        earlierFailedRead = { url -> failedRead(url, seed, agentReads) },
                    ),
                )
            }
            return tools
        }

        /**
         * Pro uses the worker's search. Own key uses every enabled provider, one after another
         * when a search fails: those that honour `site:` first, and any whose searches all
         * failed in the seed ([downProviderKeys]) last.
         */
        private fun searchBackend(
            request: DeepResearchRequest,
            downProviderKeys: Set<String> = emptySet(),
        ): AgentSearchBackend? {
            val workerUrl = request.workerSearchUrl
            val workerAuth = request.workerAuthHeader
            if (workerUrl != null && workerAuth != null) return WorkerSearchBackend(workerUrl, workerAuth, client)
            val candidates =
                request.searchProviders
                    .mapNotNull { (provider, key) -> searchResolver.resolve(provider)?.let { OwnKeySearchBackend(it, key) } }
                    .sortedWith(compareBy({ it.providerKey in downProviderKeys }, { !it.honorsSiteFilter }))
            return candidates.takeIf { it.isNotEmpty() }?.let(::FailoverSearchBackend)
        }

        /**
         * The earlier read of [url] in this run, in the seed or by the agent, that showed it isn't a
         * live listing (gone, a bot check, a sign-in wall), or null. A read that returned nothing
         * may work a second time, so it doesn't count.
         */
        private fun failedRead(
            url: String,
            seed: SearchEvidence,
            agentReads: List<PageReadOutcome>,
        ): PageReadOutcome? {
            val earlier = seed.pageOutcomes + synchronized(agentReads) { agentReads.toList() }
            return earlier.lastOrNull { it.url == url && !it.verified && it.reason != null && it.reason != NOTHING_READ }
        }

        /**
         * Marks each listing the seed's page reads found live, and that has a price, as read, with
         * the price its page showed, so neither the model nor [readUnpricedMatches] opens it again. Rich's Dec 29 run
         * opened an eBay and a Poshmark page twice: the seed had read them, but their records
         * didn't say so.
         */
        private fun markSeedReads(
            evidence: EvidenceStore,
            reads: List<PageReadOutcome>,
        ) {
            val live = reads.filter { it.verified }.associateBy { stripTrackingParams(it.url) }
            if (live.isEmpty()) return
            evidence.all().forEach { record ->
                val read = live[stripTrackingParams(record.url)] ?: return@forEach
                val price = record.price ?: read.pagePrice?.takeIf { it.isFinite() && it > 0.0 }
                // Only a read that leaves a price behind counts as done. The seed keeps page text
                // for a few reads only, and a cloud reader's page price is often in that text
                // alone, so a record with no price from the read stays open to be read again.
                if (price == null && singleAmountInText(record) == null) return@forEach
                evidence.update(record.id) { it.copy(pageVerified = true, price = price) }
            }
        }

        /** True when the seed ran searches and every one failed, even on a second try. */
        private fun searchIsDownFor(seed: SearchEvidence): Boolean = seed.results.isEmpty() && seed.error != null && seed.queries.isNotEmpty() && seed.queries.all { it.error != null }

        private suspend fun fallback(
            request: DeepResearchRequest,
            seed: SearchEvidence,
            run: AgentRunResult?,
            usage: UsageTally,
        ): PriceResearchResult {
            val reason =
                if (run == null) {
                    "No search answered, so this is an AI estimate without live listings."
                } else if (run.error != null) {
                    "The research model stopped partway, so this is the standard one-step estimate."
                } else {
                    "The research model didn't write up an answer, so this is the standard one-step estimate."
                }
            val standard =
                priceResearchService.synthesizeFromEvidence(
                    item = request.item,
                    evidence = seed,
                    model = request.model,
                    openAiBaseUrl = request.openAiBaseUrl,
                    openAiAuthHeader = request.openAiAuthHeader,
                    readerProvider = request.readerProvider,
                    logRunSummary = false,
                )
            // The one-step estimate's own model call counts toward this run's totals too.
            standard.research.debug
                ?.serviceUsage
                ?.filter { it.name == "OpenAI" }
                ?.forEach { usage.add(it.name, it.calls, it.failedCalls, it.inputTokens, it.outputTokens) }
            if (standard.error != null) return standard
            val info =
                DeepResearchInfo(
                    steps = run?.trace?.filter { it.kind != StepKind.MODEL }?.map { it.label } ?: seedTrace(seed).map { it.label },
                    costUsd = run?.costUsd ?: seedCostUsd(seed, request),
                    modelTurns = run?.modelTurns ?: 0,
                    toolCalls = run?.toolCalls ?: 0,
                    pageReads = run?.pageReads ?: 0,
                    fallbackReason = reason,
                )
            return standard.copy(research = standard.research.copy(deepResearch = info))
        }

        private fun PriceResearchResult.withDebug(
            seed: SearchEvidence,
            run: AgentRunResult,
            request: DeepResearchRequest,
            startedAt: Long,
            usage: List<ServiceUsage>,
            agentReads: List<PageReadOutcome>,
        ): PriceResearchResult {
            if (error != null) return this
            // Every page opened in the run, before and during Deep research, so the Debug info's
            // page list, its count and the reader's call count agree.
            val allReads = seed.pageOutcomes + agentReads
            val debug =
                (research.debug ?: MarketResearchDebug())
                    .copy(
                        queries = seed.queries,
                        pagesRead = allReads.count { !it.unreadable },
                        pageOutcomes = allReads,
                        searchMs = seed.searchMs,
                        readMs = seed.readMs,
                        synthesisMs = run.durationMs,
                        totalMs = System.currentTimeMillis() - startedAt,
                        synthesisPrompt = priceAgentSystemPrompt().take(DEBUG_PROMPT_CHARS),
                    ).copy(
                        totalApiCalls = usage.sumOf { it.calls },
                        servicesUsed = usage.map { it.name },
                        serviceUsage = usage,
                    )
            return copy(research = research.copy(debug = debug))
        }

        /**
         * Pro only: asks the worker for a Deep research run. The worker counts it against the
         * month's deep checks and returns a run token that caps what the run's model calls may
         * spend. Returns the token, or why no run was granted.
         */
        suspend fun startProRun(
            workerBase: String,
            authHeader: String,
        ): ProRunGrant =
            withContext(Dispatchers.IO) {
                val body =
                    JsonObject().apply {
                        addProperty("app", "shelfsnap")
                        addProperty("kind", "price")
                    }
                val request =
                    Request
                        .Builder()
                        .url("${workerBase.trimEnd('/')}/v1/agent/run")
                        .addHeader("Authorization", authHeader)
                        .addHeader("X-TwoBits-App", "shelfsnap")
                        .addHeader("Content-Type", "application/json")
                        .post(body.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                        .build()
                runCatching {
                    client.newCall(request).execute().use { response ->
                        parseProRunGrant(response.code, response.body?.string().orEmpty())
                    }
                }.getOrElse { ProRunGrant(token = null, refusal = "Deep research couldn't reach the Pro service.") }
            }

        private companion object {
            const val SEED_SOURCE = "seed"
            const val DEBUG_PROMPT_CHARS = 800
            const val LOG_SUMMARY_CHARS = 300
            const val MAX_CODE_READS = 6

            /**
             * The in-app browser reads on the phone for nothing, and a read now ends once the
             * price shows, so it opens more of the matches and close variants that have no price.
             */
            const val MAX_CODE_READS_IN_APP = 10

            /** The share of the run's cost cap the first round of searches may take. */
            const val SEED_SEARCH_SHARE = 0.5

            /** The share of the run's cost cap one search_all_marketplaces call may take. */
            const val SEARCH_ALL_SHARE = 0.5
            const val DEEP_RESEARCH_SERVICE = "OpenAI (Deep research)"
        }
    }

/** The worker's answer to a Pro run request. */
data class ProRunGrant(
    val token: String?,
    val remaining: Int? = null,
    val refusal: String? = null,
)

internal fun parseProRunGrant(
    code: Int,
    body: String,
): ProRunGrant {
    val json = runCatching { JsonParser.parseString(body).asJsonObject }.getOrNull()
    val token = json?.get("run_token")?.takeIf { it.isJsonPrimitive }?.asString
    return when {
        code in HTTP_OK_RANGE && token != null ->
            ProRunGrant(token, json.get("remaining")?.takeIf { it.isJsonPrimitive }?.asInt)
        code == HTTP_TOO_MANY -> ProRunGrant(null, 0, "You've used this month's Deep research checks.")
        else -> ProRunGrant(null, refusal = "Deep research isn't available on Pro right now.")
    }
}

private fun seedTrace(seed: SearchEvidence): List<TraceStep> =
    buildList {
        val failed = seed.queries.count { it.error != null }
        val label =
            when {
                seed.queries.isNotEmpty() && failed == seed.queries.size -> "Ran the standard ${seed.queries.size} searches, and none got an answer"
                failed > 0 -> "Ran the standard ${seed.queries.size} searches ($failed failed) and kept ${seed.results.size} results"
                else -> "Ran the standard ${seed.queries.size} searches and kept ${seed.results.size} results"
            }
        add(TraceStep(StepKind.SEED, label))
        val opened = seed.pageOutcomes.size
        if (opened > 0) {
            val readable = seed.pageOutcomes.count { !it.unreadable }
            val unreadableNote = if (readable < opened) ", ${opened - readable} couldn't be read" else ""
            add(TraceStep(StepKind.SEED, "Opened $opened listings to check them$unreadableNote"))
        }
    }

internal fun seedCostUsd(
    seed: SearchEvidence,
    request: DeepResearchRequest,
): Double {
    val average =
        request.searchProviders
            .map { searchCostUsd(it.first) }
            .average()
            .takeIf { it.isFinite() } ?: 0.0
    // Only searches that got an answer are billed, each at its own provider's price: a run whose
    // first round failed and then recovered would otherwise be charged twice (Codex on #265).
    val searches =
        seed.queries
            .filter { it.error == null }
            .sumOf { query ->
                if (request.workerSearchUrl != null) {
                    searchCostUsd(SearchProvider.SEARCHAPI)
                } else {
                    SearchProvider.entries.firstOrNull { it.displayName == query.label }?.let(::searchCostUsd) ?: average
                }
            }
    // The in-app browser reads on the phone, at no cost.
    val perRead = if (request.readerProvider == ReaderProvider.IN_APP) 0.0 else SEED_READ_COST_USD
    return searches + seed.readAttempts * perRead
}

private fun progressFor(
    label: String,
    seed: SearchEvidence,
): ResearchProgress {
    val phase =
        when {
            label.startsWith("Opening") -> ResearchProgress.Phase.VERIFYING
            label.startsWith("Searching") -> ResearchProgress.Phase.SEARCHING
            else -> ResearchProgress.Phase.SYNTHESIZING
        }
    return ResearchProgress(
        phase = phase,
        detail = label,
        queriesRun = seed.queries.size,
        resultsFound = seed.legitResultsFound,
        pagesConfirmed = seed.pagesRead,
        pagesTarget = seed.pagesTarget,
    )
}

/** Token prices for the cost cap. Unknown models use the dearest listed price to stay safe. */
internal fun modelPriceFor(model: String): ModelPrice =
    when {
        model.startsWith("gpt-6-luna") -> ModelPrice(0.10, 0.50)
        model.startsWith("gpt-5.4-mini") -> ModelPrice(0.75, 4.50)
        else -> ModelPrice(1.00, 5.00)
    }

private val HTTP_OK_RANGE = 200..299
private const val HTTP_TOO_MANY = 429
private const val SEED_READ_COST_USD = 0.001

/** eBay pages are opened only by the in-app browser, which reads them as the phone's browser shows them. */
internal fun ebayPagesReadable(provider: ReaderProvider?): Boolean = EBAY_PAGES_IN_APP_BROWSER && provider == ReaderProvider.IN_APP
