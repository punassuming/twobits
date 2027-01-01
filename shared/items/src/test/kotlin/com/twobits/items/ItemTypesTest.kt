package com.twobits.items

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ItemTypesTest {
    @Test
    fun `every built-in type passes the checks and survives a round trip through JSON`() {
        BuiltInItemTypes.all.forEach { type ->
            assertEquals(type.id, emptyList<String>(), ItemTypes.problems(type))
            assertEquals(type, ItemTypes.parse(ItemTypes.encode(type)))
        }
    }

    @Test
    fun `the film camera example from the design doc parses and passes`() {
        val text =
            """
            {"schema":1,"id":"film_cameras","name":"Film cameras","icon":"camera",
             "fields":[{"key":"brand","label":"Brand","kind":"text","required":true},
                       {"key":"mount","label":"Lens mount","kind":"choice","choices":["M42","Nikon F"]},
                       {"key":"shutter_ok","label":"Shutter works","kind":"yesno"}],
             "value":{"match":[["brand","shutter_ok"]],"sources":["sold_listings"],"refresh_days":180},
             "capture":["photo","manual"],
             "views":[{"kind":"gallery","group_by":"brand","sort":"brand","totals":["value"]}],
             "read_hints":"Read brand from the top plate."}
            """.trimIndent()
        val type = ItemTypes.parse(text)
        assertEquals(180, type.value?.refreshDays)
        assertEquals(emptyList<String>(), ItemTypes.problems(type))
    }

    @Test
    fun `a draft with repeated keys, unknown kinds, empty choices or missing match fields is refused`() {
        val bad =
            ItemType(
                schema = 2,
                id = "Bad Type",
                name = "",
                fields =
                    listOf(
                        FieldDef("a", "A"),
                        FieldDef("a", "A again"),
                        FieldDef("b", "B", kind = "colour"),
                        FieldDef("c", "C", kind = FieldKind.CHOICE),
                        FieldDef("value", "Value"),
                    ),
                value = ValueSpec(match = listOf(listOf("missing"))),
                views = listOf(ViewSpec(kind = "map", groupBy = "nowhere")),
            )
        val problems = ItemTypes.problems(bad)
        listOf("schema 2", "id", "no name", "\"a\" is used twice", "unknown kind", "no choices", "built in", "\"missing\"", "isn't a view", "\"nowhere\"")
            .forEach { expected -> assertTrue("$expected in $problems", problems.any { expected in it }) }
    }

    @Test
    fun `a change may add fields and relabel them but never drop one or change its kind`() {
        val old = BuiltInItemTypes.music
        val added = old.copy(fields = old.fields + FieldDef("label", "Record label"))
        assertEquals(emptyList<String>(), ItemTypes.losses(old, added))
        val relabelled = old.copy(fields = old.fields.map { if (it.key == "artist") it.copy(label = "Band") else it })
        assertEquals(emptyList<String>(), ItemTypes.losses(old, relabelled))
        val dropped = old.copy(fields = old.fields.filterNot { it.key == "year" })
        assertEquals(listOf("drops the field \"Year\""), ItemTypes.losses(old, dropped))
    }

    @Test
    fun `condition words map onto the scale, and only good or better meets the IRS bar`() {
        assertEquals(ItemCondition.LIKE_NEW, ItemCondition.fromWireId("Like new"))
        assertEquals(ItemCondition.POOR, ItemCondition.fromWireId("worn"))
        assertEquals(ItemCondition.GOOD, ItemCondition.fromWireId("very good"))
        assertEquals(null, ItemCondition.fromWireId("unknown"))
        assertEquals(listOf(true, true, true, false, false), ItemCondition.entries.map { it.goodUsedOrBetter })
        assertEquals(DonationCategory.CLOTHING, DonationCategory.fromWireId("Shoes"))
        assertEquals(DonationCategory.BOOKS, DonationCategory.fromWireId("books"))
    }
}
