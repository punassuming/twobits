package com.twobits.pricedrop.ui.ask

/** The most earlier messages sent with a question, so a long chat doesn't grow each call's cost. */
const val MAX_HISTORY_MESSAGES = 20

/**
 * The messages to send the model for [question]: the latest [MAX_HISTORY_MESSAGES] of [earlier],
 * then the question itself last, so the model answers it and not the message before it.
 */
fun chatHistoryFor(
    earlier: List<ChatMessage>,
    question: String,
): List<ChatMessage> = earlier.takeLast(MAX_HISTORY_MESSAGES) + ChatMessage(role = "user", content = question)
