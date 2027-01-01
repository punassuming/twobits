package com.shelfsnap.app.data.chat

import com.shelfsnap.app.data.model.Condition
import com.shelfsnap.app.data.model.Item
import com.shelfsnap.app.data.model.ListingStatus
import com.shelfsnap.app.data.model.MarketResearch
import com.shelfsnap.app.data.model.PlatformListing
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ItemFieldEditsTest {
    private val item =
        Item(
            id = 7,
            title = "Nintendo Switch",
            brand = "Nintendo",
            model = "",
            condition = Condition.GOOD,
            tags = listOf("console"),
            listings = listOf(PlatformListing("ebay", ListingStatus.DRAFT, 200.0, title = "Nintendo Switch", description = "Works")),
        )

    @Test
    fun `withField sets text and refuses values that don't fit`() {
        assertEquals("OLED", item.withField(ItemField.MODEL, "  OLED ")?.model)
        assertEquals(Condition.FAIR, item.withField(ItemField.CONDITION, "fair")?.condition)
        assertNull(item.withField(ItemField.CONDITION, "like new"))
        assertNull(item.withField(ItemField.QUANTITY, "two"))
        assertNull(item.withField(ItemField.QUANTITY, "0"))
        assertEquals(349.99, item.withField(ItemField.ORIGINAL_PRICE, "$349.99")!!.originalPrice, 0.001)
        assertEquals(0.0, item.withField(ItemField.ORIGINAL_PRICE, "")!!.originalPrice, 0.0)
    }

    @Test
    fun `tags are trimmed, kept once and capped`() {
        assertEquals(listOf("console", "oled"), parseTags(" console, OLED ,, Console, oled"))
        assertEquals(20, parseTags((1..30).joinToString(",") { "t$it" }).size)
    }

    @Test
    fun `diff lists item fields then listing copy`() {
        val after =
            item
                .withField(ItemField.MODEL, "OLED")!!
                .withField(ItemField.COLOR, "White")!!
                .withListingCopy("ebay", "title", "Nintendo Switch OLED White")!!
        val changes = diffItems(item, after)
        assertEquals(listOf("model", "color", "listing:ebay:title"), changes.map { it.key })
        assertEquals("eBay listing title", changes.last().label)
        assertEquals("", changes.first().before)
        assertEquals("OLED", changes.first().after)
    }

    @Test
    fun `listing copy needs an existing listing`() {
        assertNull(item.withListingCopy("poshmark", "title", "x"))
        assertNull(item.withListingCopy("ebay", "price", "x"))
    }

    @Test
    fun `undo puts back each value unless it was edited since`() {
        val after =
            item
                .withField(ItemField.MODEL, "OLED")!!
                .withField(ItemField.CONDITION, "FAIR")!!
                .withField(ItemField.ORIGINAL_PRICE, "349.99")!!
                .withListingCopy("ebay", "description", "Works, small scratch")!!
        val changes = diffItems(item, after)
        // The person typed their own model after the chat changed it.
        val edited = after.copy(model = "OLED 64 GB")
        val undone = undoChanges(edited, changes)
        assertEquals("OLED 64 GB", undone.model)
        assertEquals(Condition.GOOD, undone.condition)
        assertEquals(0.0, undone.originalPrice, 0.0)
        assertEquals("Works", undone.listings.single().description)
    }

    @Test
    fun `research goes out of date only when what the item is changes`() {
        val researched = item.copy(marketResearch = MarketResearch(retrievedAt = 1L))
        val model = listOf(ItemFieldChange("model", "Model", "", "OLED"))
        val color = listOf(ItemFieldChange("color", "Color", "", "White"))
        assertTrue(researchOutOfDate(researched, model))
        assertFalse(researchOutOfDate(researched, color))
        assertFalse(researchOutOfDate(item, model))
    }
}
