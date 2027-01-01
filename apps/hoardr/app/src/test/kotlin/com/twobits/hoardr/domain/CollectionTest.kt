package com.twobits.hoardr.domain

import com.twobits.hoardr.data.HoardItem
import com.twobits.items.BuiltInItemTypes
import com.twobits.items.FieldDef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CollectionTest {
    private val types = BuiltInItemTypes.all

    private fun cd(
        name: String,
        artist: String,
        format: String,
        value: Double?,
    ) = HoardItem(typeId = "music", name = name, fieldsJson = encodeFields(mapOf("artist" to artist, "format" to format, "title" to name)), value = value)

    private val items =
        listOf(
            cd("Kind of Blue", "Miles Davis", "CD", 18.0),
            cd("Blue Train", "John Coltrane", "CD", 14.0),
            cd("Rumours", "Fleetwood Mac", "Vinyl", 28.0),
            HoardItem(typeId = "furniture", name = "Blue armchair", location = "Living room", value = 240.0, quantity = 1),
            HoardItem(typeId = "furniture", name = "Bar stools", location = "Kitchen", value = 30.0, quantity = 2),
        )

    @Test
    fun `totals count quantities and add up values`() {
        val all = totals(items)
        assertEquals(6, all.count)
        assertEquals(2, all.typeCount)
        assertEquals(360.0, all.value, 0.0)
    }

    @Test
    fun `groups by type follow the type order, and within a type by the field its view names`() {
        val byType = groups(items, types, GroupBy.TYPE)
        assertEquals(listOf("Music", "Furniture and household"), byType.map { it.title })
        // Music sorts by artist.
        assertEquals(listOf("Fleetwood Mac", "John Coltrane", "Miles Davis"), byType.first().items.map { it.fields()["artist"] })
        val byField = groups(items.filter { it.typeId == "music" }, types, GroupBy.TYPE_FIELD)
        assertEquals(listOf("Music · CD", "Music · Vinyl"), byField.map { it.title })
        assertEquals(32.0, byField.first().value, 0.0)
        val byLocation = groups(items, types, GroupBy.LOCATION)
        assertEquals(listOf("Kitchen", "Living room", "No location"), byLocation.map { it.title })
    }

    @Test
    fun `search matches every word across name, fields and location`() {
        assertTrue(matches(items[0], "miles blue"))
        assertFalse(matches(items[1], "miles blue"))
        assertTrue(matches(items[3], "living"))
        assertTrue(matches(items[2], ""))
    }

    @Test
    fun `the CSV has a column per field and the vault has a note per item and a base per type`() {
        val csv = collectionCsv(items, types)
        val header = csv.lines().first()
        assertTrue(header.startsWith("Type,Name,Artist,Title,Format"))
        assertTrue(csv.contains("Music,Kind of Blue,Miles Davis,Kind of Blue,CD"))
        val note = note(items[0], BuiltInItemTypes.music, emptyList())
        assertTrue(note.contains("artist: \"Miles Davis\""))
        assertTrue(note.contains("value: 18.00"))
        assertTrue(note.contains("# Kind of Blue"))
        val base = base(BuiltInItemTypes.music)
        assertTrue(base.contains("file.inFolder(\"Music\")"))
        assertTrue(base.contains("property: note.format"))
        val zip = java.io.ByteArrayOutputStream()
        writeObsidianVault(items, types, zip, includePhotos = false)
        val names = mutableListOf<String>()
        java.util.zip.ZipInputStream(zip.toByteArray().inputStream()).use { stream ->
            while (true) names += (stream.nextEntry ?: break).name
        }
        assertTrue(names.contains("Music/Kind of Blue.md"))
        assertTrue(names.contains("Music/Music.base"))
        assertTrue(names.contains("_types/music.json"))
    }

    @Test
    fun `a drafted type is checked, and a change that drops a field is refused`() {
        val reply =
            """{"note":"A type for film cameras.","type":{"schema":1,"id":"film_cameras","name":"Film cameras",
               "fields":[{"key":"brand","label":"Brand"},{"key":"shutter_ok","label":"Shutter works","kind":"yesno"}],
               "value":{"match":[["brand","shutter_ok"]],"sources":["sold_listings"],"refresh_days":180}}}"""
        val ok = TypeAgent.parse(reply, types)
        assertEquals("film_cameras", ok.type?.id)
        assertEquals(emptyList<String>(), ok.problems)
        assertEquals(null, ok.changes)
        val dropping = """{"type":{"schema":1,"id":"music","name":"Music","fields":[{"key":"artist","label":"Artist"},{"key":"label","label":"Record label"}]}}"""
        val change = TypeAgent.parse(dropping, types)
        assertTrue(change.problems.any { it.startsWith("drops the field") })
        assertEquals("adds Record label", change.changes)
        assertTrue(TypeAgent.parse("nothing", types).problems.isNotEmpty())
        assertTrue(TypeAgent.prompt("vinyl", types).contains("music (Music): artist:text"))
        assertEquals(FieldDef("a", "A"), FieldDef("a", "A"))
    }
}
