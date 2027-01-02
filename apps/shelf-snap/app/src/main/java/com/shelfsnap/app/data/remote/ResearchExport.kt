package com.shelfsnap.app.data.remote

import com.google.gson.GsonBuilder
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.shelfsnap.app.data.model.Item
import com.twobits.debuglog.DebugLogEntry
import com.twobits.debuglog.DebugLogEntryType

/**
 * Everything one research run kept, as one JSON file to share from Debug info (Rich, Dec 26): the
 * item as researched, the saved research (searches, every page opened and how it read, the
 * listings used and set aside with why, the steps and usage), the tray as it stands, and the app's
 * log lines from the run. Keys and passwords never go in: the log holds none, and settings aren't
 * part of it.
 */
internal fun researchExportJson(
    item: Item,
    log: List<DebugLogEntry>,
    exportedAt: Long = System.currentTimeMillis(),
    /** The app installed when exporting; the research's own debug says which version ran it. */
    appVersion: String = com.shelfsnap.app.BuildConfig.VERSION_NAME,
): String {
    val research = item.marketResearch
    val gson = GsonBuilder().setPrettyPrinting().serializeSpecialFloatingPointValues().create()
    val root = JsonObject()
    root.addProperty("exportedAt", exportedAt)
    root.addProperty("appVersion", appVersion)
    root.add(
        "item",
        JsonObject().apply {
            addProperty("id", item.id)
            addProperty("title", item.title)
            addProperty("category", item.category)
            addProperty("brand", item.brand)
            addProperty("model", item.model)
            addProperty("description", item.description)
            addProperty("condition", item.condition.name)
        },
    )
    root.add("research", gson.toJsonTree(research))
    root.add("tray", gson.toJsonTree(trayTabsFor(research)))
    root.add("log", JsonArray().apply { runLog(log, research.retrievedAt, research.debug?.totalMs ?: 0L).forEach { add(logLine(it)) } })
    return gson.toJson(root)
}

/**
 * One log line with its field names spelled out: release builds rename the log entry's fields
 * and the log store writes them with its own serializer, so reflection would export renamed
 * keys (Codex on #258).
 */
private fun logLine(entry: DebugLogEntry): JsonObject =
    JsonObject().apply {
        addProperty("timestampMs", entry.timestampMs)
        addProperty("type", entry.type.name)
        addProperty("op", entry.op)
        addProperty("startMarker", entry.startMarker)
        addProperty("endpoint", entry.endpoint)
        addProperty("model", entry.model)
        addProperty("requestSummary", entry.requestSummary)
        addProperty("success", entry.success)
        addProperty("httpStatus", entry.httpStatus)
        addProperty("responseSnippet", entry.responseSnippet)
        addProperty("durationMs", entry.durationMs)
        addProperty("message", entry.message)
    }

/** The log lines written during the run: from its start to a minute after it saved. */
internal fun runLog(
    log: List<DebugLogEntry>,
    retrievedAt: Long,
    totalMs: Long,
): List<DebugLogEntry> {
    if (retrievedAt <= 0L) return emptyList()
    val from = retrievedAt - totalMs - LOG_MARGIN_MS
    val to = retrievedAt + LOG_MARGIN_MS
    return log.filter { it.timestampMs in from..to && it.type != DebugLogEntryType.CRASH }
}

private const val LOG_MARGIN_MS = 60_000L
