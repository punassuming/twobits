package com.twobits.appkit.di

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import com.twobits.items.AiSettingsStore
import com.twobits.items.KeyCodec
import com.twobits.items.PhotoFiles
import com.twobits.items.SiblingKeys
import com.twobits.network.llm.CloudLlmVendor
import com.twobits.securestore.CredentialBridge
import com.twobits.securestore.CredentialCrypto
import com.twobits.securestore.SharedCredentialId
import com.twobits.securestore.ipc.SharedCredentialClient
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/** The shared credential id for each AI vendor, so a key saved in a sibling app is found here. */
fun CloudLlmVendor.sharedId(): SharedCredentialId =
    when (this) {
        CloudLlmVendor.OPENAI -> SharedCredentialId.OPENAI
        CloudLlmVendor.ANTHROPIC -> SharedCredentialId.ANTHROPIC
        CloudLlmVendor.GEMINI -> SharedCredentialId.GEMINI
    }

/**
 * The person's AI keys and photos, the same in every app on the kit: keys are kept encrypted in
 * the app's settings, a key saved in a sibling TwoBits app is read through, and this app shares
 * only its own keys back, so two apps can't loop.
 */
@Module
@InstallIn(SingletonComponent::class)
object AppKitKeysModule {
    @Provides
    @Singleton
    fun aiSettings(
        dataStore: DataStore<Preferences>,
        crypto: CredentialCrypto,
        siblings: SharedCredentialClient,
    ): AiSettingsStore =
        AiSettingsStore(
            dataStore,
            object : KeyCodec {
                override fun encode(plain: String) = crypto.encrypt(plain)

                override fun decode(stored: String) = crypto.tryDecryptOrPassthrough(stored)
            },
            SiblingKeys { vendor -> siblings.readThrough(vendor.sharedId()) },
        )

    @Provides
    @Singleton
    fun photos(
        @ApplicationContext context: Context,
    ): PhotoFiles = PhotoFiles(context)

    @Provides
    @Singleton
    fun credentialBridge(settings: AiSettingsStore): CredentialBridge =
        object : CredentialBridge {
            override val keptIds = CloudLlmVendor.entries.map { it.sharedId() }.toSet()

            private fun vendorOf(id: SharedCredentialId) = CloudLlmVendor.entries.firstOrNull { it.sharedId() == id }

            override suspend fun get(id: SharedCredentialId): String? {
                val vendor = vendorOf(id) ?: return null
                // Only this app's own key, never one read through from a sibling, so two apps can't loop.
                return settings.ownKey(vendor)
            }

            override suspend fun set(
                id: SharedCredentialId,
                value: String,
            ) {
                vendorOf(id)?.let { settings.saveKey(it, value) }
            }

            override suspend fun clear(id: SharedCredentialId) {
                vendorOf(id)?.let { settings.clearKey(it) }
            }
        }
}
