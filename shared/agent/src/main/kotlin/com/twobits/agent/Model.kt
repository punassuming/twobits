package com.twobits.agent

/** One function call the model asked for. [arguments] is the raw JSON text it sent. */
data class ToolCall(
    val callId: String,
    val name: String,
    val arguments: String,
)

data class ModelUsage(
    val inputTokens: Int = 0,
    val outputTokens: Int = 0,
)

/** One model turn: any text it wrote, the tools it called and the tokens it used. */
data class ModelReply(
    val text: String,
    val toolCalls: List<ToolCall>,
    val usage: ModelUsage = ModelUsage(),
)

/** Which tools the model may call on a turn. */
sealed class ToolChoice {
    data object Auto : ToolChoice()

    data object Required : ToolChoice()

    /** Only this tool; used for the forced last turn when a cap is hit. */
    data class Only(
        val name: String,
    ) : ToolChoice()
}

/** Per-million-token prices used to turn [ModelUsage] into dollars for the cost cap. */
data class ModelPrice(
    val inputPerMillion: Double,
    val outputPerMillion: Double,
) {
    fun costOf(usage: ModelUsage): Double = usage.inputTokens * inputPerMillion / MILLION + usage.outputTokens * outputPerMillion / MILLION

    private companion object {
        const val MILLION = 1_000_000.0
    }
}

/**
 * One run's conversation with a model provider. The adapter owns the provider's message format
 * (including replaying reasoning items), so the harness stays provider-neutral.
 */
interface ModelConversation {
    /** Sends the history so far and returns the model's next turn. Throws on transport errors. */
    suspend fun next(choice: ToolChoice): ModelReply

    /** Answers the calls of the last turn. Every call id of a turn must be answered once. */
    fun addToolResults(results: List<Pair<ToolCall, String>>)

    /** Adds a plain user line, e.g. a nudge to call `finish`. */
    fun addUserNote(text: String)
}

/** Starts conversations for one provider and model. */
fun interface ModelAdapter {
    fun start(
        systemPrompt: String,
        userMessage: String,
        tools: List<ToolSpec>,
    ): ModelConversation
}

/** A model call failed with an HTTP status. [code] lets callers word the error for the user. */
class ModelHttpException(
    val code: Int,
    message: String,
) : java.io.IOException(message)
