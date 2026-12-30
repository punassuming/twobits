package com.twobits.agent

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException

/**
 * The agent loop: the model proposes tool calls, the harness runs them under the run's
 * [AgentBudget], and the run ends when the model calls `finish` or a cap forces it to.
 *
 * The harness never trusts the model with numbers or links. It hands out evidence ids, keeps
 * the model's verdicts, and leaves the final figures to the caller's code, which works only
 * from evidence a tool really returned.
 */
class AgentHarness(
    private val adapter: ModelAdapter,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    suspend fun run(
        request: AgentRunRequest,
        onProgress: (String) -> Unit = {},
        onEvent: (AgentEvent) -> Unit = {},
    ): AgentRunResult {
        val state = RunState(request, clock, onEvent)
        val specs = request.tools.map { it.spec } + listOfNotNull(RECORD_EVIDENCE_SPEC.takeIf { request.judgesEvidence }) + request.finishSpec
        val conversation = adapter.start(request.systemPrompt, userMessageWithHistory(request.userMessage, request.history), specs)
        return try {
            loop(state, conversation, ToolContext(request.evidence, onProgress))
        } catch (e: CancellationException) {
            throw e
        } catch (
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            state.addStep(TraceStep(StepKind.ERROR, "The model call failed (${e.javaClass.simpleName})", failed = true))
            state.result(StopReason.MODEL_ERROR, null, e)
        }
    }

    private suspend fun loop(
        state: RunState,
        conversation: ModelConversation,
        context: ToolContext,
    ): AgentRunResult {
        var nudges = 0
        while (true) {
            val forced = state.capReached()
            if (forced) state.noteLimit()
            val reply = modelTurn(state, conversation, if (forced) ToolChoice.Only(FINISH) else ToolChoice.Auto)
            val finishCall = reply.toolCalls.firstOrNull { it.name == FINISH }
            if (finishCall != null) {
                // Verdicts sent on the same turn as finish still count: they can carry the
                // prices that make the cited listings usable.
                reply.toolCalls
                    .filter { it.name == RECORD_EVIDENCE && state.request.judgesEvidence }
                    .forEach { recordVerdicts(it, state, context.evidence) }
                state.addStep(TraceStep(StepKind.FINISH, "Wrote up the answer"))
                val reason = if (forced) StopReason.FINISHED_AT_LIMIT else StopReason.FINISHED
                return state.result(reason, parseArguments(finishCall.arguments) ?: JsonObject())
            }
            if (forced) return state.result(StopReason.NO_FINISH, null)
            if (reply.toolCalls.isEmpty()) {
                nudges++
                if (nudges >= MAX_NUDGES) state.forceFinish = true
                conversation.addUserNote(NUDGE)
                continue
            }
            conversation.addToolResults(runCalls(reply.toolCalls, state, context))
            // A model that keeps asking for tools whose service is off would spend the run's
            // turns on refusals: a Dec 28 Shelf Snap run did that three turns in a row.
            if (state.refusedTurns >= MAX_REFUSED_TURNS) state.forceFinish = true
        }
    }

    private suspend fun modelTurn(
        state: RunState,
        conversation: ModelConversation,
        choice: ToolChoice,
    ): ModelReply {
        val started = clock()
        val reply =
            try {
                conversation.next(choice)
            } catch (e: CancellationException) {
                throw e
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                state.emit(AgentEvent.ModelCall(state.modelTurns + 1, ModelUsage(), 0.0, clock() - started, emptyList(), e))
                throw e
            }
        val cost = state.request.modelPrice.costOf(reply.usage)
        state.modelTurns++
        state.addCost(cost)
        state.addUsage(reply.usage)
        state.emit(AgentEvent.ModelCall(state.modelTurns, reply.usage, cost, clock() - started, reply.toolCalls.map { it.name }))
        val label =
            when {
                reply.toolCalls.isEmpty() -> "Thought about the evidence"
                else -> "Planned ${reply.toolCalls.size} step${if (reply.toolCalls.size == 1) "" else "s"}"
            }
        state.addStep(TraceStep(StepKind.MODEL, label, costUsd = cost, durationMs = clock() - started))
        return reply
    }

    private suspend fun runCalls(
        calls: List<ToolCall>,
        state: RunState,
        context: ToolContext,
    ): List<Pair<ToolCall, String>> {
        val toolsByName = state.request.tools.associateBy { it.spec.name }
        val outputs = arrayOfNulls<String>(calls.size)
        val scheduled = mutableListOf<Pair<Int, AgentTool>>()
        val offCalls = calls.count { call -> toolsByName[call.name]?.let(state::isProviderOff) == true }
        state.noteTurn(allRefused = offCalls > 0 && offCalls == calls.size)
        calls.forEachIndexed { index, call ->
            val tool = toolsByName[call.name]
            outputs[index] =
                when {
                    call.name == RECORD_EVIDENCE && state.request.judgesEvidence -> recordVerdicts(call, state, context.evidence)
                    call.name == FINISH -> errorJson("finish must be the only call on its turn", retryable = true)
                    tool == null -> errorJson("Unknown tool ${call.name}", retryable = false)
                    else -> state.reserve(tool)?.let { errorJson(it, retryable = false) }
                }
            if (outputs[index] == null && tool != null) scheduled.add(index to tool)
        }
        coroutineScope {
            scheduled
                .chunked(
                    state.request.budget.maxParallel
                        .coerceAtLeast(1),
                ).forEach { chunk ->
                    chunk
                        .map { (index, tool) -> async { index to execute(calls[index], tool, state, context) } }
                        .awaitAll()
                        .forEach { (index, output) -> outputs[index] = output }
                }
        }
        return calls.mapIndexed { index, call -> call to (outputs[index] ?: errorJson("Not run", retryable = false)) }
    }

    private suspend fun execute(
        call: ToolCall,
        tool: AgentTool,
        state: RunState,
        context: ToolContext,
    ): String {
        val args = parseArguments(call.arguments) ?: return errorJson("Arguments were not a JSON object", retryable = true)
        val label = tool.progressLabel(args)
        context.progress(label)
        val started = clock()
        val outcome = callTool(tool, args, context)
        val elapsed = clock() - started
        if (outcome is ToolOutcome.Skipped) {
            state.release(tool)
            return errorJson(outcome.message, retryable = false)
        }
        state.addCost(tool.costUsd)
        state.countTool(tool.spec.name)
        return when (outcome) {
            is ToolOutcome.Ok -> {
                val summary = outcome.summary.ifBlank { label }
                state.addStep(TraceStep(StepKind.TOOL, summary, tool.costUsd, elapsed))
                state.emit(AgentEvent.ToolRun(tool.spec.name, tool.providerKey, summary, tool.costUsd, elapsed, failed = false))
                truncate(outcome.result.toString())
            }
            is ToolOutcome.Failed -> {
                val turnedOff = state.noteProviderFailure(tool.providerKey)
                state.addStep(TraceStep(StepKind.TOOL, "$label failed", tool.costUsd, elapsed, failed = true))
                if (turnedOff) state.addStep(TraceStep(StepKind.TOOL, "Stopped using that service for this run after it failed twice", failed = true))
                state.emit(AgentEvent.ToolRun(tool.spec.name, tool.providerKey, label, tool.costUsd, elapsed, true, outcome.message))
                errorJson(outcome.message, outcome.retryable)
            }
            is ToolOutcome.Skipped -> errorJson(outcome.message, retryable = false)
        }
    }

    private suspend fun callTool(
        tool: AgentTool,
        args: JsonObject,
        context: ToolContext,
    ): ToolOutcome =
        try {
            tool.call(args, context)
        } catch (e: CancellationException) {
            throw e
        } catch (
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            ToolOutcome.Failed(e.message ?: e.javaClass.simpleName, retryable = e is IOException)
        }

    private fun results(n: Int) = if (n == 1) "1 result" else "$n results"

    private fun recordVerdicts(
        call: ToolCall,
        state: RunState,
        evidence: EvidenceStore,
    ): String {
        val entries =
            parseArguments(call.arguments)
                ?.getAsJsonArray("verdicts")
                ?.mapNotNull { it.takeIf { e -> e.isJsonObject }?.asJsonObject }
                .orEmpty()
        val unknown = JsonArray()
        // Keyed by id, last verdict wins, and only ids judged for the first time count toward the
        // step: a phone test showed "Checked 23 results" next to 22 listings set aside, because a
        // listing a follow-up search found again was judged a second time.
        val judged = linkedMapOf<String, Verdict>()
        val rechecked = mutableSetOf<String>()
        entries.forEach { entry ->
            val id = entry.stringArg("id").orEmpty().trim()
            val verdict = Verdict.fromKey(entry.stringArg("verdict"))
            val stated = entry.get("price")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asDouble
            val seenBefore = id !in judged && evidence.verdict(id) != null
            if (verdict != null && evidence.setVerdict(id, verdict, entry.stringArg("note").orEmpty(), stated)) {
                if (seenBefore || id in rechecked) rechecked.add(id) else judged[id] = verdict
            } else {
                unknown.add(id)
            }
        }
        val counts = judged.values.groupingBy { it }.eachCount()
        if (counts.isNotEmpty()) {
            val summary = counts.entries.joinToString(", ") { (verdict, n) -> "$n ${verdict.key.replace('_', ' ')}" }
            state.addStep(TraceStep(StepKind.VERDICT, "Checked ${results(counts.values.sum())}: $summary"))
        } else if (rechecked.isNotEmpty()) {
            state.addStep(TraceStep(StepKind.VERDICT, "Rechecked ${results(rechecked.size)}"))
        }
        return JsonObject()
            .apply {
                addProperty("recorded", judged.size + rechecked.size)
                if (unknown.size() > 0) add("unknown_ids", unknown)
            }.toString()
    }

    companion object {
        const val FINISH = "finish"
        const val RECORD_EVIDENCE = "record_evidence"
        private const val MAX_NUDGES = 2

        /** Turns of calls to switched-off tools after which the run is told to finish. */
        private const val MAX_REFUSED_TURNS = 2
        private const val MAX_RESULT_CHARS = 8_000
        private const val NUDGE = "Call a tool to gather more evidence, or call finish with your answer."

        val RECORD_EVIDENCE_SPEC =
            ToolSpec(
                name = RECORD_EVIDENCE,
                description =
                    "Mark results by id as a match (same item, usable as a price comparable), a near match " +
                        "(close but a different variant or bundle) or a reject, with a short reason. Costs nothing.",
                parameters =
                    Schema.obj(
                        mapOf(
                            "verdicts" to
                                Schema.array(
                                    Schema.obj(
                                        mapOf(
                                            "id" to Schema.string("Evidence id, e.g. e4"),
                                            "verdict" to Schema.string("Your judgement", Verdict.entries.map { it.key }),
                                            "note" to Schema.string("Short reason, e.g. 'lot of 3' or 'parts only'"),
                                            "price" to
                                                Schema.number(
                                                    "Only when the result has no price field: the item price exactly as " +
                                                        "written in its snippet or page text",
                                                ),
                                        ),
                                        required = listOf("id", "verdict", "note"),
                                    ),
                                    "One entry per result you judged",
                                ),
                        ),
                        required = listOf("verdicts"),
                    ),
            )

        internal fun parseArguments(raw: String): JsonObject? =
            runCatching { JsonParser.parseString(raw.ifBlank { "{}" }) }
                .getOrNull()
                ?.takeIf { it.isJsonObject }
                ?.asJsonObject

        internal fun errorJson(
            message: String,
            retryable: Boolean,
        ): String =
            JsonObject()
                .apply {
                    addProperty("error", message)
                    addProperty("retryable", retryable)
                }.toString()

        private fun truncate(text: String): String = if (text.length <= MAX_RESULT_CHARS) text else text.take(MAX_RESULT_CHARS) + "…(truncated)"
    }
}

/** Mutable counters for one run. Tool calls run in parallel, so updates are synchronized. */
private class RunState(
    val request: AgentRunRequest,
    private val clock: () -> Long,
    private val onEvent: (AgentEvent) -> Unit,
) {
    private val lock = Any()
    private val startedAt = clock()
    private val steps = request.seedTrace.toMutableList()
    private val providerFailures = mutableMapOf<String, Int>()
    private val disabledProviders = mutableSetOf<String>()

    /** Turns in a row on which every call asked for a tool whose service was off. */
    var refusedTurns = 0
        private set
    private var cost = request.seedCostUsd
    private var limitNoted = false
    var modelTurns = 0
    var toolCalls = 0
    var pageReads = 0
    var forceFinish = false
    private var inputTokens = 0
    private var outputTokens = 0
    private val toolCounts = mutableMapOf<String, Int>()

    fun addUsage(usage: ModelUsage) =
        synchronized(lock) {
            inputTokens += usage.inputTokens
            outputTokens += usage.outputTokens
        }

    fun countTool(name: String) = synchronized(lock) { toolCounts[name] = (toolCounts[name] ?: 0) + 1 }

    /** Passes [event] to the caller; a listener that throws never breaks the run. */
    fun emit(event: AgentEvent) {
        runCatching { onEvent(event) }
    }

    fun addStep(step: TraceStep) = synchronized(lock) { steps.add(step) }

    fun addCost(amount: Double) = synchronized(lock) { cost += amount }

    fun capReached(): Boolean =
        synchronized(lock) {
            val budget = request.budget
            forceFinish ||
                modelTurns >= budget.maxTurns - 1 ||
                toolCalls >= budget.maxToolCalls ||
                cost >= budget.maxCostUsd ||
                clock() - startedAt >= budget.maxDurationMs
        }

    fun noteLimit() =
        synchronized(lock) {
            if (!limitNoted) {
                limitNoted = true
                steps.add(TraceStep(StepKind.LIMIT, "Reached this run's limit, so I wrote up what I had"))
            }
        }

    /** Reserves a call slot for [tool]; returns why it can't run, or null when it can. */
    fun reserve(tool: AgentTool): String? =
        synchronized(lock) {
            val budget = request.budget
            when {
                tool.providerKey != null && tool.providerKey in disabledProviders -> offMessage(tool)
                toolCalls >= budget.maxToolCalls -> "Tool call limit reached for this run."
                tool.countsAsPageRead && pageReads >= budget.maxPageReads -> "Page read limit reached for this run."
                else -> {
                    toolCalls++
                    if (tool.countsAsPageRead) pageReads++
                    null
                }
            }
        }

    /** Gives back the slots [reserve] took for a call that was skipped. */
    fun release(tool: AgentTool) =
        synchronized(lock) {
            toolCalls = (toolCalls - 1).coerceAtLeast(0)
            if (tool.countsAsPageRead) pageReads = (pageReads - 1).coerceAtLeast(0)
        }

    /** True when [tool]'s service failed twice in this run and is off. */
    fun isProviderOff(tool: AgentTool): Boolean = synchronized(lock) { tool.providerKey != null && tool.providerKey in disabledProviders }

    fun noteTurn(allRefused: Boolean) = synchronized(lock) { refusedTurns = if (allRefused) refusedTurns + 1 else 0 }

    /**
     * Why [tool] can't run, naming the tools that still can, so the model stops asking for it.
     * The Dec 28 Shelf Snap run was told only to "use another tool", and asked for the same
     * search service three more times.
     */
    private fun offMessage(tool: AgentTool): String {
        val usable = request.tools.filter { it.providerKey == null || it.providerKey !in disabledProviders }.map { it.spec.name }
        val rest =
            if (usable.isEmpty()) {
                "No other tool works in this run, so call ${request.finishSpec.name} with what you have."
            } else {
                "Tools that still work: ${usable.joinToString()}. If none of them helps, call ${request.finishSpec.name} with what you have."
            }
        return "${tool.spec.name} is turned off for this run: its service failed twice. $rest"
    }

    /** Counts a failure against [provider]; true when this failure turned the provider off. */
    fun noteProviderFailure(provider: String?): Boolean {
        if (provider == null) return false
        return synchronized(lock) {
            val failures = (providerFailures[provider] ?: 0) + 1
            providerFailures[provider] = failures
            failures >= MAX_PROVIDER_FAILURES && disabledProviders.add(provider)
        }
    }

    fun result(
        reason: StopReason,
        finish: JsonObject?,
        error: Throwable? = null,
    ): AgentRunResult =
        synchronized(lock) {
            AgentRunResult(
                stopReason = reason,
                finish = finish,
                evidence = request.evidence,
                trace = steps.toList(),
                costUsd = cost,
                modelTurns = modelTurns,
                toolCalls = toolCalls,
                pageReads = pageReads,
                durationMs = clock() - startedAt,
                error = error,
                inputTokens = inputTokens,
                outputTokens = outputTokens,
                toolCallsByName = toolCounts.toMap(),
            )
        }

    private companion object {
        const val MAX_PROVIDER_FAILURES = 2
    }
}
