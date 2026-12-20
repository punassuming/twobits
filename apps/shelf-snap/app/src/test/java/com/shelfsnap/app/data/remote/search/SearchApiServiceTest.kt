package com.shelfsnap.app.data.remote.search

import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchApiServiceTest {
    @Test
    fun `ebay sold-intent queries ask for the sold filter`() {
        val url = buildSearchApiUrl("grandfather clock site:ebay.com/itm sold", limit = 8)

        assertEquals("ebay_search", url.queryParameter("engine"))
        assertEquals("sold_listings", url.queryParameter("filters"))
        assertEquals("grandfather clock", url.queryParameter("q"))
        assertFalse(url.queryParameterNames.contains("api_key"))
    }

    @Test
    fun `ebay for-sale queries route through the engine without the sold filter`() {
        val url = buildSearchApiUrl("grandfather clock site:ebay.com/itm for sale", limit = 8)

        assertEquals("ebay_search", url.queryParameter("engine"))
        assertEquals(null, url.queryParameter("filters"))
        assertEquals("grandfather clock", url.queryParameter("q"))
    }

    @Test
    fun `ebay sold-intent result counts as for sale when SearchAPI drops the filter`() {
        val result = parseSearchApiResponse(ebayResponse(echoedFilter = null), limit = 8, soldIntent = true).single()

        assertEquals("ebay", result.platformKey)
        assertEquals(249.95, result.price ?: 0.0, 0.001)
        assertEquals(false, result.sold)
        assertFalse(result.snippet.contains("Completed/sold listing"))
        assertTrue(result.snippet.contains("Condition: Used"))
    }

    @Test
    fun `echoed filter alone does not make an active listing a sale`() {
        val result = parseSearchApiResponse(ebayResponse(echoedFilter = "sold_listings"), limit = 8, soldIntent = true).single()

        assertEquals(false, result.sold)
    }

    @Test
    fun `proven sale keeps its sold flag and date`() {
        val response = ebayResponse(echoedFilter = "sold_listings", soldDate = "Sold Dec 12, 2026")

        val result = parseSearchApiResponse(response, limit = 8, soldIntent = true).single()

        assertEquals(true, result.sold)
        assertEquals("Sold Dec 12, 2026", result.date)
        assertTrue(result.snippet.contains("Completed/sold listing"))
    }

    @Test
    fun `ebay for-sale results are active listings`() {
        val result =
            parseSearchApiResponse(ebayResponse(echoedFilter = null), limit = 8, soldIntent = false, ebayEngine = true).single()

        assertEquals(false, result.sold)
    }

    @Test
    fun `sold filter check reads the echoed parameters`() {
        fun honored(params: String) = soldFilterHonored(JsonParser.parseString("""{"search_parameters": $params}""").asJsonObject)

        assertTrue(honored("""{"filters": "sold_listings"}"""))
        assertTrue(honored("""{"show_only": "Sold"}"""))
        assertFalse(honored("""{"q": "sold clock"}"""))
        assertFalse(soldFilterHonored(JsonParser.parseString("{}").asJsonObject))
    }

    private fun ebayResponse(
        echoedFilter: String?,
        soldDate: String? = null,
    ): String {
        val params = listOfNotNull(""""engine": "ebay_search"""", echoedFilter?.let { """"filters": "$it"""" })
        val sold = soldDate?.let { """, "sold_date": "$it"""" }.orEmpty()
        return """
            {
              "search_parameters": { ${params.joinToString(", ")} },
              "organic_results": [
                {
                  "title": "Traditional grandfather clock",
                  "link": "https://www.ebay.com/itm/123",
                  "condition": "Used",
                  "price": "${'$'}249.95",
                  "extracted_price": 249.95$sold
                }
              ]
            }
            """.trimIndent()
    }

    @Test
    fun `google response keeps marketplace price without claiming a sale`() {
        val response =
            """
            {
              "organic_results": [
                {
                  "title": "Grandfather clock listing",
                  "link": "https://www.mercari.com/us/item/m123/",
                  "price": "${'$'}175.00"
                }
              ]
            }
            """.trimIndent()

        val result = parseSearchApiResponse(response, limit = 8, soldIntent = false).single()

        assertEquals("mercari", result.platformKey)
        assertEquals(175.0, result.price ?: 0.0, 0.001)
        assertEquals(null, result.sold)
    }
}
