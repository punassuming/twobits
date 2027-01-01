package com.twobits.hoardr.domain

import com.twobits.hoardr.data.HoardItem
import com.twobits.items.Csv
import com.twobits.items.ItemType
import com.twobits.items.ItemTypes
import java.io.File
import java.io.OutputStream
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Every item as one CSV: type, name, each type's fields as columns, condition, location, value. */
fun collectionCsv(
    items: List<HoardItem>,
    types: List<ItemType>,
): String {
    val byId = types.associateBy { it.id }
    val fieldKeys = types.flatMap { type -> type.fields.map { it.key to it.label } }.distinctBy { it.first }
    val header = listOf("Type", "Name") + fieldKeys.map { it.second } + listOf("Condition", "Quantity", "Location", "Value", "Valued by")
    val rows =
        items.map { item ->
            val fields = item.fields()
            listOf(byId[item.typeId]?.name ?: item.typeId, item.name) +
                fieldKeys.map { fields[it.first].orEmpty() } +
                listOf(item.condition, item.quantity.toString(), item.location, item.value?.let { "%.2f".format(Locale.US, it) }.orEmpty(), item.valueBasis)
        }
    return Csv.table(header, rows)
}

/**
 * An Obsidian vault as a zip: one Markdown note per item with its fields as properties, a .base
 * file per type that shows them as a table, and the type definitions so the types travel too.
 */
fun writeObsidianVault(
    items: List<HoardItem>,
    types: List<ItemType>,
    out: OutputStream,
    includePhotos: Boolean = true,
) {
    val byId = types.associateBy { it.id }
    ZipOutputStream(out).use { zip ->
        fun put(
            path: String,
            text: String,
        ) {
            zip.putNextEntry(ZipEntry(path))
            zip.write(text.toByteArray())
            zip.closeEntry()
        }
        val used = mutableSetOf<String>()
        items.forEach { item ->
            val type = byId[item.typeId]
            val folder = safeName(type?.name ?: item.typeId)
            var name = safeName(item.name).ifBlank { "Item ${item.id}" }
            while (!used.add("$folder/$name")) name += " (${item.id})"
            val photoLinks =
                if (includePhotos) {
                    item.photos().mapIndexedNotNull { i, path ->
                        val file = File(path)
                        if (!file.exists()) return@mapIndexedNotNull null
                        val target = "$folder/attachments/${item.id}-${i + 1}.jpg"
                        zip.putNextEntry(ZipEntry(target))
                        file.inputStream().use { it.copyTo(zip) }
                        zip.closeEntry()
                        "![[${item.id}-${i + 1}.jpg]]"
                    }
                } else {
                    emptyList()
                }
            put("$folder/$name.md", note(item, type, photoLinks))
        }
        types.filter { type -> items.any { it.typeId == type.id } }.forEach { type ->
            put("${safeName(type.name)}/${safeName(type.name)}.base", base(type))
            put("_types/${type.id}.json", ItemTypes.encode(type))
        }
    }
}

internal fun note(
    item: HoardItem,
    type: ItemType?,
    photoLinks: List<String>,
): String =
    buildString {
        appendLine("---")
        appendLine("type: ${yaml(type?.name ?: item.typeId)}")
        item.fields().forEach { (key, value) -> appendLine("$key: ${yaml(value)}") }
        if (item.condition.isNotBlank()) appendLine("condition: ${yaml(item.condition)}")
        if (item.location.isNotBlank()) appendLine("location: ${yaml(item.location)}")
        if (item.quantity > 1) appendLine("quantity: ${item.quantity}")
        item.value?.let { appendLine("value: ${"%.2f".format(Locale.US, it)}") }
        if (item.valueBasis.isNotBlank()) appendLine("valued_by: ${yaml(item.valueBasis)}")
        appendLine("tags: [hoardr]")
        appendLine("---")
        appendLine()
        appendLine("# ${item.name}")
        if (item.notes.isNotBlank()) {
            appendLine()
            appendLine(item.notes)
        }
        photoLinks.forEach {
            appendLine()
            appendLine(it)
        }
    }

internal fun base(type: ItemType): String =
    buildString {
        appendLine("filters:")
        appendLine("  and:")
        appendLine("    - file.inFolder(\"${safeName(type.name)}\")")
        appendLine("views:")
        appendLine("  - type: table")
        appendLine("    name: ${yaml(type.name)}")
        appendLine("    order:")
        appendLine("      - file.name")
        type.fields.forEach { appendLine("      - note.${it.key}") }
        appendLine("      - note.value")
        type.views
            .firstOrNull()
            ?.groupBy
            ?.takeIf { it.isNotBlank() }
            ?.let {
                appendLine("    groupBy:")
                appendLine("      property: note.$it")
            }
    }

private fun yaml(value: String): String = "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " ") + "\""

private fun safeName(name: String): String =
    name
        .replace(Regex("[\\\\/:*?\"<>|#^\\[\\]]"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()
        .take(80)
