package com.shelfsnap.app.data.remote

import com.google.gson.GsonBuilder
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
): String {
    val research = item.marketResearch
    val gson = GsonBuilder().setPrettyPrinting().serializeSpecialFloatingPointValues().create()
    val root = JsonObject()
    root.addProperty("exportedAt", exportedAt)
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
    root.add("log", gson.toJsonTree(runLog(log, research.retrievedAt, research.debug?.totalMs ?: 0L)))
    return gson.toJson(root)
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
