package com.twobits.agent

import com.google.gson.JsonElement
import com.google.gson.JsonObject

/**
 * A tool as the model sees it: a name, a one-line description and a JSON schema for its
 * arguments. Written once and rendered for each model provider by its adapter.
 */
data class ToolSpec(
    val name: String,
    val description: String,
    val parameters: JsonObject,
)

/** What one tool call came back with. */
sealed class ToolOutcome {
    /** [result] goes back to the model; [summary] is the plain line shown in the run trace. */
    data class Ok(
        val result: JsonElement,
        val summary: String,
    ) : ToolOutcome()

    /**
     * The call wasn't made because it couldn't help (say, a link with no page behind it). Unlike
     * [Failed], it costs nothing, gives back its call and page-read slots, and doesn't count
     * against the provider.
     */
    data class Skipped(
        val message: String,
    ) : ToolOutcome()

    /** The model is told the call failed so it can try another tool or query. */
    data class Failed(
        val message: String,
        val retryable: Boolean = true,
    ) : ToolOutcome()
}

/** What a tool can reach while it runs: the run's evidence and a progress line for the UI. */
class ToolContext(
    val evidence: EvidenceStore,
    val progress: (String) -> Unit = {},
)

/**
 * A read-only tool the harness can run for the model. Tools never act on anything outside the
 * app (no posting, buying or messaging), so a hostile web page can at worst skew evidence that
 * code still checks.
 */
interface AgentTool {
    val spec: ToolSpec

    /** Which outside provider this call depends on; two failures in a run turn that provider off. */
    val providerKey: String? get() = null

    /** Estimated cost of one call in USD, counted against the run's cost cap. */
    val costUsd: Double get() = 0.0

    /** True when a call counts against the run's page-read cap. */
    val countsAsPageRead: Boolean get() = false

    /** A short progress line for this call, e.g. "Searching Mercari for 'Instant Pot Duo'". */
    fun progressLabel(args: JsonObject): String = spec.name

    suspend fun call(
        args: JsonObject,
        context: ToolContext,
    ): ToolOutcome
}

/** Small helpers for building JSON schemas without a schema library. */
object Schema {
    fun obj(
        properties: Map<String, JsonObject>,
        required: List<String> = emptyList(),
    ): JsonObject =
        JsonObject().apply {
            addProperty("type", "object")
            add("properties", JsonObject().apply { properties.forEach { (name, schema) -> add(name, schema) } })
            add(
                "required",
                com.google.gson
                    .JsonArray()
                    .apply { required.forEach { add(it) } },
            )
            addProperty("additionalProperties", false)
        }

    fun string(
        description: String,
        enum: List<String> = emptyList(),
    ): JsonObject =
        JsonObject().apply {
            addProperty("type", "string")
            addProperty("description", description)
            if (enum.isNotEmpty()) {
                add(
                    "enum",
                    com.google.gson
                        .JsonArray()
                        .apply { enum.forEach { add(it) } },
                )
            }
        }

    fun number(description: String): JsonObject =
        JsonObject().apply {
            addProperty("type", "number")
            addProperty("description", description)
        }

    fun integer(description: String): JsonObject =
        JsonObject().apply {
            addProperty("type", "integer")
            addProperty("description", description)
        }

    fun array(
        items: JsonObject,
        description: String,
    ): JsonObject =
        JsonObject().apply {
            addProperty("type", "array")
            addProperty("description", description)
            add("items", items)
        }
}

/** Reads a string argument, or null when it is missing or not a string. */
fun JsonObject.stringArg(name: String): String? =
    get(name)
        ?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }
        ?.asString
        ?.trim()
        ?.takeIf { it.isNotEmpty() }
