package com.twobits.given.domain

import com.twobits.given.data.DropOff
import com.twobits.given.data.DropOffWithItems
import com.twobits.given.data.GivenRepository.Companion.sellsFor
import com.twobits.given.data.ReceiptFacts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class ReceiptMatchTest {
    private fun drop(
        id: Long,
        charity: String,
        day: LocalDate,
        receipt: String = "",
    ) = DropOffWithItems(DropOff(id = id, charity = charity, epochDay = day.toEpochDay(), receiptPhoto = receipt), emptyList())

    @Test
    fun `a receipt matches its charity first, then the nearest date, and skips far-off strangers`() {
        val dec27 = LocalDate.of(2026, 12, 27)
        val drops =
            listOf(
                drop(1, "Eastside Family Thrift", dec27),
                drop(2, "Valley Thrift Store", dec27.minusDays(40)),
                drop(3, "Harbor Hospice Shop", LocalDate.of(2026, 6, 1)),
                drop(4, "", dec27.minusDays(2)),
            )
        val ranked = matchReceipt(ReceiptFacts("Valley Thrift", dec27, "3 bags"), drops).map { it.dropOff.id }
        // Valley by name even 40 days off; then the same-day and near-day drop-offs; Harbor not at all.
        assertEquals(listOf(2L, 1L, 4L), ranked)
        assertEquals(emptyList<Long>(), matchReceipt(ReceiptFacts("", null, ""), drops).map { it.dropOff.id })
    }

    @Test
    fun `a drop-off with no receipt yet wins a tie`() {
        val day = LocalDate.of(2026, 11, 2)
        val drops = listOf(drop(1, "Harbor Hospice Shop", day, receipt = "/r.jpg"), drop(2, "Harbor Hospice Shop", day))
        assertEquals(2L, matchReceipt(ReceiptFacts("Harbor Hospice", day, ""), drops).first().dropOff.id)
    }

    @Test
    fun `a sells-for answer reads as dollars, a range as its middle`() {
        assertEquals(140.0, sellsFor("$140"))
        assertEquals(1650.0, sellsFor("1,650"))
        assertEquals(140.0, sellsFor("about 120-160"))
        assertNull(sellsFor("unknown"))
        assertNull(sellsFor(null))
    }
}
