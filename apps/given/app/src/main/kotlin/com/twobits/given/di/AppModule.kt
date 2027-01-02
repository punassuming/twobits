package com.twobits.given.di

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
import com.twobits.given.BuildConfig
import com.twobits.given.data.GivenDao
import com.twobits.given.data.GivenDatabase
import com.twobits.given.data.MIGRATION_1_2
import com.twobits.given.data.MIGRATION_2_3
import com.twobits.given.pro.GivenJobs
import com.twobits.given.pro.GivenPlan
import com.twobits.webresearch.HiddenPageLoader
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import okhttp3.OkHttpClient
import javax.inject.Singleton

private val Context.settingsStore: DataStore<Preferences> by preferencesDataStore(name = "given_settings")

@Module
@InstallIn(SingletonComponent::class)
object AppModule {
    @Provides
    @Singleton
    fun database(
        @ApplicationContext context: Context,
    ): GivenDatabase = Room.databaseBuilder(context, GivenDatabase::class.java, "given.db").addMigrations(MIGRATION_1_2, MIGRATION_2_3).build()

    @Provides
    fun dao(db: GivenDatabase): GivenDao = db.dao()

    @Provides
    @Singleton
    fun settings(
        @ApplicationContext context: Context,
    ): DataStore<Preferences> = context.settingsStore

    @Provides
    @Singleton
    fun profile(): AppProfile = GivenPlan.profile

    @Provides
    @Singleton
    fun marketListings(
        @ApplicationContext context: Context,
    ): MarketListings =
        // Its own browser profile, so a sign-in in a visible browser never carries over to these reads.
        MarketListings(HiddenPageLoader(context, profileName = "given-research"))

    @Provides
    @Singleton
    fun valueResearch(
        listings: MarketListings,
        ai: AiRouter,
        log: DebugLogStore,
    ): ValueResearch = ValueResearch(listings, ValueLookup(listings, ai.model(GivenJobs.SELL_VALUE)), { ai.agent(GivenJobs.SELL_VALUE) }, log = log)

    @Provides
    @Singleton
    fun barcodeLookup(client: OkHttpClient): BarcodeLookup = BarcodeLookup(client, "Given/${BuildConfig.VERSION_NAME} ( https://punassuming.github.io/twobits )")
}
