package com.twobits.hoardr.domain

import com.twobits.hoardr.data.HoardItem
import com.twobits.items.BuiltInItemTypes
import com.twobits.items.FieldDef
import com.twobits.items.ItemType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BoxesRoomsTest {
    @Test
    fun `every Code 39 pattern has nine elements and three of them wide`() {
        Code39.patterns.forEach { (char, pattern) ->
            assertEquals("length of $char", 9, pattern.length)
            assertEquals("wide elements of $char", 3, pattern.count { it == '1' })
        }
    }

    @Test
    fun `a label's bars start and end with a bar and hold start, text and stop`() {
        val widths = Code39.widths(boxCode(14))
        // "*HB-14*": 7 characters of 9 elements, with 6 narrow gaps between them.
        assertEquals(7 * 9 + 6, widths.size)
        assertEquals(1, widths.size % 2)
        assertEquals(7 * (6 + 3 * Code39.WIDE) + 6, widths.sum())
    }

    @Test
    fun `a scanned label gives its box number, with or without start and stop`() {
        assertEquals(14, boxNumberFrom("HB-14"))
        assertEquals(3, boxNumberFrom("*hb-3*"))
        assertNull(boxNumberFrom("9780316769488"))
        assertNull(boxNumberFrom("HB-"))
    }

    @Test
    fun `rooms total replacement cost, falling back to used value`() {
        val furniture = BuiltInItemTypes.furniture
        val items =
            listOf(
                HoardItem(typeId = "furniture", name = "Sofa", fieldsJson = encodeFields(mapOf("room" to "Living room", "replacement" to "$1,650")), value = 400.0),
                HoardItem(typeId = "furniture", name = "Lamp", fieldsJson = encodeFields(mapOf("room" to "Living room")), value = 30.0, quantity = 2),
                HoardItem(typeId = "furniture", name = "Bed", fieldsJson = encodeFields(mapOf("room" to "Bedroom", "replacement" to "900")), value = 250.0),
                HoardItem(typeId = "music", name = "Kind of Blue", value = 12.0),
            )
        val groups = rooms(items, furniture)
        assertEquals(listOf("Living room", "Bedroom"), groups.map { it.room })
        assertEquals(1650.0 + 60.0, groups[0].replacement, 0.001)
        assertEquals(460.0, groups[0].used, 0.001)
        assertEquals(900.0, groups[1].replacement, 0.001)
        assertEquals("replacement", furniture.replacementKey())
    }

    @Test
    fun `a new type claims the unsorted items it fits and no others`() {
        val cameras = ItemType(id = "film_cameras", name = "Film cameras", fields = listOf(FieldDef("brand", "Brand")))
        val items =
            listOf(
                HoardItem(id = 1, typeId = Unsorted.ID, name = "Canon AE-1", fieldsJson = encodeFields(mapOf(Unsorted.SEEN_AS to "film camera"))),
                HoardItem(id = 2, typeId = Unsorted.ID, name = "Polaroid SX-70", fieldsJson = encodeFields(mapOf(Unsorted.SEEN_AS to "instant cameras"))),
                HoardItem(id = 3, typeId = Unsorted.ID, name = "Brass candlestick", fieldsJson = encodeFields(mapOf(Unsorted.SEEN_AS to "candlestick"))),
                HoardItem(id = 4, typeId = "collectibles", name = "Leica camera strap"),
            )
        assertEquals(listOf(1L, 2L), Unsorted.fitting(items, cameras).map { it.id })
        assertTrue(Unsorted.words("Other stuff").isEmpty())
    }
}
