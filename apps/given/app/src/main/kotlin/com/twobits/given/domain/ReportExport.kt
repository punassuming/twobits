package com.twobits.given.domain

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.RectF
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
 * pages, then one section per drop-off with its charity receipt and each item's photo, as the
 * record of what was given. [photo] loads a saved photo scaled down for the page, or null.
 */
private const val RECEIPT_HEIGHT = 420f

// The PDF keeps every picture until it's written, uncompressed, so each is decoded only as large as
// it prints: a thumbnail at about 3x its 56-point size, a receipt sharp enough to read.
private const val THUMB_PX = 170
private const val RECEIPT_PX = 1000

fun writeReportPdf(
    report: YearReport,
    out: OutputStream,
    preparedOn: LocalDate = LocalDate.now(),
    dropOffs: List<DropOffWithItems> = emptyList(),
    photo: (path: String, longSidePx: Int) -> Bitmap? = { _, _ -> null },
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
    dropOffs.filter { it.items.isNotEmpty() || it.dropOff.receiptPhoto.isNotBlank() }.sortedBy { it.dropOff.epochDay }.forEach { entry ->
        writer.pageBreak()
        writer.title("${entry.dropOff.charity.ifBlank { "No charity" }} · ${LocalDate.ofEpochDay(entry.dropOff.epochDay)}")
        if (entry.dropOff.receiptPhoto.isNotBlank()) {
            writer.line("Charity receipt", bold = true)
            photo(entry.dropOff.receiptPhoto, RECEIPT_PX)?.let { writer.image(it, RECEIPT_HEIGHT) } ?: writer.line("(receipt photo missing)", small = true)
        } else {
            writer.line("No charity receipt saved.", small = true)
        }
        writer.gap()
        entry.items.sortedWith(compareBy({ it.bag }, { it.id })).forEach { item ->
            val each = if (item.quantity > 1) " × ${item.quantity}" else ""
            writer.itemRow(
                item.photo.takeIf { it.isNotBlank() }?.let { photo(it, THUMB_PX) },
                "${item.name}$each",
                "Bag ${item.bag} · ${item.condition.replace('_', ' ')} · ${Money.format(countedValue(item))}" +
                    item.valueBasis
                        .takeIf { it.isNotBlank() }
                        ?.let { " · $it" }
                        .orEmpty(),
            )
        }
    }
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

    fun pageBreak() {
        newPage()
    }

    /** A picture scaled to [maxHeight] points tall (and the page's width at most). */
    fun image(
        bitmap: Bitmap,
        maxHeight: Float,
    ) {
        val scale = minOf(maxHeight / bitmap.height, (WIDTH - 2 * MARGIN) / bitmap.width)
        val w = bitmap.width * scale
        val h = bitmap.height * scale
        room(h + BODY)
        canvas().drawBitmap(bitmap, null, RectF(MARGIN, y + BODY / 2, MARGIN + w, y + BODY / 2 + h), null)
        y += h + BODY
    }

    /** One item: a small photo on the left, its name and value beside it. */
    fun itemRow(
        bitmap: Bitmap?,
        name: String,
        detail: String,
    ) {
        room(THUMB + BODY)
        val top = y + BODY / 2
        bitmap?.let {
            val scale = minOf(THUMB / it.width, THUMB / it.height)
            canvas().drawBitmap(it, null, RectF(MARGIN, top, MARGIN + it.width * scale, top + it.height * scale), null)
        }
        val textLeft = MARGIN + THUMB + 10f
        val width = WIDTH - MARGIN - textLeft
        canvas().drawText(clip(name, bold, width), textLeft, top + BODY * LINE, bold)
        canvas().drawText(clip(detail, small, width), textLeft, top + BODY * LINE + SMALL * LINE, small)
        y += THUMB + BODY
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
        const val THUMB = 56f
    }
}
