package com.twobits.hoardr.domain

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import com.twobits.hoardr.data.HoardItem
import java.io.OutputStream

/** The barcode printed on box [number]'s label, and read back when a label is scanned. */
fun boxCode(number: Int): String = "HB-$number"

/** The box number in a scanned label's code, or null when it isn't a Hoardr box label. */
fun boxNumberFrom(code: String): Int? =
    Regex("""^\*?HB-(\d{1,5})\*?$""")
        .find(code.trim().uppercase())
        ?.groupValues
        ?.get(1)
        ?.toIntOrNull()

/**
 * Code 39, the barcode every phone scanner reads, for box labels: each character is nine bars and
 * gaps, three of them wide. Chosen over a QR code because it needs no library to draw.
 */
object Code39 {
    private val PATTERNS =
        mapOf(
            '0' to "000110100",
            '1' to "100100001",
            '2' to "001100001",
            '3' to "101100000",
            '4' to "000110001",
            '5' to "100110000",
            '6' to "001110000",
            '7' to "000100101",
            '8' to "100100100",
            '9' to "001100100",
            'A' to "100001001",
            'B' to "001001001",
            'C' to "101001000",
            'D' to "000011001",
            'E' to "100011000",
            'F' to "001011000",
            'G' to "000001101",
            'H' to "100001100",
            'I' to "001001100",
            'J' to "000011100",
            'K' to "100000011",
            'L' to "001000011",
            'M' to "101000010",
            'N' to "000010011",
            'O' to "100010010",
            'P' to "001010010",
            'Q' to "000000111",
            'R' to "100000110",
            'S' to "001000110",
            'T' to "000010110",
            'U' to "110000001",
            'V' to "011000001",
            'W' to "111000000",
            'X' to "010010001",
            'Y' to "110010000",
            'Z' to "011010000",
            '-' to "010000101",
            '.' to "110000100",
            ' ' to "011000100",
            '*' to "010010100",
        )

    /** Every character's pattern has exactly three wide elements; used by the tests. */
    internal val patterns: Map<Char, String> get() = PATTERNS

    /**
     * The widths of the bars and gaps for [text] with its start and stop characters, in units of a
     * narrow bar, starting with a bar. Characters Code 39 can't show are dropped.
     */
    fun widths(
        text: String,
        wide: Int = WIDE,
    ): List<Int> {
        val chars = "*" + text.uppercase().filter { it in PATTERNS && it != '*' } + "*"
        return chars.flatMapIndexed { index, char ->
            val element = PATTERNS.getValue(char).map { if (it == '1') wide else 1 }
            // A narrow gap separates characters.
            if (index < chars.lastIndex) element + 1 else element
        }
    }

    const val WIDE = 3
}

/** Writes a page of labels for [boxes], eight to a US Letter page: number, room, contents and barcode. */
fun writeBoxLabels(
    boxes: List<HoardItem>,
    out: OutputStream,
) {
    val doc = PdfDocument()
    val big =
        Paint().apply {
            textSize = 34f
            typeface = Typeface.DEFAULT_BOLD
        }
    val small = Paint().apply { textSize = 12f }
    val bar = Paint().apply { style = Paint.Style.FILL }
    boxes.chunked(PER_PAGE).forEachIndexed { pageIndex, pageBoxes ->
        val page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_W, PAGE_H, pageIndex + 1).create())
        pageBoxes.forEachIndexed { i, box ->
            val left = MARGIN + (i % 2) * LABEL_W
            val top = MARGIN + (i / 2) * LABEL_H
            drawLabel(page.canvas, box, left.toFloat(), top.toFloat(), big, small, bar)
        }
        doc.finishPage(page)
    }
    doc.writeTo(out)
    doc.close()
}

private fun drawLabel(
    canvas: Canvas,
    box: HoardItem,
    left: Float,
    top: Float,
    big: Paint,
    small: Paint,
    bar: Paint,
) {
    val fields = box.fields()
    val number = fields["box_number"]?.toIntOrNull() ?: 0
    canvas.drawText("Box $number", left + PAD, top + 40f, big)
    fields["room"]?.takeIf { it.isNotBlank() }?.let { canvas.drawText("Goes to: $it", left + PAD, top + 60f, small) }
    fields["contents"]?.takeIf { it.isNotBlank() }?.let { canvas.drawText(it.take(MAX_CONTENTS), left + PAD, top + 76f, small) }
    var x = left + PAD
    val barTop = top + 90f
    Code39.widths(boxCode(number)).forEachIndexed { i, units ->
        val w = units * NARROW
        if (i % 2 == 0) canvas.drawRect(x, barTop, x + w, barTop + BAR_H, bar)
        x += w
    }
    canvas.drawText(boxCode(number), left + PAD, barTop + BAR_H + 14f, small)
}

private const val PAGE_W = 612
private const val PAGE_H = 792
private const val MARGIN = 36
private const val LABEL_W = 270
private const val LABEL_H = 180
private const val PER_PAGE = 8
private const val PAD = 12f
private const val NARROW = 1.6f
private const val BAR_H = 48f
private const val MAX_CONTENTS = 42
