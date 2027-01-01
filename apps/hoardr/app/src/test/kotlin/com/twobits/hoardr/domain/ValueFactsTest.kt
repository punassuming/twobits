package com.twobits.hoardr.domain

import com.twobits.appkit.barcode.BarcodeItem
import com.twobits.hoardr.data.HoardItem
import com.twobits.items.BuiltInItemTypes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ValueFactsTest {
    @Test
    fun `a value search uses the type's match fields and leaves the barcode out`() {
        val cd =
            HoardItem(
                typeId = "music",
                name = "Kind of Blue",
                fieldsJson = encodeFields(mapOf("artist" to "Miles Davis", "title" to "Kind of Blue", "format" to "CD", "barcode" to "074646935522")),
                condition = "good",
            )
        val facts = factsFor(cd, BuiltInItemTypes.music)
        assertEquals("Miles Davis Kind of Blue CD", facts.searchWords)
        assertTrue(facts.description.contains("Barcode: 074646935522"))
        assertTrue(facts.description.contains("Condition: good"))
        // Missing fields fall back to the name.
        assertEquals("Blue armchair", factsFor(HoardItem(typeId = "furniture", name = "Blue armchair"), BuiltInItemTypes.furniture).searchWords)
    }

    @Test
    fun `a scanned barcode fills the type's fields`() {
        val found = BarcodeItem("074646935522", "Kind of Blue", "Miles Davis", "1997", "Compact Disc CD", "MusicBrainz")
        val (name, fields) = scannedFields(found, BuiltInItemTypes.music)
        assertEquals("Kind of Blue", name)
        assertEquals("Miles Davis", fields["artist"])
        assertEquals("CD", fields["format"])
        assertEquals("074646935522", fields["barcode"])
        assertEquals("074646935522", barcodeOf(fields, BuiltInItemTypes.music))
    }
}
