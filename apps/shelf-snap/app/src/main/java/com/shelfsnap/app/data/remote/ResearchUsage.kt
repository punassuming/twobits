package com.shelfsnap.app.data.remote

import com.shelfsnap.app.data.model.ServiceUsage
import com.twobits.debuglog.DebugLogEntry
import com.twobits.debuglog.DebugLogEntryType
import java.util.Locale

/**
 * Counts calls and tokens per service across one research run, so the Market tab's Debug info
 * and the debug log can show what the run used. Thread-safe: Deep research runs tools in parallel.
 */
internal class UsageTally {
    private val lock = Any()
    private val byName = linkedMapOf<String, ServiceUsage>()

    fun add(
        name: String,
        calls: Int = 1,
        failed: Int = 0,
        inputTokens: Int = 0,
        outputTokens: Int = 0,
    ) {
        if (calls <= 0) return
        synchronized(lock) {
            val old = byName[name] ?: ServiceUsage(name, 0)
            byName[name] =
                old.copy(
                    calls = old.calls + calls,
                    failedCalls = old.failedCalls + failed,
                    inputTokens = old.inputTokens + inputTokens,
                    outputTokens = old.outputTokens + outputTokens,
                )
        }
    }

    /** Adds the seed searches and page reads that [evidence] made. */
    fun addEvidence(
        evidence: SearchEvidence,
        readerLabel: String?,
    ) {
        evidence.queries.groupBy { it.label }.forEach { (label, queries) ->
            add(label, calls = queries.size, failed = queries.count { it.error != null })
        }
        if (evidence.readAttempts > 0) {
            add(readerLabel ?: "Page reader", calls = evidence.readAttempts)
        }
    }

    fun list(): List<ServiceUsage> = synchronized(lock) { byName.values.toList() }
}

/** One line for the debug log, e.g. `Serper.dev: 5 calls · OpenAI: 1 call, 3,210 tokens in, 512 out`. */
internal fun usageSummary(usage: List<ServiceUsage>): String {
    if (usage.isEmpty()) return "no API calls"
    val total = usage.sumOf { it.calls }
    val parts = usage.joinToString(" · ") { usageLine(it) }
    return "$total API calls: $parts"
}

/** One service's line, as the Market tab's Debug info shows it. */
internal fun usageLine(usage: ServiceUsage): String {
    val calls = "${usage.calls} call${if (usage.calls == 1) "" else "s"}"
    val failed = if (usage.failedCalls > 0) " (${usage.failedCalls} failed)" else ""
    val tokens =
        if (usage.inputTokens + usage.outputTokens > 0) {
            ", ${formatCount(usage.inputTokens)} tokens in, ${formatCount(usage.outputTokens)} out"
        } else {
            ""
        }
    return "${usage.name}: $calls$failed$tokens"
}

private fun formatCount(n: Int): String = String.format(Locale.US, "%,d", n)

/** Token counts from an OpenAI Chat Completions or Responses body; (0, 0) when absent. */
internal fun parseOpenAiUsage(body: String): Pair<Int, Int> {
    val usage =
        runCatching {
            com.google.gson.JsonParser
                .parseString(body)
                .asJsonObject
                .getAsJsonObject("usage")
        }.getOrNull() ?: return 0 to 0

    fun int(vararg keys: String): Int = keys.firstNotNullOfOrNull { k -> usage.get(k)?.takeIf { it.isJsonPrimitive }?.asInt } ?: 0
    return int("input_tokens", "prompt_tokens") to int("output_tokens", "completion_tokens")
}

/** The debug log line that closes a research run with its calls and tokens per service. */
internal fun runSummaryEntry(
    op: String,
    usage: List<ServiceUsage>,
    durationMs: Long,
): DebugLogEntry =
    DebugLogEntry(
        timestampMs = System.currentTimeMillis(),
        type = DebugLogEntryType.SERVICE_CALL,
        op = op,
        requestSummary = usageSummary(usage),
        success = usage.none { it.calls > 0 && it.failedCalls == it.calls },
        durationMs = durationMs,
    )
