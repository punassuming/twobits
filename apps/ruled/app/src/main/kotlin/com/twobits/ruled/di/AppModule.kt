package com.twobits.ruled.di

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStore
import androidx.room.Room
import com.twobits.items.AiSettingsStore
import com.twobits.items.CloudTextModel
import com.twobits.items.KeyCodec
import com.twobits.items.PhotoFiles
import com.twobits.items.SiblingKeys
import com.twobits.items.TextModel
import com.twobits.network.llm.CloudLlmVendor
import com.twobits.network.llm.CloudTextClient
import com.twobits.ruled.data.LectureStorage
import com.twobits.ruled.data.OpenAiTranscriber
import com.twobits.ruled.data.RuledDao
import com.twobits.ruled.data.RuledDatabase
import com.twobits.ruled.data.RuledRepository
import com.twobits.ruled.data.Transcriber
import com.twobits.securestore.CredentialBridge
import com.twobits.securestore.CredentialCrypto
import com.twobits.securestore.SharedCredentialId
import com.twobits.securestore.ipc.SharedCredentialClient
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import okhttp3.OkHttpClient
import java.io.File
import javax.inject.Singleton

private val Context.settingsStore: DataStore<Preferences> by preferencesDataStore(name = "ruled_settings")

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
    ): RuledDatabase = Room.databaseBuilder(context, RuledDatabase::class.java, "ruled.db").build()

    @Provides
    fun dao(db: RuledDatabase): RuledDao = db.dao()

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
    fun textModel(
        client: CloudTextClient,
        settings: AiSettingsStore,
    ): TextModel = CloudTextModel(client, settings)

    @Provides
    @Singleton
    fun photos(
        @ApplicationContext context: Context,
    ): PhotoFiles = PhotoFiles(context)

    @Provides
    @Singleton
    fun transcriber(
        client: OkHttpClient,
        settings: AiSettingsStore,
    ): Transcriber = OpenAiTranscriber(client, settings)

    @Provides
    @Singleton
    fun repository(
        dao: RuledDao,
        model: TextModel,
        transcriber: Transcriber,
        photos: PhotoFiles,
        @ApplicationContext context: Context,
    ): RuledRepository = RuledRepository(dao, model, transcriber, photos, LectureStorage(File(context.filesDir, "lectures")))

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
