package dev.scrybe.core.transcription

import com.twobits.network.llm.CloudLlmVendor
import dev.scrybe.core.model.ProviderType

interface ApiKeyProvider {
    suspend fun getApiKey(providerType: ProviderType): String?

    suspend fun setApiKey(
        providerType: ProviderType,
        apiKey: String,
    )

    suspend fun clearApiKey(providerType: ProviderType)

    /** The user's own key for a hosted vendor. OpenAI's is the same key as [ProviderType.OPENAI]. */
    suspend fun getVendorKey(vendor: CloudLlmVendor): String?

    suspend fun setVendorKey(
        vendor: CloudLlmVendor,
        apiKey: String,
    )

    suspend fun clearVendorKey(vendor: CloudLlmVendor)
}
