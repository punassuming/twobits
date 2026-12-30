package com.twobits.agent

import com.google.gson.JsonObject

/**
 * Hard caps for one run. When any cap is reached the harness gives the model one last turn in
 * which it may only call `finish`, with the evidence it already has.
 */
data class AgentBudget(
    val maxTurns: Int = 8,
    val maxToolCalls: Int = 12,
    val maxPageReads: Int = 4,
    val maxCostUsd: Double = 0.06,
    val maxDurationMs: Long = 90_000L,
    /** Tool calls from one turn that run at the same time. */
    val maxParallel: Int = 4,
)

/** What kind of step a [TraceStep] records. */
enum class StepKind { SEED, MODEL, TOOL, VERDICT, FINISH, LIMIT, ERROR }

/** One line of the run's "How I checked" record. */
data class TraceStep(
    val kind: StepKind,
    val label: String,
    val costUsd: Double = 0.0,
    val durationMs: Long = 0L,
    val failed: Boolean = false,
)

/** Why a run ended. */
enum class StopReason {
    /** The model called `finish` on its own. */
    FINISHED,

    /** A cap was hit and the model called `finish` on the forced last turn. */
    FINISHED_AT_LIMIT,

    /** The model never called `finish`, even on the forced last turn. */
    NO_FINISH,

    /** A model call failed; callers fall back to the fixed pipeline. */
    MODEL_ERROR,
}

/** Everything a run produced. [finish] holds the `finish` arguments when the run finished. */
data class AgentRunResult(
    val stopReason: StopReason,
    val finish: JsonObject?,
    val evidence: EvidenceStore,
    val trace: List<TraceStep>,
    val costUsd: Double,
    val modelTurns: Int,
    val toolCalls: Int,
    val pageReads: Int,
    val durationMs: Long,
    val error: Throwable? = null,
    /** Tokens across every model turn of the run. */
    val inputTokens: Int = 0,
    val outputTokens: Int = 0,
    /** How many times each tool ran (calls refused by a cap are not counted). */
    val toolCallsByName: Map<String, Int> = emptyMap(),
) {
    val finished: Boolean get() = stopReason == StopReason.FINISHED || stopReason == StopReason.FINISHED_AT_LIMIT
}

/** The inputs of one run. Seed evidence goes into [evidence] before the run starts. */
data class AgentRunRequest(
    val systemPrompt: String,
    val userMessage: String,
    val tools: List<AgentTool>,
    /** The schema of the `finish` call, which is the agent's structured answer. */
    val finishSpec: ToolSpec,
    val budget: AgentBudget = AgentBudget(),
    val modelPrice: ModelPrice,
    val evidence: EvidenceStore = EvidenceStore(),
    /** Steps that happened before the loop, such as the seed searches, for the trace. */
    val seedTrace: List<TraceStep> = emptyList(),
    /** Cost already spent before the loop (seed searches), counted against the cap. */
    val seedCostUsd: Double = 0.0,
    /**
     * Earlier turns of the same conversation, oldest first, so a follow-up ("and who owns that?")
     * reads in context. A new conversation passes none.
     */
    val history: List<ChatTurn> = emptyList(),
    /**
     * True for a price research run, whose model judges results with `record_evidence` (match,
     * near match or reject, with a price). Off for other runs, such as Scrybe's Ask, which were
     * offered that price tool though they had no use for it.
     */
    val judgesEvidence: Boolean = false,
)

/** One earlier turn of a conversation: what the user asked, or what the agent answered. */
data class ChatTurn(
    val role: Role,
    val text: String,
) {
    enum class Role { USER, ASSISTANT }
}

/**
 * The first user message of a run: [message] alone, or the earlier [history] and then it, so the
 * model sees the conversation so far without each adapter having to replay it.
 */
fun userMessageWithHistory(
    message: String,
    history: List<ChatTurn>,
): String {
    if (history.isEmpty()) return message
    val earlier =
        history.joinToString("\n\n") { turn ->
            val who = if (turn.role == ChatTurn.Role.USER) "User" else "You answered"
            "$who: ${turn.text.trim()}"
        }
    return "Earlier in this conversation:\n\n$earlier\n\nThe user's new message, which is the one to answer:\n\n$message"
}

/**
 * Something that happened during a run, for callers that log each call (the Shelf Snap debug
 * log does). Sent from the harness's coroutine; tool events can arrive from parallel calls.
 */
sealed interface AgentEvent {
    /** One model call, finished or failed ([error] set). */
    data class ModelCall(
        val turn: Int,
        val usage: ModelUsage,
        val costUsd: Double,
        val durationMs: Long,
        val toolNames: List<String>,
        val error: Throwable? = null,
    ) : AgentEvent

    /** One tool run. [message] is the failure reason when [failed]. */
    data class ToolRun(
        val tool: String,
        val providerKey: String?,
        val summary: String,
        val costUsd: Double,
        val durationMs: Long,
        val failed: Boolean,
        val message: String? = null,
    ) : AgentEvent
}
