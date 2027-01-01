package com.twobits.pricedrop.data.repository

import com.twobits.agent.research.ServiceCount
import com.twobits.agent.research.ServiceTally
import com.twobits.billing.SubscriptionRepository
import com.twobits.billing.SubscriptionTier
import com.twobits.pricedrop.data.local.ActivityDao
import com.twobits.pricedrop.data.local.CouponDao
import com.twobits.pricedrop.data.local.OfferDao
import com.twobits.pricedrop.data.local.PriceEventDao
import com.twobits.pricedrop.data.local.WatchedProductDao
import com.twobits.pricedrop.data.model.Activity
import com.twobits.pricedrop.data.model.ActivityType
import com.twobits.pricedrop.data.model.CONDITION_NEW
import com.twobits.pricedrop.data.model.Coupon
import com.twobits.pricedrop.data.model.CouponState
import com.twobits.pricedrop.data.model.Offer
import com.twobits.pricedrop.data.model.PriceEvent
import com.twobits.pricedrop.data.model.PriceObservationEntity
import com.twobits.pricedrop.data.model.SourceState
import com.twobits.pricedrop.data.model.WatchedProduct
import com.twobits.pricedrop.data.provider.contracts.ProductSearchRequest
import com.twobits.pricedrop.data.provider.contracts.RetailerEngine
import com.twobits.pricedrop.data.remote.PriceDropApiClient
import com.twobits.pricedrop.data.remote.model.BarcodeMatch
import com.twobits.pricedrop.data.remote.model.SearchHit
import com.twobits.pricedrop.data.research.ALWAYS_GOOGLE_STORES
import com.twobits.pricedrop.data.research.PAGE_MISSED
import com.twobits.pricedrop.data.research.PAGE_SOURCE
import com.twobits.pricedrop.data.research.PagePriceReader
import com.twobits.pricedrop.data.research.RESEARCH_SOURCE
import com.twobits.pricedrop.data.research.ResearchRunLog
import com.twobits.pricedrop.data.research.ResearchSearchNote
import com.twobits.pricedrop.data.research.STORE_SITES
import com.twobits.pricedrop.data.research.StoreBrowserSearch
import com.twobits.pricedrop.data.research.StoreQueryNote
import com.twobits.pricedrop.data.research.StoreWebSearch
import com.twobits.pricedrop.data.research.USED_LINE_MERCHANT
import com.twobits.pricedrop.data.research.USED_SITES
import com.twobits.pricedrop.data.research.cheapestPage
import com.twobits.pricedrop.data.research.codesOnPage
import com.twobits.pricedrop.data.research.conditionOf
import com.twobits.pricedrop.data.research.couponSitePages
import com.twobits.pricedrop.data.research.interleave
import com.twobits.pricedrop.data.research.isSearchEnginePage
import com.twobits.pricedrop.data.research.normalCondition
import com.twobits.pricedrop.data.research.pageVerdict
import com.twobits.pricedrop.data.research.storeKey
import com.twobits.pricedrop.data.research.storePageUrl
import com.twobits.pricedrop.data.research.titleIsAboutProduct
import com.twobits.pricedrop.data.research.usdPrice
import com.twobits.pricedrop.data.research.watchedPageUrls
import com.twobits.pricedrop.domain.EffectivePrice
import com.twobits.pricedrop.domain.aggregation.ProductDiscoveryCoordinator
import com.twobits.pricedrop.domain.product.MatchClassification
import com.twobits.pricedrop.domain.product.ProductDiscoveryResult
import com.twobits.pricedrop.domain.product.ProviderStatus
import com.twobits.pricedrop.domain.product.ResolvedProduct
import com.twobits.pricedrop.domain.tracking.TrackedOffer
import com.twobits.webresearch.ResearchTab
import com.twobits.webresearch.ResearchTabState
import com.twobits.webresearch.isSecondHand
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

/** A page that may show a product's price, with the title and price its source gave. */
data class ResearchCandidate(
    val url: String,
    val title: String,
    val price: Double?,
)

/** Outcome of adding a watch on one page. */
sealed interface PageWatchResult {
    data class Added(
        val result: AddResult,
        val title: String,
        val price: Double,
    ) : PageWatchResult

    data class NoPrice(
        val reason: String,
    ) : PageWatchResult
}

/**
 * The research pages in order, store web pages only, each once: the page the watch follows, then the
 * offers a fresh search found, then saved offers. At most [WatchlistRepository.MAX_RESEARCH_PAGES].
 */
internal fun researchPageOrder(
    current: String,
    found: List<String>,
    saved: List<String>,
): List<String> =
    (listOf(current) + found + saved)
        .map { it.trim() }
        .filter { it.startsWith("https://") || it.startsWith("http://") }
        // A search engine's own page shows no store's price (Dec 29); it's left out before the
        // limit, so such pages can't use up the slots (Codex on #267).
        .filterNot { isSearchEnginePage(it) }
        .distinct()
        .take(WatchlistRepository.MAX_RESEARCH_PAGES)

/**
 * A research run's store search for the debug export: every service's answer, and each result
 * kept or left out, with why.
 */
internal fun researchSearchNote(
    by: String,
    query: String,
    discovery: ProductDiscoveryResult,
    kept: List<ResolvedProduct>,
): ResearchSearchNote =
    ResearchSearchNote(
        by = by,
        query = query,
        services =
            discovery.providerDiagnostics.map {
                ResearchSearchNote.Service(it.provider, it.status.name, it.resultCount, it.latencyMs, it.message)
            },
        results =
            discovery.products.take(MAX_LOGGED_RESULTS).map { resolved ->
                val isKept = kept.any { it === resolved }
                ResearchSearchNote.Result(
                    title = resolved.candidate.title,
                    url = storePageUrl(resolved.offers.firstOrNull()?.productUrl ?: resolved.candidate.sourceUrl),
                    price =
                        resolved.offers
                            .firstOrNull()
                            ?.totalPrice
                            ?.amountMinor
                            ?.div(100.0),
                    match = resolved.assessment.classification.name,
                    kept = isKept,
                    why = if (isKept) null else "not about this product",
                )
            },
    )

private const val MAX_LOGGED_RESULTS = 30

/** A store web search's query for the debug export. */
internal fun StoreQueryNote.toSearchNote(by: String = "web"): ResearchSearchNote =
    ResearchSearchNote(
        by = by,
        query = query,
        services = listOfNotNull(service?.let { ResearchSearchNote.Service(it, "SUCCESS", results, 0, null) }),
        results =
            kept.map { ResearchSearchNote.Result(it.title, it.url, null, null, kept = true, why = null) } +
                leftOut.map { (hit, why) -> ResearchSearchNote.Result(hit.title, hit.url, null, null, kept = false, why = why) },
        problem = problem,
    )

/** A page picked on the pick-and-pin screen, with the price its page showed (0 when none). */
data class PickedSource(
    val url: String,
    val price: Double,
    val condition: String = CONDITION_NEW,
)

/**
 * What research starts from: the pages to read in order, whether any search answered (none did
 * when every service failed), and what each search service was asked.
 */
data class ResearchSeed(
    val candidates: List<ResearchCandidate>,
    val searchAnswered: Boolean,
    val services: List<ServiceCount>,
)

/** Outcome of attempting to add a product to the watchlist. */
sealed interface AddResult {
    /** Product was added; [id] is its new row id. */
    data class Added(
        val id: Long,
    ) : AddResult

    /** Free plan's active-product limit was reached; the product was not added. */
    data object LimitReached : AddResult
}

@Singleton
class WatchlistRepository
    @Inject
    constructor(
        private val watchedProductDao: WatchedProductDao,
        private val priceEventDao: PriceEventDao,
        private val couponDao: CouponDao,
        private val activityDao: ActivityDao,
        private val offerDao: OfferDao,
        private val api: PriceDropApiClient,
        private val discoveryCoordinator: ProductDiscoveryCoordinator,
        private val observationRepository: PriceObservationRepository,
        private val subscriptionRepository: SubscriptionRepository,
        private val pageReader: PagePriceReader,
        // Nullable so tests can leave web search out; Hilt supplies it.
        private val storeWebSearch: StoreWebSearch? = null,
        // Nullable so tests can leave the stores' own search pages out; Hilt supplies it.
        private val storeBrowserSearch: StoreBrowserSearch? = null,
    ) {
        private val discoveryRefreshMutex = Mutex()
        private val discoveryRefreshes = mutableMapOf<String, Long>()

        fun observeAll(): Flow<List<WatchedProduct>> = watchedProductDao.observeAll()

        suspend fun getById(id: Long): WatchedProduct? = watchedProductDao.getById(id)

        /**
         * Adds a product to the watchlist, enforcing the free-plan active-product cap.
         * Pro users have no limit; free users may actively track up to [FREE_ACTIVE_LIMIT].
         */
        suspend fun add(product: WatchedProduct): AddResult {
            // Refresh first so a cold-started Pro subscriber isn't capped as Free.
            subscriptionRepository.ensureFresh()
            val isPro = subscriptionRepository.subscriptionTier.value is SubscriptionTier.Pro
            if (!isPro && watchedProductDao.countActive() >= FREE_ACTIVE_LIMIT) {
                return AddResult.LimitReached
            }
            val id = watchedProductDao.insert(product)
            activityDao.insert(Activity(productId = id, type = ActivityType.ADDED.value))
            return AddResult.Added(id)
        }

        /**
         * Best-effort: backfill pre-tracking price history for Amazon items so the chart isn't
         * empty until enough scheduled checks accumulate their own points. A failure here (no
         * Rainforest key/not Pro, or an upstream error) is swallowed — never surfaced to the
         * caller. This is a network call, so callers should launch it rather than await it
         * alongside [add] so a slow history fetch doesn't make the add flow look stuck.
         */
        suspend fun backfillHistoryIfNeeded(
            productId: Long,
            asin: String,
        ) {
            if (asin.isBlank()) return
            runCatching { fetchHistory(productId, asin) }
        }

        suspend fun update(product: WatchedProduct) = watchedProductDao.update(product)

        suspend fun remove(id: Long) = watchedProductDao.deactivate(id)

        /** Undoes [remove]: reactivates the row in place, keeping any price written since. */
        suspend fun restore(id: Long) = watchedProductDao.reactivate(id)

        fun observePriceHistory(productId: Long): Flow<List<PriceEvent>> = priceEventDao.observeForProduct(productId)

        /** Every per-store reading of the product, for a line on the chart for each store. */
        fun observeStoreHistory(productId: Long): Flow<List<PriceObservationEntity>> = observationRepository.observeForProduct(productId)

        fun observeCoupons(productId: Long): Flow<List<Coupon>> = couponDao.observeForProduct(productId)

        suspend fun addManualCoupon(
            productId: Long,
            code: String,
            description: String,
        ) {
            val normalizedCode = code.trim().uppercase()
            if (normalizedCode.isBlank()) return
            couponDao.insertAll(
                listOf(
                    Coupon(
                        productId = productId,
                        code = normalizedCode,
                        description = description.trim(),
                        state = CouponState.UNVERIFIED.value,
                        source = "manual",
                    ),
                ),
            )
            activityDao.insert(
                Activity(
                    productId = productId,
                    type = ActivityType.COUPON_FOUND.value,
                    detail = normalizedCode,
                ),
            )
        }

        fun observeActivity(productId: Long): Flow<List<Activity>> = activityDao.observeForProduct(productId)

        fun observeOffers(productId: Long): Flow<List<Offer>> = offerDao.observeForProduct(productId)

        /** Refresh competing-seller offers for a product from the price endpoint. */
        suspend fun refreshOffers(productId: Long) {
            val product = watchedProductDao.getById(productId) ?: return
            val resp =
                when {
                    product.asin.isNotBlank() -> api.price(asin = product.asin)
                    product.upc.isNotBlank() -> api.price(upc = product.upc)
                    else -> return
                }
            if (!resp.found) return
            val offers =
                resp.offers.mapNotNull { dto ->
                    val base = dto.price ?: return@mapNotNull null
                    val ship = dto.shipping ?: 0.0
                    Offer(
                        productId = productId,
                        retailer = "amazon.com",
                        seller = dto.seller.orEmpty(),
                        basePrice = base,
                        shipping = ship,
                        effectivePrice = EffectivePrice.compute(base = base, shipping = ship),
                        availability = dto.availability ?: "unknown",
                        url = dto.url.orEmpty(),
                        source = "rainforest",
                    )
                }
            offerDao.deleteSearchOffers(productId, PAGE_SOURCE)
            insertSearchOffers(productId, offers)
        }

        /** Record an observed price, maintain tracked stats, and append to the activity log. */
        suspend fun recordPrice(
            productId: Long,
            price: Double,
            retailer: String,
            effectivePrice: Double = price,
            recordObservation: Boolean = true,
        ) {
            val product = watchedProductDao.getById(productId) ?: return
            val observedAt = System.currentTimeMillis()
            if (recordObservation) {
                observationRepository.recordLegacyPrice(
                    product = product,
                    price = price,
                    effectivePrice = effectivePrice,
                    retailer = retailer,
                    observedAt = observedAt,
                    provider = product.source.ifBlank { "price_refresh" },
                    provenance = "local_observation",
                )
            }
            priceEventDao.insert(
                PriceEvent(
                    productId = productId,
                    price = price,
                    effectivePrice = effectivePrice,
                    retailer = retailer,
                    recordedAt = observedAt,
                ),
            )
            watchedProductDao.updatePrice(productId, price, System.currentTimeMillis())
            val updatedProduct = watchedProductDao.getById(productId) ?: return
            // Only PriceDrop's own checks count: imported history can reach back to prices this
            // item never had at this store, and would otherwise set "lowest ever".
            val prices = trackedPrices(priceEventDao.getForProduct(productId))
            watchedProductDao.update(
                updatedProduct.copy(
                    trackedLow = prices.minOrNull() ?: price,
                    trackedHigh = prices.maxOrNull() ?: price,
                    trackedAvg = if (prices.isNotEmpty()) prices.average() else price,
                ),
            )
        }

        // ── Remote ────────────────────────────────────────────────────────────────

        /** Aggregated product search through every enabled provider for the selected mode. */
        suspend fun searchProducts(query: String): List<SearchHit> = searchProductsWithStatus(query).hits

        /**
         * Searches by name and says why nothing came back when that's the case, so Search can
         * tell "no service set up" or "the service failed" apart from "nothing matched" instead
         * of showing an empty list for all three (Rich, Dec 27). When nothing passed the match
         * check, the close matches it set aside are returned, marked as such.
         */
        suspend fun searchProductsWithStatus(query: String): ProductSearchOutcome {
            val result = discoveryCoordinator.discover(ProductSearchRequest(query, retailerEngines = RetailerEngine.entries.toSet()))
            val hits = result.products.map { it.toSearchHit() }
            if (hits.isNotEmpty()) return ProductSearchOutcome(hits)
            val diagnostics = result.providerDiagnostics
            val problem =
                when {
                    diagnostics.isEmpty() && result.switchedOff.isNotEmpty() -> SearchProblem.ServicesOff(result.switchedOff)
                    diagnostics.isEmpty() -> SearchProblem.NoService
                    diagnostics.none { it.status == ProviderStatus.SUCCESS || it.status == ProviderStatus.PARTIAL } ->
                        if (diagnostics.any { it.provider == PRO_GATEWAY_ID }) {
                            SearchProblem.ProUnavailable
                        } else {
                            SearchProblem.ServicesFailed(diagnostics.mapNotNull { it.message?.takeIf(String::isNotBlank) }.distinct())
                        }
                    else -> null
                }
            if (problem != null) return ProductSearchOutcome(emptyList(), problem = problem)
            val close = result.looseMatches.map { it.toSearchHit() }
            return ProductSearchOutcome(close, closeMatchesOnly = close.isNotEmpty())
        }

        private fun ResolvedProduct.toSearchHit(): SearchHit {
            val bestOffer = offers.firstOrNull() ?: candidate.offer
            return SearchHit(
                title = candidate.title,
                price = bestOffer?.totalPrice?.amountMinor?.div(100.0),
                source =
                    offers
                        .map { it.provider.id }
                        .distinct()
                        .joinToString()
                        .ifBlank { candidate.provider.id },
                url = bestOffer?.productUrl ?: candidate.sourceUrl,
                confidence = (assessment.score * 100).toInt(),
                canonicalProductId = canonicalProductId,
                identity = candidate.identity,
                imageUrl = candidate.imageUrls.firstOrNull().orEmpty(),
                offers = offers,
            )
        }

        suspend fun recordDiscoveredOffers(
            productId: Long,
            canonicalProductId: String,
            offers: List<com.twobits.pricedrop.domain.product.ProductOffer>,
            confidence: Int,
        ) {
            if (offers.isEmpty()) return
            offerDao.deleteSearchOffers(productId, PAGE_SOURCE)
            insertSearchOffers(
                productId,
                offers.map { offer ->
                    Offer(
                        productId = productId,
                        retailer = offer.merchant.name,
                        seller = offer.seller.orEmpty(),
                        basePrice = offer.itemPrice.amountMinor / 100.0,
                        shipping = (offer.shippingPrice?.amountMinor ?: 0L) / 100.0,
                        shippingKnown = offer.shippingPrice != null,
                        effectivePrice = offer.totalPrice.amountMinor / 100.0,
                        availability = offer.availability.name.lowercase(),
                        confidence = confidence,
                        url = offer.productUrl,
                        source = offer.provider.id,
                        lastCheckedAt = offer.observedAt.toEpochMilli(),
                    )
                },
            )
            offers.forEach { offer ->
                observationRepository.recordOffer(productId, canonicalProductId, offer)
            }
            val promotions = offers.flatMap { it.promotions }.distinctBy { listOf(it.code, it.description, it.source.id) }
            couponDao.deleteProviderPromotions(productId)
            if (promotions.isNotEmpty()) {
                couponDao.insertAll(
                    promotions.map { promotion ->
                        Coupon(
                            productId = productId,
                            code = promotion.code.orEmpty(),
                            description = promotion.description,
                            state = CouponState.UNVERIFIED.value,
                            source = promotion.source.id,
                            applicability = promotion.applicability.name,
                            confidence = promotion.confidence,
                        )
                    },
                )
            }
        }

        /** Refresh the current price for a product keyed by ASIN/UPC; no-op for manual items. */
        suspend fun refreshPrice(
            productId: Long,
            force: Boolean = false,
        ) {
            val product = watchedProductDao.getById(productId) ?: return
            val now = System.currentTimeMillis()
            if (!force && now - product.lastCheckedAt < DISCOVERY_FRESHNESS_MS) return
            // A watch on one page reads that page again, whatever site it is on.
            if (product.source == PAGE_SOURCE && product.productUrl.isNotBlank()) {
                refreshPage(product)
                return
            }
            val refreshKey = product.canonicalProductId.ifBlank { product.title.lowercase() }
            val shouldRefresh =
                discoveryRefreshMutex.withLock {
                    val lastRefresh = discoveryRefreshes[refreshKey] ?: 0L
                    if (!force && now - lastRefresh < DISCOVERY_FRESHNESS_MS) {
                        false
                    } else {
                        discoveryRefreshes[refreshKey] = now
                        true
                    }
                }
            if (!shouldRefresh) return
            val discovery =
                discoveryCoordinator.discover(
                    ProductSearchRequest(
                        query = product.title,
                        identifiers =
                            com.twobits.pricedrop.domain.product.ProductIdentity(
                                brand = product.brand.ifBlank { null },
                                model = product.model.ifBlank { null },
                                manufacturerPartNumber = product.manufacturerPartNumber.ifBlank { null },
                                gtin = product.gtin.ifBlank { null },
                                upc = product.upc.ifBlank { null },
                                ean = product.ean.ifBlank { null },
                                asin = product.asin.ifBlank { null },
                            ),
                        retailerEngines = retailerEnginesFor(product.pinnedStore),
                        equivalentPartNumbers = equivalentPartNumbersOf(product),
                    ),
                )
            val resolved = TrackedOffer.matchWatchedProduct(discovery.products, product.canonicalProductId)
            if (resolved != null && resolved.offers.isNotEmpty()) {
                val confidence = (resolved.assessment.score * 100).toInt()
                // Save every trusted offer, not just the matched product's: one from a marked
                // equivalent model can be the tracked price, so its store must be listed too.
                // A page you dismissed is never this item's price, here or in its history (Codex on #273).
                val dismissed = dismissedUrls(productId)
                val offers = TrackedOffer.offersFor(discovery.products, resolved).filterNot { isDismissed(it.productUrl, dismissed) }
                recordDiscoveredOffers(productId, resolved.canonicalProductId, offers, confidence)
                val store = pinnedStoreFor(product, offers)
                val offer = store?.let { TrackedOffer.offerFor(offers, it) }
                if (offer == null) {
                    recordMissedCheck(productId, "No offer from ${storeLabel(store)} this time")
                    return
                }
                val total = offer.totalPrice.amountMinor / 100.0
                recordPrice(productId, total, offer.merchant.name, total, recordObservation = false)
                activityDao.insert(
                    Activity(productId = productId, type = ActivityType.CHECKED.value, detail = formatUsd(total)),
                )
                return
            }
            val resp =
                when {
                    product.asin.isNotBlank() -> api.price(asin = product.asin)
                    product.upc.isNotBlank() -> api.price(upc = product.upc)
                    else -> {
                        discoveryRefreshMutex.withLock { discoveryRefreshes.remove(refreshKey) }
                        recordMissedCheck(productId, "No price found for this item")
                        return
                    }
                }
            val host = retailerOf(resp.url)
            val dismissedPage = isDismissed(resp.url.orEmpty(), dismissedUrls(productId))
            if (resp.found && resp.price != null && !dismissedPage && TrackedOffer.hostMatchesStore(host, product.pinnedStore)) {
                recordPrice(productId, resp.price, host)
                activityDao.insert(
                    Activity(productId = productId, type = ActivityType.CHECKED.value, detail = formatUsd(resp.price)),
                )
            } else {
                discoveryRefreshMutex.withLock { discoveryRefreshes.remove(refreshKey) }
                recordMissedCheck(productId, "No price found for this item")
            }
        }

        /** Saves the model numbers the user marks as this same product; blank entries are dropped. */
        suspend fun setEquivalentPartNumbers(
            productId: Long,
            partNumbers: List<String>,
        ) {
            val product = watchedProductDao.getById(productId) ?: return
            val cleaned = partNumbers.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
            watchedProductDao.update(product.copy(equivalentPartNumbers = cleaned.joinToString(",")))
        }

        /** Lets the user choose the store the price series follows, or [TrackedOffer.ANY_STORE]. */
        suspend fun setPinnedStore(
            productId: Long,
            store: String,
        ) {
            val product = watchedProductDao.getById(productId) ?: return
            // Picking a store goes back to searching the stores: a page watch would ignore it
            // (Codex on #260).
            val source = if (product.source == PAGE_SOURCE) "" else product.source
            if (product.source == PAGE_SOURCE) offerDao.deletePages(productId, PAGE_SOURCE)
            watchedProductDao.update(product.copy(pinnedStore = store, source = source))
        }

        /** The store of the newest price PriceDrop recorded itself, or null when it has none. */
        suspend fun lastRecordedStore(productId: Long): String? =
            priceEventDao
                .getForProduct(productId)
                .lastOrNull { it.isLocal }
                ?.retailer

        /** The store this check follows, pinning one on the first check after this version. */
        private suspend fun pinnedStoreFor(
            product: WatchedProduct,
            offers: List<com.twobits.pricedrop.domain.product.ProductOffer>,
        ): String? {
            if (product.pinnedStore.isNotBlank()) return product.pinnedStore
            val lastStore = lastRecordedStore(product.id)
            val store = TrackedOffer.initialStore(offers, lastStore) ?: return null
            watchedProductDao.update(product.copy(pinnedStore = store))
            return store
        }

        /**
         * Reads every watched page again. Each page keeps its own last price; the product's price
         * is the cheapest page that showed one. Pages that showed none are noted, and the check
         * counts as missed only when no page showed a price.
         */
        private suspend fun refreshPage(product: WatchedProduct) {
            unwrapWatchedPages(product.id)
            adoptLegacyPage(watchedProductDao.getById(product.id) ?: product)
            val pages = offerDao.getPages(product.id, PAGE_SOURCE)
            val missed = mutableListOf<String>()
            pages.forEach { old ->
                val page = pageReader.read(old.url)
                val price = page?.usdPrice()
                val now = System.currentTimeMillis()
                if (price == null && isSecondHand(old.condition) && page != null) {
                    // A used listing sells within days: once its page shows no price, it drops off (Dec 30 plan).
                    offerDao.deletePage(product.id, PAGE_SOURCE, old.url)
                    activityDao.insert(Activity(productId = product.id, type = ActivityType.CHECKED.value, detail = "Stopped checking the used listing at ${old.retailer}: it no longer shows a price"))
                } else if (price == null) {
                    missed += "${old.retailer}: ${page?.trayState?.second ?: "the page didn't open"}"
                    offerDao.markPageMissed(product.id, PAGE_SOURCE, old.url, PAGE_MISSED, now)
                } else {
                    offerDao.updatePage(product.id, PAGE_SOURCE, old.url, price, "unknown", now)
                    observationRepository.recordPagePrice(product, old.url, old.retailer, price, now)
                }
            }
            val cheapest = followCheapestPage(product.id)
            if (cheapest == null) {
                recordMissedCheck(product.id, "No price on the watched pages this time: ${missed.joinToString("; ")}")
                return
            }
            val detail = formatUsd(cheapest.effectivePrice) + if (pages.size > 1) " at ${cheapest.retailer}, cheapest of ${pages.size} pages" else ""
            activityDao.insert(Activity(productId = product.id, type = ActivityType.CHECKED.value, detail = detail))
            if (missed.isNotEmpty()) {
                activityDao.insert(Activity(productId = product.id, type = ActivityType.CHECK_MISSED.value, detail = "No price this time on ${missed.joinToString("; ")}"))
            }
        }

        /** The pages that may show this product's price, for the research browser. */
        suspend fun researchPages(productId: Long): List<String> = researchCandidates(productId).map { it.url }

        /**
         * The pages that may show this product's price: the page it follows now, then every offer
         * a fresh search finds, then offers saved earlier, each with the title and price its
         * source gave. At most [MAX_RESEARCH_PAGES].
         */
        suspend fun researchCandidates(
            productId: Long,
            log: ResearchRunLog? = null,
        ): List<ResearchCandidate> = researchSeed(productId, log).candidates

        /**
         * The pages research reads, as [researchCandidates] gives them, with whether any search
         * answered and what each search service was asked, for the run's cost tally.
         *
         * Each store's own search page opens first in the app's browser, which needs no key or
         * quota; Google `site:` searches then cover the stores whose page fell short, Amazon and
         * Walmart always, and one general search (Dec 30 plan, section 3). The shopping search
         * runs alongside.
         */
        suspend fun researchSeed(
            productId: Long,
            log: ResearchRunLog? = null,
        ): ResearchSeed {
            unwrapWatchedPages(productId)
            val product = watchedProductDao.getById(productId) ?: return ResearchSeed(emptyList(), false, emptyList())
            return researchSeedFor(product, log)
        }

        /**
         * [researchSeed] for an item that may not be saved yet, as the pick-and-pin screen has it
         * after a search: with no id, it has no saved offers or dismissed pages to weigh. Pages you
         * dismissed for a saved item are never offered again.
         */
        suspend fun researchSeedFor(
            product: WatchedProduct,
            log: ResearchRunLog? = null,
        ): ResearchSeed =
            coroutineScope {
                val productId = product.id
                val tally = ServiceTally()
                val shopping = async { shoppingCandidates(product, log, tally) }
                // Used listings of the same item, in their own group (Dec 30 plan, section 4).
                val usedSearch =
                    async { runCatching { storeWebSearch?.search(product, maxPages = MAX_USED_PAGES, sites = USED_SITES, general = false) }.getOrNull() }
                val browser = storeBrowserSearch?.let { runCatching { it.search(product) }.getOrNull() }
                browser?.notes?.forEach { note ->
                    log?.search(note.toSearchNote(by = "store search page"))
                    tally.add(StoreBrowserSearch.BROWSER, failed = if (note.service == null) 1 else 0)
                }
                val googleSites =
                    if (browser == null) STORE_SITES else STORE_SITES.filter { it in browser.needGoogle || it.domain in ALWAYS_GOOGLE_STORES }
                val web = runCatching { storeWebSearch?.search(product, sites = googleSites) }.getOrNull()
                web?.notes?.forEach { note ->
                    log?.search(note.toSearchNote())
                    tallyWebNote(note, tally)
                }
                val webPages =
                    interleave(listOf(browser?.pages.orEmpty(), web?.pages.orEmpty()))
                        .distinctBy { it.url }
                        .map { ResearchCandidate(it.url, it.title, null) }
                val used = usedSearch.await()
                used?.notes?.forEach { note ->
                    log?.search(note.toSearchNote(by = "used search"))
                    tallyWebNote(note, tally)
                }
                val (found, shoppingAnswered) = shopping.await()
                val answered =
                    shoppingAnswered || (browser?.pagesOpened ?: 0) > 0 || (web?.notes.orEmpty() + used?.notes.orEmpty()).any { it.service != null }
                val dismissed = dismissedUrls(productId)
                val candidates = orderCandidates(productId, product, webPages, found, log).filterNot { it.url.trim() in dismissed }
                val known = candidates.map { it.url.trim() }.toSet()
                val usedPages =
                    used
                        ?.pages
                        .orEmpty()
                        .filter { it.url.trim() !in known && it.url.trim() !in dismissed }
                        .map { ResearchCandidate(it.url, it.title, null) }
                usedPages.forEach { log?.candidate(it.url, "used search", it.title, null) }
                ResearchSeed(candidates + usedPages, answered, tally.list())
            }

        /** What the shopping search found for [product], one candidate per store offer. */
        private suspend fun shoppingCandidates(
            product: WatchedProduct,
            log: ResearchRunLog?,
            tally: ServiceTally? = null,
        ): Pair<List<ResearchCandidate>, Boolean> {
            var answered = false
            val found =
                runCatching {
                    val discovery =
                        discoveryCoordinator.discover(
                            ProductSearchRequest(
                                query = product.title,
                                identifiers =
                                    com.twobits.pricedrop.domain.product.ProductIdentity(
                                        brand = product.brand.ifBlank { null },
                                        model = product.model.ifBlank { null },
                                        manufacturerPartNumber = product.manufacturerPartNumber.ifBlank { null },
                                        gtin = product.gtin.ifBlank { null },
                                        upc = product.upc.ifBlank { null },
                                        ean = product.ean.ifBlank { null },
                                        asin = product.asin.ifBlank { null },
                                    ),
                                retailerEngines = RetailerEngine.entries.toSet(),
                                equivalentPartNumbers = equivalentPartNumbersOf(product),
                            ),
                        )
                    discovery.providerDiagnostics.forEach { d ->
                        val ok = d.status == ProviderStatus.SUCCESS || d.status == ProviderStatus.PARTIAL
                        if (ok) answered = true
                        tally?.add(d.provider, failed = if (ok) 0 else 1)
                    }
                    val matched = TrackedOffer.matchWatchedProduct(discovery.products, product.canonicalProductId)
                    // Other results only when they're about this product: Rich's AirPods research
                    // offered three RIDGID tool-bag pages (Dec 29).
                    val others =
                        discovery.products.filter { other ->
                            other !== matched && isResearchResult(other.assessment.classification, other.candidate.title, product)
                        }
                    val products = listOfNotNull(matched) + others
                    log?.search(researchSearchNote("research", product.title, discovery, kept = products))
                    products.flatMap { resolved ->
                        resolved.offers.map { offer ->
                            ResearchCandidate(storePageUrl(offer.productUrl), resolved.candidate.title, offer.totalPrice.amountMinor / 100.0)
                        }
                    }
                }.getOrElse {
                    log?.search(ResearchSearchNote("research", product.title, problem = "search failed: ${it.message ?: it.javaClass.simpleName}"))
                    emptyList()
                }
            return found to answered
        }

        /** Counts a Google query against the service that answered it, and each that failed first. */
        private fun tallyWebNote(
            note: StoreQueryNote,
            tally: ServiceTally,
        ) {
            note.problem
                ?.split("; ")
                ?.map { it.substringBefore(":").trim() }
                ?.filter { it == "Serper" || it == "SearchAPI" }
                ?.forEach { tally.add(it, failed = 1) }
            note.service?.let { tally.add(it) }
        }

        /** The pages to read, in order, each once: the watch's page, web and shopping finds, saved offers. */
        private suspend fun orderCandidates(
            productId: Long,
            product: WatchedProduct,
            webPages: List<ResearchCandidate>,
            found: List<ResearchCandidate>,
            log: ResearchRunLog?,
        ): List<ResearchCandidate> {
            // Links saved before Google redirects were unwrapped are unwrapped here too (Codex on #267).
            val saved =
                offerDao
                    .getForProduct(productId)
                    .filter { it.state != SourceState.DISMISSED }
                    .map { ResearchCandidate(storePageUrl(it.url), product.title, it.effectivePrice) }
            val current = ResearchCandidate(storePageUrl(product.productUrl), product.title, product.currentPrice.takeIf { it > 0.0 })
            val order = researchPageOrder(current.url, interleave(listOf(webPages, found)).map { it.url }, saved.map { it.url })
            val byUrl = (listOf(current) + found + webPages + saved).groupBy { it.url.trim() }
            val webUrls = webPages.map { it.url.trim() }.toSet()
            val foundUrls = found.map { it.url.trim() }.toSet()
            val savedUrls = saved.map { it.url.trim() }.toSet()
            return order.mapNotNull { url ->
                byUrl[url]?.first()?.copy(url = url)?.also { candidate ->
                    val from =
                        when (url) {
                            current.url.trim() -> "current"
                            in foundUrls -> "search"
                            in webUrls -> "web search"
                            in savedUrls -> "saved"
                            else -> "other"
                        }
                    log?.candidate(url, from, candidate.title, candidate.price)
                }
            }
        }

        /**
         * Saves the prices a research run read from store pages under Other sellers (Dec 30: Rich's
         * run found $199.99 at Best Buy and Target and the watch never showed it). Each page's
         * earlier research price is replaced; pages the checks already read are left to them. The
         * watch's own price, its history and its alerts stay with its checks.
         */
        suspend fun recordResearchPrices(
            productId: Long,
            finds: List<ResearchTab>,
            log: ResearchRunLog? = null,
        ): Int {
            val watched = watchedPages(productId)
            val dismissed = dismissedUrls(productId)
            val now = System.currentTimeMillis()
            val kept =
                finds
                    .filter { (it.price ?: 0.0) > 0.0 && it.url.trim() !in watched && it.url.trim() !in dismissed }
                    .distinctBy { it.url.trim() }
            if (kept.isEmpty()) return 0
            // A page found again keeps whether you've seen it; a page found for the first time is New.
            val seenBefore =
                offerDao
                    .getForProduct(productId)
                    .filter { it.source == RESEARCH_SOURCE && it.seen }
                    .map { it.url.trim() }
                    .toSet()
            kept.forEach { offerDao.deletePage(productId, RESEARCH_SOURCE, it.url.trim()) }
            offerDao.insertAll(
                kept.map { tab ->
                    val price = tab.price ?: 0.0
                    Offer(
                        productId = productId,
                        retailer = retailerOf(tab.url),
                        basePrice = price,
                        effectivePrice = price,
                        url = tab.url.trim(),
                        source = RESEARCH_SOURCE,
                        lastCheckedAt = now,
                        state = SourceState.FOUND,
                        condition = normalCondition(tab.condition),
                        seen = tab.url.trim() in seenBefore,
                    )
                },
            )
            kept.forEach { log?.saved(it.url.trim(), it.price ?: 0.0, if (isSecondHand(it.condition)) "Found sources, used" else "Found sources") }
            recordUsedLow(productId, kept, now)
            val detail = kept.sortedBy { it.price }.joinToString("; ") { "${formatUsd(it.price ?: 0.0)} at ${retailerOf(it.url)}" }
            activityDao.insert(Activity(productId = productId, type = ActivityType.RESEARCHED.value, detail = detail))
            return kept.size
        }

        /**
         * Records the lowest used asking price among [finds] as a point on the item's chart, under
         * [USED_LINE_MERCHANT]: used listings sell within days, so a range per run tells more than
         * any one listing (Dec 30 plan, section 4).
         */
        private suspend fun recordUsedLow(
            productId: Long,
            finds: List<ResearchTab>,
            now: Long,
        ) {
            val low =
                finds
                    .filter { isSecondHand(it.condition) }
                    .mapNotNull { it.price }
                    .filter { it > 0.0 }
                    .minOrNull() ?: return
            val product = watchedProductDao.getById(productId) ?: return
            runCatching { observationRepository.recordPagePrice(product, USED_LINE_URL, USED_LINE_MERCHANT, low, now) }
        }

        /**
         * The daily used search behind "Tell me about used deals" (Dec 30 decision: used prices get
         * their own alerts, only when switched on). Searches the used marketplaces, reads each
         * listing in the app's browser, saves the ones for this item as found used sources and
         * returns the cheapest, or null when none showed a price. Nothing runs when the alert is off,
         * has no target, or ran in the last [USED_CHECK_EVERY_MS].
         */
        suspend fun checkUsedPrices(
            productId: Long,
            now: Long = System.currentTimeMillis(),
        ): ResearchTab? {
            val product = watchedProductDao.getById(productId) ?: return null
            if (!product.usedAlerts || product.usedTargetPrice <= 0.0 || now - product.usedCheckedAt < USED_CHECK_EVERY_MS) return null
            watchedProductDao.update(product.copy(usedCheckedAt = now))
            val search = storeWebSearch ?: return null
            val pages = runCatching { search.search(product, maxPages = MAX_USED_PAGES, sites = USED_SITES, general = false) }.getOrNull()?.pages.orEmpty()
            val dismissed = dismissedUrls(productId)
            val finds =
                pages
                    .filter { it.url.trim() !in dismissed }
                    .mapNotNull { hit ->
                        val page = runCatching { pageReader.read(hit.url) }.getOrNull() ?: return@mapNotNull null
                        val price = page.usdPrice() ?: return@mapNotNull null
                        val title =
                            page.data
                                ?.title
                                ?.substringBefore(" | ")
                                ?.trim()
                                .orEmpty()
                                .ifBlank { hit.title }
                        if (!pageVerdict(title, page.data, product).isProduct) return@mapNotNull null
                        val condition = conditionOf(hit.url, page.data, title)
                        if (!isSecondHand(condition)) return@mapNotNull null
                        ResearchTab(hit.url, hit.store, title = title, state = ResearchTabState.PRICED, price = price, condition = condition)
                    }
            if (finds.isEmpty()) return null
            recordResearchPrices(productId, finds)
            return finds.minByOrNull { it.price ?: Double.MAX_VALUE }
        }

        /** Turns "Tell me about used deals" on or off for an item, with the used price to be told about. */
        suspend fun setUsedAlerts(
            productId: Long,
            on: Boolean,
            target: Double,
        ) {
            val product = watchedProductDao.getById(productId) ?: return
            // A new setting checks again at the next check, not a day later.
            watchedProductDao.update(product.copy(usedAlerts = on, usedTargetPrice = target.coerceAtLeast(0.0), usedCheckedAt = 0L))
        }

        /** A store search's offers, leaving out pages you dismissed for this product. */
        private suspend fun insertSearchOffers(
            productId: Long,
            offers: List<Offer>,
        ) {
            val dismissed = dismissedUrls(productId)
            offerDao.insertAll(offers.filterNot { isDismissed(it.url, dismissed) })
        }

        private fun isDismissed(
            url: String,
            dismissed: Set<String>,
        ): Boolean = dismissed.isNotEmpty() && (url.trim() in dismissed || storePageUrl(url).trim() in dismissed)

        private suspend fun dismissedUrls(productId: Long): Set<String> = if (productId == 0L) emptySet() else offerDao.getDismissedUrls(productId).map { it.trim() }.toSet()

        /**
         * Hides the source at [url] for this product and never offers it again (Dec 30 plan). A
         * watched page is stopped first; whatever else listed it is replaced by one dismissed row.
         */
        suspend fun dismissSource(
            productId: Long,
            url: String,
        ) {
            val page = url.trim()
            if (page in watchedPages(productId)) stopWatchingPage(productId, page)
            val known = offerDao.getForProduct(productId).firstOrNull { it.url.trim() == page || storePageUrl(it.url).trim() == page }
            offerDao.deleteUnwatchedAt(productId, page, PAGE_SOURCE)
            known?.let { offerDao.deleteUnwatchedAt(productId, it.url, PAGE_SOURCE) }
            offerDao.insertAll(
                listOf(
                    Offer(
                        productId = productId,
                        retailer = known?.retailer ?: retailerOf(page),
                        basePrice = known?.basePrice ?: 0.0,
                        effectivePrice = known?.effectivePrice ?: 0.0,
                        url = page,
                        source = RESEARCH_SOURCE,
                        state = SourceState.DISMISSED,
                    ),
                ),
            )
        }

        /** Marks the found sources the Sources tab has shown as seen, so they lose their New mark. */
        suspend fun markSourcesSeen(productId: Long) = offerDao.markSeen(productId)

        /**
         * Saves the item from the pick-and-pin screen with the sources you ticked pinned, so each
         * check reads their pages, and the other priced pages it read as found sources. Its price
         * starts at the cheapest pinned page that showed one.
         */
        suspend fun trackItem(
            item: WatchedProduct,
            pinned: List<PickedSource>,
            found: List<PickedSource> = emptyList(),
        ): AddResult {
            val pages = pinned.distinctBy { it.url.trim() }
            // Used pages set the price only when nothing new is tracked (Dec 30 decision).
            val pricePool = pages.filter { !isSecondHand(it.condition) }.ifEmpty { pages }
            val cheapest = pricePool.filter { it.price > 0.0 }.minByOrNull { it.price }
            val first = cheapest ?: pages.firstOrNull()
            val product =
                item.copy(
                    id = 0,
                    source = PAGE_SOURCE,
                    productUrl = first?.url ?: item.productUrl,
                    currentPrice = cheapest?.price ?: 0.0,
                    retailers = pages.joinToString(",") { retailerOf(it.url) },
                    pinnedStore = "",
                )
            val added = add(product)
            if (added !is AddResult.Added) return added
            val now = System.currentTimeMillis()
            val pinnedUrls = pages.map { it.url.trim() }.toSet()
            offerDao.insertAll(pages.map { pageOffer(added.id, it.url.trim(), it.price, now, it.condition) })
            offerDao.insertAll(
                found
                    .filter { it.price > 0.0 && it.url.trim() !in pinnedUrls }
                    .distinctBy { it.url.trim() }
                    .map {
                        Offer(
                            productId = added.id,
                            retailer = retailerOf(it.url),
                            basePrice = it.price,
                            effectivePrice = it.price,
                            url = it.url.trim(),
                            source = RESEARCH_SOURCE,
                            lastCheckedAt = now,
                            state = SourceState.FOUND,
                            condition = normalCondition(it.condition),
                        )
                    },
            )
            // Each tracked store starts its own line on the chart with the price it showed now.
            watchedProductDao.getById(added.id)?.let { saved ->
                pages.filter { it.price > 0.0 }.forEach { observationRepository.recordPagePrice(saved, it.url.trim(), retailerOf(it.url), it.price, now) }
            }
            cheapest?.let { recordPrice(added.id, it.price, retailerOf(it.url)) }
            val detail = if (pages.size == 1) "Tracking ${retailerOf(pages[0].url)}" else "Tracking ${pages.size} sources"
            activityDao.insert(Activity(productId = added.id, type = ActivityType.CHECKED.value, detail = detail))
            return added
        }

        /**
         * Adds the page at [url] to the pages this product's checks read, at [price] (Rich, Dec 29:
         * several links on one watch). Watching a page that's already on the list updates it. The
         * product's price and link follow the cheapest page.
         */
        suspend fun watchPage(
            productId: Long,
            url: String,
            price: Double,
            condition: String = CONDITION_NEW,
        ) {
            val product = watchedProductDao.getById(productId) ?: return
            adoptLegacyPage(product)
            offerDao.deletePage(productId, PAGE_SOURCE, url)
            // The checks read a watched page from now on, so research's price for it goes (Codex on #269).
            offerDao.deletePage(productId, RESEARCH_SOURCE, url.trim())
            offerDao.insertAll(listOf(pageOffer(productId, url, price, condition = condition)))
            if (product.source != PAGE_SOURCE) {
                // Store-search offers don't describe the pages you chose, so they go.
                offerDao.deleteSearchOffers(productId, PAGE_SOURCE)
                watchedProductDao.update(product.copy(source = PAGE_SOURCE, pinnedStore = "", seller = ""))
            }
            followCheapestPage(productId, freshUrl = url)
            activityDao.insert(Activity(productId = productId, type = ActivityType.CHECKED.value, detail = "Watching ${retailerOf(url)} at ${formatUsd(price)}"))
        }

        /**
         * Stops reading the page at [url]. When it was the last page, checks go back to searching
         * the stores for the product.
         */
        suspend fun stopWatchingPage(
            productId: Long,
            url: String,
        ) {
            val product = watchedProductDao.getById(productId)?.takeIf { it.source == PAGE_SOURCE } ?: return
            adoptLegacyPage(product)
            offerDao.deletePage(productId, PAGE_SOURCE, url)
            val left = offerDao.getPages(productId, PAGE_SOURCE)
            if (left.isEmpty()) {
                watchedProductDao.update(product.copy(source = ""))
            } else {
                // The price follows the cheapest page left, as its last read showed it; this isn't a
                // new reading, so no price is recorded (Codex on #264).
                cheapestPage(left)?.let { watchedProductDao.update(product.copy(productUrl = it.url, currentPrice = it.effectivePrice)) }
            }
        }

        /** The pages this product's checks read; empty when it follows store searches. */
        suspend fun watchedPages(productId: Long): Set<String> {
            val product = watchedProductDao.getById(productId) ?: return emptySet()
            return watchedPageUrls(product, offerDao.getPages(productId, PAGE_SOURCE))
        }

        /**
         * A watched page saved as a Google redirect is moved to the store page it leads to, so
         * research and the watch name it the same way (Codex on #267); a duplicate is dropped.
         * The hidden browser stays on one site, so the redirect itself can't be read anyway.
         */
        private suspend fun unwrapWatchedPages(productId: Long) {
            val pages = offerDao.getPages(productId, PAGE_SOURCE)
            pages.forEach { page ->
                val direct = storePageUrl(page.url)
                if (direct == page.url) return@forEach
                if (pages.any { it.url == direct }) {
                    offerDao.deletePage(productId, PAGE_SOURCE, page.url)
                } else {
                    offerDao.movePage(productId, PAGE_SOURCE, page.url, direct)
                }
            }
            val product = watchedProductDao.getById(productId) ?: return
            val direct = storePageUrl(product.productUrl)
            if (direct != product.productUrl) watchedProductDao.update(product.copy(productUrl = direct))
        }

        /** A watch made before several pages were possible kept its page only as its link: list it. */
        private suspend fun adoptLegacyPage(product: WatchedProduct) {
            if (product.source != PAGE_SOURCE || product.productUrl.isBlank()) return
            if (offerDao.getPages(product.id, PAGE_SOURCE).isNotEmpty()) return
            offerDao.insertAll(listOf(pageOffer(product.id, product.productUrl, product.currentPrice)))
        }

        private fun pageOffer(
            productId: Long,
            url: String,
            price: Double,
            checkedAt: Long = System.currentTimeMillis(),
            condition: String = CONDITION_NEW,
        ) = Offer(
            productId = productId,
            retailer = retailerOf(url),
            basePrice = price,
            effectivePrice = price,
            availability = if (price > 0.0) "unknown" else PAGE_MISSED,
            confidence = 100,
            url = url,
            source = PAGE_SOURCE,
            lastCheckedAt = checkedAt,
            state = SourceState.PINNED,
            condition = normalCondition(condition),
        )

        /**
         * Points the product's link at its cheapest page and records that price. [freshUrl] is the
         * page just read, when only one was: a cheaper page read earlier doesn't record its old
         * price again as if it were new.
         */
        private suspend fun followCheapestPage(
            productId: Long,
            freshUrl: String? = null,
        ): Offer? {
            val cheapest = cheapestPage(offerDao.getPages(productId, PAGE_SOURCE)) ?: return null
            val product = watchedProductDao.getById(productId) ?: return null
            if (product.productUrl != cheapest.url) watchedProductDao.update(product.copy(productUrl = cheapest.url))
            val isNew = freshUrl == null || cheapest.url == freshUrl || cheapest.effectivePrice != product.currentPrice
            if (isNew) recordPrice(productId, cheapest.effectivePrice, cheapest.retailer)
            return cheapest
        }

        /**
         * A new watch that follows the page at [url], read now for its title and price; null with
         * why when the page shows no price to watch.
         */
        suspend fun addPageWatch(url: String): PageWatchResult {
            val page = pageReader.read(url) ?: return PageWatchResult.NoPrice("That isn't a web address PriceDrop can open.")
            val price = page.usdPrice() ?: return PageWatchResult.NoPrice("The page shows no price in US dollars (${page.trayState.second ?: "no price"}).")
            val title =
                page.data
                    ?.title
                    ?.substringBefore(" | ")
                    ?.trim()
                    ?.takeIf { it.isNotBlank() } ?: retailerOf(url)
            val added =
                add(
                    WatchedProduct(
                        title = title,
                        currentPrice = price,
                        productUrl = url,
                        source = PAGE_SOURCE,
                        retailers = retailerOf(url),
                    ),
                )
            if (added is AddResult.Added) {
                offerDao.insertAll(listOf(pageOffer(added.id, url, price)))
                recordPrice(added.id, price, retailerOf(url))
            }
            return PageWatchResult.Added(added, title, price)
        }

        /** A check that found nothing for this item: noted in its activity, price and history untouched. */
        private suspend fun recordMissedCheck(
            productId: Long,
            detail: String,
        ) {
            watchedProductDao.markChecked(productId, System.currentTimeMillis())
            activityDao.insert(Activity(productId = productId, type = ActivityType.CHECK_MISSED.value, detail = detail))
        }

        private fun storeLabel(store: String?): String =
            when (store) {
                null, TrackedOffer.ANY_STORE -> "any store"
                else -> store.replace('-', ' ')
            }

        /** Import Rainforest history as external observations without replacing local history. */
        suspend fun fetchHistory(
            productId: Long,
            asin: String,
        ) {
            val resp = api.history(asin)
            if (resp.history.isEmpty()) return
            val product = watchedProductDao.getById(productId) ?: return
            resp.history.forEach { pt ->
                val inserted =
                    observationRepository.recordLegacyPrice(
                        product = product,
                        price = pt.price,
                        effectivePrice = pt.price,
                        retailer = "amazon.com",
                        observedAt = pt.ts,
                        provider = "rainforest",
                        provenance = "external_history",
                    )
                if (inserted != -1L) {
                    priceEventDao.insert(
                        PriceEvent(
                            productId = productId,
                            price = pt.price,
                            effectivePrice = pt.price,
                            retailer = "amazon.com",
                            recordedAt = pt.ts,
                            provenance = PriceEvent.PROVENANCE_EXTERNAL,
                        ),
                    )
                }
            }
        }

        /**
         * Reads common coupon sites in the hidden browser (a DealNews and Slickdeals search for the
         * product, the store's Goodshop page) and keeps the codes they show, unverified, beside
         * manual codes and search-result promotions. When no site could be read, the codes from the
         * last check stay. Returns every coupon the product has.
         */
        suspend fun fetchCoupons(
            productId: Long,
            query: String,
        ): List<Coupon> {
            val product = watchedProductDao.getById(productId) ?: return couponDao.getForProduct(productId)
            val reads =
                coroutineScope {
                    couponSitePages(product, query)
                        .map { page -> async { page to runCatching { pageReader.read(page.url) }.getOrNull() } }
                        .awaitAll()
                }
            // An error page (429, 503…) isn't a read: it mustn't clear the last codes (Codex on #266).
            val readable =
                reads.filter { (_, loaded) ->
                    loaded?.data != null && loaded.botCheck == null && (loaded.httpStatus ?: HTTP_OK) < HTTP_ERROR_FROM
                }
            if (readable.isEmpty()) return couponDao.getForProduct(productId)
            val manual =
                couponDao
                    .getForProduct(productId)
                    .filter { it.source == "manual" }
                    .map { it.code }
                    .toSet()
            val found =
                readable
                    .flatMap { (page, loaded) -> codesOnPage(page.site, loaded?.data?.text.orEmpty(), product) }
                    .distinctBy { it.code }
                    .filter { it.code !in manual }
            val before = couponDao.getSiteCoupons(productId).map { it.code }.toSet()
            couponDao.deleteSiteCoupons(productId)
            couponDao.insertAll(
                found.map { code ->
                    Coupon(
                        productId = productId,
                        code = code.code,
                        description = listOf(code.shortContext, "from ${code.site.label}").filter { it.isNotBlank() }.joinToString(" · "),
                        discountType = code.discountType.value,
                        discountValue = code.discountValue,
                        state = CouponState.UNVERIFIED.value,
                        source = code.site.source,
                        store = storeKey(product).orEmpty(),
                        confidence = code.site.confidence,
                    )
                },
            )
            found.filter { it.code !in before }.forEach { code ->
                activityDao.insert(Activity(productId = productId, type = ActivityType.COUPON_FOUND.value, detail = "${code.code} · ${code.site.label}"))
            }
            return couponDao.getForProduct(productId)
        }

        /** Stamp the last coupon-check time for a product (used by the background worker to throttle). */
        suspend fun updateCouponCheckedAt(
            productId: Long,
            ts: Long,
        ) = watchedProductDao.updateCouponCheckedAt(productId, ts)

        /** Resolve a scanned UPC to the best matching product. */
        suspend fun resolveBarcode(upc: String): BarcodeMatch {
            val r = api.barcode(upc)
            return BarcodeMatch(
                found = r.found,
                title = r.title.orEmpty(),
                asin = r.asin.orEmpty(),
                imageUrl = r.imageUrl.orEmpty(),
                price = r.price,
                url = r.url.orEmpty(),
            )
        }

        private fun retailerOf(url: String?): String =
            url
                ?.let {
                    runCatching {
                        java.net
                            .URI(it)
                            .host
                            ?.removePrefix("www.")
                    }.getOrNull()
                }.orEmpty()

        private fun formatUsd(value: Double): String = "$" + String.format(java.util.Locale.US, "%.2f", value)

        companion object {
            /** At most this many pages a research run opens. */
            const val MAX_RESEARCH_PAGES = 20

            /** Used listings a run reads, on top of [MAX_RESEARCH_PAGES] store pages. */
            const val MAX_USED_PAGES = 6

            /** The used-deal search runs at most this often per item: used listings come and go daily. */
            const val USED_CHECK_EVERY_MS = 20 * 60 * 60 * 1000L

            /** The listing id the chart's used line is recorded under. */
            const val USED_LINE_URL = "pricedrop:used-lowest"

            /** Maximum simultaneously-tracked products on the free plan. Pro is unlimited. */
            const val FREE_ACTIVE_LIMIT = 3
            private const val HTTP_OK = 200
            private const val HTTP_ERROR_FROM = 400
            const val DISCOVERY_FRESHNESS_MS = 6 * 60 * 60 * 1_000L
        }
    }

/** Prices that set tracked low, high and average: PriceDrop's own checks only. */
internal fun trackedPrices(events: List<PriceEvent>): List<Double> = events.filter { it.isLocal }.map { it.price }

/**
 * Which retailer stores a price check asks directly: only the item's own store when it has an
 * engine, every store until a store is pinned or when the user follows any store, and none for
 * a pinned store with no engine (Google Shopping still covers it).
 */
internal fun retailerEnginesFor(pinnedStore: String): Set<RetailerEngine> =
    when (pinnedStore) {
        "", TrackedOffer.ANY_STORE -> RetailerEngine.entries.toSet()
        else -> setOfNotNull(RetailerEngine.forStore(pinnedStore))
    }

internal fun equivalentPartNumbersOf(product: WatchedProduct): Set<String> =
    product.equivalentPartNumbers
        .split(',')
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .toSet()

/** What a search by name found, and why it found nothing when that's the case. */
data class ProductSearchOutcome(
    val hits: List<SearchHit>,
    /** True when nothing matched closely and [hits] are the nearest results instead. */
    val closeMatchesOnly: Boolean = false,
    val problem: SearchProblem? = null,
)

/**
 * True when a search result's pages belong in research: an exact or high-confidence match, as an
 * approved equivalent model number is, whatever its title (Codex on #267); a possible variant only
 * when its title is about the product; an unrelated result never.
 */
internal fun isResearchResult(
    classification: MatchClassification,
    title: String,
    product: WatchedProduct,
): Boolean =
    when (classification) {
        MatchClassification.EXACT, MatchClassification.HIGH_CONFIDENCE -> true
        MatchClassification.POSSIBLE_VARIANT -> titleIsAboutProduct(title, product)
        MatchClassification.UNRELATED -> false
    }

/** Why a search by name came back empty, other than nothing matching. */
sealed interface SearchProblem {
    /** No search service is on: no key in Services and not on Pro. */
    data object NoService : SearchProblem

    /** Keys are saved for [names], but each is switched off for search in Services. */
    data class ServicesOff(
        val names: List<String>,
    ) : SearchProblem

    /** Search runs through PriceDrop Pro, and Pro's service didn't answer. */
    data object ProUnavailable : SearchProblem

    /** Every search service that is on failed; [messages] are what they said. */
    data class ServicesFailed(
        val messages: List<String>,
    ) : SearchProblem
}

/** The id of PriceDrop Pro's search service in search diagnostics. */
internal const val PRO_GATEWAY_ID = "pro_gateway"
