package dev.scrybe.feature.ask

import com.twobits.agent.ChatTurn

/** How many earlier questions, with their answers, go with a new one. */
internal const val MAX_HISTORY_EXCHANGES = 6

private val CITATION_MARKERS = Regex("""\s?(\[\d+])+""")

/**
 * The latest answered exchanges as conversation turns, so a follow-up reads in context (Rich,
 * Dec 27). Failed ones are left out, and so are citation markers, which mean nothing without
 * their list; tasks an answer added are named, so "assign that one to Dana" can find them.
 */
internal fun historyOf(exchanges: List<AskExchange>): List<ChatTurn> =
    exchanges
        .mapNotNull { exchange -> exchange.result?.let { result -> result.answer?.let { Triple(exchange.question, it, result.addedTasks) } } }
        .takeLast(MAX_HISTORY_EXCHANGES)
        .flatMap { (question, answer, added) ->
            val text =
                answer.text.replace(CITATION_MARKERS, "").trim() +
                    if (added.isEmpty()) "" else " (Tasks added: ${added.joinToString("; ") { it.text }}.)"
            listOf(ChatTurn(ChatTurn.Role.USER, question), ChatTurn(ChatTurn.Role.ASSISTANT, text))
        }
