package com.twobits.agent.research

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.twobits.agent.AgentRunResult

/** The evidence ids the model cited as matches in its `finish` call, trimmed, in its order. */
fun AgentRunResult.citedMatchIds(): List<String> =
    finish
        ?.getAsJsonArray(MATCHES)
        ?.mapNotNull { it.takeIf { e -> e.isJsonPrimitive }?.asString?.trim() }
        .orEmpty()

/** A copy of [this] finish call with [ids] added to its cited matches, once each. */
fun JsonObject.withCitedMatches(ids: List<String>): JsonObject {
    if (ids.isEmpty()) return this
    val copy = deepCopy()
    val matches = copy.getAsJsonArray(MATCHES) ?: JsonArray().also { copy.add(MATCHES, it) }
    val cited = matches.mapNotNull { it.takeIf { e -> e.isJsonPrimitive }?.asString?.trim() }.toMutableSet()
    ids.forEach { id -> if (cited.add(id)) matches.add(id) }
    return copy
}

/**
 * [this] run with [reads] page reads that code made after the model finished counted in its
 * totals, at [costPerRead] each, and with [nowMatched] added to its cited matches.
 */
fun AgentRunResult.withCodeReads(
    reads: Int,
    costPerRead: Double,
    nowMatched: List<String> = emptyList(),
    readTool: String = READ_PAGE,
): AgentRunResult =
    copy(
        finish = finish?.withCitedMatches(nowMatched),
        toolCalls = toolCalls + reads,
        pageReads = pageReads + reads,
        costUsd = costUsd + reads * costPerRead,
        toolCallsByName = toolCallsByName + (readTool to (toolCallsByName[readTool] ?: 0) + reads),
    )

private const val MATCHES = "matches"
private const val READ_PAGE = "read_page"
