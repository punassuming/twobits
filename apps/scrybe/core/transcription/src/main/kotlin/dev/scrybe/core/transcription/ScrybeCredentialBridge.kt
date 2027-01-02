package dev.scrybe.core.transcription

import com.twobits.network.llm.CloudLlmVendor
import com.twobits.securestore.CredentialBridge
import com.twobits.securestore.SharedCredentialId
import dev.scrybe.core.model.ProviderType
import javax.inject.Inject

class ScrybeCredentialBridge
    @Inject
    constructor(
        private val apiKeyProvider: ApiKeyProvider,
    ) : CredentialBridge {
        override val keptIds =
            setOf(SharedCredentialId.OPENAI, SharedCredentialId.ANTHROPIC, SharedCredentialId.GEMINI)

        override suspend fun get(id: SharedCredentialId): String? =
            when (id) {
                SharedCredentialId.OPENAI -> apiKeyProvider.getApiKey(ProviderType.OPENAI)
                SharedCredentialId.ANTHROPIC -> apiKeyProvider.getVendorKey(CloudLlmVendor.ANTHROPIC)
                SharedCredentialId.GEMINI -> apiKeyProvider.getVendorKey(CloudLlmVendor.GEMINI)
                else -> null
            }

        override suspend fun set(
            id: SharedCredentialId,
            value: String,
        ) {
            when (id) {
                SharedCredentialId.OPENAI -> apiKeyProvider.setApiKey(ProviderType.OPENAI, value)
                SharedCredentialId.ANTHROPIC -> apiKeyProvider.setVendorKey(CloudLlmVendor.ANTHROPIC, value)
                SharedCredentialId.GEMINI -> apiKeyProvider.setVendorKey(CloudLlmVendor.GEMINI, value)
                else -> Unit
            }
        }

        override suspend fun clear(id: SharedCredentialId) {
            when (id) {
                SharedCredentialId.OPENAI -> apiKeyProvider.clearApiKey(ProviderType.OPENAI)
                SharedCredentialId.ANTHROPIC -> apiKeyProvider.clearVendorKey(CloudLlmVendor.ANTHROPIC)
                SharedCredentialId.GEMINI -> apiKeyProvider.clearVendorKey(CloudLlmVendor.GEMINI)
                else -> Unit
            }
        }
    }
