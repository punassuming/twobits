package com.twobits.hoardr.domain

import com.twobits.hoardr.data.HoardItem
import com.twobits.items.ItemType
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

private val json = Json { ignoreUnknownKeys = true }
private val fieldsSerializer = MapSerializer(String.serializer(), String.serializer())
private val photosSerializer = ListSerializer(String.serializer())

fun HoardItem.fields(): Map<String, String> = runCatching { json.decodeFromString(fieldsSerializer, fieldsJson) }.getOrDefault(emptyMap())

/** The item with photo [index] swapped for [path], e.g. after a crop. */
fun HoardItem.withPhotoAt(
    index: Int,
    path: String,
): HoardItem = copy(photosJson = json.encodeToString(photosSerializer, photos().mapIndexed { i, p -> if (i == index) path else p }))

fun HoardItem.photos(): List<String> = runCatching { json.decodeFromString(photosSerializer, photosJson) }.getOrDefault(emptyList())

fun encodeFields(fields: Map<String, String>): String = json.encodeToString(fieldsSerializer, fields.filterValues { it.isNotBlank() })

fun encodePhotos(photos: List<String>): String = json.encodeToString(photosSerializer, photos)

/** What a group of items is grouped by: the type's own choice, or the person's. */
enum class GroupBy { TYPE, TYPE_FIELD, LOCATION, NONE }

/** One group in the collection: its title, items and totals (design: "CDs · 100 · $1,120 est."). */
data class ItemGroup(
    val title: String,
    val items: List<HoardItem>,
) {
    val count: Int get() = items.sumOf { it.quantity.coerceAtLeast(1) }
    val value: Double get() = items.sumOf { (it.value ?: 0.0) * it.quantity.coerceAtLeast(1) }
    val valued: Int get() = items.count { it.value != null }
}

/** The collection's totals: how many things, in how many types, and their estimated value. */
data class CollectionTotals(
    val count: Int,
    val typeCount: Int,
    val value: Double,
    val valued: Int,
)

fun totals(items: List<HoardItem>): CollectionTotals =
    CollectionTotals(
        count = items.sumOf { it.quantity.coerceAtLeast(1) },
        typeCount = items.map { it.typeId }.distinct().size,
        value = items.sumOf { (it.value ?: 0.0) * it.quantity.coerceAtLeast(1) },
        valued = items.count { it.value != null },
    )

/** True when [query]'s words all appear in the item's name, fields, location or notes. */
fun matches(
    item: HoardItem,
    query: String,
): Boolean {
    val words = query.lowercase().split(' ').filter { it.isNotBlank() }
    if (words.isEmpty()) return true
    val haystack = (listOf(item.name, item.location, item.notes) + item.fields().values).joinToString(" ").lowercase()
    return words.all { it in haystack }
}

/**
 * The items in groups. Grouped by type, each type's items are then grouped by the field its own
 * view names (Music by format, Furniture by room); by location, by where they are.
 */
fun groups(
    items: List<HoardItem>,
    types: List<ItemType>,
    groupBy: GroupBy,
): List<ItemGroup> {
    val byId = types.associateBy { it.id }

    fun typeName(id: String) = byId[id]?.name ?: id
    return when (groupBy) {
        GroupBy.NONE -> listOf(ItemGroup("All", sortItems(items, null)))
        GroupBy.LOCATION ->
            items
                .groupBy { it.location.trim().ifBlank { "No location" } }
                .toSortedMap(compareBy({ it == "No location" }, { it.lowercase() }))
                .map { (where, group) -> ItemGroup(where, sortItems(group, null)) }
        GroupBy.TYPE ->
            items
                .groupBy { it.typeId }
                .entries
                .sortedBy { (id, _) -> types.indexOfFirst { it.id == id }.let { if (it < 0) Int.MAX_VALUE else it } }
                .map { (id, group) -> ItemGroup(typeName(id), sortItems(group, byId[id])) }
        GroupBy.TYPE_FIELD ->
            items.groupBy { it.typeId }.flatMap { (id, group) ->
                val type = byId[id]
                val key =
                    type
                        ?.views
                        ?.firstOrNull()
                        ?.groupBy
                        .orEmpty()
                if (key.isBlank()) {
                    listOf(ItemGroup(typeName(id), sortItems(group, type)))
                } else {
                    group
                        .groupBy { fieldValue(it, key).ifBlank { "No ${type?.field(key)?.label?.lowercase() ?: key}" } }
                        .toSortedMap()
                        .map { (value, inner) -> ItemGroup("${typeName(id)} · $value", sortItems(inner, type)) }
                }
            }
    }
}

/** An item's value for a field key, core keys (name, location, condition) included. */
fun fieldValue(
    item: HoardItem,
    key: String,
): String =
    when (key) {
        "name" -> item.name
        "location", "room" -> item.fields()[key] ?: item.location
        "condition" -> item.condition
        else -> item.fields()[key].orEmpty()
    }

private fun sortItems(
    items: List<HoardItem>,
    type: ItemType?,
): List<HoardItem> {
    val key =
        type
            ?.views
            ?.firstOrNull()
            ?.sort
            .orEmpty()
    return if (key.isBlank()) {
        items.sortedBy { it.name.lowercase() }
    } else {
        items.sortedWith(compareBy({ fieldValue(it, key).lowercase().ifBlank { "\uFFFF" } }, { it.name.lowercase() }))
    }
}

/**
 * What a value lookup needs: a description to match listings against, and the words to search.
 * The search uses the first of the type's match groups whose fields are all filled in, leaving
 * out a barcode, which marketplaces search poorly; the description keeps every field.
 */
fun factsFor(
    item: HoardItem,
    type: ItemType?,
): com.twobits.appkit.value.ItemFacts {
    val fields = item.fields()
    val named = fields + ("name" to item.name)
    val group =
        type
            ?.value
            ?.match
            .orEmpty()
            .map { keys -> keys.filter { it != "barcode" } }
            .firstOrNull { keys -> keys.isNotEmpty() && keys.all { !named[it].isNullOrBlank() } }
    val words = group?.mapNotNull { named[it] }?.joinToString(" ")?.takeIf { it.isNotBlank() } ?: item.name
    val described =
        listOf(item.name) +
            (type?.fields.orEmpty()).mapNotNull { field -> fields[field.key]?.takeIf { it.isNotBlank() }?.let { "${field.label}: $it" } } +
            listOfNotNull(item.condition.takeIf { it.isNotBlank() }?.let { "Condition: $it" }, type?.name?.let { "Type: $it" })
    return com.twobits.appkit.value
        .ItemFacts(description = described.joinToString("; "), searchWords = words)
}

/** The listings a value came from. */
fun HoardItem.valueSources(): List<com.twobits.appkit.value.MarketListing> = runCatching { json.decodeFromString(com.twobits.appkit.value.ValueLookup.sourcesSerializer, valueSourcesJson) }.getOrDefault(emptyList())

/**
 * The value line for an AI estimate made because no listing matched, with why in a few words, so
 * the item says whether the sites were blocked, found nothing, or had listings that weren't it.
 */
fun noListingsBasis(note: String): String {
    val why =
        note
            .trim()
            .trimEnd('.', ';')
            .take(NO_LISTINGS_WHY_CHARS)
            .trim()
    return if (why.isEmpty()) "AI estimate from the photos; no matching listings found" else "AI estimate from the photos; no matching listings ($why)"
}

private const val NO_LISTINGS_WHY_CHARS = 160
