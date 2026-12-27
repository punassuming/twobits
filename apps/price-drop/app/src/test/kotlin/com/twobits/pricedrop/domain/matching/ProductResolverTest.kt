package com.twobits.pricedrop.domain.matching

import com.twobits.pricedrop.data.provider.contracts.ProductSearchRequest
import com.twobits.pricedrop.domain.product.MatchClassification
import com.twobits.pricedrop.domain.product.ProductCandidate
import com.twobits.pricedrop.domain.product.ProductIdentity
import com.twobits.pricedrop.domain.product.ProviderRef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProductResolverTest {
    private val resolver = ProductResolver()

    @Test
    fun `accents in a title don't hide a match`() {
        val result = resolver.assess(ProductSearchRequest("garmin fenix 8 pro"), candidate("Garmin fēnix® 8 Pro Solar 47mm"))

        assertTrue(result.classification != MatchClassification.UNRELATED)
    }

    @Test
    fun `a lone model number counts toward the match`() {
        val right = resolver.assess(ProductSearchRequest("fenix 9 pro"), candidate("Garmin fēnix 9 Pro"))
        val wrong = resolver.assess(ProductSearchRequest("fenix 9 pro"), candidate("Garmin fēnix 8 Pro"))

        assertTrue(right.score > wrong.score)
        assertEquals(MatchClassification.UNRELATED, wrong.classification)
    }

    @Test
    fun `exact identifier is explainable`() {
        val result =
            resolver.assess(
                ProductSearchRequest("Sony WH-1000XM6", ProductIdentity(upc = "027242930124")),
                candidate("Sony WH-1000XM6 Black", ProductIdentity(upc = "027242930124")),
            )

        assertEquals(MatchClassification.EXACT, result.classification)
        assertTrue(result.evidence.any { it.signal == "upc" })
    }

    @Test
    fun `conflicting capacity rejects a variant`() {
        val result =
            resolver.assess(
                ProductSearchRequest("Phone Model 256GB black"),
                candidate("Phone Model 128GB black"),
            )

        assertEquals(MatchClassification.UNRELATED, result.classification)
        assertTrue(result.conflicts.any { it.field == "capacity" })
    }

    @Test
    fun `accessory false positive has insufficient query coverage`() {
        val result =
            resolver.assess(
                ProductSearchRequest("Sony WH-1000XM6 headphones"),
                candidate("Replacement ear pads for Sony headphones"),
            )

        assertEquals(MatchClassification.UNRELATED, result.classification)
    }

    @Test
    fun `retailer SKU of the model number is a noted high-confidence match`() {
        val result =
            resolver.assess(
                ProductSearchRequest("WD Red Plus 4TB NAS hard drive", ProductIdentity(manufacturerPartNumber = "WD40EFZZ")),
                candidate("WD Red Plus 4TB NAS hard drive", ProductIdentity(manufacturerPartNumber = "WD40EFZZ-SPCPAN0")),
            )

        assertEquals(MatchClassification.HIGH_CONFIDENCE, result.classification)
        assertTrue(result.evidence.any { it.detail.contains("retailer's SKU") })
    }

    @Test
    fun `a different model number is still a conflict`() {
        val result =
            resolver.assess(
                ProductSearchRequest("WD Red Plus 4TB NAS hard drive", ProductIdentity(manufacturerPartNumber = "WD40EFPX")),
                candidate("WD Red Plus 4TB NAS hard drive", ProductIdentity(manufacturerPartNumber = "WD40EFZZ-SPCPAN0")),
            )

        assertEquals(MatchClassification.UNRELATED, result.classification)
    }

    @Test
    fun `a model number the user marked as the same product matches with a note`() {
        val result =
            resolver.assess(
                ProductSearchRequest(
                    "WD Red Plus 4TB NAS hard drive",
                    ProductIdentity(manufacturerPartNumber = "WD40EFPX"),
                    equivalentPartNumbers = setOf("WD40EFZZ"),
                ),
                candidate("WD Red Plus 4TB NAS hard drive", ProductIdentity(manufacturerPartNumber = "WD40EFZZ-SPCPAN0")),
            )

        assertEquals(MatchClassification.HIGH_CONFIDENCE, result.classification)
        assertTrue(result.evidence.any { it.detail.contains("marked as the same product") })
    }

    @Test
    fun `model numbers that only share a first part are different models`() {
        val result =
            resolver.assess(
                ProductSearchRequest("Acme ABCDE blender", ProductIdentity(manufacturerPartNumber = "ABCDE-100")),
                candidate("Acme ABCDE blender", ProductIdentity(manufacturerPartNumber = "ABCDE-200")),
            )

        assertEquals(MatchClassification.UNRELATED, result.classification)
        assertTrue(result.conflicts.any { it.field == "manufacturerPartNumber" })
    }

    @Test
    fun `a marked model number does not match its sibling models`() {
        val result =
            resolver.assess(
                ProductSearchRequest(
                    "Acme ABCDE blender",
                    ProductIdentity(manufacturerPartNumber = "XYZ-1"),
                    equivalentPartNumbers = setOf("ABCDE-100"),
                ),
                candidate("Acme ABCDE blender", ProductIdentity(manufacturerPartNumber = "ABCDE-200")),
            )

        assertEquals(MatchClassification.UNRELATED, result.classification)
    }

    private fun candidate(
        title: String,
        identity: ProductIdentity = ProductIdentity(),
    ) = ProductCandidate(
        provider = ProviderRef("fixture", "BYOK"),
        title = title,
        identity = identity,
        sourceUrl = "https://example.test/item",
    )
}
