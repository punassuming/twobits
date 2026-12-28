package dev.scrybe.core.transcription

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.twobits.network.llm.CloudLlmVendor
import com.twobits.securestore.CredentialCrypto
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.scrybe.core.model.ProviderType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.apiKeyDataStore: DataStore<Preferences>
    by preferencesDataStore(name = "api_keys")

@Singleton
class KeystoreApiKeyProvider
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val crypto: CredentialCrypto,
    ) : ApiKeyProvider {
        override suspend fun getApiKey(providerType: ProviderType): String? {
            val raw =
                context.apiKeyDataStore.data.first()[stringPreferencesKey(providerType.name)]
                    ?: return null
            return crypto.tryDecryptOrPassthrough(raw).takeIf { it.isNotBlank() }
        }

        override suspend fun setApiKey(
            providerType: ProviderType,
            apiKey: String,
        ) {
            val encrypted = crypto.encrypt(apiKey)
            context.apiKeyDataStore.edit { prefs -> prefs[stringPreferencesKey(providerType.name)] = encrypted }
        }

        override suspend fun clearApiKey(providerType: ProviderType) {
            context.apiKeyDataStore.edit { prefs -> prefs.remove(stringPreferencesKey(providerType.name)) }
        }

        // Stored under the vendor's enum name. OPENAI matches ProviderType.OPENAI's entry, so the
        // OpenAI key saved before vendors existed is the same key.
        override suspend fun getVendorKey(vendor: CloudLlmVendor): String? {
            val raw = context.apiKeyDataStore.data.first()[stringPreferencesKey(vendor.name)] ?: return null
            return crypto.tryDecryptOrPassthrough(raw).takeIf { it.isNotBlank() }
        }

        override suspend fun setVendorKey(
            vendor: CloudLlmVendor,
            apiKey: String,
        ) {
            val encrypted = crypto.encrypt(apiKey)
            context.apiKeyDataStore.edit { prefs -> prefs[stringPreferencesKey(vendor.name)] = encrypted }
        }

        override suspend fun clearVendorKey(vendor: CloudLlmVendor) {
            context.apiKeyDataStore.edit { prefs -> prefs.remove(stringPreferencesKey(vendor.name)) }
        }

        override fun changes(): Flow<Unit> =
            context.apiKeyDataStore.data
                .drop(1)
                .map { }
    }
