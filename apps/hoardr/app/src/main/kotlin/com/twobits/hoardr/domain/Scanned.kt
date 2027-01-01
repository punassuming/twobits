package com.twobits.hoardr.domain

import com.twobits.appkit.barcode.BarcodeItem
import com.twobits.items.FieldKind
import com.twobits.items.ItemType

/**
 * A barcode's catalogue answer as an item's name and fields for [type]: the artist, author or
 * brand goes in the first of those fields the type has, the format in its choice of format when
 * it matches one, and the code in its barcode field.
 */
fun scannedFields(
    found: BarcodeItem,
    type: ItemType,
): Pair<String, Map<String, String>> {
    val fields = mutableMapOf<String, String>()

    fun put(
        key: String,
        value: String,
    ) {
        if (value.isNotBlank() && type.field(key) != null) fields[key] = value
    }
    put("title", found.title)
    listOf("artist", "author", "maker", "brand").firstOrNull { type.field(it) != null }?.let { put(it, found.by) }
    put("year", found.year)
    type.field("format")?.let { format ->
        val choice = format.choices.firstOrNull { it.equals(found.format, ignoreCase = true) || found.format.contains(it, ignoreCase = true) }
        put("format", choice ?: found.format.takeIf { format.choices.isEmpty() }.orEmpty())
    }
    type.fields.firstOrNull { it.kind == FieldKind.BARCODE }?.let { fields[it.key] = found.code }
    return found.title to fields
}

/** The barcode an item carries in its type's barcode field, if any. */
fun barcodeOf(
    fields: Map<String, String>,
    type: ItemType?,
): String? =
    type
        ?.fields
        ?.firstOrNull { it.kind == FieldKind.BARCODE }
        ?.let { fields[it.key] }
        ?.filter { it.isDigit() }
        ?.takeIf { it.isNotEmpty() }
