package com.twobits.hoardr.domain

import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import com.twobits.hoardr.data.HoardItem
import com.twobits.items.FieldKind
import com.twobits.items.ItemType
import com.twobits.items.Money
import java.io.OutputStream

/** One room's things, with what they'd cost to replace new and what they'd fetch used. */
data class RoomGroup(
    val room: String,
    val items: List<HoardItem>,
    val replacement: Double,
    val used: Double,
)

/** The type's room field: its first location field, else its location on the item. */
private fun ItemType.roomKey(): String? = fields.firstOrNull { it.kind == FieldKind.LOCATION }?.key

/** The type's replacement-cost field, if it has one ("Replacement cost" on furniture). */
fun ItemType.replacementKey(): String? = fields.firstOrNull { it.kind == FieldKind.MONEY && (it.key.contains("replace") || it.label.contains("replace", true)) }?.key

fun HoardItem.roomIn(type: ItemType?): String = (type?.roomKey()?.let { fields()[it] } ?: location).trim().ifBlank { "No room" }

/** Items of [type] by room, biggest replacement cost first; a missing replacement cost counts as the used value. */
fun rooms(
    items: List<HoardItem>,
    type: ItemType,
): List<RoomGroup> {
    val replaceKey = type.replacementKey()
    return items
        .filter { it.typeId == type.id }
        .groupBy { it.roomIn(type) }
        .map { (room, group) ->
            val each = { item: HoardItem -> item.quantity.coerceAtLeast(1) }
            val used = group.sumOf { (it.value ?: 0.0) * each(it) }
            val replacement = group.sumOf { item -> (replaceKey?.let { money(item.fields()[it]) } ?: item.value ?: 0.0) * each(item) }
            RoomGroup(room, group.sortedByDescending { it.value ?: 0.0 }, replacement, used)
        }.sortedByDescending { it.replacement }
}

/** A money field's value: "$1,650" or "1650" as 1650.0. */
fun money(text: String?): Double? = text?.filter { it.isDigit() || it == '.' }?.toDoubleOrNull()

/** A room-by-room inventory as a PDF, for insurance or a move: each thing, its serial, replacement cost and used value. */
fun writeRoomsPdf(
    title: String,
    groups: List<RoomGroup>,
    type: ItemType,
    out: OutputStream,
) {
    val doc = PdfDocument()
    val head =
        Paint().apply {
            textSize = 18f
            typeface = Typeface.DEFAULT_BOLD
        }
    val sub =
        Paint().apply {
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
        }
    val body = Paint().apply { textSize = 10f }
    val replaceKey = type.replacementKey()
    var pageNumber = 1
    var page = doc.startPage(PdfDocument.PageInfo.Builder(WIDTH, HEIGHT, pageNumber).create())
    var y = TOP

    fun line(
        text: String,
        paint: Paint,
        gap: Float,
    ) {
        if (y + gap > HEIGHT - TOP) {
            doc.finishPage(page)
            pageNumber++
            page = doc.startPage(PdfDocument.PageInfo.Builder(WIDTH, HEIGHT, pageNumber).create())
            y = TOP
        }
        y += gap
        page.canvas.drawText(text, LEFT, y, paint)
    }
    line(title, head, 0f)
    line("To replace new ${Money.format(groups.sumOf { it.replacement })} · used value ${Money.format(groups.sumOf { it.used })}", body, 18f)
    groups.forEach { group ->
        line("${group.room} · ${group.items.size} items · replace ${Money.format(group.replacement)} · used ${Money.format(group.used)}", sub, 24f)
        group.items.forEach { item ->
            val fields = item.fields()
            val serial = fields["serial"]?.takeIf { it.isNotBlank() }?.let { " · serial $it" }.orEmpty()
            val replace = replaceKey?.let { money(fields[it]) }?.let { " · replace ${Money.format(it)}" }.orEmpty()
            val used = item.value?.let { " · used ${Money.format(it)}" }.orEmpty()
            line("${item.name}${if (item.quantity > 1) " × ${item.quantity}" else ""}$serial$replace$used", body, 14f)
        }
    }
    doc.finishPage(page)
    doc.writeTo(out)
    doc.close()
}

private const val WIDTH = 612
private const val HEIGHT = 792
private const val LEFT = 40f
private const val TOP = 48f
