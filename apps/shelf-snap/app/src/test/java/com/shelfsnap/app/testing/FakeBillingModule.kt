package com.shelfsnap.app.testing

import com.shelfsnap.app.di.BillingProviderModule
import com.twobits.billing.BillingConfig
import com.twobits.billing.BillingManager
import com.twobits.billing.SubscriptionRepository
import com.twobits.billing.SubscriptionTier
import dagger.Module
import dagger.Provides
import dagger.hilt.components.SingletonComponent
import dagger.hilt.testing.TestInstallIn
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import javax.inject.Singleton

/**
 * Replaces the RevenueCat-backed billing graph in JVM tests: no SDK is configured and
 * nothing reaches RevenueCat. The user is on the Free tier.
 */
@Module
@TestInstallIn(components = [SingletonComponent::class], replaces = [BillingProviderModule::class])
object FakeBillingModule {
    @Provides
    @Singleton
    fun provideBillingConfig(): BillingConfig = BillingConfig(revenueCatPublicKey = "test", proEntitlementId = "shelfsnap_pro")

    @Provides
    @Singleton
    fun provideBillingManager(): BillingManager =
        mockk(relaxed = true) {
            every { subscriptionTier } returns MutableStateFlow(SubscriptionTier.Free)
            every { getAppUserId() } returns "e2e-free"
            coEvery { refreshStatus() } returns false
        }

    @Provides
    @Singleton
    fun provideSubscriptionRepository(billingManager: BillingManager): SubscriptionRepository = SubscriptionRepository(billingManager)
}
