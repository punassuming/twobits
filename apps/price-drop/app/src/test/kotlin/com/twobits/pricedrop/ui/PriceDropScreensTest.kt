package com.twobits.pricedrop.ui

import android.content.Intent
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.twobits.pricedrop.MainActivity
import com.twobits.pricedrop.data.local.DropDao
import com.twobits.pricedrop.data.local.WatchedProductDao
import com.twobits.pricedrop.data.model.Drop
import com.twobits.pricedrop.data.model.WatchedProduct
import com.twobits.pricedrop.testing.bindRoomInvalidationService
import com.twobits.pricedrop.testing.saveScreenshot
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import javax.inject.Inject

/**
 * Launches the real app (real Hilt graph, Room, DataStore and navigation) on the JVM under
 * Robolectric. Billing is faked by FakeBillingModule; nothing reaches the network.
 * Each test saves a screenshot to build/outputs/screenshots/.
 */
@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
@Config(application = HiltTestApplication::class, sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class PriceDropScreensTest {
    @get:Rule(order = 0)
    val hiltRule = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val composeRule = createEmptyComposeRule()

    @Inject lateinit var watchedProductDao: WatchedProductDao

    @Inject lateinit var dropDao: DropDao

    private var scenario: ActivityScenario<MainActivity>? = null

    @Before
    fun setUp() {
        bindRoomInvalidationService()
        hiltRule.inject()
    }

    @After
    fun tearDown() {
        scenario?.close()
    }

    @Test
    fun freshInstallShowsOnboardingAndSkipLandsOnWatch() {
        launch(route = null, suppressDialogs = true)
        waitForText("Never overpay")
        screenshot("pricedrop-onboarding")

        composeRule.onNodeWithText("Skip").performClick()
        waitForText("Watch your first product")
        screenshot("pricedrop-watch-empty")
    }

    @Test
    fun bottomBarNavigatesBetweenTabs() {
        launch(route = "watch")
        waitForText("Watch your first product")
        screenshot("pricedrop-watch-bottom-bar")

        tapTab("Drops")
        waitForText("No active drops")
        screenshot("pricedrop-drops-empty")

        // Back from a tab returns to Watch, the home tab.
        pressBack()
        waitForText("Watch your first product")

        tapTab("Ask")
        waitForText("Ask about any product")

        tapTab("Settings")
        waitForText("AI configuration")
        screenshot("pricedrop-settings")
    }

    @Test
    fun addButtonOffersSearchAndScanOnly() {
        launch(route = "watch")
        waitForText("Watch your first product")

        composeRule.onNodeWithText("Add", useUnmergedTree = true).performClick()
        waitForText("Add a product")
        composeRule.onNodeWithText("Scan barcode").assertExists()
        composeRule.onNodeWithText("Ask AI").assertDoesNotExist()
    }

    @Test
    fun seededProductShowsOnWatchAndDetail() {
        seedProduct()
        launch(route = "watch")
        waitForText(PRODUCT_TITLE)
        screenshot("pricedrop-watch-seeded")

        composeRule.onNodeWithText(PRODUCT_TITLE).performClick()
        waitForText("above your target")
        waitForText("Tracking rules")
        // The bottom bar is only on the four tab screens, not on a pushed detail screen.
        composeRule.onNodeWithText("Drops").assertDoesNotExist()
        screenshot("pricedrop-product-detail")
    }

    @Test
    fun searchScreenRenders() = renders("search", "Find a product to watch", "pricedrop-search")

    @Test
    fun askScreenRenders() = renders("ask", "Ask about any product", "pricedrop-ask")

    @Test
    fun aiConfigScreenRenders() = renders("ai_config", "Credentials", "pricedrop-ai-config")

    @Test
    fun proScreenRenders() = renders("pro", null, "pricedrop-pro")

    @Test
    fun whatsNewScreenRenders() = renders("whats_new", null, "pricedrop-whats-new")

    private fun renders(
        route: String,
        expectedText: String?,
        screenshot: String,
    ) {
        launch(route = route)
        if (expectedText != null) waitForText(expectedText) else composeRule.waitForIdle()
        screenshot(screenshot)
    }

    private fun launch(
        route: String?,
        suppressDialogs: Boolean = true,
    ) {
        val intent =
            Intent(ApplicationProvider.getApplicationContext(), MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_UI_TEST_SUPPRESS_DIALOGS, suppressDialogs)
        if (route != null) intent.putExtra(MainActivity.EXTRA_UI_TEST_ROUTE, route)
        scenario = ActivityScenario.launch(intent)
    }

    private fun screenshot(name: String) {
        composeRule.waitForIdle()
        scenario?.saveScreenshot(name)
    }

    /** Taps a bottom-bar tab by its label; bar items carry the Tab role, unlike same-named text. */
    private fun tapTab(label: String) {
        composeRule
            .onNode(hasText(label) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab))
            .performClick()
    }

    private fun pressBack() {
        scenario?.onActivity { it.onBackPressedDispatcher.onBackPressed() }
    }

    private fun waitForText(text: String) {
        composeRule.waitUntil(WAIT_MS) {
            composeRule.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun seedProduct() =
        runBlocking {
            watchedProductDao.insert(
                WatchedProduct(
                    id = PRODUCT_ID,
                    title = PRODUCT_TITLE,
                    brand = "Example Audio",
                    category = "Electronics",
                    currentPrice = 249.99,
                    targetPrice = 220.0,
                    imageUrl = "",
                    productUrl = "https://example.invalid/headphones",
                    retailers = "Example Store",
                    shipping = 0.0,
                    seller = "Example Store",
                    source = "fixture",
                    confidence = 98,
                    addedAt = FIXED_TIME,
                    lastCheckedAt = 0L,
                    trackedHigh = 299.99,
                    trackedLow = 239.99,
                    trackedAvg = 269.99,
                ),
            )
            dropDao.insert(
                Drop(
                    id = 1,
                    productId = PRODUCT_ID,
                    type = "price_drop",
                    oldPrice = 279.99,
                    newPrice = 249.99,
                    retailer = "Example Store",
                    detectedAt = FIXED_TIME,
                ),
            )
        }

    private companion object {
        const val WAIT_MS = 10_000L
        const val PRODUCT_ID = 42L
        const val PRODUCT_TITLE = "Noise-cancelling headphones"
        const val FIXED_TIME = 1_767_225_600_000L
    }
}
