package com.twobits.hoardr.testing

import android.app.Activity
import android.graphics.Bitmap
import androidx.core.view.drawToBitmap
import androidx.test.core.app.ActivityScenario
import com.twobits.appkit.di.AppKitBillingModule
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
import java.io.File
import javax.inject.Singleton

/** Writes a PNG of the activity's window to build/outputs/screenshots/<name>.png, as a review artifact. */
fun <A : Activity> ActivityScenario<A>.saveScreenshot(name: String) {
    val dir = File(System.getProperty("twobits.screenshotDir") ?: "build/outputs/screenshots")
    dir.mkdirs()
    onActivity { activity ->
        val bitmap =
            activity.window.decorView.rootView
                .drawToBitmap()
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}

/** No RevenueCat in JVM tests: the person is on the Free tier and nothing reaches the store. */
@Module
@TestInstallIn(components = [SingletonComponent::class], replaces = [AppKitBillingModule::class])
object FakeBillingModule {
    @Provides
    @Singleton
    fun billingConfig(): BillingConfig = BillingConfig(revenueCatPublicKey = "test", proEntitlementId = "test_pro")

    @Provides
    @Singleton
    fun billingManager(): BillingManager =
        mockk(relaxed = true) {
            every { subscriptionTier } returns MutableStateFlow(SubscriptionTier.Free)
            every { getAppUserId() } returns "test-user"
            coEvery { refreshStatus() } returns false
        }

    @Provides
    @Singleton
    fun subscriptions(billingManager: BillingManager): SubscriptionRepository = SubscriptionRepository(billingManager)
}
