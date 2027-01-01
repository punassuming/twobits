package com.twobits.given.domain

import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import com.twobits.given.data.DropOffWithItems
import com.twobits.items.Csv
import com.twobits.items.DonationCategory
import com.twobits.items.ItemCondition
import com.twobits.items.Money
import java.io.OutputStream
import java.time.LocalDate

/** The year's items as CSV: one row per item, with its drop-off, condition, value and basis. */
fun reportCsv(dropOffs: List<DropOffWithItems>): String {
    val rows =
        dropOffs.sortedBy { it.dropOff.epochDay }.flatMap { entry ->
            entry.items.map { item ->
                listOf(
                    LocalDate.ofEpochDay(entry.dropOff.epochDay).toString(),
                    entry.dropOff.charity,
                    item.name,
                    DonationCategory.fromWireId(item.category).label,
                    (ItemCondition.fromWireId(item.condition) ?: ItemCondition.GOOD).label,
                    item.quantity.toString(),
                    "%.2f".format(java.util.Locale.US, item.valueEach),
                    "%.2f".format(java.util.Locale.US, countedValue(item)),
                    item.valueBasis,
                    if (entry.dropOff.receiptPhoto.isNotBlank()) "yes" else "no",
                )
            }
        }
    return Csv.table(
        listOf("Date", "Charity", "Item", "Category", "Condition", "Quantity", "Value each", "Counted value", "Valued by", "Receipt saved"),
        rows,
    )
}

/**
 * The year-end report as a PDF: the drop-off table, totals and the IRS checks, on US Letter
 * pages. The photos stay in the app and the CSV; this is the page a tax preparer reads.
 */
fun writeReportPdf(
    report: YearReport,
    out: OutputStream,
    preparedOn: LocalDate = LocalDate.now(),
) {
    val pdf = PdfDocument()
    val writer = PdfWriter(pdf)
    writer.title("Noncash donations, ${report.year}")
    writer.line("For your tax records · prepared $preparedOn", small = true)
    writer.gap()
    writer.row(listOf("Charity · date", "Items", "Valued by", "Value"), bold = true)
    report.lines.sortedBy { it.epochDay }.forEach { line ->
        writer.row(listOf("${line.charity.ifBlank { "No charity" }} · ${LocalDate.ofEpochDay(line.epochDay)}", line.itemCount.toString(), line.valuedBy, Money.format(line.value)))
    }
    writer.row(listOf("Total", report.itemCount.toString(), "", Money.format(report.goodsTotal)), bold = true)
    if (report.cashTotal > 0.0) writer.line("Cash gifts logged: ${Money.format(report.cashTotal)}")
    writer.gap()
    writer.line("What the IRS asks for", bold = true)
    report.checks.forEach { writer.line((if (it.ok) "✓ " else "! ") + it.text) }
    writer.gap()
    writer.line(NOT_TAX_ADVICE, small = true)
    writer.line(RULES_2026, small = true)
    writer.finish()
    pdf.writeTo(out)
    pdf.close()
}

/** Lays text out down US Letter pages, starting a new page when one fills. */
private class PdfWriter(
    private val pdf: PdfDocument,
) {
    private var pageNumber = 0
    private var page: PdfDocument.Page? = null
    private var y = 0f
    private val regular = Paint().apply { textSize = BODY }
    private val bold =
        Paint().apply {
            textSize = BODY
            typeface = Typeface.DEFAULT_BOLD
        }
    private val small = Paint().apply { textSize = SMALL }
    private val heading =
        Paint().apply {
            textSize = TITLE
            typeface = Typeface.DEFAULT_BOLD
        }

    private fun canvas() = (page ?: newPage()).canvas

    private fun newPage(): PdfDocument.Page {
        page?.let { pdf.finishPage(it) }
        pageNumber++
        return pdf.startPage(PdfDocument.PageInfo.Builder(WIDTH, HEIGHT, pageNumber).create()).also {
            page = it
            y = MARGIN
        }
    }

    private fun room(height: Float) {
        if (page == null || y + height > HEIGHT - MARGIN) newPage()
    }

    fun title(text: String) {
        room(TITLE * 2)
        y += TITLE
        canvas().drawText(text, MARGIN, y, heading)
        y += TITLE / 2
    }

    fun line(
        text: String,
        bold: Boolean = false,
        small: Boolean = false,
    ) {
        val paint =
            if (bold) {
                this.bold
            } else if (small) {
                this.small
            } else {
                regular
            }
        wrap(text, paint, WIDTH - 2 * MARGIN).forEach { part ->
            room(paint.textSize * LINE)
            y += paint.textSize * LINE
            canvas().drawText(part, MARGIN, y, paint)
        }
    }

    fun row(
        cells: List<String>,
        bold: Boolean = false,
    ) {
        val paint = if (bold) this.bold else regular
        room(paint.textSize * LINE)
        y += paint.textSize * LINE
        val columns = listOf(MARGIN, MARGIN + 300f, MARGIN + 350f, MARGIN + 450f)
        cells.forEachIndexed { i, cell ->
            val width = (columns.getOrNull(i + 1) ?: (WIDTH - MARGIN)) - columns[i] - 6f
            canvas().drawText(clip(cell, paint, width), columns[i], y, paint)
        }
    }

    fun gap() {
        y += BODY
    }

    fun finish() {
        page?.let { pdf.finishPage(it) }
        page = null
    }

    private fun clip(
        text: String,
        paint: Paint,
        width: Float,
    ): String {
        if (paint.measureText(text) <= width) return text
        var end = text.length
        while (end > 1 && paint.measureText(text.substring(0, end) + "…") > width) end--
        return text.substring(0, end) + "…"
    }

    private fun wrap(
        text: String,
        paint: Paint,
        width: Float,
    ): List<String> {
        val lines = mutableListOf<String>()
        var current = ""
        text.split(' ').forEach { word ->
            val next = if (current.isEmpty()) word else "$current $word"
            if (paint.measureText(next) > width && current.isNotEmpty()) {
                lines += current
                current = word
            } else {
                current = next
            }
        }
        if (current.isNotEmpty()) lines += current
        return lines
    }

    private companion object {
        const val WIDTH = 612
        const val HEIGHT = 792
        const val MARGIN = 48f
        const val TITLE = 20f
        const val BODY = 11f
        const val SMALL = 9f
        const val LINE = 1.5f
    }
}
