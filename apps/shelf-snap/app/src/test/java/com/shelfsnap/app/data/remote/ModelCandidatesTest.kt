package com.shelfsnap.app.data.remote

import com.shelfsnap.app.data.model.DeepResearchInfo
import com.shelfsnap.app.data.model.RejectedListing
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelCandidatesTest {
    /** Rich's Dec 25 evening run on 1.34.11: every Sony remote set aside, as the screenshots show them. */
    private val dec25Evening =
        DeepResearchInfo(
            missingDetail =
                "The model number on the back label and a clear photo of the front button layout; results surfaced " +
                    "RMT-TX100U, RM-YD103, RMF-TX520U, and other distinct Sony models.",
            rejected =
                listOf(
                    aside("Sony Smart TV Remote Control XBR-49X900E Netflix", "ebay", "e1"),
                    aside("Sony RM-YD059 TV Remote Control Bravia LED", "mercari", "m1"),
                    aside("Sony replacement Black TV Remote Control with Netflix & Google Play", "offerup", "o1"),
                    aside("Sony RMF-TX500U Voice Remote Control for Bravia 4K Smart TVs", "craigslist", "c1"),
                    aside("Sony Led Smart Tv Remote Control Rmt-tx100u Netflix Black", "fbmarket", "f1"),
                    aside("Sony RM-YD059 TV Remote Control Bravia LED", "poshmark", "p1"),
                    aside("Sony TV Remote Control - Black RM-YD063 Netflix", "ebay", "e2"),
                    aside("Sony Voice Remote Control RMF-TX500U Black", "mercari", "m2"),
                    aside("Sony Rm-YD103 smart TV remote control", "fbmarket", "f2"),
                    aside("Sony RM-YD087 TV Remote Control Genuine OEM", "mercari", "m3"),
                    aside("Sony RMF-TX520U Voice Remote Control OEM", "mercari", "m4"),
                    aside("Sony Voice Remote Control RMF-TX520U Black", "mercari", "m5"),
                    aside("Sony RMF-TX520U TV Google Voice Remote", "mercari", "m6"),
                    aside("Replacement Voice Remote Sony Bravia Smart TV", "mercari", "m7"),
                    aside("Sony Voice Remote Control RMF-TX520U Black", "poshmark", "p2"),
                    aside("Sony RMF-TX520U Voice Remote Control OEM", "poshmark", "p3"),
                ),
        )

    private fun aside(
        title: String,
        platform: String,
        id: String,
    ) = RejectedListing(title, "https://example.com/$platform/$id", platform, "Close but not the same: model unconfirmed")

    @Test
    fun theModelsTheRunTurnedUpAreOfferedMostNamedFirst() {
        val candidates = candidateModels(dec25Evening)
        assertEquals("RMF-TX520U", candidates.first())
        assertEquals(4, candidates.size)
        // Ties keep the answer's own order: it named RMT-TX100U and RM-YD103 first.
        assertEquals(listOf("RMF-TX520U", "RMT-TX100U", "RM-YD103", "RM-YD059"), candidates)
    }

    @Test
    fun sizesAndShortWordsAreNotModels() {
        val info = DeepResearchInfo(rejected = listOf(aside("Sony 4K 55in 2024 Bravia remote 2.4G", "ebay", "x")))
        assertTrue(candidateModels(info).isEmpty())
    }
}
