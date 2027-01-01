package com.twobits.hoardr.domain

import com.twobits.items.ItemType
import com.twobits.items.ItemTypes
import com.twobits.items.TextModel

/** A type the agent drafted, with its note and anything the app's checks found wrong. */
data class TypeProposal(
    val type: ItemType?,
    val note: String,
    val problems: List<String>,
    /** Set when the draft changes an existing type rather than making a new one. */
    val changes: String? = null,
)

/**
 * Drafts an item type from what the person collects (doc "How the agent sets up a type"). It sees
 * the types that exist, so it reuses or extends one before making a new one. Its draft is only a
 * proposal: the app checks it and shows it as a card, and nothing is saved until the person taps
 * Create. A change to an existing type may only add fields or relabel them, never drop one.
 */
class TypeAgent(
    private val model: TextModel,
) {
    suspend fun propose(
        description: String,
        existing: List<ItemType>,
    ): TypeProposal {
        val reply = model.complete(INSTRUCTIONS, prompt(description, existing), emptyList(), MAX_TOKENS)
        return parse(reply, existing)
    }

    companion object {
        private const val MAX_TOKENS = 2_000
        private const val MAX_NOTE = 240

        internal val INSTRUCTIONS =
            """
            You set up item types for a collection app. An item type is JSON:
            {"schema":1,"id":"snake_case","name":"...","icon":"...","fields":[{"key":"snake_case","label":"...",
            "kind":"text|number|money|date|choice|yesno|scale|barcode|photo|location|link","unit":"","required":false,
            "choices":[]}],"value":{"match":[["field","field"]],"sources":["sold_listings"],"refresh_days":180},
            "capture":["photo","barcode","shelf_photo","manual"],"views":[{"kind":"table|gallery|grouped","group_by":"field",
            "sort":"field","totals":["value"]}],"read_hints":"what to read off a photo"}
            Every item already has name, value, condition, photos, notes and quantity: don't add those as fields.
            Reuse or extend an existing type when one fits. Add a field only when it matters for finding, sorting or valuing.
            Answer with JSON only: {"note":"one sentence on what you made and why","type":{...}}
            To extend an existing type, return it with the same id and its fields kept, with new fields added.
            """.trimIndent()

        internal fun prompt(
            description: String,
            existing: List<ItemType>,
        ): String =
            buildString {
                appendLine("Existing types:")
                existing.forEach { type -> appendLine("- ${type.id} (${type.name}): " + type.fields.joinToString { "${it.key}:${it.kind}" }) }
                appendLine()
                appendLine("The person says: ${description.take(1_000)}")
            }

        internal fun parse(
            reply: String,
            existing: List<ItemType>,
        ): TypeProposal {
            val start = reply.indexOf('{')
            val end = reply.lastIndexOf('}')
            if (start < 0 || end <= start) return TypeProposal(null, "", listOf("the reply had no type in it"))
            val root =
                runCatching {
                    kotlinx.serialization.json.Json
                        .parseToJsonElement(reply.substring(start, end + 1))
                }.getOrNull() as? kotlinx.serialization.json.JsonObject
                    ?: return TypeProposal(null, "", listOf("the reply wasn't JSON"))
            val note = (root["note"] as? kotlinx.serialization.json.JsonPrimitive)?.content.orEmpty().take(MAX_NOTE)
            val typeJson = root["type"]?.toString() ?: return TypeProposal(null, note, listOf("the reply had no type in it"))
            val type = runCatching { ItemTypes.parse(typeJson) }.getOrNull() ?: return TypeProposal(null, note, listOf("the type couldn't be read"))
            val old = existing.firstOrNull { it.id == type.id }
            val problems = ItemTypes.problems(type) + (old?.let { ItemTypes.losses(it, type) } ?: emptyList())
            val changes =
                old?.let {
                    val added = type.fields.filter { field -> it.field(field.key) == null }
                    if (added.isEmpty()) "no new fields" else "adds " + added.joinToString { field -> field.label }
                }
            return TypeProposal(type, note, problems, changes)
        }
    }
}
