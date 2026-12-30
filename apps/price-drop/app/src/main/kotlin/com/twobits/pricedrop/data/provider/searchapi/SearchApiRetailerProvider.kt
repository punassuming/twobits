package com.twobits.pricedrop.data.provider.searchapi

import com.google.gson.Gson
import com.google.gson.JsonObject
import com.twobits.pricedrop.data.provider.PriceDropProvider
import com.twobits.pricedrop.data.provider.ProviderSettingsStore
import com.twobits.pricedrop.data.provider.contracts.ProductSearchProvider
import com.twobits.pricedrop.data.provider.contracts.ProductSearchRequest
import com.twobits.pricedrop.data.provider.contracts.ProviderCapability
import com.twobits.pricedrop.data.provider.contracts.ProviderDescriptor
import com.twobits.pricedrop.data.provider.contracts.ProviderResult
import com.twobits.pricedrop.data.provider.contracts.RetailerEngine
import com.twobits.pricedrop.data.provider.contracts.ShoppingMapper
import com.twobits.pricedrop.domain.product.ProductCandidate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Asks retailers' own stores through SearchAPI's store engines (Best Buy, Walmart, Target, The
 * Home Depot), with the same SearchAPI key as Google Shopping. Google Shopping can miss a
 * retailer's first-party offer entirely; these return the store's own listing and model number.
 *
 * Each engine is one more SearchAPI search, so only the engines in
 * [ProductSearchRequest.retailerEngines] run: all four for a search, only the item's own store
 * for a price check. One engine failing doesn't drop the others' results.
 */
@Singleton
class SearchApiRetailerProvider
    @Inject
    constructor(
        private val client: OkHttpClient,
        private val gson: Gson,
        private val settings: ProviderSettingsStore,
    ) : ProductSearchProvider {
        override val descriptor =
            ProviderDescriptor(
                id = "searchapi-retail",
                displayName = "SearchAPI retailer stores",
                capabilities = setOf(ProviderCapability.SEARCH, ProviderCapability.OFFERS),
            )

        // With no store named there is nothing to ask; skipping it outright keeps it from counting
        // as a service that answered, so a stand-in can still take over (Codex on #270).
        override fun appliesTo(request: ProductSearchRequest): Boolean = request.retailerEngines.isNotEmpty()

        override suspend fun search(request: ProductSearchRequest): ProviderResult<List<ProductCandidate>> {
            if (request.retailerEngines.isEmpty()) return ProviderResult.Success(emptyList())
            return runCatching {
                val key = settings.getKey(PriceDropProvider.SHOPPING).trim()
                require(key.isNotEmpty()) { "SearchAPI credential is missing" }
                val perEngine =
                    coroutineScope {
                        request.retailerEngines
                            .map { engine -> async { runCatching { searchEngine(engine, request, key) } } }
                            .awaitAll()
                    }
                val found = perEngine.mapNotNull { it.getOrNull() }
                if (found.isEmpty()) throw perEngine.firstNotNullOf { it.exceptionOrNull() }
                found.flatten()
            }.fold(
                onSuccess = { ProviderResult.Success(it) },
                onFailure = { ProviderResult.Failure(it.message ?: "SearchAPI retailer search failed", it) },
            )
        }

        private suspend fun searchEngine(
            engine: RetailerEngine,
            request: ProductSearchRequest,
            key: String,
        ): List<ProductCandidate> =
            withContext(Dispatchers.IO) {
                val url =
                    "https://www.searchapi.io/api/v1/search"
                        .toHttpUrl()
                        .newBuilder()
                        .addQueryParameter("engine", engine.engine)
                        .addQueryParameter("q", request.query)
                        .addQueryParameter("api_key", key)
                        .build()
                client
                    .newCall(
                        Request
                            .Builder()
                            .url(url)
                            .get()
                            .build(),
                    ).execute()
                    .use { response ->
                        val text = response.body?.string().orEmpty()
                        if (!response.isSuccessful) throw IOException("SearchAPI ${engine.storeName} returned HTTP ${response.code}")
                        parseRetailerResults(gson.fromJson(text, JsonObject::class.java), engine, descriptor.id, request.maxCandidates)
                    }
            }
    }

/**
 * Maps one store engine's results to candidates. A result with no seller of its own is the
 * store's first-party offer, so the store's name becomes its merchant.
 */
internal fun parseRetailerResults(
    root: JsonObject?,
    engine: RetailerEngine,
    providerId: String,
    limit: Int,
): List<ProductCandidate> =
    RESULT_ARRAYS
        .asSequence()
        .mapNotNull { root?.getAsJsonArray(it) }
        .flatMap { it.asSequence() }
        .filter { it.isJsonObject }
        .take(limit)
        .mapNotNull { ShoppingMapper.map(it.asJsonObject, providerId, "BYOK", fallbackMerchant = engine.storeName) }
        .toList()

private val RESULT_ARRAYS = listOf("organic_results", "shopping_results", "products", "search_results")
