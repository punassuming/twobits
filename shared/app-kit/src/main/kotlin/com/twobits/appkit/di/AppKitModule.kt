package com.twobits.appkit.di

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import com.twobits.appkit.AppKitSettings
import com.twobits.appkit.AppProfile
import com.twobits.appkit.ai.AiJobSettings
import com.twobits.appkit.ai.AiRouter
import com.twobits.appkit.ai.LocalLlmManager
import com.twobits.appkit.ai.OnDeviceSpeech
import com.twobits.appkit.ai.ProGateway
import com.twobits.appkit.chat.ItemChatStore
import com.twobits.billing.BillingConfig
import com.twobits.billing.BillingManager
import com.twobits.billing.SubscriptionRepository
import com.twobits.billing.SubscriptionTier
import com.twobits.debuglog.DebugLogStore
import com.twobits.items.AiSettingsStore
import com.twobits.localai.LlmDownloadSource
import com.twobits.network.llm.CloudTextClient
import dagger.Binds
import dagger.BindsOptionalOf
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import okhttp3.OkHttpClient
import java.util.Optional
import javax.inject.Singleton

/**
 * The kit's singletons. The app provides [AppProfile], DataStore<Preferences> and
 * [AiSettingsStore]; OkHttpClient and CloudTextClient come from the shared network module.
 */
@Module
@InstallIn(SingletonComponent::class)
object AppKitModule {
    @Provides
    @Singleton
    fun jobSettings(dataStore: DataStore<Preferences>): AiJobSettings = AiJobSettings(dataStore)

    @Provides
    @Singleton
    fun itemChatStore(
        @ApplicationContext context: Context,
    ): ItemChatStore = ItemChatStore(context)

    @Provides
    @Singleton
    fun kitSettings(dataStore: DataStore<Preferences>): AppKitSettings = AppKitSettings(dataStore)

    @Provides
    @Singleton
    fun proGateway(
        client: OkHttpClient,
        profile: AppProfile,
        billingManager: BillingManager,
    ): ProGateway = ProGateway(client, profile.appId, { billingManager.getAppUserId() })

    @Provides
    @Singleton
    fun router(
        profile: AppProfile,
        jobSettings: AiJobSettings,
        keys: AiSettingsStore,
        cloud: CloudTextClient,
        client: OkHttpClient,
        pro: ProGateway,
        local: LocalLlmManager,
        billingManager: BillingManager,
        subscriptions: SubscriptionRepository,
        log: DebugLogStore,
        speech: Optional<OnDeviceSpeech>,
    ): AiRouter =
        AiRouter(
            profile = profile,
            jobSettings = jobSettings,
            keys = keys,
            cloud = cloud,
            http = client,
            pro = pro,
            local = local,
            hasPro = {
                // A cold-started Pro user reads as Free until the store answers once. A slow store
                // doesn't hold up the job: after a few seconds it goes with what's known.
                kotlinx.coroutines.withTimeoutOrNull(PRO_CHECK_MS) { subscriptions.ensureFresh() }
                billingManager.subscriptionTier.value == SubscriptionTier.Pro
            },
            log = log,
            speech = speech.orElse(null),
        )
}

private const val PRO_CHECK_MS = 3_000L

/**
 * The store-backed billing graph, kept apart from [AppKitModule] so an app's JVM screen tests
 * can swap it for a fake with `@TestInstallIn(replaces = [AppKitBillingModule::class])`.
 */
@Module
@InstallIn(SingletonComponent::class)
object AppKitBillingModule {
    @Provides
    @Singleton
    fun billingConfig(profile: AppProfile): BillingConfig = BillingConfig(profile.revenueCatPublicKey, profile.plan.proEntitlementId)

    @Provides
    @Singleton
    fun billingManager(
        @ApplicationContext context: Context,
        config: BillingConfig,
    ): BillingManager = BillingManager(context, config)

    @Provides
    @Singleton
    fun subscriptions(billingManager: BillingManager): SubscriptionRepository = SubscriptionRepository(billingManager)
}

@Module
@InstallIn(SingletonComponent::class)
abstract class AppKitBindings {
    @Binds
    abstract fun downloadSource(impl: LocalLlmManager): LlmDownloadSource

    /** Bound only by an app that ships a speech model (Ruled); the rest transcribe in the cloud. */
    @BindsOptionalOf
    abstract fun onDeviceSpeech(): OnDeviceSpeech
}
