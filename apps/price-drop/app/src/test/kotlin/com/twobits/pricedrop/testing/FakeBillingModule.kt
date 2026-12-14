package com.twobits.pricedrop.testing

import com.twobits.billing.BillingConfig
import com.twobits.billing.BillingManager
import com.twobits.billing.SubscriptionRepository
import com.twobits.billing.SubscriptionTier
import com.twobits.pricedrop.di.BillingModule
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
 * nothing reaches RevenueCat. The user is on the Free tier with app-user id
 * [FAKE_APP_USER_ID], which the local fake Worker treats as a Pro subscriber.
 */
@Module
@TestInstallIn(components = [SingletonComponent::class], replaces = [BillingModule::class])
object FakeBillingModule {
    const val FAKE_APP_USER_ID = "e2e-pro"

    @Provides
    @Singleton
    fun provideBillingConfig(): BillingConfig = BillingConfig(revenueCatPublicKey = "test", proEntitlementId = "pricedrop_pro")

    @Provides
    @Singleton
    fun provideBillingManager(): BillingManager = fakeBillingManager()

    @Provides
    @Singleton
    fun provideSubscriptionRepository(billingManager: BillingManager): SubscriptionRepository = SubscriptionRepository(billingManager)

    fun fakeBillingManager(appUserId: String = FAKE_APP_USER_ID): BillingManager =
        mockk(relaxed = true) {
            every { subscriptionTier } returns MutableStateFlow(SubscriptionTier.Free)
            every { getAppUserId() } returns appUserId
            coEvery { refreshStatus() } returns false
        }
}
