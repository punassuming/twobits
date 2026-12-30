package com.twobits.pricedrop.domain.aggregation

import com.twobits.debuglog.DebugLogEntry
import com.twobits.debuglog.DebugLogEntryType
import com.twobits.debuglog.DebugLogStore
import com.twobits.pricedrop.data.provider.contracts.ProductSearchRequest
import com.twobits.pricedrop.data.provider.contracts.ProviderResult
import com.twobits.pricedrop.data.provider.registry.ProviderRegistry
import com.twobits.pricedrop.domain.matching.ProductResolver
import com.twobits.pricedrop.domain.product.MatchAssessment
import com.twobits.pricedrop.domain.product.MatchClassification
import com.twobits.pricedrop.domain.product.ProductCandidate
import com.twobits.pricedrop.domain.product.ProductDiscoveryResult
import com.twobits.pricedrop.domain.product.ProviderDiagnostic
import com.twobits.pricedrop.domain.product.ProviderStatus
import com.twobits.pricedrop.domain.product.ResolvedProduct
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeout
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ProductDiscoveryCoordinator
    @Inject
    constructor(
        private val registry: ProviderRegistry,
        private val resolver: ProductResolver,
        private val offerAggregator: OfferAggregator,
        // Nullable, not just Hilt-injected: this repo has no mocking library or Robolectric,
        // so a plain JUnit test can't construct a real DebugLogStore (needs a working
        // android.content.Context) — the null default lets ProductDiscoveryCoordinatorTest
        // omit it entirely while Hilt still supplies the real singleton in production.
        private val debugLogStore: DebugLogStore? = null,
    ) {
        suspend fun discover(request: ProductSearchRequest): ProductDiscoveryResult =
            coroutineScope {
                val providers = registry.searchProviders().filter { it.appliesTo(request) }
                val first = runProviders(providers, request)
                // Every service that is on failed (a used-up SearchAPI quota on Rich's Dec 30 run):
                // any other service with a key saved takes over before Search gives up.
                val outcomes =
                    if (providers.isNotEmpty() && first.none { it.answered }) {
                        val fallback = registry.fallbackSearchProviders().filter { it.appliesTo(request) && it !in providers }
                        first + runProviders(fallback, request)
                    } else {
                        first
                    }
                val assessed = outcomes.flatMap { it.candidates }.map { it to resolver.assess(request, it) }
                val (kept, setAside) = assessed.partition { (_, assessment) -> assessment.classification != MatchClassification.UNRELATED }
                ProductDiscoveryResult(
                    query = request.query,
                    target = resolver.targetFor(request),
                    products = cluster(kept),
                    providerDiagnostics = outcomes.flatMap { it.diagnostics },
                    looseMatches = cluster(setAside.filter { (_, assessment) -> assessment.conflicts.isEmpty() && assessment.score > 0.0 }),
                    switchedOff = if (providers.isEmpty()) registry.searchProvidersSwitchedOff() else emptyList(),
                )
            }

        private suspend fun runProviders(
            providers: List<com.twobits.pricedrop.data.provider.contracts.ProductSearchProvider>,
            request: ProductSearchRequest,
        ): List<ProviderOutcome> =
            coroutineScope {
                val semaphore = Semaphore(MAX_CONCURRENT_PROVIDERS)
                providers
                    .map { provider ->
                        async {
                            val started = System.currentTimeMillis()
                            val result =
                                runCatching {
                                    withTimeout(PROVIDER_TIMEOUT_MS) {
                                        semaphore.withPermit { provider.search(request) }
                                    }
                                }
                            val latency = System.currentTimeMillis() - started
                            when {
                                result.isFailure -> {
                                    debugLogStore?.record(
                                        DebugLogEntry(
                                            timestampMs = System.currentTimeMillis(),
                                            type = DebugLogEntryType.SERVICE_CALL,
                                            op = "product-search",
                                            endpoint = provider.descriptor.id,
                                            requestSummary = request.query,
                                            success = false,
                                            responseSnippet = result.exceptionOrNull()?.message ?: "timeout",
                                            durationMs = latency,
                                            stackTrace = result.exceptionOrNull()?.stackTraceToString(),
                                        ),
                                    )
                                    ProviderOutcome(
                                        emptyList(),
                                        listOf(
                                            ProviderDiagnostic(
                                                provider.descriptor.id,
                                                ProviderStatus.TIMEOUT,
                                                latency,
                                                0,
                                                result.exceptionOrNull()?.message,
                                            ),
                                        ),
                                    )
                                }

                                result.getOrNull() is ProviderResult.Success -> {
                                    val candidates = (result.getOrNull() as ProviderResult.Success<List<ProductCandidate>>).value
                                    debugLogStore?.record(
                                        DebugLogEntry(
                                            timestampMs = System.currentTimeMillis(),
                                            type = DebugLogEntryType.SERVICE_CALL,
                                            op = "product-search",
                                            endpoint = provider.descriptor.id,
                                            requestSummary = request.query,
                                            success = true,
                                            responseSnippet = "${candidates.size} candidates",
                                            durationMs = latency,
                                        ),
                                    )
                                    ProviderOutcome(
                                        candidates,
                                        successDiagnostics(
                                            result.getOrNull() as ProviderResult.Success<List<ProductCandidate>>,
                                            provider.descriptor.id,
                                            latency,
                                        ),
                                    )
                                }

                                else -> {
                                    val failure = result.getOrNull() as ProviderResult.Failure
                                    debugLogStore?.record(
                                        DebugLogEntry(
                                            timestampMs = System.currentTimeMillis(),
                                            type = DebugLogEntryType.SERVICE_CALL,
                                            op = "product-search",
                                            endpoint = provider.descriptor.id,
                                            requestSummary = request.query,
                                            success = false,
                                            responseSnippet = failure.message,
                                            durationMs = latency,
                                            stackTrace = failure.cause?.stackTraceToString(),
                                        ),
                                    )
                                    ProviderOutcome(
                                        emptyList(),
                                        listOf(
                                            ProviderDiagnostic(
                                                provider.descriptor.id,
                                                ProviderStatus.ERROR,
                                                latency,
                                                0,
                                                failure.message,
                                            ),
                                        ),
                                    )
                                }
                            }
                        }
                    }.awaitAll()
            }

        private fun cluster(assessed: List<Pair<ProductCandidate, MatchAssessment>>): List<ResolvedProduct> =
            assessed
                .groupBy { (candidate, _) -> canonicalKey(candidate) }
                .map { (key, cluster) ->
                    val best = cluster.maxBy { (_, assessment) -> assessment.score }
                    ResolvedProduct(
                        canonicalProductId = "pd_${sha256(key).take(24)}",
                        candidate = best.first,
                        assessment = best.second,
                        offers = offerAggregator.deduplicate(cluster.mapNotNull { it.first.offer }),
                    )
                }.sortedWith(
                    compareByDescending<ResolvedProduct> { it.assessment.score }
                        .thenBy {
                            it.offers
                                .firstOrNull()
                                ?.totalPrice
                                ?.amountMinor ?: Long.MAX_VALUE
                        },
                )

        private fun canonicalKey(candidate: ProductCandidate): String =
            listOfNotNull(
                candidate.identity.gtin,
                candidate.identity.upc,
                candidate.identity.ean,
                candidate.identity.asin,
                candidate.identity.manufacturerPartNumber,
            ).firstOrNull()?.lowercase()
                ?: candidate.title
                    .lowercase()
                    .replace(Regex("[^a-z0-9]+"), " ")
                    .trim()

        private fun sha256(value: String): String =
            MessageDigest
                .getInstance("SHA-256")
                .digest(value.toByteArray())
                .joinToString("") { "%02x".format(it) }

        private fun successDiagnostics(
            success: ProviderResult.Success<List<ProductCandidate>>,
            providerId: String,
            latencyMs: Long,
        ): List<ProviderDiagnostic> =
            success.diagnostics.ifEmpty {
                listOf(
                    ProviderDiagnostic(
                        provider = providerId,
                        status = ProviderStatus.SUCCESS,
                        latencyMs = latencyMs,
                        resultCount = success.value.size,
                    ),
                )
            }

        private data class ProviderOutcome(
            val candidates: List<ProductCandidate>,
            val diagnostics: List<ProviderDiagnostic>,
        ) {
            /** The service answered, with results or none. */
            val answered: Boolean get() = diagnostics.any { it.status == ProviderStatus.SUCCESS || it.status == ProviderStatus.PARTIAL }
        }

        private companion object {
            const val MAX_CONCURRENT_PROVIDERS = 3
            const val PROVIDER_TIMEOUT_MS = 8_000L
        }
    }
