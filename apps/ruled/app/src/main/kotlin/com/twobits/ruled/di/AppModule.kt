package com.twobits.ruled.di

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStore
import androidx.room.Room
import com.twobits.appkit.AppProfile
import com.twobits.appkit.ai.AiRouter
import com.twobits.appkit.ai.OnDeviceSpeech
import com.twobits.debuglog.DebugLogEntry
import com.twobits.debuglog.DebugLogEntryType
import com.twobits.debuglog.DebugLogStore
import com.twobits.items.PhotoFiles
import com.twobits.localai.LocalInferenceMemoryGuard
import com.twobits.ruled.data.LectureStorage
import com.twobits.ruled.data.MIGRATION_1_2
import com.twobits.ruled.data.RuledDao
import com.twobits.ruled.data.RuledDatabase
import com.twobits.ruled.data.RuledRepository
import com.twobits.ruled.data.RuledSpeech
import com.twobits.ruled.data.Transcriber
import com.twobits.ruled.pro.RuledJobs
import com.twobits.ruled.pro.RuledPlan
import com.twobits.speech.PhoneSpeech
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import okhttp3.OkHttpClient
import java.io.File
import javax.inject.Singleton

private val Context.settingsStore: DataStore<Preferences> by preferencesDataStore(name = "ruled_settings")

@Module
@InstallIn(SingletonComponent::class)
object AppModule {
    @Provides
    @Singleton
    fun database(
        @ApplicationContext context: Context,
    ): RuledDatabase = Room.databaseBuilder(context, RuledDatabase::class.java, "ruled.db").addMigrations(MIGRATION_1_2).build()

    @Provides
    fun dao(db: RuledDatabase): RuledDao = db.dao()

    @Provides
    @Singleton
    fun settings(
        @ApplicationContext context: Context,
    ): DataStore<Preferences> = context.settingsStore

    @Provides
    @Singleton
    fun profile(): AppProfile = RuledPlan.profile

    @Provides
    @Singleton
    fun speech(
        @ApplicationContext context: Context,
        client: OkHttpClient,
        dataStore: DataStore<Preferences>,
        log: DebugLogStore,
    ): RuledSpeech =
        RuledSpeech(
            PhoneSpeech(context, client) { model, audio ->
                log.record(
                    DebugLogEntry(
                        timestampMs = System.currentTimeMillis(),
                        type = DebugLogEntryType.AI_CALL,
                        op = "transcribe-start",
                        startMarker = true,
                        endpoint = "on-device",
                        model = model.name,
                        requestSummary = "${audio.length() / 1024} KB audio · " + (LocalInferenceMemoryGuard.snapshot(context)?.summary() ?: "mem=unknown"),
                        success = true,
                    ),
                )
            },
            dataStore,
        )

    /** Lets the shared AI router transcribe on the phone (see AppKitBindings.onDeviceSpeech). */
    @Provides
    @Singleton
    fun onDeviceSpeech(speech: RuledSpeech): OnDeviceSpeech = speech

    @Provides
    @Singleton
    fun transcriber(ai: AiRouter): Transcriber = Transcriber { audio, hint -> ai.transcriber(RuledJobs.TRANSCRIBE).transcribe(audio, hint?.takeIf { it.isNotBlank() }?.let { "A class lecture: $it." }) }

    @Provides
    @Singleton
    fun repository(
        dao: RuledDao,
        ai: AiRouter,
        transcriber: Transcriber,
        photos: PhotoFiles,
        @ApplicationContext context: Context,
    ): RuledRepository = RuledRepository(dao, { op -> ai.model(op) }, transcriber, photos, LectureStorage(File(context.filesDir, "lectures")))
}
