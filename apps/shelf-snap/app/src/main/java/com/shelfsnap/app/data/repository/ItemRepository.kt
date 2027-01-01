package com.shelfsnap.app.data.repository

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.shelfsnap.app.data.listing.ListingCopy
import com.shelfsnap.app.data.local.ItemDao
import com.shelfsnap.app.data.local.LocalListingResult
import com.shelfsnap.app.data.local.LocalListingService
import com.shelfsnap.app.data.local.LocalModelManager
import com.shelfsnap.app.data.local.LocalVisionService
import com.shelfsnap.app.data.local.toDomain
import com.shelfsnap.app.data.local.toEntity
import com.shelfsnap.app.data.model.Condition
import com.shelfsnap.app.data.model.DeepResearchInfo
import com.shelfsnap.app.data.model.Item
import com.shelfsnap.app.data.model.MarketResearch
import com.shelfsnap.app.data.model.Platform
import com.shelfsnap.app.data.model.ReasoningModel
import com.shelfsnap.app.data.model.VisionModel
import com.shelfsnap.app.data.pro.executionModeFromSourceKey
import com.shelfsnap.app.data.remote.DraftItemResult
import com.shelfsnap.app.data.remote.ListingGenerationService
import com.shelfsnap.app.data.remote.PriceResearchResult
import com.shelfsnap.app.data.remote.PriceResearchService
import com.shelfsnap.app.data.remote.ResearchProgress
import com.shelfsnap.app.data.remote.VisionAnalysisService
import com.shelfsnap.app.data.remote.agent.DeepResearchRequest
import com.shelfsnap.app.data.remote.agent.ShelfSnapPriceAgent
import com.shelfsnap.app.data.remote.search.IN_APP_READER_KEY
import com.shelfsnap.app.data.remote.search.ReaderProvider
import com.shelfsnap.app.data.remote.search.SearchProvider
import com.shelfsnap.app.util.ApiKeyValidator
import com.twobits.billing.SubscriptionRepository
import com.twobits.billing.SubscriptionTier
import com.twobits.core.localmodels.LocalLlmModel
import com.twobits.core.pro.ExecutionMode
import com.twobits.design.ThemeMode
import com.twobits.securestore.CredentialCrypto
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ItemRepository
    @Inject
    constructor(
        private val dao: ItemDao,
        private val visionService: VisionAnalysisService,
        private val priceResearchService: PriceResearchService,
        private val priceAgent: ShelfSnapPriceAgent,
        private val listingGenerationService: ListingGenerationService,
        private val localListingService: LocalListingService,
        private val localVisionService: LocalVisionService,
        private val localModelManager: LocalModelManager,
        private val dataStore: DataStore<Preferences>,
        private val subscriptionRepository: SubscriptionRepository,
        private val crypto: CredentialCrypto,
    ) {
        companion object {
            const val WORKER_BASE = "https://api.twobits.app"
            private val KEY_API_KEY = stringPreferencesKey("openai_api_key")
            private val KEY_SEARCH_PROVIDER = stringPreferencesKey("search_provider")
            private val KEY_SEARCH_API_KEY = stringPreferencesKey("search_api_key") // legacy — migration fallback for Jina
            private val KEY_JINA_API_KEY = stringPreferencesKey("jina_search_api_key")
            private val KEY_FIRECRAWL_API_KEY = stringPreferencesKey("firecrawl_api_key")
            private val KEY_READER_PROVIDER = stringPreferencesKey("reader_provider")
            private val KEY_BRAVE_API_KEY = stringPreferencesKey("brave_search_api_key")
            private val KEY_SEARCHAPI_API_KEY = stringPreferencesKey("searchapi_search_api_key")
            private val KEY_SERPER_API_KEY = stringPreferencesKey("serper_search_api_key")
            private val KEY_JINA_SEARCH_ENABLED = booleanPreferencesKey("jina_search_enabled")
            private val KEY_BRAVE_SEARCH_ENABLED = booleanPreferencesKey("brave_search_enabled")
            private val KEY_SEARCHAPI_SEARCH_ENABLED = booleanPreferencesKey("searchapi_search_enabled")
            private val KEY_SERPER_SEARCH_ENABLED = booleanPreferencesKey("serper_search_enabled")
            private val KEY_AUTO_ANALYZE = booleanPreferencesKey("auto_analyze")
            private val KEY_VISION_MODEL = stringPreferencesKey("vision_model")
            private val KEY_REASONING_MODEL = stringPreferencesKey("reasoning_model")
            private val KEY_VISION_SOURCE = stringPreferencesKey("vision_source")

            // Market-research source. Historically named "text_source" and shared with listing
            // generation; listing generation now has its own KEY_LISTING_SOURCE below, so this key
            // is kept (not renamed) to avoid silently resetting existing users' saved preference.
            private val KEY_TEXT_SOURCE = stringPreferencesKey("text_source")
            private val KEY_LISTING_SOURCE = stringPreferencesKey("listing_source")
            private val KEY_AI_CONDITION_DETECTION = booleanPreferencesKey("ai_condition_detection")
            private val KEY_AUTO_PRICE_ESTIMATE = booleanPreferencesKey("auto_price_estimate")
            private val KEY_MULTI_PHOTO_ANALYSIS = booleanPreferencesKey("multi_photo_analysis")
            private val KEY_THEME_MODE = stringPreferencesKey("theme_mode")
            private val KEY_DEEP_RESEARCH = booleanPreferencesKey("deep_research")
        }

        // ── Inventory ─────────────────────────────────────────────────────────────

        fun observeAll(): Flow<List<Item>> = dao.observeAll().map { list -> list.map { it.toDomain() } }

        fun search(query: String): Flow<List<Item>> = dao.observeFiltered(query.trim()).map { list -> list.map { it.toDomain() } }

        suspend fun getById(id: Long): Item? = dao.getById(id)?.toDomain()

        suspend fun save(item: Item): Long = dao.insert(item.toEntity())

        suspend fun update(item: Item) = dao.update(item.toEntity())

        /**
         * Saves [research] onto the item as it is stored now and returns it, or null when the
         * item was deleted meanwhile. Reading the stored row rather than taking a whole [Item]
         * keeps edits made while research ran.
         */
        suspend fun saveMarketResearch(
            itemId: Long,
            research: MarketResearch,
        ): Item? {
            val latest = getById(itemId) ?: return null
            val updated = latest.copy(marketResearch = research, updatedAt = System.currentTimeMillis())
            update(updated)
            return updated
        }

        suspend fun delete(id: Long) = dao.deleteById(id)

        // ── AI Analysis ───────────────────────────────────────────────────────────

        /**
         * Sends [photoPaths] to the vision service for analysis. When multi-photo analysis is
         * off (Settings → AI), only [primaryPhotoIndex] is sent — cheaper and faster for the
         * common case of one clear photo, at the cost of identification quality when the
         * distinguishing detail (a label on the back, a tag inside a collar) is only visible in
         * a different shot. Condition and price-estimate fields are stripped from the result
         * (back to their manual-entry defaults) when their respective Settings → AI toggle is
         * off — the model is still asked for them in the same call (no separate request to
         * suppress), the values are just discarded so they don't override the user's own input.
         * Returns a [DraftItemResult]; caller must check [DraftItemResult.error].
         */
        suspend fun analysePhotos(
            photoPaths: List<String>,
            modelOverride: VisionModel? = null,
            primaryPhotoIndex: Int = 0,
        ): DraftItemResult {
            val effectivePaths =
                if (observeMultiPhotoAnalysis().firstOrNull() == true) {
                    photoPaths
                } else {
                    listOfNotNull(photoPaths.getOrNull(primaryPhotoIndex) ?: photoPaths.firstOrNull())
                }
            val model = (modelOverride ?: getVisionModel()).apiName
            val sourceKey = dataStore.data.firstOrNull()?.get(KEY_VISION_SOURCE) ?: "byok"
            val executionMode = executionModeFromSourceKey(sourceKey)
            val result =
                when (executionMode) {
                    ExecutionMode.PRO -> {
                        val appUserId = subscriptionRepository.getAppUserId()
                        visionService.analyse(
                            photoPaths = effectivePaths,
                            apiKey = appUserId,
                            model = model,
                            baseUrl = WORKER_BASE,
                            authHeader = "Bearer $appUserId",
                        )
                    }

                    ExecutionMode.LOCAL -> {
                        val modelFile = localVisionModelFile()
                        when {
                            effectivePaths.isEmpty() -> {
                                DraftItemResult(error = "No photo to analyse.")
                            }

                            modelFile == null -> {
                                DraftItemResult(
                                    error =
                                        "No vision-capable local model downloaded. Go to Settings → AI → Vision " +
                                            "and download Gemma 4 E2B or E4B — other local models can't analyse photos.",
                                )
                            }

                            effectivePaths.size == 1 -> {
                                localVisionService.analyse(effectivePaths.first(), modelFile)
                            }

                            else -> {
                                localVisionService.analyseMultiple(effectivePaths, modelFile)
                            }
                        }
                    }

                    ExecutionMode.BYOK, ExecutionMode.OFF -> {
                        visionService.analyse(effectivePaths, getApiKey(), model)
                    }
                }
            if (result.error != null) return result
            return result.copy(
                condition = if (getAiConditionDetection()) result.condition else Condition.GOOD,
                estimatedValue = if (getAutoPriceEstimate()) result.estimatedValue else 0.0,
                executionMode = executionMode.name,
            )
        }

        // ── Price research ──────────────────────────────────────────────────────────

        /**
         * Researches a resale price for [item] using OpenAI inference plus the
         * configured web-search provider. Caller must check [PriceResearchResult.error].
         *
         * Preflights the selected source before doing any network work, so a missing BYOK key, an
         * inactive Pro subscription, or the feature being turned off fails immediately with a clear
         * message instead of spinning for several seconds before the underlying call errors out.
         */
        suspend fun researchPrice(
            item: Item,
            onProgress: (ResearchProgress) -> Unit = {},
        ): PriceResearchResult {
            val sourceKey = dataStore.data.firstOrNull()?.get(KEY_TEXT_SOURCE) ?: "byok"
            val mode = executionModeFromSourceKey(sourceKey)

            when (mode) {
                ExecutionMode.BYOK -> {
                    // Checks enabled *and keyed* providers, not just the enabled toggle —
                    // searchapi/jina default their toggle to true on a fresh install while the
                    // key itself defaults blank, so the toggle alone would pass this preflight
                    // even though enabledSearchProviders() filters both back out below.
                    if (getApiKey().isBlank() || enabledSearchProviders().isEmpty()) {
                        return PriceResearchResult(
                            error = "Add an OpenAI key in AI configuration and enable at least one search provider in Settings → Services.",
                        )
                    }
                }

                ExecutionMode.PRO -> {
                    // Refresh first so a cold-started Pro subscriber isn't rejected as Free.
                    subscriptionRepository.ensureFresh()
                    if (subscriptionRepository.subscriptionTier.value !is SubscriptionTier.Pro) {
                        return PriceResearchResult(error = "Market research needs an active Shelf Snap Pro subscription.")
                    }
                }

                ExecutionMode.OFF -> {
                    return PriceResearchResult(error = "Market research is turned off in AI configuration.")
                }

                ExecutionMode.LOCAL -> {
                    if (enabledSearchProviders().isEmpty()) {
                        return PriceResearchResult(
                            error = "Enable at least one web search provider in Settings → Services for local research.",
                        )
                    }
                    if (localModelFile() == null) {
                        return PriceResearchResult(
                            error = "No local model downloaded. Go to Settings → AI configuration to download one.",
                        )
                    }
                }
            }

            return when (mode) {
                ExecutionMode.PRO -> {
                    val appUserId = subscriptionRepository.getAppUserId()
                    if (getDeepResearch()) return researchPriceDeepPro(item, appUserId, onProgress)
                    priceResearchService.research(
                        item = item,
                        openAiKey = appUserId,
                        model = getReasoningModel().apiName,
                        openAiBaseUrl = WORKER_BASE,
                        openAiAuthHeader = "Bearer $appUserId",
                        workerSearchUrl = "$WORKER_BASE/v1/shelfsnap/search",
                        workerAuthHeader = "Bearer $appUserId",
                        onProgress = onProgress,
                    )
                }

                ExecutionMode.LOCAL -> {
                    if (getDeepResearch()) {
                        // Deep research on the phone's model, with the same tools and searches.
                        return priceAgent.research(
                            DeepResearchRequest(
                                item = item,
                                model = "on-device",
                                openAiAuthHeader = "",
                                searchProviders = enabledSearchProviders(),
                                readerProvider = getReaderProvider(),
                                readerKey = getActiveReaderKey().ifBlank { null },
                                onDeviceModel = requireNotNull(localModelFile()) { "checked above" },
                            ),
                            onProgress,
                        )
                    }
                    priceResearchService.researchLocal(
                        item = item,
                        modelFile = requireNotNull(localModelFile()) { "checked above" },
                        searchProviders = enabledSearchProviders(),
                        // Same reasoning as the BYOK branch below: a saved key for the active
                        // reader provider enables page reading regardless of whether that
                        // provider's own search is enabled.
                        readerProvider = getReaderProvider(),
                        readerKey = getActiveReaderKey().ifBlank { null },
                        onProgress = onProgress,
                    )
                }

                ExecutionMode.BYOK, ExecutionMode.OFF -> {
                    if (getDeepResearch()) return researchPriceDeepOwnKey(item, onProgress)
                    priceResearchService.research(
                        item = item,
                        openAiKey = getApiKey(),
                        searchProviders = enabledSearchProviders(),
                        // Page reading and a provider's own search engine (e.g. Jina's r.jina.ai
                        // vs s.jina.ai) are separate products/keys. A saved reader key enables
                        // reading — opening the actual listing page for real price/condition/sold
                        // text — even when that provider's search is off, e.g. SearchAPI finds
                        // the listing and the reader only verifies it. Brave/SearchAPI have no
                        // reader endpoint of their own.
                        readerProvider = getReaderProvider(),
                        readerKey = getActiveReaderKey().ifBlank { null },
                        model = getReasoningModel().apiName,
                        onProgress = onProgress,
                    )
                }
            }
        }

        /**
         * Deep research with the user's own OpenAI key and search providers. Runs on the phone,
         * like the standard pipeline; only the model's role changes.
         */
        private suspend fun researchPriceDeepOwnKey(
            item: Item,
            onProgress: (ResearchProgress) -> Unit,
        ): PriceResearchResult {
            val apiKey = getApiKey()
            if (!ApiKeyValidator.isValid(apiKey)) return PriceResearchResult(error = PriceResearchService.ERROR_INVALID_KEY)
            return priceAgent.research(
                DeepResearchRequest(
                    item = item,
                    model = getReasoningModel().apiName,
                    openAiAuthHeader = "Bearer $apiKey",
                    searchProviders = enabledSearchProviders(),
                    readerProvider = getReaderProvider(),
                    readerKey = getActiveReaderKey().ifBlank { null },
                ),
                onProgress,
            )
        }

        /**
         * Deep research on Pro: the worker grants a run (one of the month's deep checks) and a
         * run token that caps the run's model spend. Without a grant the standard research runs,
         * with a note saying why.
         */
        private suspend fun researchPriceDeepPro(
            item: Item,
            appUserId: String,
            onProgress: (ResearchProgress) -> Unit,
        ): PriceResearchResult {
            val auth = "Bearer $appUserId"
            val grant = priceAgent.startProRun(WORKER_BASE, auth)
            val token = grant.token
            if (token == null) {
                val standard =
                    priceResearchService.research(
                        item = item,
                        openAiKey = appUserId,
                        model = getReasoningModel().apiName,
                        openAiBaseUrl = WORKER_BASE,
                        openAiAuthHeader = auth,
                        workerSearchUrl = "$WORKER_BASE/v1/shelfsnap/search",
                        workerAuthHeader = auth,
                        onProgress = onProgress,
                    )
                val note = DeepResearchInfo(fallbackReason = grant.refusal)
                return standard.copy(research = standard.research.copy(deepResearch = note))
            }
            return priceAgent.research(
                DeepResearchRequest(
                    item = item,
                    model = getReasoningModel().apiName,
                    openAiAuthHeader = auth,
                    openAiBaseUrl = WORKER_BASE,
                    extraHeaders =
                        mapOf(
                            "X-TwoBits-App" to "shelfsnap",
                            "X-TwoBits-Op" to "price-agent",
                            "X-TwoBits-Run" to token,
                        ),
                    workerSearchUrl = "$WORKER_BASE/v1/shelfsnap/search",
                    workerAuthHeader = auth,
                ),
                onProgress,
            )
        }

        /**
         * SearchAPI.io first — it honors site: and returns real links where Jina returns eBay
         * error pages. Shared by [ExecutionMode.LOCAL] and [ExecutionMode.BYOK]/[ExecutionMode.OFF]
         * — web search is independent of which LLM synthesizes the evidence.
         */
        private suspend fun enabledSearchProviders(): List<Pair<SearchProvider, String>> {
            val jinaKey = if (getJinaSearchEnabled()) getJinaApiKey() else ""
            val searchapiKey = if (getSearchapiSearchEnabled()) getSearchapiApiKey() else ""
            val serperKey = if (getSerperSearchEnabled()) getSerperApiKey() else ""
            return buildList {
                if (searchapiKey.isNotBlank()) add(SearchProvider.SEARCHAPI to searchapiKey)
                if (serperKey.isNotBlank()) add(SearchProvider.SERPER to serperKey)
                if (jinaKey.isNotBlank()) add(SearchProvider.JINA to jinaKey)
                if (getBraveSearchEnabled()) add(SearchProvider.BRAVE to getBraveApiKey())
            }
        }

        /**
         * AI-refines a platform listing's copy, routed by the Listing feature's own source
         * (independent of Market Research's [KEY_TEXT_SOURCE]) — mirrors [analysePhotos]/
         * [researchPrice]'s Pro/BYOK/Local branching. Falls back to [current] unchanged when no
         * local model is downloaded, matching [ListingGenerationService]'s never-lose-data
         * contract for the cloud paths.
         */
        suspend fun refineListing(
            item: Item,
            platform: Platform,
            current: ListingCopy,
        ): LocalListingResult {
            val sourceKey = dataStore.data.firstOrNull()?.get(KEY_LISTING_SOURCE) ?: "byok"
            val model = getReasoningModel().apiName
            return when (executionModeFromSourceKey(sourceKey)) {
                ExecutionMode.PRO -> {
                    val appUserId = subscriptionRepository.getAppUserId()
                    LocalListingResult(
                        listing =
                            listingGenerationService.refine(
                                item = item,
                                platform = platform,
                                current = current,
                                openAiKey = appUserId,
                                openAiBaseUrl = WORKER_BASE,
                                openAiAuthHeader = "Bearer $appUserId",
                                model = model,
                            ),
                    )
                }

                ExecutionMode.LOCAL -> {
                    val modelFile = localModelFile()
                    if (modelFile != null) {
                        localListingService.refine(item, platform, current, modelFile)
                    } else {
                        LocalListingResult(listing = current)
                    }
                }

                ExecutionMode.BYOK, ExecutionMode.OFF -> {
                    LocalListingResult(listing = listingGenerationService.refine(item, platform, current, getApiKey(), model = model))
                }
            }
        }

        fun observeListingSource(): Flow<String> = dataStore.data.map { it[KEY_LISTING_SOURCE] ?: "byok" }

        suspend fun getListingSource(): String = dataStore.data.firstOrNull()?.get(KEY_LISTING_SOURCE) ?: "byok"

        suspend fun saveListingSource(source: String) {
            dataStore.edit { it[KEY_LISTING_SOURCE] = source }
        }

        /** Verifies that the saved OpenAI API key is accepted by the API. */
        suspend fun testApiKey(): Result<Unit> = visionService.testKey(getApiKey())

        /** Verifies a specific key without saving it first. */
        suspend fun testApiKey(key: String): Result<Unit> = visionService.testKey(key)

        // ── Settings ──────────────────────────────────────────────────────────────

        fun observeApiKey(): Flow<String> = dataStore.data.map { crypto.tryDecryptOrPassthrough(it[KEY_API_KEY] ?: "") }

        suspend fun getApiKey(): String = crypto.tryDecryptOrPassthrough(dataStore.data.firstOrNull()?.get(KEY_API_KEY) ?: "")

        suspend fun saveApiKey(key: String) {
            dataStore.edit { it[KEY_API_KEY] = crypto.encrypt(key) }
        }

        // ── Settings: web search for price research ─────────────────────────────────

        fun observeSearchProvider(): Flow<SearchProvider> = dataStore.data.map { SearchProvider.fromKey(it[KEY_SEARCH_PROVIDER] ?: "") }

        suspend fun getSearchProvider(): SearchProvider = SearchProvider.fromKey(dataStore.data.firstOrNull()?.get(KEY_SEARCH_PROVIDER) ?: "")

        suspend fun saveSearchProvider(provider: SearchProvider) {
            dataStore.edit { it[KEY_SEARCH_PROVIDER] = provider.key }
        }

        fun observeJinaApiKey(): Flow<String> =
            dataStore.data.map { prefs ->
                val raw = prefs[KEY_JINA_API_KEY] ?: prefs[KEY_SEARCH_API_KEY] ?: ""
                crypto.tryDecryptOrPassthrough(raw)
            }

        fun observeBraveApiKey(): Flow<String> = dataStore.data.map { crypto.tryDecryptOrPassthrough(it[KEY_BRAVE_API_KEY] ?: "") }

        suspend fun getJinaApiKey(): String {
            val prefs = dataStore.data.firstOrNull()
            val raw = prefs?.get(KEY_JINA_API_KEY) ?: prefs?.get(KEY_SEARCH_API_KEY) ?: ""
            return crypto.tryDecryptOrPassthrough(raw)
        }

        suspend fun getBraveApiKey(): String {
            val raw = dataStore.data.firstOrNull()?.get(KEY_BRAVE_API_KEY) ?: ""
            return crypto.tryDecryptOrPassthrough(raw)
        }

        suspend fun saveJinaApiKey(key: String) {
            dataStore.edit { it[KEY_JINA_API_KEY] = crypto.encrypt(key) }
        }

        fun observeFirecrawlApiKey(): Flow<String> = dataStore.data.map { crypto.tryDecryptOrPassthrough(it[KEY_FIRECRAWL_API_KEY] ?: "") }

        suspend fun getFirecrawlApiKey(): String {
            val raw = dataStore.data.firstOrNull()?.get(KEY_FIRECRAWL_API_KEY) ?: ""
            return crypto.tryDecryptOrPassthrough(raw)
        }

        suspend fun saveFirecrawlApiKey(key: String) {
            dataStore.edit { it[KEY_FIRECRAWL_API_KEY] = crypto.encrypt(key) }
        }

        fun observeReaderProvider(): Flow<ReaderProvider> = dataStore.data.map { ReaderProvider.fromKey(it[KEY_READER_PROVIDER] ?: "") }

        suspend fun getReaderProvider(): ReaderProvider = ReaderProvider.fromKey(dataStore.data.firstOrNull()?.get(KEY_READER_PROVIDER) ?: "")

        suspend fun saveReaderProvider(provider: ReaderProvider) {
            dataStore.edit { it[KEY_READER_PROVIDER] = provider.key }
        }

        /**
         * Key for whichever reader provider is active, or blank if that provider has no key
         * saved — mirrors the existing "a saved key enables reading" convention (previously
         * Jina-only, now generalized across providers).
         */
        suspend fun getActiveReaderKey(): String =
            when (getReaderProvider()) {
                ReaderProvider.JINA -> getJinaApiKey()
                ReaderProvider.FIRECRAWL -> getFirecrawlApiKey()
                // Needs no key; a saved Jina key still reads eBay pages, which the in-app browser skips.
                ReaderProvider.IN_APP -> getJinaApiKey().ifBlank { IN_APP_READER_KEY }
            }

        suspend fun saveBraveApiKey(key: String) {
            dataStore.edit { it[KEY_BRAVE_API_KEY] = crypto.encrypt(key) }
        }

        fun observeJinaSearchEnabled(): Flow<Boolean> = dataStore.data.map { it[KEY_JINA_SEARCH_ENABLED] ?: true }

        suspend fun getJinaSearchEnabled(): Boolean = dataStore.data.firstOrNull()?.get(KEY_JINA_SEARCH_ENABLED) ?: true

        suspend fun saveJinaSearchEnabled(enabled: Boolean) {
            dataStore.edit { it[KEY_JINA_SEARCH_ENABLED] = enabled }
        }

        fun observeBraveSearchEnabled(): Flow<Boolean> = dataStore.data.map { it[KEY_BRAVE_SEARCH_ENABLED] ?: false }

        suspend fun getBraveSearchEnabled(): Boolean = dataStore.data.firstOrNull()?.get(KEY_BRAVE_SEARCH_ENABLED) ?: false

        suspend fun saveBraveSearchEnabled(enabled: Boolean) {
            dataStore.edit { it[KEY_BRAVE_SEARCH_ENABLED] = enabled }
        }

        fun observeSearchapiApiKey(): Flow<String> = dataStore.data.map { crypto.tryDecryptOrPassthrough(it[KEY_SEARCHAPI_API_KEY] ?: "") }

        suspend fun getSearchapiApiKey(): String {
            val raw = dataStore.data.firstOrNull()?.get(KEY_SEARCHAPI_API_KEY) ?: ""
            return crypto.tryDecryptOrPassthrough(raw)
        }

        suspend fun saveSearchapiApiKey(key: String) {
            dataStore.edit { it[KEY_SEARCHAPI_API_KEY] = crypto.encrypt(key) }
        }

        fun observeSearchapiSearchEnabled(): Flow<Boolean> = dataStore.data.map { it[KEY_SEARCHAPI_SEARCH_ENABLED] ?: true }

        suspend fun getSearchapiSearchEnabled(): Boolean = dataStore.data.firstOrNull()?.get(KEY_SEARCHAPI_SEARCH_ENABLED) ?: true

        suspend fun saveSearchapiSearchEnabled(enabled: Boolean) {
            dataStore.edit { it[KEY_SEARCHAPI_SEARCH_ENABLED] = enabled }
        }

        fun observeSerperApiKey(): Flow<String> = dataStore.data.map { crypto.tryDecryptOrPassthrough(it[KEY_SERPER_API_KEY] ?: "") }

        suspend fun getSerperApiKey(): String {
            val raw = dataStore.data.firstOrNull()?.get(KEY_SERPER_API_KEY) ?: ""
            return crypto.tryDecryptOrPassthrough(raw)
        }

        suspend fun saveSerperApiKey(key: String) {
            dataStore.edit { it[KEY_SERPER_API_KEY] = crypto.encrypt(key) }
        }

        // Off by default, like Brave — a fourth provider defaulting on would silently multiply
        // every research run's search-call fan-out.
        fun observeSerperSearchEnabled(): Flow<Boolean> = dataStore.data.map { it[KEY_SERPER_SEARCH_ENABLED] ?: false }

        suspend fun getSerperSearchEnabled(): Boolean = dataStore.data.firstOrNull()?.get(KEY_SERPER_SEARCH_ENABLED) ?: false

        suspend fun saveSerperSearchEnabled(enabled: Boolean) {
            dataStore.edit { it[KEY_SERPER_SEARCH_ENABLED] = enabled }
        }

        suspend fun getSearchApiKey(): String =
            when (getSearchProvider()) {
                SearchProvider.BRAVE -> getBraveApiKey()
                SearchProvider.JINA -> getJinaApiKey()
                SearchProvider.SEARCHAPI -> getSearchapiApiKey()
                SearchProvider.SERPER -> getSerperApiKey()
                SearchProvider.NONE -> ""
            }

        @Deprecated("Use saveJinaApiKey or saveBraveApiKey")
        suspend fun saveSearchApiKey(key: String) {
            dataStore.edit { it[KEY_SEARCH_API_KEY] = key }
        }

        // ── Settings: capture preferences ───────────────────────────────────────────

        /** Whether captured photos are analysed automatically (default off). */
        fun observeAutoAnalyze(): Flow<Boolean> = dataStore.data.map { it[KEY_AUTO_ANALYZE] ?: false }

        suspend fun getAutoAnalyze(): Boolean = dataStore.data.firstOrNull()?.get(KEY_AUTO_ANALYZE) ?: false

        suspend fun saveAutoAnalyze(enabled: Boolean) {
            dataStore.edit { it[KEY_AUTO_ANALYZE] = enabled }
        }

        // ── Settings: vision model for BYOK users ───────────────────────────────────

        fun observeVisionModel(): Flow<VisionModel> = dataStore.data.map { VisionModel.fromApiName(it[KEY_VISION_MODEL]) }

        suspend fun getVisionModel(): VisionModel = VisionModel.fromApiName(dataStore.data.firstOrNull()?.get(KEY_VISION_MODEL))

        suspend fun saveVisionModel(model: VisionModel) {
            dataStore.edit { it[KEY_VISION_MODEL] = model.apiName }
        }

        fun observeReasoningModel(): Flow<ReasoningModel> = dataStore.data.map { ReasoningModel.fromApiName(it[KEY_REASONING_MODEL]) }

        suspend fun getReasoningModel(): ReasoningModel = ReasoningModel.fromApiName(dataStore.data.firstOrNull()?.get(KEY_REASONING_MODEL))

        suspend fun saveReasoningModel(model: ReasoningModel) {
            dataStore.edit { it[KEY_REASONING_MODEL] = model.apiName }
        }

        /** The on-device model for text jobs such as the item chat, or null when none is downloaded. */
        fun localTextModelFile(): java.io.File? = localModelFile()

        /** The user's selected local model file if downloaded, else any other downloaded one. */
        private fun localModelFile() =
            localModelManager.selectedLlm.value?.let { localModelManager.llmFile(it) }
                ?: localModelManager.anyLlmReady()?.let { localModelManager.llmFile(it) }

        /**
         * Same resolution as [localModelFile], but restricted to [LocalLlmModel.visionCapable]
         * models. [LocalModelManager.selectedLlm] is a single preference shared by text
         * (listing/market-research) and vision use — the Listing/Market-research Local pickers
         * let you select a non-vision model into that same slot, which would otherwise reach
         * [LocalVisionService]'s native `generateWithImage()` call unchecked and crash the process
         * outright (no catchable exception for a bad native model configuration).
         */
        private fun localVisionModelFile() =
            localModelManager.selectedLlm.value
                ?.takeIf { it.visionCapable }
                ?.let { localModelManager.llmFile(it) }
                ?: localModelManager.anyVisionLlmReady()?.let { localModelManager.llmFile(it) }

        // ── Settings: AI source (pro / byok / local) ─────────────────────────────

        suspend fun getVisionSource(): String = dataStore.data.firstOrNull()?.get(KEY_VISION_SOURCE) ?: "byok"

        fun observeVisionSource(): Flow<String> = dataStore.data.map { it[KEY_VISION_SOURCE] ?: "byok" }

        suspend fun saveVisionSource(source: String) {
            dataStore.edit { it[KEY_VISION_SOURCE] = source }
        }

        fun observeTextSource(): Flow<String> = dataStore.data.map { it[KEY_TEXT_SOURCE] ?: "byok" }

        suspend fun saveTextSource(source: String) {
            dataStore.edit { it[KEY_TEXT_SOURCE] = source }
        }

        // ── Settings: AI analysis toggles ────────────────────────────────────────

        fun observeAiConditionDetection(): Flow<Boolean> = dataStore.data.map { it[KEY_AI_CONDITION_DETECTION] ?: true }

        suspend fun getAiConditionDetection(): Boolean = dataStore.data.firstOrNull()?.get(KEY_AI_CONDITION_DETECTION) ?: true

        suspend fun saveAiConditionDetection(enabled: Boolean) {
            dataStore.edit { it[KEY_AI_CONDITION_DETECTION] = enabled }
        }

        fun observeAutoPriceEstimate(): Flow<Boolean> = dataStore.data.map { it[KEY_AUTO_PRICE_ESTIMATE] ?: true }

        suspend fun getAutoPriceEstimate(): Boolean = dataStore.data.firstOrNull()?.get(KEY_AUTO_PRICE_ESTIMATE) ?: true

        suspend fun saveAutoPriceEstimate(enabled: Boolean) {
            dataStore.edit { it[KEY_AUTO_PRICE_ESTIMATE] = enabled }
        }

        fun observeMultiPhotoAnalysis(): Flow<Boolean> = dataStore.data.map { it[KEY_MULTI_PHOTO_ANALYSIS] ?: false }

        suspend fun saveMultiPhotoAnalysis(enabled: Boolean) {
            dataStore.edit { it[KEY_MULTI_PHOTO_ANALYSIS] = enabled }
        }

        /**
         * AI review (Deep research): the tool-using price agent instead of the one-step estimate,
         * for own-key and Pro market research. On unless you turn it off (Rich, Dec 31: the
         * default when it costs little more).
         */
        fun observeDeepResearch(): Flow<Boolean> = dataStore.data.map { it[KEY_DEEP_RESEARCH] ?: true }

        /** True when the next research will have the AI check each listing: on, with Pro or your own key. */
        fun observeAiReviewRuns(): Flow<Boolean> =
            dataStore.data.map { prefs ->
                val mode = executionModeFromSourceKey(prefs[KEY_TEXT_SOURCE] ?: "byok")
                (prefs[KEY_DEEP_RESEARCH] ?: true) && (mode == ExecutionMode.PRO || mode == ExecutionMode.BYOK)
            }

        suspend fun getDeepResearch(): Boolean = dataStore.data.firstOrNull()?.get(KEY_DEEP_RESEARCH) ?: true

        suspend fun saveDeepResearch(enabled: Boolean) {
            dataStore.edit { it[KEY_DEEP_RESEARCH] = enabled }
        }

        // ── Settings: appearance ─────────────────────────────────────────────────

        /** Stored as the [ThemeMode] enum name; unknown or missing values fall back to SYSTEM. */
        fun observeThemeMode(): Flow<ThemeMode> =
            dataStore.data.map { prefs ->
                prefs[KEY_THEME_MODE]?.let { name -> ThemeMode.entries.firstOrNull { it.name == name } } ?: ThemeMode.SYSTEM
            }

        suspend fun saveThemeMode(mode: ThemeMode) {
            dataStore.edit { it[KEY_THEME_MODE] = mode.name }
        }
    }
