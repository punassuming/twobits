package com.twobits.webresearch

import org.junit.Assert.assertEquals
import org.junit.Test

class ResearchTabGroupTest {
    @Test
    fun `a page being read is pending, and folds into a group once read`() {
        assertEquals(ResearchTabGroup.PENDING, researchTabGroup(ResearchTabState.READING))
        assertEquals(ResearchTabGroup.FOUND, researchTabGroup(ResearchTabState.PRICED))
        assertEquals(ResearchTabGroup.FOUND, researchTabGroup(ResearchTabState.USED))
        assertEquals(ResearchTabGroup.FOUND, researchTabGroup(ResearchTabState.ADDED))
        assertEquals(ResearchTabGroup.FOUND, researchTabGroup(ResearchTabState.NOT_USED))
        assertEquals(ResearchTabGroup.NOT_THIS, researchTabGroup(ResearchTabState.SET_ASIDE))
        assertEquals(ResearchTabGroup.UNREAD, researchTabGroup(ResearchTabState.NO_PRICE))
        assertEquals(ResearchTabGroup.UNREAD, researchTabGroup(ResearchTabState.NEEDS_YOU))
        assertEquals(ResearchTabGroup.UNREAD, researchTabGroup(ResearchTabState.GONE))
    }

    @Test
    fun `a used, refurbished or open box find gets its own group, and new or unknown stays in Found`() {
        fun found(condition: String?) = ResearchTab("https://x.test/1", "X", state = ResearchTabState.PRICED, price = 10.0, condition = condition)
        assertEquals(ResearchTabGroup.FOUND, researchTabGroup(found(null)))
        assertEquals(ResearchTabGroup.FOUND, researchTabGroup(found("new")))
        assertEquals(ResearchTabGroup.SECOND_HAND, researchTabGroup(found("used")))
        assertEquals(ResearchTabGroup.SECOND_HAND, researchTabGroup(found("refurbished")))
        assertEquals(ResearchTabGroup.SECOND_HAND, researchTabGroup(found("open box")))
        // A used page that isn't this item is still set aside, not offered as used.
        assertEquals(ResearchTabGroup.NOT_THIS, researchTabGroup(found("used").copy(state = ResearchTabState.SET_ASIDE)))
    }
}
