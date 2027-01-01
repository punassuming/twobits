package com.twobits.hoardr.domain

import com.twobits.items.ReadItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class UnsortedTest {
    @Test
    fun `an unsorted read keeps what the read said it is, never the word unsorted`() {
        val said = ReadItem(name = "JBL PartyBox Encore", kind = Unsorted.ID, fields = mapOf(Unsorted.SEEN_AS to "portable speaker"))
        assertEquals("portable speaker", Unsorted.withSeenAs(said)[Unsorted.SEEN_AS])
        val otherKind = ReadItem(name = "Canon AE-1", kind = "film_camera")
        assertEquals("film camera", Unsorted.withSeenAs(otherKind)[Unsorted.SEEN_AS])
        val nothing = ReadItem(name = "Thing", kind = "unsorted", fields = mapOf(Unsorted.SEEN_AS to "Unsorted"))
        assertFalse(Unsorted.SEEN_AS in Unsorted.withSeenAs(nothing))
    }

    @Test
    fun `an AI estimate says why no listing matched`() {
        assertEquals("AI estimate from the photos; no matching listings found", noListingsBasis(""))
        assertEquals(
            "AI estimate from the photos; no matching listings (eBay sold: the site showed a check)",
            noListingsBasis("eBay sold: the site showed a check."),
        )
    }
}
