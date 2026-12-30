package com.twobits.pricedrop.data.provider.registry

import com.twobits.core.pro.ExecutionMode
import com.twobits.pricedrop.data.provider.AiFeature
import com.twobits.pricedrop.data.provider.PriceDropProvider
import com.twobits.pricedrop.data.provider.ProviderSettingsStore
import com.twobits.pricedrop.data.provider.contracts.OfferProvider
import com.twobits.pricedrop.data.provider.contracts.ProductDetailsProvider
import com.twobits.pricedrop.data.provider.contracts.ProductSearchProvider
import com.twobits.pricedrop.data.provider.jina.JinaWebProvider
import com.twobits.pricedrop.data.provider.pro.ProGatewayProvider
import com.twobits.pricedrop.data.provider.rainforest.RainforestAmazonProvider
import com.twobits.pricedrop.data.provider.searchapi.SearchApiRetailerProvider
import com.twobits.pricedrop.data.provider.searchapi.SearchApiShoppingProvider
import com.twobits.pricedrop.data.provider.serper.SerperShoppingProvider
import javax.inject.Inject
import javax.inject.Singleton

interface ProviderRegistry {
    suspend fun searchProviders(): List<ProductSearchProvider>

    suspend fun detailProviders(): List<ProductDetailsProvider>

    suspend fun offerProviders(): List<OfferProvider>

    /** Names of search services that have a key saved but are switched off for search. */
    suspend fun searchProvidersSwitchedOff(): List<String> = emptyList()

    /**
     * Search services with a key saved that [searchProviders] leaves out (switched off for search),
     * tried when every service that is on failed.
     */
    suspend fun fallbackSearchProviders(): List<ProductSearchProvider> = emptyList()
}

@Singleton
class DefaultProviderRegistry
    @Inject
    constructor(
        private val settings: ProviderSettingsStore,
        private val serper: SerperShoppingProvider,
        private val searchApi: SearchApiShoppingProvider,
        private val searchApiRetail: SearchApiRetailerProvider,
        private val jina: JinaWebProvider,
        private val pro: ProGatewayProvider,
        private val rainforest: RainforestAmazonProvider,
    ) : ProviderRegistry {
        override suspend fun searchProviders(): List<ProductSearchProvider> {
            if (settings.getFeatureSource(AiFeature.SEARCH) == ExecutionMode.PRO) return listOf(pro)
            val enabled = settings.getFeatureProviders(AiFeature.SEARCH)
            return buildList {
                addIfEnabled(PriceDropProvider.SERPER, enabled, serper)
                addIfEnabled(PriceDropProvider.SHOPPING, enabled, searchApi)
                // Same SearchAPI key; runs only for the stores a request names.
                addIfEnabled(PriceDropProvider.SHOPPING, enabled, searchApiRetail)
                addIfEnabled(PriceDropProvider.WEB_SEARCH, enabled, jina)
            }
        }

        override suspend fun fallbackSearchProviders(): List<ProductSearchProvider> {
            if (settings.getFeatureSource(AiFeature.SEARCH) == ExecutionMode.PRO) return emptyList()
            val enabled = settings.getFeatureProviders(AiFeature.SEARCH)
            val off = SEARCH_SERVICES.filter { it.key !in enabled }.map { it.key }.toSet()
            return buildList {
                addIfEnabled(PriceDropProvider.SERPER, off, serper)
                addIfEnabled(PriceDropProvider.SHOPPING, off, searchApi)
                addIfEnabled(PriceDropProvider.WEB_SEARCH, off, jina)
            }
        }

        override suspend fun searchProvidersSwitchedOff(): List<String> {
            val enabled = settings.getFeatureProviders(AiFeature.SEARCH)
            return SEARCH_SERVICES
                .filter { it.key !in enabled && settings.getMode(it) == ExecutionMode.BYOK }
                .map { it.displayName }
        }

        override suspend fun detailProviders(): List<ProductDetailsProvider> = rainforestIfEnabled()

        override suspend fun offerProviders(): List<OfferProvider> = rainforestIfEnabled()

        private suspend fun <T> rainforestIfEnabled(): List<T> =
            if (settings.getMode(PriceDropProvider.RAINFOREST) == ExecutionMode.OFF) {
                emptyList()
            } else {
                @Suppress("UNCHECKED_CAST")
                listOf(rainforest as T)
            }

        private suspend fun MutableList<ProductSearchProvider>.addIfEnabled(
            provider: PriceDropProvider,
            enabled: Set<String>,
            adapter: ProductSearchProvider,
        ) {
            if (provider.key in enabled && settings.getMode(provider) == ExecutionMode.BYOK) add(adapter)
        }

        private companion object {
            val SEARCH_SERVICES = listOf(PriceDropProvider.SERPER, PriceDropProvider.SHOPPING, PriceDropProvider.WEB_SEARCH)
        }
    }
