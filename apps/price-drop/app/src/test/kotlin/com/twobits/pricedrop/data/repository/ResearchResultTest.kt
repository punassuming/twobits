package com.twobits.pricedrop.data.repository

import com.twobits.pricedrop.data.model.WatchedProduct
import com.twobits.pricedrop.domain.product.MatchClassification
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ResearchResultTest {
    private val drive = WatchedProduct(title = "Western Digital WD40EFPX", equivalentPartNumbers = "WD40EFZZ")

    @Test
    fun aHighConfidenceMatchIsKeptWhateverItsTitle() {
        // Codex on #267: an approved equivalent model number with a different title.
        assertTrue(isResearchResult(MatchClassification.HIGH_CONFIDENCE, "WD Red Plus WD40EFZZ", drive))
    }

    @Test
    fun aPossibleVariantNeedsATitleAboutTheProductAndUnrelatedIsDropped() {
        assertFalse(isResearchResult(MatchClassification.POSSIBLE_VARIANT, "RIDGID Pro Gear System", WatchedProduct(title = "Airpod Pro Gen 3")))
        assertTrue(isResearchResult(MatchClassification.POSSIBLE_VARIANT, "Apple AirPods Pro 3", WatchedProduct(title = "Airpod Pro Gen 3")))
        assertFalse(isResearchResult(MatchClassification.UNRELATED, "Apple AirPods Pro 3", WatchedProduct(title = "Airpod Pro Gen 3")))
    }
}
