package dev.scrybe.android.ui

import com.twobits.design.TwoBitsMotion
import dev.scrybe.android.navigation.ScrybeTabs
import org.junit.Assert.assertEquals
import org.junit.Test

/** Switching tabs slides by bar order, whichever way you got there (Rich, Dec 27). */
class TabMotionTest {
    private val tabs = ScrybeTabs.routes

    @Test
    fun `People sits between Tasks and Profiles`() {
        assertEquals(listOf("capture", "tasks", "people", "profiles", "settings"), tabs)
    }

    @Test
    fun `a tab to the right comes in from the right, one to the left from the left`() {
        assertEquals(1, TwoBitsMotion.tabDirection(tabs, "capture", "people"))
        assertEquals(-1, TwoBitsMotion.tabDirection(tabs, "settings", "tasks"))
    }

    @Test
    fun `screens that aren't tabs slide as opened or closed`() {
        assertEquals(0, TwoBitsMotion.tabDirection(tabs, "capture", "session_detail/{sessionId}"))
        assertEquals(0, TwoBitsMotion.tabDirection(tabs, "ai_config?tab={tab}", "settings"))
        assertEquals(0, TwoBitsMotion.tabDirection(tabs, "tasks", "tasks"))
    }
}
