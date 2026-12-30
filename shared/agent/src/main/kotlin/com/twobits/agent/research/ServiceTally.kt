package com.twobits.agent.research

/** What one service did in a run: its calls, the ones that failed, and the tokens a model used. */
data class ServiceCount(
    val name: String,
    val calls: Int,
    val failedCalls: Int = 0,
    val inputTokens: Int = 0,
    val outputTokens: Int = 0,
)

/**
 * Counts calls and tokens per service across one run, in the order each service was first used,
 * so a run's debug export can show everything it used: model turns, searches and page reads.
 * Thread-safe, because tools run in parallel.
 */
class ServiceTally {
    private val lock = Any()
    private val byName = linkedMapOf<String, ServiceCount>()

    fun add(
        name: String,
        calls: Int = 1,
        failed: Int = 0,
        inputTokens: Int = 0,
        outputTokens: Int = 0,
    ) {
        if (calls <= 0) return
        synchronized(lock) {
            val old = byName[name] ?: ServiceCount(name, 0)
            byName[name] =
                old.copy(
                    calls = old.calls + calls,
                    failedCalls = old.failedCalls + failed,
                    inputTokens = old.inputTokens + inputTokens,
                    outputTokens = old.outputTokens + outputTokens,
                )
        }
    }

    fun list(): List<ServiceCount> = synchronized(lock) { byName.values.toList() }
}
