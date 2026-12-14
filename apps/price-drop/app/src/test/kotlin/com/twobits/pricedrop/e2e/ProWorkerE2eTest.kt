package com.twobits.pricedrop.e2e

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.gson.Gson
import com.twobits.billing.SubscriptionRepository
import com.twobits.core.pro.ExecutionMode
import com.twobits.debuglog.DebugLogStore
import com.twobits.pricedrop.data.provider.AiFeature
import com.twobits.pricedrop.data.provider.PriceDropProvider
import com.twobits.pricedrop.data.provider.ProviderSettingsStore
import com.twobits.pricedrop.data.remote.PriceDropApiClient
import com.twobits.pricedrop.testing.FakeBillingModule
import com.twobits.pricedrop.testing.localWorkerUrl
import com.twobits.pricedrop.testing.workerRedirectClient
import com.twobits.pricedrop.ui.ask.ChatMessage
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.IOException
import javax.inject.Inject

/**
 * Pro-mode calls from the real [PriceDropApiClient] to a locally running Worker whose
 * RevenueCat, OpenAI and shopping providers are faked. Skipped unless TWOBITS_WORKER_URL
 * is set; scripts/run-worker-e2e.sh starts the Worker and sets it.
 */
@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
@Config(application = HiltTestApplication::class, sdk = [35])
class ProWorkerE2eTest {
    @get:Rule
    val hiltRule = HiltAndroidRule(this)

    @Inject lateinit var gson: Gson

    @Inject lateinit var providerSettings: ProviderSettingsStore

    @Inject lateinit var debugLogStore: DebugLogStore

    @Before
    fun setUp() {
        assumeTrue("Set TWOBITS_WORKER_URL to run Worker end-to-end tests", localWorkerUrl != null)
        hiltRule.inject()
        runBlocking {
            providerSettings.setMode(PriceDropProvider.RAINFOREST, ExecutionMode.PRO)
            providerSettings.setFeatureSource(AiFeature.ASK, ExecutionMode.PRO)
        }
    }

    private fun client(appUserId: String = FakeBillingModule.FAKE_APP_USER_ID) =
        PriceDropApiClient(
            client = workerRedirectClient(requireNotNull(localWorkerUrl)),
            gson = gson,
            subscriptionRepository = SubscriptionRepository(FakeBillingModule.fakeBillingManager(appUserId)),
            providerSettings = providerSettings,
            debugLogStore = debugLogStore,
        )

    @Test
    fun priceLookupGoesThroughTheWorker() =
        runBlocking {
            val price = client().price(asin = "B0E2E00001")
            assertTrue(price.found)
            assertEquals("B0E2E00001", price.asin)
            assertEquals(189.99, price.price!!, 0.001)
        }

    @Test
    fun priceHistoryGoesThroughTheWorker() =
        runBlocking {
            val history = client().history("B0E2E00001")
            assertEquals(3, history.history.size)
            assertEquals(189.99, history.lowestPrice!!, 0.001)
        }

    @Test
    fun barcodeLookupGoesThroughTheWorker() =
        runBlocking {
            val result = client().barcode("012345678905")
            assertTrue(result.found)
            assertEquals("Fake Headphones", result.title)
        }

    @Test
    fun askChatGoesThroughTheWorkerProxy() =
        runBlocking {
            val reply = client().chat("You help with shopping.", listOf(ChatMessage(role = "user", content = "Is this a good price?")))
            assertEquals("Fake reply", reply)
        }

    @Test
    fun userWithoutProGetsAClearError() =
        runBlocking {
            val error = runCatching { client(appUserId = "e2e-free").price(asin = "B0E2E00001") }.exceptionOrNull()
            assertTrue(error is IOException)
            assertEquals("PriceDrop Pro subscription required.", error!!.message)
        }
}
