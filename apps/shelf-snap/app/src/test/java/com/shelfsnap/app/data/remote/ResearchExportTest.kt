package com.shelfsnap.app.data.remote

import com.google.gson.JsonParser
import com.shelfsnap.app.data.model.Item
import com.shelfsnap.app.data.model.MarketComp
import com.shelfsnap.app.data.model.MarketResearch
import com.shelfsnap.app.data.model.MarketResearchDebug
import com.shelfsnap.app.data.model.PageReadOutcome
import com.twobits.debuglog.DebugLogEntry
import com.twobits.debuglog.DebugLogEntryType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ResearchExportTest {
    @Test
    fun theExportHoldsTheItemTheResearchTheTrayAndTheRunsLogLines() {
        val savedAt = 1_800_000_000_000L
        val research =
            MarketResearch(
                comps = listOf(MarketComp("mercari", "Sony RM-YD059", 19.97, sold = false, date = "Active", sourceUrl = "https://www.mercari.com/us/item/m1/")),
                averageSoldPrice = 19.97,
                retrievedAt = savedAt,
                debug =
                    MarketResearchDebug(
                        totalMs = 120_000L,
                        pageOutcomes = listOf(PageReadOutcome("Mercari", "https://www.mercari.com/us/item/m1/", verified = true, pagePrice = 19.97)),
                    ),
            )
        val item = Item(id = 7, title = "Sony remote", brand = "Sony", marketResearch = research)
        val log =
            listOf(
                DebugLogEntry(timestampMs = savedAt - 60_000L, type = DebugLogEntryType.SERVICE_CALL, op = "serper"),
                DebugLogEntry(timestampMs = savedAt - 3_600_000L, type = DebugLogEntryType.SERVICE_CALL, op = "an older run"),
            )
        val root = JsonParser.parseString(researchExportJson(item, log, appVersion = "9.9.9")).asJsonObject
        assertEquals("9.9.9", root.get("appVersion").asString)
        assertEquals("Sony", root.getAsJsonObject("item").get("brand").asString)
        assertEquals(1, root.getAsJsonObject("research").getAsJsonArray("comps").size())
        assertEquals(
            1,
            root
                .getAsJsonObject("research")
                .getAsJsonObject("debug")
                .getAsJsonArray("pageOutcomes")
                .size(),
        )
        assertEquals(
            "USED",
            root
                .getAsJsonArray("tray")[0]
                .asJsonObject
                .get("state")
                .asString,
        )
        val ops = root.getAsJsonArray("log").map { it.asJsonObject.get("op").asString }
        assertEquals(listOf("serper"), ops)
        assertTrue(runLog(log, retrievedAt = 0L, totalMs = 0L).isEmpty())
    }
}
