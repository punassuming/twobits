package com.shelfsnap.app.data.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlatformFeesTest {
    @Test
    fun `ebay takes its final value fee and the per-order fee`() {
        // 13.6% of $100 plus $0.40.
        assertEquals(86.0, PlatformFees.netProceeds("ebay", 100.0)!!, 0.001)
        // $0.30 per order at $10 or less.
        assertEquals(8.34, PlatformFees.netProceeds("ebay", 10.0)!!, 0.001)
    }

    @Test
    fun `ebay rate drops above its tier cap`() {
        val expectedFee = 7_500.0 * 0.136 + 2_500.0 * 0.0235 + 0.40
        assertEquals(10_000.0 - expectedFee, PlatformFees.netProceeds("ebay", 10_000.0)!!, 0.001)
    }

    @Test
    fun `mercari takes ten percent`() {
        assertEquals(90.0, PlatformFees.netProceeds("mercari", 100.0)!!, 0.001)
    }

    @Test
    fun `local platforms charge no fee`() {
        assertEquals(100.0, PlatformFees.netProceeds("fbmarket", 100.0)!!, 0.001)
        assertEquals(100.0, PlatformFees.netProceeds("craigslist", 100.0)!!, 0.001)
    }

    @Test
    fun `unknown platform or bad price gives nothing`() {
        assertNull(PlatformFees.netProceeds("etsy", 100.0))
        assertNull(PlatformFees.netProceeds("ebay", 0.0))
    }
}
