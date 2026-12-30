package com.twobits.pricedrop.domain.aggregation

import com.twobits.pricedrop.data.provider.contracts.OfferProvider
import com.twobits.pricedrop.data.provider.contracts.ProductDetailsProvider
import com.twobits.pricedrop.data.provider.contracts.ProductSearchProvider
import com.twobits.pricedrop.data.provider.contracts.ProductSearchRequest
import com.twobits.pricedrop.data.provider.contracts.ProviderCapability
import com.twobits.pricedrop.data.provider.contracts.ProviderDescriptor
import com.twobits.pricedrop.data.provider.contracts.ProviderResult
import com.twobits.pricedrop.data.provider.registry.ProviderRegistry
import com.twobits.pricedrop.domain.matching.ProductResolver
import com.twobits.pricedrop.domain.product.ProductCandidate
import com.twobits.pricedrop.domain.product.ProviderRef
import com.twobits.pricedrop.domain.product.ProviderStatus
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProductDiscoveryCoordinatorTest {
    @Test
    fun `all providers execute and one failure preserves successful results`() =
        runTest {
            val calls = mutableListOf<String>()
            val providers =
                listOf(
                    fakeProvider("serper", calls, listOf(candidate("serper"))),
                    fakeProvider("searchapi", calls, listOf(candidate("searchapi"))),
                    fakeProvider("broken", calls, failure = true),
                )
            val coordinator =
                ProductDiscoveryCoordinator(
                    registry =
                        object : ProviderRegistry {
                            override suspend fun searchProviders(): List<ProductSearchProvider> = providers

                            override suspend fun detailProviders(): List<ProductDetailsProvider> = emptyList()

                            override suspend fun offerProviders(): List<OfferProvider> = emptyList()
                        },
                    resolver = ProductResolver(),
                    offerAggregator = OfferAggregator(),
                )

            val result = coordinator.discover(ProductSearchRequest("Sony WH-1000XM6"))

            assertEquals(setOf("serper", "searchapi", "broken"), calls.toSet())
            assertTrue(result.products.isNotEmpty())
            assertEquals(ProviderStatus.ERROR, result.providerDiagnostics.single { it.provider == "broken" }.status)
        }

    @Test
    fun `results too far from the query are kept apart as loose matches`() =
        runTest {
            val coordinator = coordinatorWith(fakeProvider("serper", mutableListOf(), listOf(candidate("serper", "Garmin fēnix 8 Pro"))))

            val result = coordinator.discover(ProductSearchRequest("fenix 9 pro"))

            assertTrue(result.products.isEmpty())
            assertEquals(
                "Garmin fēnix 8 Pro",
                result.looseMatches
                    .single()
                    .candidate.title,
            )
        }

    @Test
    fun `no search service gives no diagnostics`() =
        runTest {
            val result = coordinatorWith().discover(ProductSearchRequest("fenix 9 pro"))

            assertTrue(result.products.isEmpty())
            assertTrue(result.providerDiagnostics.isEmpty())
        }

    @Test
    fun `with no service running, the services switched off are named`() =
        runTest {
            val coordinator =
                ProductDiscoveryCoordinator(
                    registry =
                        object : ProviderRegistry {
                            override suspend fun searchProviders(): List<ProductSearchProvider> = emptyList()

                            override suspend fun detailProviders(): List<ProductDetailsProvider> = emptyList()

                            override suspend fun offerProviders(): List<OfferProvider> = emptyList()

                            override suspend fun searchProvidersSwitchedOff(): List<String> = listOf("Serper.dev")
                        },
                    resolver = ProductResolver(),
                    offerAggregator = OfferAggregator(),
                )

            val result = coordinator.discover(ProductSearchRequest("AirPods Pro 3"))

            assertEquals(listOf("Serper.dev"), result.switchedOff)
            assertTrue(result.providerDiagnostics.isEmpty())
        }

    @Test
    fun `when every service that is on fails, a saved service that is off takes over`() =
        runTest {
            // Rich, Dec 30: Search stopped at "SearchAPI returned HTTP 429".
            val calls = mutableListOf<String>()
            val coordinator =
                ProductDiscoveryCoordinator(
                    registry =
                        object : ProviderRegistry {
                            override suspend fun searchProviders(): List<ProductSearchProvider> = listOf(fakeProvider("searchapi", calls, failure = true))

                            override suspend fun fallbackSearchProviders(): List<ProductSearchProvider> = listOf(fakeProvider("serper", calls, listOf(candidate("serper"))))

                            override suspend fun detailProviders(): List<ProductDetailsProvider> = emptyList()

                            override suspend fun offerProviders(): List<OfferProvider> = emptyList()
                        },
                    resolver = ProductResolver(),
                    offerAggregator = OfferAggregator(),
                )

            val result = coordinator.discover(ProductSearchRequest("Sony WH-1000XM6"))

            assertEquals(listOf("searchapi", "serper"), calls)
            assertTrue(result.products.isNotEmpty())
        }

    @Test
    fun `a service with nothing to do for the request doesn't count as answering`() =
        runTest {
            // Codex on #270: the store engines skip a request that names no store.
            val calls = mutableListOf<String>()
            val idle =
                object : ProductSearchProvider {
                    override val descriptor = ProviderDescriptor("searchapi-retail", "retail", setOf(ProviderCapability.SEARCH))

                    override fun appliesTo(request: ProductSearchRequest) = false

                    override suspend fun search(request: ProductSearchRequest): ProviderResult<List<ProductCandidate>> {
                        calls += "searchapi-retail"
                        return ProviderResult.Success(emptyList())
                    }
                }
            val coordinator =
                ProductDiscoveryCoordinator(
                    registry =
                        object : ProviderRegistry {
                            override suspend fun searchProviders(): List<ProductSearchProvider> = listOf(fakeProvider("searchapi", calls, failure = true), idle)

                            override suspend fun fallbackSearchProviders(): List<ProductSearchProvider> = listOf(fakeProvider("serper", calls, listOf(candidate("serper"))))

                            override suspend fun detailProviders(): List<ProductDetailsProvider> = emptyList()

                            override suspend fun offerProviders(): List<OfferProvider> = emptyList()
                        },
                    resolver = ProductResolver(),
                    offerAggregator = OfferAggregator(),
                )

            coordinator.discover(ProductSearchRequest("Sony WH-1000XM6"))

            assertEquals(listOf("searchapi", "serper"), calls)
        }

    @Test
    fun `a service that answers keeps the stand-ins idle`() =
        runTest {
            val calls = mutableListOf<String>()
            val coordinator =
                ProductDiscoveryCoordinator(
                    registry =
                        object : ProviderRegistry {
                            override suspend fun searchProviders(): List<ProductSearchProvider> = listOf(fakeProvider("searchapi", calls, emptyList()))

                            override suspend fun fallbackSearchProviders(): List<ProductSearchProvider> = listOf(fakeProvider("serper", calls, listOf(candidate("serper"))))

                            override suspend fun detailProviders(): List<ProductDetailsProvider> = emptyList()

                            override suspend fun offerProviders(): List<OfferProvider> = emptyList()
                        },
                    resolver = ProductResolver(),
                    offerAggregator = OfferAggregator(),
                )

            coordinator.discover(ProductSearchRequest("Sony WH-1000XM6"))

            assertEquals(listOf("searchapi"), calls)
        }

    private fun coordinatorWith(vararg providers: ProductSearchProvider) =
        ProductDiscoveryCoordinator(
            registry =
                object : ProviderRegistry {
                    override suspend fun searchProviders(): List<ProductSearchProvider> = providers.toList()

                    override suspend fun detailProviders(): List<ProductDetailsProvider> = emptyList()

                    override suspend fun offerProviders(): List<OfferProvider> = emptyList()
                },
            resolver = ProductResolver(),
            offerAggregator = OfferAggregator(),
        )

    private fun fakeProvider(
        id: String,
        calls: MutableList<String>,
        candidates: List<ProductCandidate> = emptyList(),
        failure: Boolean = false,
    ) = object : ProductSearchProvider {
        override val descriptor = ProviderDescriptor(id, id, setOf(ProviderCapability.SEARCH))

        override suspend fun search(request: ProductSearchRequest): ProviderResult<List<ProductCandidate>> {
            calls += id
            return if (failure) ProviderResult.Failure("fixture failure") else ProviderResult.Success(candidates)
        }
    }

    private fun candidate(
        provider: String,
        title: String = "Sony WH-1000XM6 headphones",
    ) = ProductCandidate(
        provider = ProviderRef(provider, "BYOK"),
        title = title,
        sourceUrl = "https://example.test/$provider",
    )
}
