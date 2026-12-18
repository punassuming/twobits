package com.twobits.network.di

import com.twobits.network.BuildConfig
import com.twobits.network.OkHttpClientFactory
import com.twobits.network.llm.CloudEmbeddingClient
import com.twobits.network.llm.CloudTextClient
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object NetworkModule {
    @Provides
    @Singleton
    fun providesOkHttpClient(): OkHttpClient = OkHttpClientFactory.create(debug = BuildConfig.DEBUG)

    @Provides
    @Singleton
    fun providesCloudTextClient(okHttpClient: OkHttpClient): CloudTextClient = CloudTextClient(okHttpClient)

    @Provides
    @Singleton
    fun providesCloudEmbeddingClient(okHttpClient: OkHttpClient): CloudEmbeddingClient = CloudEmbeddingClient(okHttpClient)

    @Provides
    @Singleton
    fun providesNetworkJson(): Json =
        Json {
            ignoreUnknownKeys = true
            isLenient = true
        }
}
