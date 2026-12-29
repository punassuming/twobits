package com.twobits.pricedrop.data.provider

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.twobits.core.pro.ExecutionMode
import com.twobits.securestore.CredentialCrypto
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.providerStore: DataStore<Preferences>
    by preferencesDataStore(name = "pricedrop_providers")

/**
 * Stores per-provider access mode (Off/BYOK/Pro) and BYOK API keys. Keys live in a dedicated
 * DataStore separate from app settings. Reads/writes are keyed by [PriceDropProvider.key].
 */
@Singleton
class ProviderSettingsStore
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val crypto: CredentialCrypto,
    ) {
        private val couponProviderSchemaKey = stringPreferencesKey("schema_coupon_provider")
        private val pageReaderProviderKey = stringPreferencesKey("page_reader_provider")

        /**
         * Which provider reads a pasted product URL's page content (paired with OpenAI to
         * extract title/price) — a dedicated preference, not an [AiFeature], since it's a
         * mutually-exclusive choice between readers rather than a multi-select "enable N
         * simultaneously" feature toggle. Defaults to [PriceDropProvider.WEB_SEARCH] (Jina),
         * preserving today's only-option behavior for existing users.
         */
        fun observePageReaderProvider(): Flow<PriceDropProvider> =
            context.providerStore.data.map { prefs ->
                prefs[pageReaderProviderKey]?.let { PriceDropProvider.fromKey(it) } ?: PriceDropProvider.WEB_SEARCH
            }

        suspend fun getPageReaderProvider(): PriceDropProvider {
            val raw = context.providerStore.data.first()[pageReaderProviderKey]
            return raw?.let { PriceDropProvider.fromKey(it) } ?: PriceDropProvider.WEB_SEARCH
        }

        suspend fun setPageReaderProvider(provider: PriceDropProvider) {
            context.providerStore.edit { it[pageReaderProviderKey] = provider.key }
        }

        private fun modeKey(p: PriceDropProvider) = stringPreferencesKey("mode_${p.key}")

        private fun apiKeyKey(p: PriceDropProvider) = stringPreferencesKey("key_${p.key}")

        // Whether the stored key last passed live validation — persisted so the
        // credential row shows "Connected" on launch without re-testing.
        private fun validatedKey(p: PriceDropProvider) = booleanPreferencesKey("valid_${p.key}")

        // A saved key turns a provider on; see effectiveProviderMode for why and for Rainforest.
        fun observeMode(p: PriceDropProvider): Flow<ExecutionMode> = context.providerStore.data.map { modeIn(it, p) }

        suspend fun getMode(p: PriceDropProvider): ExecutionMode = modeIn(context.providerStore.data.first(), p)

        private fun modeIn(
            prefs: Preferences,
            p: PriceDropProvider,
        ): ExecutionMode {
            val hasKey = prefs[apiKeyKey(p)]?.let { crypto.tryDecryptOrPassthrough(it) }?.isNotBlank() == true
            return effectiveProviderMode(p, prefs[modeKey(p)], hasKey)
        }

        suspend fun setMode(
            p: PriceDropProvider,
            mode: ExecutionMode,
        ) {
            context.providerStore.edit { it[modeKey(p)] = mode.storageKey }
        }

        suspend fun getKey(p: PriceDropProvider): String {
            val raw = context.providerStore.data.first()[apiKeyKey(p)] ?: return ""
            return crypto.tryDecryptOrPassthrough(raw)
        }

        fun observeKey(p: PriceDropProvider): Flow<String> =
            context.providerStore.data.map { prefs ->
                val raw = prefs[apiKeyKey(p)] ?: ""
                crypto.tryDecryptOrPassthrough(raw)
            }

        /**
         * Saves a key and, when it's a new key, switches the provider on for every feature that
         * uses it, so saving is the whole setup (Rich, Dec 29: setting a key and then finding the
         * switch was cumbersome). Re-saving the same key leaves the switches as they are.
         */
        suspend fun setKey(
            p: PriceDropProvider,
            key: String,
        ) {
            val previous = getKey(p)
            context.providerStore.edit { prefs ->
                prefs[apiKeyKey(p)] = crypto.encrypt(key)
                if (key.isNotBlank() && key != previous) {
                    featuresServedBy(p).forEach { f ->
                        val stored = prefs[featureProvidersKey(f)]
                        val current = stored?.split(',')?.filter { it.isNotBlank() }?.toSet() ?: defaultFeatureProviders(f)
                        prefs[featureProvidersKey(f)] = (current + p.key).joinToString(",")
                    }
                }
            }
        }

        suspend fun clearKey(p: PriceDropProvider) {
            context.providerStore.edit {
                it.remove(apiKeyKey(p))
                it.remove(validatedKey(p))
            }
        }

        fun observeValidated(p: PriceDropProvider): Flow<Boolean> = context.providerStore.data.map { it[validatedKey(p)] ?: false }

        suspend fun setValidated(
            p: PriceDropProvider,
            valid: Boolean,
        ) {
            context.providerStore.edit { it[validatedKey(p)] = valid }
        }

        /** Clears legacy coupon-provider routing. Promotions now come from offers or manual codes. */
        suspend fun migrateCouponProvider(): Boolean {
            var migrated = false
            context.providerStore.edit { prefs ->
                if (prefs[couponProviderSchemaKey] == COUPON_PROVIDER_SCHEMA) return@edit
                prefs.remove(stringPreferencesKey("key_coupon"))
                prefs.remove(booleanPreferencesKey("valid_coupon"))
                prefs[stringPreferencesKey("mode_coupon")] = ExecutionMode.OFF.storageKey
                prefs[stringPreferencesKey("feature_source_coupon")] = ExecutionMode.OFF.storageKey
                prefs[couponProviderSchemaKey] = COUPON_PROVIDER_SCHEMA
                migrated = true
            }
            return migrated
        }

        // ── Feature-level config (presentation layer; routing still uses per-provider mode/key) ──

        private fun featureSourceKey(f: AiFeature) = stringPreferencesKey("feature_source_${f.key}")

        private fun featureModelKey(f: AiFeature) = stringPreferencesKey("feature_model_${f.key}")

        private fun featureProvidersKey(f: AiFeature) = stringPreferencesKey("feature_providers_${f.key}")

        /**
         * PRICE_CHECK has exactly one real provider (RAINFOREST) that already does its own
         * Off/BYOK/Pro routing (PriceDropApiClient branches directly on its mode) and, unlike
         * OPENAI, isn't shared with any other feature's call path — the registry methods that
         * would share it (detailProviders/offerProviders) have no caller. So PRICE_CHECK has no
         * independent "feature source" to track: the AI Config Source picker for it IS
         * RAINFOREST's mode, not a second, disconnected preference needing reconciliation.
         *
         * ASK is NOT included here even though it also has one primary provider (OPENAI) —
         * OPENAI's mode is shared with Product search's URL-paste extraction
         * (extractProductFromPage), so aliasing Ask's Source picker onto it would let toggling
         * Ask silently change Search's routing too. ASK keeps its own independent stored source;
         * chat() separately checks it to gate whether Ask runs at all (see chat()'s doc comment).
         *
         * SEARCH multiplexes several providers behind one Pro-shortcut flag (see
         * ProviderRegistry) and keeps its own stored value regardless.
         */
        private fun primaryGatingProvider(f: AiFeature): PriceDropProvider? =
            when (f) {
                AiFeature.PRICE_CHECK -> PriceDropProvider.RAINFOREST
                else -> null
            }

        fun observeFeatureSource(f: AiFeature): Flow<ExecutionMode> =
            primaryGatingProvider(f)?.let { observeMode(it) }
                ?: context.providerStore.data.map { prefs ->
                    prefs[featureSourceKey(f)]?.let { ExecutionMode.fromStorageKey(it) } ?: ExecutionMode.BYOK
                }

        suspend fun getFeatureSource(f: AiFeature): ExecutionMode =
            primaryGatingProvider(f)?.let { getMode(it) }
                ?: context.providerStore.data
                    .first()[featureSourceKey(f)]
                    ?.let { ExecutionMode.fromStorageKey(it) } ?: ExecutionMode.BYOK

        /**
         * [ExecutionMode.LOCAL] is only reachable here for [AiFeature.ASK] — Rainforest/search
         * providers have no local capability and never offer it in the UI, so their own
         * exhaustive `when`s over the mode this returns treat `LOCAL` as unreachable/empty
         * rather than crashing.
         */
        suspend fun setFeatureSource(
            f: AiFeature,
            mode: ExecutionMode,
        ) {
            val primary = primaryGatingProvider(f)
            if (primary != null) {
                setMode(primary, mode)
            } else {
                context.providerStore.edit { it[featureSourceKey(f)] = mode.storageKey }
            }
        }

        fun observeFeatureModel(f: AiFeature): Flow<String> = context.providerStore.data.map { it[featureModelKey(f)].orEmpty() }

        suspend fun getFeatureModel(f: AiFeature): String =
            context.providerStore.data
                .first()[featureModelKey(f)]
                .orEmpty()

        suspend fun setFeatureModel(
            f: AiFeature,
            modelId: String,
        ) {
            context.providerStore.edit { it[featureModelKey(f)] = modelId }
        }

        private fun defaultFeatureProviders(f: AiFeature): Set<String> = f.providers.map { it.key }.toSet()

        fun observeFeatureProviders(f: AiFeature): Flow<Set<String>> =
            context.providerStore.data.map { prefs ->
                val stored = prefs[featureProvidersKey(f)]
                if (stored == null) {
                    defaultFeatureProviders(f)
                } else {
                    stored.split(',').filter { it.isNotBlank() }.toSet()
                }
            }

        suspend fun getFeatureProviders(f: AiFeature): Set<String> {
            val stored = context.providerStore.data.first()[featureProvidersKey(f)]
            return stored?.split(',')?.filter { it.isNotBlank() }?.toSet() ?: defaultFeatureProviders(f)
        }

        suspend fun setFeatureProviders(
            f: AiFeature,
            providerKeys: Set<String>,
        ) {
            context.providerStore.edit { it[featureProvidersKey(f)] = providerKeys.joinToString(",") }
        }

        private companion object {
            const val COUPON_PROVIDER_SCHEMA = "embedded_promotions_v2"
        }
    }
