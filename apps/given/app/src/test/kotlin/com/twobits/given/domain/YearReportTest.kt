package com.twobits.given.domain

import com.twobits.given.data.DropOff
import com.twobits.given.data.DropOffWithItems
import com.twobits.given.data.GivenItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class YearReportTest {
    private val day = LocalDate.of(2026, 12, 14).toEpochDay()

    private fun item(
        name: String,
        value: Double,
        condition: String = "good",
        category: String = "clothing",
        quantity: Int = 1,
    ) = GivenItem(dropOffId = 1, name = name, category = category, condition = condition, quantity = quantity, valueEach = value, valueBasis = "thrift prices")

    private fun dropOff(
        id: Long,
        items: List<GivenItem>,
        receipt: Boolean = true,
        charity: String = "Eastside Family Thrift",
    ) = DropOffWithItems(DropOff(id = id, charity = charity, epochDay = day, receiptPhoto = if (receipt) "/r.jpg" else ""), items)

    @Test
    fun `worn clothing and household goods count as nothing, other kinds keep their value`() {
        assertEquals(0.0, countedValue(item("Running shoes", 20.0, condition = "poor")), 0.0)
        assertEquals(0.0, countedValue(item("Chipped mugs", 5.0, condition = "poor", category = "household")), 0.0)
        assertEquals(4.0, countedValue(item("Worn paperback", 2.0, condition = "poor", category = "books", quantity = 2)), 0.0)
        assertEquals(15.0, countedValue(item("Jeans", 5.0, quantity = 3)), 0.0)
    }

    @Test
    fun `a year under $500 with receipts needs no form, and says so`() {
        val report = yearReport(2026, listOf(dropOff(1, listOf(item("Wool coat", 18.0), item("Jeans", 5.0, quantity = 3)))))
        assertEquals(33.0, report.goodsTotal, 0.0)
        assertEquals(4, report.itemCount)
        assertEquals(1, report.charityCount)
        assertTrue(report.checks.all { it.ok })
        assertTrue(
            report.checks
                .first()
                .text
                .contains("no Form 8283"),
        )
        assertEquals("Thrift prices", report.lines.single().valuedBy)
    }

    @Test
    fun `over $500 asks for Form 8283, and a missing receipt and acknowledgment are flagged`() {
        val report =
            yearReport(
                2026,
                listOf(
                    dropOff(1, listOf(item("Sofa", 300.0, category = "furniture"))),
                    dropOff(2, listOf(item("Bike", 260.0, category = "other")), receipt = false, charity = "Harbor Hospice Shop"),
                ),
            )
        val texts = report.checks.map { it.text }
        assertTrue(texts.any { it.startsWith("Over $500 in goods: Form 8283 section A") })
        assertTrue(texts.any { it == "1 drop-off has no charity receipt yet" })
        assertTrue(texts.any { it.startsWith("2 gifts of $250 or more need") })
        assertEquals(2, report.charityCount)
    }

    @Test
    fun `a group of similar items over $5,000 needs an appraisal, and a worn item over $500 does too`() {
        val report =
            yearReport(
                2026,
                listOf(dropOff(1, listOf(item("Designer coats", 1_100.0, quantity = 5), item("Vintage dress", 800.0, condition = "poor")))),
            )
        val texts = report.checks.map { it.text }
        assertTrue(texts.any { it.startsWith("Qualified appraisal needed: clothing") })
        assertTrue(texts.any { it.startsWith("1 worn item over $500") })
        assertFalse(report.checks.last().ok)
    }

    @Test
    fun `the CSV has a row per item with its counted value`() {
        val csv = reportCsv(listOf(dropOff(1, listOf(item("Wool coat, women's M", 18.0), item("Shoes", 20.0, condition = "poor")))))
        val rows = csv.trim().split("\r\n")
        assertEquals(3, rows.size)
        assertTrue(rows[1].startsWith("2026-12-14,Eastside Family Thrift,\"Wool coat, women's M\",Clothing,Good,1,18.00,18.00"))
        assertTrue(rows[2].contains(",Worn,1,20.00,0.00,"))
    }
}
