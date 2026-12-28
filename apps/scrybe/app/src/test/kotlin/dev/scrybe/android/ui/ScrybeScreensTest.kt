package dev.scrybe.android.ui

import android.content.Intent
import android.os.Looper
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import dev.scrybe.android.MainActivity
import dev.scrybe.android.testing.saveScreenshot
import dev.scrybe.core.database.RecordingSessionDao
import dev.scrybe.core.database.RecordingSessionEntity
import dev.scrybe.core.database.SessionTaskDao
import dev.scrybe.core.database.SessionTaskEntity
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
class ScrybeScreensTest {
    @get:Rule(order = 0)
    val hiltRule = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val composeRule = createEmptyComposeRule()

    @Inject lateinit var recordingSessionDao: RecordingSessionDao

    @Inject lateinit var sessionTaskDao: SessionTaskDao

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
    fun freshInstallShowsOnboarding() = renders(null, "Your voice, into memory", "scrybe-onboarding")

    @Test
    fun captureScreenRenders() = renders("capture", "Start with a confident first recording", "scrybe-capture-empty")

    @Test
    fun seededSessionShowsInHistoryAndDetail() {
        seedSession()
        renders("capture", SESSION_TITLE, "scrybe-history-seeded")
        scenario?.close()
        renders("session_detail/$SESSION_ID", SESSION_TITLE, "scrybe-session-detail")
    }

    @Test
    fun bottomBarReachesTasksPeopleProfilesAndSettings() {
        renders("capture", "Start with a confident first recording", "scrybe-capture-bottom-bar")

        tapTab("Tasks")
        waitForText("All clear")

        tapTab("People")
        waitForText("No people yet")

        tapTab("Profiles")
        waitForText("No profiles configured")

        tapTab("Settings")
        waitForText("AI configuration")

        tapTab("Capture")
        waitForText("Start with a confident first recording")
    }

    @Test
    fun openTaskBannerOpensTasks() {
        seedSession()
        runBlocking {
            sessionTaskDao.insertTasks(
                listOf(SessionTaskEntity(id = "ui-fixture-task", sessionId = SESSION_ID, text = TASK_TEXT, createdAt = FIXED_TIME)),
            )
        }
        renders("capture", "1 open task across your sessions", "scrybe-task-banner")

        composeRule.onNode(hasText("1 open task across your sessions")).performClick()
        waitForText(TASK_TEXT)
    }

    @Test
    fun searchShowsHowToTurnOnSearchByMeaning() {
        seedSession()
        renders("capture", SESSION_TITLE, "scrybe-search-meaning-off")

        composeRule.onNode(hasContentDescription("Search sessions")).performClick()
        composeRule.onNode(hasSetTextAction()).performTextInput("roadmap")
        waitForText("Only word matches")

        composeRule.onNode(hasText("Set up")).performClick()
        waitForText("not only the words you type")
    }

    @Test
    fun profilesScreenRenders() = renders("profiles", "No profiles configured", "scrybe-profiles")

    @Test
    fun tasksScreenRenders() = renders("tasks", "All clear", "scrybe-tasks")

    @Test
    fun fileManagerScreenRenders() = renders("file_manager", "No recording files found", "scrybe-file-manager")

    @Test
    fun settingsScreenRenders() = renders("settings", "AI configuration", "scrybe-settings")

    @Test
    fun aiConfigScreenRenders() = renders("ai_config", "API calls per session", "scrybe-ai-config")

    @Test
    fun proScreenRenders() = renders("pro", "Managed spend cap", "scrybe-pro")

    @Test
    fun recordingTypesScreenRenders() = renders("recording_types", "No custom types yet", "scrybe-recording-types")

    @Test
    fun peopleScreenRenders() = renders("people", "No people yet", "scrybe-people")

    @Test
    fun whatsNewScreenRenders() = renders("whats_new", "Version history", "scrybe-whats-new")

    private fun renders(
        route: String?,
        expectedText: String,
        screenshot: String,
    ) {
        launch(route)
        waitForText(expectedText)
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

    private fun waitForText(text: String) {
        try {
            composeRule.waitUntil(WAIT_MS) {
                // Some screens debounce or delay on the main dispatcher; Robolectric's paused
                // looper only moves its clock when asked, so step it while waiting.
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
                composeRule.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
            }
        } catch (e: ComposeTimeoutException) {
            scenario?.saveScreenshot("failed-wait-${text.take(24).replace(Regex("[^A-Za-z0-9]+"), "-")}")
            throw e
        }
    }

    private fun seedSession() =
        runBlocking {
            recordingSessionDao.insertSession(
                RecordingSessionEntity(
                    id = SESSION_ID,
                    title = SESSION_TITLE,
                    tags = "research,roadmap",
                    audioFilePath = "/data/local/tmp/twobits-fixture.m4a",
                    durationMs = 754_000,
                    fileSizeBytes = 4_200_000,
                    audioFormat = "AAC",
                    sampleRateHz = 44_100,
                    encodingBitRate = 128_000,
                    channelCount = 1,
                    waveformSamples = "0.1,0.4,0.7,0.3,0.8,0.2",
                    status = "TRANSCRIBED",
                    isArchived = false,
                    estimatedTranscriptionCostUsd = 0.08,
                    locationLabel = "Design studio",
                    createdAt = FIXED_TIME,
                    updatedAt = FIXED_TIME,
                ),
            )
        }

    private companion object {
        const val WAIT_MS = 10_000L
        const val SESSION_ID = "ui-fixture-session"
        const val SESSION_TITLE = "Product planning interview"
        const val TASK_TEXT = "Send the roadmap draft to the design team"
        const val FIXED_TIME = 1_735_689_600_000L
    }
}
