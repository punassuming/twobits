package dev.scrybe.core.transcription

import com.twobits.billing.SubscriptionRepository
import com.twobits.billing.SubscriptionTier
import com.twobits.network.llm.CloudLlmVendor
import com.twobits.network.llm.CloudTextClient
import com.twobits.network.llm.CloudTextRequest
import dev.scrybe.core.datastore.AppPreferencesDataStore
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

/** A text request that goes to Anthropic or Gemini with the user's own key. */
data class ByokVendorRoute(
    val vendor: CloudLlmVendor,
    val apiKey: String,
    val model: String,
)

/**
 * Sends Scrybe's text jobs to Anthropic or Gemini when the user isn't on Pro and picked one of
 * them for their own key. Each OpenAI-calling text service asks [routeOrNull] first and keeps its
 * own OpenAI request for everyone else (Pro through the Worker, and OpenAI keys).
 *
 * Audio stays on OpenAI or the device: neither Anthropic nor Gemini is offered for transcription.
 */
@Singleton
class ByokVendorText
    @Inject
    constructor(
        private val apiKeyProvider: ApiKeyProvider,
        private val preferences: AppPreferencesDataStore,
        private val subscriptionRepository: SubscriptionRepository,
        private val client: CloudTextClient,
    ) {
        /** Null when the request should take the OpenAI path. */
        suspend fun routeOrNull(): ByokVendorRoute? {
            val vendor = CloudLlmVendor.fromWireId(preferences.byokVendor.first())
            if (vendor == CloudLlmVendor.OPENAI) return null
            subscriptionRepository.ensureFresh()
            if (subscriptionRepository.subscriptionTier.first() is SubscriptionTier.Pro) return null
            val key =
                apiKeyProvider.getVendorKey(vendor)
                    ?: throw IllegalStateException("No API key configured for ${vendor.displayName}")
            val model = vendor.modelOrDefault(preferences.byokVendorModel(vendor.wireId).first()).apiName
            return ByokVendorRoute(vendor, key, model)
        }

        /** The reply text, or null when the request should take the OpenAI path. */
        suspend fun generateOrNull(
            instructions: String?,
            userText: String,
            maxOutputTokens: Int,
        ): String? {
            val route = routeOrNull() ?: return null
            return client
                .generate(
                    route.vendor,
                    route.apiKey,
                    route.model,
                    CloudTextRequest(instructions, userText, maxOutputTokens = maxOutputTokens),
                ).text
        }
    }
