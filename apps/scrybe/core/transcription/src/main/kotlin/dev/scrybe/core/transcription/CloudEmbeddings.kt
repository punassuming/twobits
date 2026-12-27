package dev.scrybe.core.transcription

import com.twobits.billing.SubscriptionRepository
import com.twobits.billing.SubscriptionTier
import com.twobits.network.llm.CloudEmbeddingClient
import com.twobits.network.llm.CloudEmbeddingModel
import com.twobits.network.llm.EmbeddingResult
import dev.scrybe.core.datastore.AppPreferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import javax.inject.Inject
import javax.inject.Singleton

/** Where a cloud embedding request goes: Pro through the TwoBits Worker, or the person's own key. */
sealed interface CloudEmbeddingRoute {
    val model: CloudEmbeddingModel

    data class Pro(
        val appUserId: String,
    ) : CloudEmbeddingRoute {
        override val model: CloudEmbeddingModel get() = CloudEmbeddingModel.pro
    }

    data class OwnKey(
        override val model: CloudEmbeddingModel,
        val apiKey: String,
    ) : CloudEmbeddingRoute
}

/**
 * Cloud embeddings for Scrybe's search by meaning. Pro goes through the Worker (op "embed"), which
 * speaks to OpenAI and picks the model itself; everyone else uses the model chosen in settings
 * with their own OpenAI or Gemini key. Anthropic has no embedding model, so an Anthropic key
 * alone can't be used here.
 */
@Singleton
class CloudEmbeddings
    @Inject
    constructor(
        private val apiKeyProvider: ApiKeyProvider,
        private val preferences: AppPreferencesDataStore,
        private val subscriptionRepository: SubscriptionRepository,
        private val client: CloudEmbeddingClient,
    ) {
        /** Null when the person isn't on Pro and has no key for the chosen model's vendor. */
        suspend fun routeOrNull(): CloudEmbeddingRoute? {
            subscriptionRepository.ensureFresh()
            if (subscriptionRepository.subscriptionTier.first() is SubscriptionTier.Pro) {
                return CloudEmbeddingRoute.Pro(subscriptionRepository.getAppUserId())
            }
            val model = CloudEmbeddingModel.fromApiName(preferences.cloudEmbeddingModel.first())
            val key = apiKeyProvider.getVendorKey(model.vendor)?.takeIf { it.isNotBlank() } ?: return null
            return CloudEmbeddingRoute.OwnKey(model, key)
        }

        /**
         * Emits when something [routeOrNull] reads changes after collection starts: Pro starting
         * or ending, the embedding model, or a saved key.
         */
        fun routeChanges(): Flow<Unit> =
            merge(
                subscriptionRepository.subscriptionTier.drop(1).map { },
                preferences.cloudEmbeddingModel
                    .distinctUntilChanged()
                    .drop(1)
                    .map { },
                apiKeyProvider.changes(),
            )

        suspend fun embed(
            route: CloudEmbeddingRoute,
            texts: List<String>,
        ): EmbeddingResult =
            when (route) {
                is CloudEmbeddingRoute.Pro ->
                    client.embedOpenAiCompatible(
                        baseUrl = OpenAiEndpointResolver.PRO_BASE_URL,
                        bearer = route.appUserId,
                        model = route.model.apiName,
                        dimensions = route.model.dimensions,
                        texts = texts,
                        extraHeaders = mapOf("X-TwoBits-App" to "scrybe", "X-TwoBits-Op" to PRO_OP),
                    )
                is CloudEmbeddingRoute.OwnKey -> client.embed(route.model, route.apiKey, texts)
            }

        companion object {
            /** The Worker's operation name, "scrybe.embed" in its model table. */
            const val PRO_OP = "embed"
        }
    }
