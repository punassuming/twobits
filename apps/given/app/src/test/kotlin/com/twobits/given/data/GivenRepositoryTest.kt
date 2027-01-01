package com.twobits.given.data

import com.twobits.given.data.GivenRepository.Companion.parseReceipt
import com.twobits.given.data.GivenRepository.Companion.toGivenItem
import com.twobits.items.ItemCondition
import com.twobits.items.ReadItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class GivenRepositoryTest {
    @Test
    fun `a receipt's charity, date and words are read, and a bad date is left empty`() {
        val facts = parseReceipt("""```json {"charity":"Valley Thrift","date":"2026-12-27","says":"3 bags clothing, 1 box housewares"} ```""")!!
        assertEquals("Valley Thrift", facts.charity)
        assertEquals(LocalDate.of(2026, 12, 27), facts.date)
        assertEquals("3 bags clothing, 1 box housewares", facts.says)
        assertNull(parseReceipt("""{"charity":"Valley","date":"Dec 27"}""")!!.date)
        assertNull(parseReceipt("no receipt here"))
    }

    @Test
    fun `a read item becomes a donated item at the middle of its estimate, good unless told otherwise`() {
        val item = ReadItem(name = "Wool coat", kind = "Clothing", valueLow = 12.0, valueHigh = 24.5, valueBasis = "thrift prices").toGivenItem(7, "/p.jpg", 3)
        assertEquals("clothing", item.category)
        assertEquals(ItemCondition.GOOD.wireId, item.condition)
        assertEquals(18.25, item.valueEach, 0.0)
        assertEquals(3, item.bag)
        assertEquals(7L, item.dropOffId)
        val worn = ReadItem(name = "Shoes", kind = "footwear", condition = ItemCondition.POOR).toGivenItem(7, "", 1)
        assertEquals("poor", worn.condition)
        assertEquals("clothing", worn.category)
        assertEquals(0.0, worn.valueEach, 0.0)
    }
}
