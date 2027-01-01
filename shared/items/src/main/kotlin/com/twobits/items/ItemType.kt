package com.twobits.items

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * An item type as data, not code (doc "TwoBits: more bring-your-own-key AI apps", "Item types are
 * data, not code"): each group in Hoardr is one of these, the built-in ones included, so a person
 * can edit them and the agent can propose new ones. Types travel with exports.
 */
@Serializable
data class ItemType(
    val schema: Int = ItemTypes.SCHEMA,
    val id: String,
    val name: String,
    val icon: String = "category",
    val fields: List<FieldDef> = emptyList(),
    val value: ValueSpec? = null,
    val capture: List<String> = listOf(CaptureMode.PHOTO, CaptureMode.MANUAL),
    val views: List<ViewSpec> = listOf(ViewSpec()),
    @SerialName("read_hints") val readHints: String = "",
) {
    fun field(key: String): FieldDef? = fields.firstOrNull { it.key == key }
}

/** One property of an item type: a key, what it shows as, and what kind of value it holds. */
@Serializable
data class FieldDef(
    val key: String,
    val label: String,
    val kind: String = FieldKind.TEXT,
    val unit: String = "",
    val required: Boolean = false,
    val choices: List<String> = emptyList(),
)

/** The kinds a field can be. */
object FieldKind {
    const val TEXT = "text"
    const val NUMBER = "number"
    const val MONEY = "money"
    const val DATE = "date"
    const val CHOICE = "choice"
    const val YES_NO = "yesno"
    const val SCALE = "scale"
    const val BARCODE = "barcode"
    const val PHOTO = "photo"
    const val LOCATION = "location"
    const val LINK = "link"

    val all = setOf(TEXT, NUMBER, MONEY, DATE, CHOICE, YES_NO, SCALE, BARCODE, PHOTO, LOCATION, LINK)
}

/** How an item of this type is added. */
object CaptureMode {
    const val PHOTO = "photo"
    const val BARCODE = "barcode"
    const val SHELF_PHOTO = "shelf_photo"
    const val VIDEO = "video"
    const val MANUAL = "manual"

    val all = setOf(PHOTO, BARCODE, SHELF_PHOTO, VIDEO, MANUAL)
}

/** How an estimate is looked up: the fields to match on, in order, where, and how often. */
@Serializable
data class ValueSpec(
    val match: List<List<String>> = emptyList(),
    val sources: List<String> = emptyList(),
    @SerialName("refresh_days") val refreshDays: Int = 0,
)

/** A way to look at items of a type: table, gallery or grouped, with grouping, sort and totals. */
@Serializable
data class ViewSpec(
    val kind: String = ViewKind.TABLE,
    @SerialName("group_by") val groupBy: String = "",
    val sort: String = "",
    val totals: List<String> = listOf("value"),
)

object ViewKind {
    const val TABLE = "table"
    const val GALLERY = "gallery"
    const val GROUPED = "grouped"

    val all = setOf(TABLE, GALLERY, GROUPED)
}

/** Reading, writing and checking item types. */
object ItemTypes {
    const val SCHEMA = 1

    /** Built-in field keys every item has whatever its type, which a type's fields mustn't reuse. */
    val CORE_KEYS = setOf("name", "value", "condition", "photos", "notes", "quantity")

    private val json =
        Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
            prettyPrint = true
        }

    fun parse(text: String): ItemType = json.decodeFromString(ItemType.serializer(), text)

    fun encode(type: ItemType): String = json.encodeToString(ItemType.serializer(), type)

    /**
     * What's wrong with [type], as the app checks every draft before it shows it: a known schema,
     * unique field keys, known kinds, choices on every choice field, and match fields that exist.
     * Empty when it's fine.
     */
    fun problems(type: ItemType): List<String> {
        val problems = mutableListOf<String>()
        if (type.schema != SCHEMA) problems += "schema ${type.schema} isn't one this app knows"
        if (!type.id.matches(ID_PATTERN)) problems += "the id \"${type.id}\" must be lowercase letters, digits and _"
        if (type.name.isBlank()) problems += "the type has no name"
        val keys = type.fields.map { it.key }
        keys
            .groupBy { it }
            .filterValues { it.size > 1 }
            .keys
            .forEach { problems += "the field key \"$it\" is used twice" }
        type.fields.forEach { field ->
            if (!field.key.matches(ID_PATTERN)) problems += "the field key \"${field.key}\" must be lowercase letters, digits and _"
            if (field.key in CORE_KEYS) problems += "\"${field.key}\" is built in to every item"
            if (field.label.isBlank()) problems += "the field \"${field.key}\" has no label"
            if (field.kind !in FieldKind.all) problems += "the field \"${field.key}\" has an unknown kind \"${field.kind}\""
            if (field.kind == FieldKind.CHOICE && field.choices.isEmpty()) problems += "the choice field \"${field.key}\" has no choices"
        }
        val known = keys.toSet() + CORE_KEYS
        type.value
            ?.match
            ?.flatten()
            ?.filter { it !in known }
            ?.forEach { problems += "the value lookup matches on \"$it\", which isn't a field" }
        type.capture.filter { it !in CaptureMode.all }.forEach { problems += "\"$it\" isn't a way to add items" }
        type.views.forEach { view ->
            if (view.kind !in ViewKind.all) problems += "\"${view.kind}\" isn't a view"
            if (view.groupBy.isNotBlank() && view.groupBy !in known) problems += "the view groups by \"${view.groupBy}\", which isn't a field"
        }
        return problems
    }

    /**
     * What a change from [old] to [new] would lose, as the agent's changes may only add: a field
     * dropped, or a field's kind changed. A renamed field keeps its key, so only labels change.
     */
    fun losses(
        old: ItemType,
        new: ItemType,
    ): List<String> =
        old.fields.mapNotNull { before ->
            val after = new.field(before.key)
            when {
                after == null -> "drops the field \"${before.label}\""
                after.kind != before.kind -> "changes \"${before.label}\" from ${before.kind} to ${after.kind}"
                else -> null
            }
        }

    private val ID_PATTERN = Regex("^[a-z][a-z0-9_]{0,39}$")
}
