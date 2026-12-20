package com.shelfsnap.app.data.remote.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ListingTextParsingTest {
    @Test
    fun `sold dates read as the start of that day in UTC`() {
        assertEquals(1_797_033_600_000L, parseListingDate("Sold Dec 12, 2026"))
        assertEquals(1_797_033_600_000L, parseListingDate("Ended: December 12 2026"))
        assertNull(parseListingDate("Active listing"))
        assertNull(parseListingDate("Sold Feb 31, 2026"))
    }

    @Test
    fun `shipping text reads as a cost`() {
        assertEquals(12.99, parseShippingCost("+${'$'}12.99 shipping")!!, 0.001)
        assertEquals(0.0, parseShippingCost("Free shipping")!!, 0.001)
        assertNull(parseShippingCost(""))
        assertNull(parseShippingCost("Local pickup"))
    }

    @Test
    fun `condition is pulled from snippet text`() {
        assertEquals("Pre-owned", conditionFromSnippet("Price: ${'$'}110 · Condition: Pre-owned · 10 sold"))
        assertNull(conditionFromSnippet("Price: ${'$'}110"))
    }
}
