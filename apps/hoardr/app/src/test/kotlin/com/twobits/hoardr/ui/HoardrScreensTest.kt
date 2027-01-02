package com.twobits.hoardr.ui

import android.content.Intent
import android.os.Looper
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.twobits.hoardr.MainActivity
import com.twobits.hoardr.data.HoardItem
import com.twobits.hoardr.data.HoardrDao
import com.twobits.hoardr.testing.saveScreenshot
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import kotlinx.coroutines.runBlocking
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.time.Duration
import javax.inject.Inject

/**
 * Captures Hoardr's main screens in light and dark into build/outputs/screenshots/, the same set
 * the other TwoBits apps capture, so a difference in look shows up when a change is reviewed.
 * Runs the real app (Hilt, Room, DataStore, navigation) under Robolectric; billing is faked.
 */
@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
@Config(application = HiltTestApplication::class, sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class HoardrScreensTest {
    @get:Rule(order = 0)
    val hiltRule = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val composeRule = createEmptyComposeRule()

    @Inject lateinit var dao: HoardrDao

    @Before
    fun setUp() = hiltRule.inject()

    @Test fun dark() = captureAll("dark", "+night")

    @Test fun light() = captureAll("light", "+notnight")

    private fun captureAll(
        theme: String,
        night: String,
    ) {
        RuntimeEnvironment.setQualifiers(night)
        failures.clear()
        onboarding(theme)
        shot(theme, "home-empty", "Snap items")
        seed()
        shot(theme, "home", "Walnut record cabinet")
        shot(theme, "item", "Walnut record cabinet", tall = true) { tap("Walnut record cabinet") }
        shot(theme, "boxes", null) { tap("Boxes") }
        shot(theme, "types", null) { tap("Types") }
        shot(theme, "settings", "Theme", tall = true) { tap("Settings") }
        shot(theme, "ai-settings", "Where each job runs", tall = true) {
            tap("Settings")
            tap("AI settings")
        }
        // Every shot is tried so the pictures are all there to look at, then any failure fails the test.
        if (failures.isNotEmpty()) fail("Screens that didn't capture:\n" + failures.joinToString("\n"))
    }

    private val failures = mutableListOf<String>()

    /** Opens the app fresh, runs [steps], waits for [expect] and saves the window as [name]. */
    private fun shot(
        theme: String,
        name: String,
        expect: String?,
        tall: Boolean = false,
        steps: () -> Unit = {},
    ) {
        RuntimeEnvironment.setQualifiers(if (tall) "+h1400dp" else "+h891dp")
        val scenario = ActivityScenario.launch<MainActivity>(Intent(ApplicationProvider.getApplicationContext(), MainActivity::class.java))
        val dir = File(System.getProperty("twobits.screenshotDir") ?: "build/outputs/screenshots")
        try {
            skipOnboarding()
            steps()
            if (expect != null) waitFor(expect)
            idle()
            scenario.saveScreenshot("hoardr-$theme-$name")
            File(dir, "hoardr-$theme-$name-FAILED.png").delete()
        } catch (
            @Suppress("TooGenericExceptionCaught") e: Throwable,
        ) {
            failures += "$name/$theme: $e"
            runCatching { scenario.saveScreenshot("hoardr-$theme-$name-FAILED") }
        } finally {
            scenario.close()
        }
    }

    /** Onboarding shows until it is finished once; skip it if it is up. */
    private fun skipOnboarding() {
        if (appears("Skip", 2_000)) tap("Skip")
    }

    /** Captures the first-run pages, then finishes them. */
    private fun onboarding(theme: String) {
        RuntimeEnvironment.setQualifiers("+h891dp")
        val scenario = ActivityScenario.launch<MainActivity>(Intent(ApplicationProvider.getApplicationContext(), MainActivity::class.java))
        try {
            if (appears("Skip", 8_000)) {
                idle()
                scenario.saveScreenshot("hoardr-$theme-onboarding")
                tap("Skip")
                idle()
            }
        } finally {
            scenario.close()
        }
    }

    /** Taps the first node whose text or description is [label]: a tab, a toolbar icon or a row. */
    private fun tap(label: String) {
        // A row's title can sit inside a longer line ("Lecture 1 · Stereochemistry"), so match it as part.
        val target = hasText(label) or hasContentDescription(label) or hasText(label, substring = true)
        composeRule.waitUntil(10_000) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
            composeRule.onAllNodes(target and hasClickAction()).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onAllNodes(target and hasClickAction()).onFirst().performSemanticsAction(SemanticsActions.OnClick)
        idle()
    }

    private fun appears(
        text: String,
        timeoutMs: Long,
    ): Boolean =
        runCatching {
            composeRule.waitUntil(timeoutMs) {
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
                composeRule.onAllNodes(hasText(text), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
            }
        }.isSuccess

    private fun waitFor(text: String) {
        composeRule.waitUntil(10_000) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
            composeRule.onAllNodes(hasText(text, substring = true) or hasContentDescription(text), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun idle() {
        repeat(10) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100)) }
        composeRule.waitForIdle()
    }

    private var seeded = false

    private fun seed() =
        runBlocking {
            if (seeded || dao.items().isNotEmpty()) return@runBlocking
            seeded = true
            dao.insertItems(
                listOf(
                    HoardItem(typeId = "furniture", name = "Walnut record cabinet", condition = "good", location = "Living room", value = 340.0, valueLow = 280.0, valueHigh = 410.0),
                    HoardItem(typeId = "music", name = "Kind of Blue (1959 mono)", condition = "very_good", location = "Cabinet", value = 85.0),
                    HoardItem(typeId = "electronics", name = "Technics SL-1200 turntable", condition = "good", location = "Living room", value = 650.0),
                ),
            )
        }
}
