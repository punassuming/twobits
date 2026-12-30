package com.twobits.agent.research

import com.twobits.agent.AgentEvent

/**
 * One line of a run's debug log for a model turn or a tool call, in a form each app turns into
 * its own debug log entry. Every app's agent run writes the same lines, so a run in any app can
 * be traced step by step.
 */
data class RunLogLine(
    /** True for a model turn, false for a tool call. */
    val modelCall: Boolean,
    /** `<prefix>-turn` for a model turn, `<prefix>-<tool>` for a tool call. */
    val op: String,
    val summary: String,
    val success: Boolean,
    /** The error or the tool's message, if any. */
    val detail: String?,
    val durationMs: Long,
)

/**
 * The debug log line for [this] event. [withText] false leaves out a tool's own summary and
 * message, for runs whose tools carry the user's words (Scrybe's Ask): the line then says only
 * which tool ran, whether it worked and how long it took.
 */
fun AgentEvent.toRunLogLine(
    opPrefix: String,
    maxChars: Int = DEFAULT_LOG_CHARS,
    withText: Boolean = true,
): RunLogLine =
    when (this) {
        is AgentEvent.ModelCall -> {
            val tools = toolNames.ifEmpty { listOf("none") }.joinToString(", ")
            RunLogLine(
                modelCall = true,
                op = "$opPrefix-turn",
                summary = "turn $turn · ${usage.inputTokens} tokens in, ${usage.outputTokens} out · tools: $tools",
                success = error == null,
                detail = error?.let { "${it.javaClass.simpleName}: ${it.message}" },
                durationMs = durationMs,
            )
        }

        is AgentEvent.ToolRun ->
            RunLogLine(
                modelCall = false,
                op = "$opPrefix-$tool",
                summary = if (withText) summary.take(maxChars) else tool,
                success = !failed,
                detail = if (withText) message?.take(maxChars) else null,
                durationMs = durationMs,
            )
    }

private const val DEFAULT_LOG_CHARS = 300
