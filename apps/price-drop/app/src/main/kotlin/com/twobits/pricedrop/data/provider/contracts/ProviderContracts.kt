package com.twobits.pricedrop.data.provider.contracts

import com.twobits.pricedrop.domain.product.ProductCandidate
import com.twobits.pricedrop.domain.product.ProductDetails
import com.twobits.pricedrop.domain.product.ProductIdentity
import com.twobits.pricedrop.domain.product.ProductOffer
import com.twobits.pricedrop.domain.product.ProviderDiagnostic
import com.twobits.pricedrop.domain.tracking.TrackedOffer

enum class ProviderCapability {
    SEARCH,
    DETAILS,
    OFFERS,
}

data class ProviderDescriptor(
    val id: String,
    val displayName: String,
    val capabilities: Set<ProviderCapability>,
)

data class ProductSearchRequest(
    val query: String,
    val identifiers: ProductIdentity = ProductIdentity(),
    val locale: String = "en-US",
    val country: String = "US",
    val postalCode: String? = null,
    val maxCandidates: Int = 30,
    /**
     * Retailer stores to ask directly (SearchAPI's store engines), on top of Google Shopping.
     * Empty by default so background checks stay cheap; a search asks all of them, a price check
     * only the store the item follows.
     */
    val retailerEngines: Set<RetailerEngine> = emptySet(),
    /** Model numbers the user marked as the same product (e.g. a retailer's own SKU). */
    val equivalentPartNumbers: Set<String> = emptySet(),
)

/** A retailer whose own store SearchAPI can search directly, with the store keys it answers to. */
enum class RetailerEngine(
    val engine: String,
    val storeName: String,
    private val storeKeys: Set<String>,
) {
    BEST_BUY("bestbuy_search", "Best Buy", setOf("best-buy", "bestbuy")),
    WALMART("walmart_search", "Walmart", setOf("walmart", "walmart-com")),
    TARGET("target_search", "Target", setOf("target", "target-com")),
    HOME_DEPOT("home_depot_search", "The Home Depot", setOf("the-home-depot", "home-depot")),
    ;

    companion object {
        /** The engine for a pinned store key (see TrackedOffer.storeKey), or null when there is none. */
        fun forStore(storeKey: String): RetailerEngine? = entries.firstOrNull { engine -> engine.storeKeys.any { TrackedOffer.sameStore(it, storeKey) } }
    }
}

sealed interface ProviderResult<out T> {
    data class Success<T>(
        val value: T,
        val diagnostics: List<ProviderDiagnostic> = emptyList(),
    ) : ProviderResult<T>

    data class Failure(
        val message: String,
        val cause: Throwable? = null,
    ) : ProviderResult<Nothing>
}

interface ProductSearchProvider {
    val descriptor: ProviderDescriptor

    /** False when this service has nothing to do for [request]; it is then not run at all. */
    fun appliesTo(request: ProductSearchRequest): Boolean = true

    suspend fun search(request: ProductSearchRequest): ProviderResult<List<ProductCandidate>>
}

interface ProductDetailsProvider {
    val descriptor: ProviderDescriptor

    suspend fun getProduct(identity: ProductIdentity): ProviderResult<ProductDetails>
}

interface OfferProvider {
    val descriptor: ProviderDescriptor

    suspend fun getOffers(identity: ProductIdentity): ProviderResult<List<ProductOffer>>
}
