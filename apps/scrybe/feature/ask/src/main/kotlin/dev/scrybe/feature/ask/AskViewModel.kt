package dev.scrybe.feature.ask

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.twobits.agent.AgentEvent
import com.twobits.agent.ChatTurn
import com.twobits.agent.OpenAiResponsesAdapter
import com.twobits.agent.research.toRunLogLine
import com.twobits.debuglog.DebugLogEntry
import com.twobits.debuglog.DebugLogEntryType
import com.twobits.debuglog.DebugLogStore
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.scrybe.core.ask.AskAgent
import dev.scrybe.core.ask.AskRequest
import dev.scrybe.core.ask.AskResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.inject.Inject

/** One question and what came of it. */
data class AskExchange(
    val id: String,
    val question: String,
    val progress: String? = null,
    val result: AskResult? = null,
    /** Set when the run couldn't start (no route, no Pro grant) or failed outside the agent. */
    val failure: String? = null,
    val proRunsLeft: Int? = null,
) {
    val isRunning: Boolean get() = result == null && failure == null
}

data class AskUiState(
    val exchanges: List<AskExchange> = emptyList(),
    val routeLabel: String? = null,
    val canAsk: Boolean = true,
) {
    val isRunning: Boolean get() = exchanges.lastOrNull()?.isRunning == true
}

@HiltViewModel
class AskViewModel
    @Inject
    constructor(
        private val library: RoomAskLibrary,
        private val routeResolver: AskRouteResolver,
        okHttpClient: OkHttpClient,
        private val debugLogStore: DebugLogStore,
    ) : ViewModel() {
        private val client = okHttpClient.newBuilder().readTimeout(MODEL_TIMEOUT_S, TimeUnit.SECONDS).build()
        private val agent = AskAgent()
        private val _uiState = MutableStateFlow(AskUiState())
        val uiState: StateFlow<AskUiState> = _uiState.asStateFlow()
        private var job: Job? = null

        init {
            viewModelScope.launch {
                val route = runCatching { routeResolver.resolve() }.getOrNull()
                _uiState.update { it.copy(routeLabel = route?.label, canAsk = route !is AskRoute.Unavailable) }
            }
        }

        fun ask(question: String) {
            val trimmed = question.trim()
            if (trimmed.length < MIN_QUESTION_CHARS || _uiState.value.isRunning) return
            val exchange = AskExchange(UUID.randomUUID().toString(), trimmed, progress = "Getting started")
            // The conversation so far goes with the question, so a follow-up reads in context
            // (Rich, Dec 27). New conversation clears it.
            val history = historyOf(_uiState.value.exchanges)
            _uiState.update { it.copy(exchanges = it.exchanges + exchange) }
            job =
                viewModelScope.launch {
                    try {
                        run(exchange.id, trimmed, history)
                    } catch (e: CancellationException) {
                        update(exchange.id) { it.copy(failure = "Stopped.") }
                        throw e
                    } catch (
                        @Suppress("TooGenericExceptionCaught") e: Exception,
                    ) {
                        update(exchange.id) { it.copy(failure = "Ask stopped with an error (${e.javaClass.simpleName}).") }
                    }
                }
        }

        fun stop() {
            job?.cancel()
        }

        /** Starts over: the earlier questions and answers are cleared and no longer sent. */
        fun newConversation() {
            job?.cancel()
            job = null
            _uiState.update { it.copy(exchanges = emptyList()) }
        }

        private suspend fun run(
            id: String,
            question: String,
            history: List<ChatTurn>,
        ) {
            val route = routeResolver.resolve()
            _uiState.update { it.copy(routeLabel = route.label, canAsk = route !is AskRoute.Unavailable) }
            var runsLeft: Int? = null
            val setup =
                when (route) {
                    is AskRoute.Unavailable -> {
                        update(id) { it.copy(failure = route.label) }
                        return
                    }

                    is AskRoute.OwnKey -> {
                        AskRouteResolver.ownKeySetup(route)
                    }

                    is AskRoute.Pro -> {
                        update(id) { it.copy(progress = "Starting a Pro run") }
                        val grant = routeResolver.startProRun(route.appUserId)
                        val token = grant.token
                        if (token == null) {
                            update(id) { it.copy(failure = grant.refusal ?: "Scrybe Pro couldn't start Ask.") }
                            return
                        }
                        runsLeft = grant.remaining
                        AskRouteResolver.proSetup(route.appUserId, token)
                    }
                }
            val result =
                agent.ask(
                    AskRequest(question, library, setup.price, setup.maxCostUsd, history = history),
                    OpenAiResponsesAdapter(setup.config, client),
                    onProgress = { label -> update(id) { it.copy(progress = label) } },
                    onEvent = { event -> debugLogStore.record(stepEntry(route, setup.config.model, event)) },
                )
            update(id) { it.copy(result = result, progress = null, proRunsLeft = runsLeft) }
            debugLogStore.record(logEntry(route, setup.config.model, result))
        }

        private fun update(
            id: String,
            transform: (AskExchange) -> AskExchange,
        ) {
            _uiState.update { state -> state.copy(exchanges = state.exchanges.map { if (it.id == id) transform(it) else it }) }
        }

        /**
         * One model turn or tool call of the run for the Debug Log, as every app's agent writes
         * them: which tool ran, whether it worked and how long it took, never the words searched.
         */
        private fun stepEntry(
            route: AskRoute,
            model: String,
            event: AgentEvent,
        ): DebugLogEntry {
            val line = event.toRunLogLine("ask-agent", withText = false)
            return DebugLogEntry(
                timestampMs = System.currentTimeMillis(),
                type = if (line.modelCall) DebugLogEntryType.AI_CALL else DebugLogEntryType.SERVICE_CALL,
                op = line.op,
                endpoint = if (route is AskRoute.Pro) "pro" else "openai",
                model = model.takeIf { line.modelCall },
                requestSummary = line.summary,
                success = line.success,
                responseSnippet = line.detail,
                durationMs = line.durationMs,
            )
        }

        /** A short record of the run for the Debug Log: never the question, passages or answer. */
        private fun logEntry(
            route: AskRoute,
            model: String,
            result: AskResult,
        ) = DebugLogEntry(
            timestampMs = System.currentTimeMillis(),
            type = DebugLogEntryType.AI_CALL,
            op = "ask-agent",
            endpoint = if (route is AskRoute.Pro) "pro" else "openai",
            model = model,
            requestSummary =
                "turns=${result.modelTurns} tools=${result.toolCalls} cost=$" + "%.4f".format(result.costUsd) +
                    " stop=${result.stopReason} citations=${result.answer?.citations?.size ?: 0}",
            success = result.answer != null,
            responseSnippet = result.error,
            durationMs = result.durationMs,
        )

        private companion object {
            const val MIN_QUESTION_CHARS = 3
            const val MODEL_TIMEOUT_S = 60L
        }
    }
