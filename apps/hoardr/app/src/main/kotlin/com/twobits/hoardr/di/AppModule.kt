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
import com.twobits.appkit.value.ValueResearch
import com.twobits.debuglog.DebugLogStore
import com.twobits.hoardr.BuildConfig
import com.twobits.hoardr.data.HoardrDao
import com.twobits.hoardr.data.HoardrDatabase
import com.twobits.hoardr.data.MIGRATION_1_2
import com.twobits.hoardr.pro.HoardrJobs
import com.twobits.hoardr.pro.HoardrPlan
import com.twobits.webresearch.HiddenPageLoader
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import okhttp3.OkHttpClient
import javax.inject.Singleton

private val Context.settingsStore: DataStore<Preferences> by preferencesDataStore(name = "hoardr_settings")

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
    fun profile(): AppProfile = HoardrPlan.profile

    @Provides
    @Singleton
    fun marketListings(
        @ApplicationContext context: Context,
    ): MarketListings =
        // Its own browser profile, so a sign-in in a visible browser never carries over to these reads.
        MarketListings(HiddenPageLoader(context, profileName = "hoardr-research"))

    @Provides
    @Singleton
    fun valueLookup(
        listings: MarketListings,
        ai: AiRouter,
    ): ValueLookup = ValueLookup(listings, ai.model(HoardrJobs.VALUE))

    @Provides
    @Singleton
    fun valueResearch(
        listings: MarketListings,
        oneStep: ValueLookup,
        ai: AiRouter,
        log: DebugLogStore,
    ): ValueResearch = ValueResearch(listings, oneStep, { ai.agent(HoardrJobs.VALUE) }, log = log)

    @Provides
    @Singleton
    fun barcodeLookup(client: OkHttpClient): BarcodeLookup = BarcodeLookup(client, "Hoardr/${BuildConfig.VERSION_NAME} ( https://punassuming.github.io/twobits )")
}
