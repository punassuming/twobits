package com.twobits.hoardr.di

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStore
import androidx.room.Room
import com.twobits.appkit.AppProfile
import com.twobits.appkit.ai.AiRouter
import com.twobits.appkit.barcode.BarcodeLookup
import com.twobits.appkit.value.MarketListings
import com.twobits.appkit.value.ValueLookup
import com.twobits.hoardr.BuildConfig
import com.twobits.hoardr.data.HoardrDao
import com.twobits.hoardr.data.HoardrDatabase
import com.twobits.hoardr.data.MIGRATION_1_2
import com.twobits.hoardr.pro.HoardrJobs
import com.twobits.hoardr.pro.HoardrPlan
import com.twobits.items.AiSettingsStore
import com.twobits.items.KeyCodec
import com.twobits.items.PhotoFiles
import com.twobits.items.SiblingKeys
import com.twobits.network.llm.CloudLlmVendor
import com.twobits.securestore.CredentialBridge
import com.twobits.securestore.CredentialCrypto
import com.twobits.securestore.SharedCredentialId
import com.twobits.securestore.ipc.SharedCredentialClient
import com.twobits.webresearch.HiddenPageLoader
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import okhttp3.OkHttpClient
import javax.inject.Singleton

private val Context.settingsStore: DataStore<Preferences> by preferencesDataStore(name = "hoardr_settings")

/** The shared credential id for each AI vendor, so a key saved in a sibling app is found here. */
fun CloudLlmVendor.sharedId(): SharedCredentialId =
    when (this) {
        CloudLlmVendor.OPENAI -> SharedCredentialId.OPENAI
        CloudLlmVendor.ANTHROPIC -> SharedCredentialId.ANTHROPIC
        CloudLlmVendor.GEMINI -> SharedCredentialId.GEMINI
    }

@Module
@InstallIn(SingletonComponent::class)
object AppModule {
    @Provides
    @Singleton
    fun database(
        @ApplicationContext context: Context,
    ): HoardrDatabase = Room.databaseBuilder(context, HoardrDatabase::class.java, "hoardr.db").addMigrations(MIGRATION_1_2).build()

    @Provides
    fun dao(db: HoardrDatabase): HoardrDao = db.dao()

    @Provides
    @Singleton
    fun settings(
        @ApplicationContext context: Context,
    ): DataStore<Preferences> = context.settingsStore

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
    fun profile(): AppProfile = HoardrPlan.profile

    @Provides
    @Singleton
    fun valueLookup(
        @ApplicationContext context: Context,
        ai: AiRouter,
    ): ValueLookup =
        // Its own browser profile, so a sign-in in a visible browser never carries over to these reads.
        ValueLookup(MarketListings(HiddenPageLoader(context, profileName = "hoardr-research")), ai.model(HoardrJobs.VALUE))

    @Provides
    @Singleton
    fun barcodeLookup(client: OkHttpClient): BarcodeLookup = BarcodeLookup(client, "Hoardr/${BuildConfig.VERSION_NAME} ( https://punassuming.github.io/twobits )")

    @Provides
    @Singleton
    fun photos(
        @ApplicationContext context: Context,
    ): PhotoFiles = PhotoFiles(context)

    @Provides
    @Singleton
    fun credentialBridge(settings: AiSettingsStore): CredentialBridge =
        object : CredentialBridge {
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
