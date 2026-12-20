package com.shelfsnap.app.data.model

import com.shelfsnap.app.data.local.Converters
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MarketResearchStorageTest {
    private val converters = Converters()

    @Test
    fun `new comp fields survive saving and loading`() {
        val comp =
            MarketComp(
                platformKey = "ebay",
                title = "Sony WH-1000XM4",
                price = 110.0,
                sold = true,
                date = "Sold Dec 12, 2026",
                sourceUrl = "https://www.ebay.com/itm/1",
                condition = "Pre-owned",
                shipping = 8.5,
                currency = "USD",
                soldAtEpoch = 1_797_033_600_000L,
                observedAtEpoch = 1_797_120_000_000L,
            )

        val loaded = converters.toMarketResearch(converters.fromMarketResearch(MarketResearch(comps = listOf(comp))))

        assertEquals(comp, loaded.comps.single())
    }

    @Test
    fun `research saved before the new fields loads with them empty`() {
        val old =
            """{"comps":[{"platformKey":"ebay","title":"Old","price":50.0,"sold":true,"date":"Completed sale","sourceUrl":"u"}]}"""

        val comp = converters.toMarketResearch(old).comps.single()

        assertEquals(50.0, comp.price, 0.001)
        assertNull(comp.condition)
        assertNull(comp.shipping)
        assertNull(comp.soldAtEpoch)
        assertNull(comp.observedAtEpoch)
    }
}
