package com.twobits.items

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ItemReaderTest {
    @Test
    fun `items come out of a reply wrapped in a code fence, with ranges put in order`() {
        val reply =
            """
            Here you go:
            ```json
            {"items":[
              {"name":"Wool coat, women's M","kind":"clothing","quantity":1,"condition":"like_new",
               "value_low":24,"value_high":12,"value_basis":"thrift prices for wool coats"},
              {"name":"Jeans","kind":"clothing","quantity":"3","condition":"good","value_low":"$5","value_high":5},
              {"name":"","kind":"clothing"},
              {"name":"The Beatles – Abbey Road","kind":"music","fields":{"artist":"The Beatles","title":"Abbey Road","year":1969}}
            ]}
            ```
            """.trimIndent()
        val items = ItemReader.parseItems(reply)
        assertEquals(3, items.size)
        assertEquals(12.0, items[0].valueLow)
        assertEquals(24.0, items[0].valueHigh)
        assertEquals(18.0, items[0].estimate)
        assertEquals(ItemCondition.LIKE_NEW, items[0].condition)
        assertEquals(3, items[1].quantity)
        assertEquals(5.0, items[1].valueLow)
        assertEquals(mapOf("artist" to "The Beatles", "title" to "Abbey Road", "year" to "1969"), items[2].fields)
        assertEquals(null, items[2].estimate)
    }

    @Test
    fun `a reply that isn't JSON gives no items`() {
        assertEquals(emptyList<ReadItem>(), ItemReader.parseItems("Sorry, I can't see any items."))
        assertEquals(emptyList<ReadItem>(), ItemReader.parseItems("{\"items\": \"none\"}"))
    }

    @Test
    fun `the prompt asks for thrift prices for gifts and names the kinds and fields`() =
        runTest {
            var prompt = ""
            val reader =
                ItemReader { _, text, _, _ ->
                    prompt = text
                    """{"items":[{"name":"Mug"}]}"""
                }
            val items =
                reader.read(
                    ReadRequest(
                        jpegImages = listOf(byteArrayOf(1)),
                        kinds = listOf("household" to "Household goods"),
                        value = ValueBasis.THRIFT,
                        fieldsByKind = mapOf("household" to listOf(FieldDef("material", "Material"))),
                        note = "from the kitchen",
                    ),
                )
            assertEquals("Mug", items.single().name)
            assertTrue(prompt.contains("household (Household goods)"))
            assertTrue(prompt.contains("never its new price"))
            assertTrue(prompt.contains("material (Material)"))
            assertTrue(prompt.contains("from the kitchen"))
        }

    @Test
    fun `csv cells are quoted when needed and a formula start is defused`() {
        assertEquals("plain", Csv.cell("plain"))
        assertEquals("\"a, b\"", Csv.cell("a, b"))
        assertEquals("\"say \"\"hi\"\"\"", Csv.cell("say \"hi\""))
        assertEquals("\"'=SUM(A1)\"", Csv.cell("=SUM(A1)"))
        assertEquals("a,b\r\n1,2\r\n", Csv.table(listOf("a", "b"), listOf(listOf("1", "2"))))
        assertEquals("$1,284", Money.format(1284.0))
        assertEquals("$12.50", Money.format(12.5))
        assertEquals("$12–$18", Money.range(12.0, 18.0))
    }

    @Test
    fun `items known only by name are valued with no photos and keep their order`() =
        runTest {
            var sentImages = -1
            var sentPrompt = ""
            val model =
                TextModel { _, text, images, _ ->
                    sentImages = images.size
                    sentPrompt = text
                    """{"items":[{"name":"Dune","kind":"books","value_low":1,"value_high":3},{"name":"Kind of Blue","kind":"books","value_low":2,"value_high":4}]}"""
                }
            val request = ReadRequest(jpegImages = emptyList(), kinds = listOf("books" to "Books and media"), value = ValueBasis.THRIFT)
            val read = ItemReader(model).readNames(listOf("Kind of Blue", "Dune", "Abbey Road"), request)
            assertEquals(0, sentImages)
            assertTrue(sentPrompt.contains("1. Kind of Blue"))
            assertTrue(sentPrompt.contains("Pick each item's kind from"))
            assertEquals(listOf("Kind of Blue", "Dune", null), read.map { it?.name })
            assertEquals(3.0, read[0]?.estimate)
        }
}
