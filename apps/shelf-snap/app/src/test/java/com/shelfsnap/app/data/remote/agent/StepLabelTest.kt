package com.shelfsnap.app.data.remote.agent

import com.shelfsnap.app.data.model.PageReadOutcome
import com.shelfsnap.app.ui.itemdetail.pageReadsHeader
import org.junit.Assert.assertEquals
import org.junit.Test

class StepLabelTest {
    @Test
    fun longLabelsAreCutAtAWordWithAnEllipsis() {
        assertEquals("Sony remote", shortLabel("Sony remote"))
        assertEquals(
            "Sony remote Netflix Prime Disney YouTube…",
            shortLabel("Sony remote Netflix Prime Disney YouTube Hulu buttons", max = 44),
        )
    }

    @Test
    fun pageListCountsBlockedPagesApart() {
        val outcomes =
            listOf(
                PageReadOutcome("eBay", "https://www.ebay.com/itm/1", verified = false, reason = "blocked", unreadable = true),
                PageReadOutcome("Mercari", "https://www.mercari.com/us/item/m1/", verified = true),
                PageReadOutcome("Mercari", "https://www.mercari.com/us/item/m2/", verified = false, reason = "dead page"),
            )

        assertEquals("Pages opened (3): 1 verified, 1 couldn't be read, 1 not live listings", pageReadsHeader(outcomes))
    }
}
