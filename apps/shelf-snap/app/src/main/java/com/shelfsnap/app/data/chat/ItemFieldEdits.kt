package com.shelfsnap.app.data.chat

import com.shelfsnap.app.data.model.Condition
import com.shelfsnap.app.data.model.Item
import com.shelfsnap.app.data.model.Platform
import java.util.Locale

/**
 * One field the item chat changed. [key] names the field (see [ItemField]), and listing copy
 * uses `listing:<platformKey>:title` or `listing:<platformKey>:description`. [before] and
 * [after] are the values as text, so a change can be shown, saved with the chat and undone.
 */
data class ItemFieldChange(
    val key: String,
    val label: String,
    val before: String,
    val after: String,
)

/** The item fields the chat can read and change, with the label each shows under. */
enum class ItemField(
    val key: String,
    val label: String,
) {
    TITLE("title", "Title"),
    BRAND("brand", "Brand"),
    MODEL("model", "Model"),
    CATEGORY("category", "Category"),
    SIZE("size", "Size"),
    COLOR("color", "Color"),
    CONDITION("condition", "Condition"),
    DESCRIPTION("description", "Description"),
    TAGS("tags", "Tags"),
    QUANTITY("quantity", "Quantity"),
    ORIGINAL_PRICE("original_price", "Original price"),
    ;

    companion object {
        fun fromKey(key: String): ItemField? = entries.firstOrNull { it.key == key }
    }
}

/** Fields whose change means the saved price research may be about another item. */
private val IDENTITY_FIELDS = setOf(ItemField.TITLE.key, ItemField.BRAND.key, ItemField.MODEL.key, ItemField.CATEGORY.key)

private const val LISTING_PREFIX = "listing:"
private const val MAX_TEXT_CHARS = 4_000
private const val MAX_TAGS = 20
private const val MAX_QUANTITY = 9_999
private const val MAX_PRICE = 1_000_000.0

/** The text value of [field] on this item, in the form [withField] reads back. */
fun Item.fieldValue(field: ItemField): String =
    when (field) {
        ItemField.TITLE -> title
        ItemField.BRAND -> brand
        ItemField.MODEL -> model
        ItemField.CATEGORY -> category
        ItemField.SIZE -> size
        ItemField.COLOR -> color
        ItemField.CONDITION -> condition.name
        ItemField.DESCRIPTION -> description
        ItemField.TAGS -> tags.joinToString(", ")
        ItemField.QUANTITY -> quantity.toString()
        ItemField.ORIGINAL_PRICE -> if (originalPrice > 0) String.format(Locale.US, "%.2f", originalPrice) else ""
    }

/**
 * This item with [field] set from [value], or null when [value] doesn't fit the field (an
 * unknown condition, a quantity that isn't a whole number). Text is trimmed and capped.
 */
fun Item.withField(
    field: ItemField,
    value: String,
): Item? {
    val text = value.trim().take(MAX_TEXT_CHARS)
    return when (field) {
        ItemField.TITLE -> copy(title = text)
        ItemField.BRAND -> copy(brand = text)
        ItemField.MODEL -> copy(model = text)
        ItemField.CATEGORY -> copy(category = text)
        ItemField.SIZE -> copy(size = text)
        ItemField.COLOR -> copy(color = text)
        ItemField.CONDITION -> Condition.entries.firstOrNull { it.name.equals(text, ignoreCase = true) }?.let { copy(condition = it) }
        ItemField.DESCRIPTION -> copy(description = text)
        ItemField.TAGS -> copy(tags = parseTags(text))
        ItemField.QUANTITY -> text.toIntOrNull()?.takeIf { it in 1..MAX_QUANTITY }?.let { copy(quantity = it) }
        ItemField.ORIGINAL_PRICE ->
            if (text.isEmpty()) {
                copy(originalPrice = 0.0)
            } else {
                text
                    .removePrefix("$")
                    .replace(",", "")
                    .toDoubleOrNull()
                    ?.takeIf { it in 0.0..MAX_PRICE }
                    ?.let { copy(originalPrice = it) }
            }
    }
}

/** Splits a comma list into tags: trimmed and lowercase like the AI's tags, no blanks or repeats, at most 20. */
fun parseTags(text: String): List<String> =
    text
        .split(',')
        .map { it.trim().lowercase() }
        .filter { it.isNotEmpty() }
        .distinct()
        .take(MAX_TAGS)

/** The key of a listing copy field. [part] is `title` or `description`. */
fun listingKey(
    platformKey: String,
    part: String,
): String = "$LISTING_PREFIX$platformKey:$part"

/** This item with one listing's title or description set, or null when there's no such listing. */
fun Item.withListingCopy(
    platformKey: String,
    part: String,
    value: String,
): Item? {
    if (listings.none { it.platformKey == platformKey }) return null
    val text = value.trim().take(MAX_TEXT_CHARS)
    return when (part) {
        "title" -> copy(listings = listings.map { if (it.platformKey == platformKey) it.copy(title = text) else it })
        "description" -> copy(listings = listings.map { if (it.platformKey == platformKey) it.copy(description = text) else it })
        else -> null
    }
}

private fun platformName(platformKey: String): String = Platform.fromKey(platformKey)?.displayName ?: platformKey

/** Every field that differs between [before] and [after], item fields first, then listing copy. */
fun diffItems(
    before: Item,
    after: Item,
): List<ItemFieldChange> {
    val fields =
        ItemField.entries.mapNotNull { field ->
            val old = before.fieldValue(field)
            val new = after.fieldValue(field)
            if (old == new) null else ItemFieldChange(field.key, field.label, old, new)
        }
    val listings =
        after.listings.flatMap { listing ->
            val old = before.listings.firstOrNull { it.platformKey == listing.platformKey }
            val name = platformName(listing.platformKey)
            buildList {
                if (listing.title.orEmpty() != old?.title.orEmpty()) {
                    add(ItemFieldChange(listingKey(listing.platformKey, "title"), "$name listing title", old?.title.orEmpty(), listing.title.orEmpty()))
                }
                if (listing.description.orEmpty() != old?.description.orEmpty()) {
                    add(
                        ItemFieldChange(
                            listingKey(listing.platformKey, "description"),
                            "$name listing description",
                            old?.description.orEmpty(),
                            listing.description.orEmpty(),
                        ),
                    )
                }
            }
        }
    return fields + listings
}

/**
 * Puts back the [before] value of each change. A field the person edited by hand since (its
 * value is no longer the change's [ItemFieldChange.after]) is left as it is, so Undo never
 * throws away later work.
 */
fun undoChanges(
    current: Item,
    changes: List<ItemFieldChange>,
): Item =
    changes.fold(current) { item, change ->
        val field = ItemField.fromKey(change.key)
        when {
            field != null -> if (item.fieldValue(field) == change.after) item.withField(field, change.before) ?: item else item
            change.key.startsWith(LISTING_PREFIX) -> {
                val (platformKey, part) =
                    change.key
                        .removePrefix(LISTING_PREFIX)
                        .split(':', limit = 2)
                        .let { it[0] to it.getOrElse(1) { "" } }
                val listing = item.listings.firstOrNull { it.platformKey == platformKey }
                val now = if (part == "title") listing?.title.orEmpty() else listing?.description.orEmpty()
                if (now == change.after) item.withListingCopy(platformKey, part, change.before) ?: item else item
            }
            else -> item
        }
    }

/** True when [changes] touch what the item is and the item already has price research. */
fun researchOutOfDate(
    item: Item,
    changes: List<ItemFieldChange>,
): Boolean = item.marketResearch.retrievedAt > 0 && changes.any { it.key in IDENTITY_FIELDS }
