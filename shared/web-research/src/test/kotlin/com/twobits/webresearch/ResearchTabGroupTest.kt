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
}
