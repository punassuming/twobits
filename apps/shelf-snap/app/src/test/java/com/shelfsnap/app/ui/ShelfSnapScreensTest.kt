package com.shelfsnap.app.ui

import android.content.Intent
import android.os.Looper
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.shelfsnap.app.MainActivity
import com.shelfsnap.app.data.local.ItemDao
import com.shelfsnap.app.data.local.ItemEntity
import com.shelfsnap.app.data.model.Condition
import com.shelfsnap.app.data.model.DeepResearchInfo
import com.shelfsnap.app.data.model.MarketComp
import com.shelfsnap.app.data.model.MarketResearch
import com.shelfsnap.app.data.model.RejectedListing
import com.shelfsnap.app.testing.saveScreenshot
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration
import javax.inject.Inject

/**
 * Launches the real app (real Hilt graph, Room, DataStore and navigation) on the JVM under
 * Robolectric. Billing is faked by FakeBillingModule; nothing reaches the network.
 * Each test saves a screenshot to build/outputs/screenshots/.
 */
@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
// Robolectric runs API 36 only on JDK 21+, and CI uses JDK 17, so the screens render at API 35.
@Config(application = HiltTestApplication::class, sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class ShelfSnapScreensTest {
    @get:Rule(order = 0)
    val hiltRule = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val composeRule = createEmptyComposeRule()

    @Inject lateinit var itemDao: ItemDao

    private var scenario: ActivityScenario<MainActivity>? = null

    @Before
    fun setUp() {
        hiltRule.inject()
    }

    @After
    fun tearDown() {
        scenario?.close()
    }

    @Test
    fun freshInstallShowsOnboardingAndSkipLandsOnInventory() {
        launch(route = null)
        waitForText("Snap anything")
        screenshot("shelfsnap-onboarding")

        composeRule.onNodeWithText("Skip").performClick()
        waitForText("Welcome to Shelf Snap")
        screenshot("shelfsnap-inventory-empty")
    }

    @Test
    fun bottomBarNavigatesToSummaryAndSettings() {
        launch(route = "inventory")
        waitForText("Snap your first item")
        screenshot("shelfsnap-inventory-bottom-bar")

        tapTab("Summary")
        waitForText("Total Estimated Value")
        screenshot("shelfsnap-summary")

        // Back from a tab returns to Inventory, the home tab.
        pressBack()
        waitForText("Snap your first item")

        tapTab("Settings")
        waitForText("AI configuration")
        screenshot("shelfsnap-settings")
    }

    @Test
    fun seededItemShowsOnInventoryAndDetail() {
        seedItem()
        launch(route = "inventory")
        waitForText(ITEM_TITLE)
        screenshot("shelfsnap-inventory-seeded")

        composeRule.onNodeWithText(ITEM_TITLE).performClick()
        waitForText("Walnut bookshelf speakers")
        screenshot("shelfsnap-item-detail")
    }

    @Test
    fun conditionChipsAndFooterButtonsWorkOnItemDetail() {
        // Dec 27 phone report: the condition chips and the Save draft / Confirm bar did nothing.
        seedItem()
        launch(route = "item_detail/$ITEM_ID")
        waitForText("Excellent")

        composeRule.onNode(conditionChip("Good")).assertIsSelected()
        composeRule.onNode(conditionChip("Excellent")).performScrollTo().performClick()
        composeRule.onNode(conditionChip("Excellent")).assertIsSelected()
        composeRule.onNode(conditionChip("Good")).assertIsNotSelected()
        screenshot("shelfsnap-item-detail-condition-tapped")

        composeRule.onNodeWithText("Save draft").performClick()
        waitForItem { it.condition == Condition.EXCELLENT && it.isDraft }
        waitForText("Saved as a draft")

        composeRule.onNodeWithText("Confirm").performClick()
        waitForItem { it.condition == Condition.EXCELLENT && !it.isDraft }
        waitForText("Item confirmed and saved")
    }

    @Test
    fun marketResearchRendersSeededComps() {
        seedItem()
        launch(route = "market_research/$ITEM_ID")
        waitForText("Price analysis")
        waitForText("Kanto YU4 powered speakers")
        screenshot("shelfsnap-market-research")
    }

    @Test
    fun deepResearchSectionRendersOnMarketTab() {
        seedItem(
            deepResearch =
                DeepResearchInfo(
                    steps = listOf("Ran the standard 6 searches and kept 12 results", "Checked 12 results: 4 match, 8 reject"),
                    rejected = listOf(RejectedListing("Kanto YU4 lot of 2", "https://www.ebay.com/itm/lot", "ebay", "pair plus stands")),
                    summary = "Four sold pairs agree near \$185.",
                    costUsd = 0.031,
                    toolCalls = 3,
                ),
        )
        launch(route = "market_research/$ITEM_ID")
        waitForText("Median sold price")
        waitForText("How I priced this")
        waitForText("1 listing set aside")
        screenshot("shelfsnap-market-deep-research")
    }

    @Test
    fun itemDetailOpensTheItemChat() {
        seedItem()
        launch(route = "item_detail/$ITEM_ID")
        waitForText("Tell me more about this item")
        composeRule.onNodeWithText("Tell me more about this item").performScrollTo().performClick()
        waitForText("Say what you know")
        // No OpenAI key and no Pro in a test install, so the chat says how to turn it on.
        waitForText("Add an OpenAI key")
        screenshot("shelfsnap-item-chat")
    }

    @Test
    fun listingSummaryRenders() {
        seedItem()
        renders("listing_summary/$ITEM_ID", "No listings yet", "shelfsnap-listing-summary")
    }

    @Test
    fun aiConfigScreenRenders() = renders("ai_config", "Credentials", "shelfsnap-ai-config")

    @Test
    fun servicesScreenRenders() = renders("services", null, "shelfsnap-services")

    @Test
    fun proScreenRenders() = renders("pro", null, "shelfsnap-pro")

    @Test
    fun whatsNewScreenRenders() = renders("whats_new", null, "shelfsnap-whats-new")

    private fun renders(
        route: String,
        expectedText: String?,
        screenshot: String,
    ) {
        launch(route = route)
        if (expectedText != null) waitForText(expectedText) else composeRule.waitForIdle()
        screenshot(screenshot)
    }

    private fun launch(route: String?) {
        val intent =
            Intent(ApplicationProvider.getApplicationContext(), MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_UI_TEST_SUPPRESS_DIALOGS, true)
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
        try {
            composeRule.waitUntil(WAIT_MS) {
                // Inventory debounces its query by 200 ms on the main dispatcher; Robolectric's
                // paused looper only moves its clock when asked, so step it while waiting.
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
                composeRule.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
            }
        } catch (e: ComposeTimeoutException) {
            scenario?.saveScreenshot("failed-wait-${text.take(24).replace(Regex("[^A-Za-z0-9]+"), "-")}")
            throw e
        }
    }

    /** A condition chip: selectable, unlike the same word elsewhere on the page. */
    private fun conditionChip(label: String) = hasText(label) and SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected)

    private fun waitForItem(condition: (ItemEntity) -> Boolean) {
        composeRule.waitUntil(WAIT_MS) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
            runBlocking { itemDao.getById(ITEM_ID) }?.let(condition) == true
        }
    }

    private fun seedItem(deepResearch: DeepResearchInfo? = null) =
        runBlocking {
            itemDao.insert(
                ItemEntity(
                    id = ITEM_ID,
                    category = "Audio",
                    description = "Walnut bookshelf speakers with light cosmetic wear.",
                    condition = Condition.GOOD,
                    estimatedValue = 189.0,
                    confidencePercent = 92,
                    isDraft = false,
                    brand = "Kanto",
                    model = "YU4",
                    color = "Walnut",
                    originalPrice = 399.0,
                    tags = listOf("audio", "speakers", "walnut"),
                    createdAt = FIXED_TIME,
                    updatedAt = FIXED_TIME,
                    title = ITEM_TITLE,
                    marketResearch =
                        MarketResearch(
                            comps =
                                listOf(
                                    MarketComp(
                                        platformKey = "ebay",
                                        title = "Kanto YU4 powered speakers - walnut",
                                        price = 184.0,
                                        sold = true,
                                        date = "Completed sale",
                                        sourceUrl = "https://www.ebay.com/itm/fixture-184",
                                    ),
                                ),
                            suggestedPrices = mapOf("ebay" to 205.0),
                            averageSoldPrice = 184.0,
                            lowPrice = 184.0,
                            highPrice = 212.0,
                            confidencePercent = 58,
                            retrievedAt = FIXED_TIME,
                            searchProviderKey = "serper",
                            searchResultCount = 12,
                            deepResearch = deepResearch,
                        ),
                ),
            )
        }

    private companion object {
        const val WAIT_MS = 10_000L
        const val ITEM_ID = 7L
        const val ITEM_TITLE = "Kanto YU4 speakers"
        const val FIXED_TIME = 1_767_225_600_000L
    }
}
