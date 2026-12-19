package com.twobits.localai

import android.content.Context
import com.twobits.core.localmodels.LocalLlmModel
import com.twobits.core.localmodels.LocalModelState
import com.twobits.debuglog.DebugLogEntry
import com.twobits.debuglog.DebugLogEntryType
import com.twobits.debuglog.DebugLogStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Loads [modelFile], asks for one short reply and times both, so a user can see on the phone
 * whether the model runs on the GPU and how fast. Goes through [withLocalLlmEngine], so it waits
 * for any other on-device job to finish first and gets the same memory check.
 */
object LocalBackendCheck {
    private const val PROMPT = "Write three short sentences about the sea."
    private const val TIMEOUT_MS = 60_000L

    suspend fun run(
        context: Context,
        modelFile: File,
    ): LocalBackendCheckResult =
        withContext(Dispatchers.Default) {
            // freshLoad: a model kept loaded by an earlier job would report no load time at all.
            withLocalLlmEngine(context, modelFile, freshLoad = true) { engine ->
                val startedAtMs = System.currentTimeMillis()
                val reply = engine.generate(PROMPT, timeoutMs = TIMEOUT_MS)
                LocalBackendCheckResult(
                    onGpu = engine.backend == LiteRtBackend.GPU,
                    loadMs = engine.loadMs,
                    replyMs = System.currentTimeMillis() - startedAtMs,
                    replyWords = reply.split(Regex("\\s+")).count { it.isNotBlank() },
                    gpuFallbackReason = engine.gpuFallbackReason,
                )
            }
        }
}

/**
 * Backs the GPU line each app's AI settings shows under a downloaded on-device text model: where
 * the model last ran and why, a Check that runs it now, and Try GPU again for a model the GPU
 * failed on. One instance per settings ViewModel, living in its scope.
 */
class LocalBackendStatusController(
    context: Context,
    private val scope: CoroutineScope,
    modelStates: Flow<Map<LocalLlmModel, LocalModelState>>,
    private val fileFor: (LocalLlmModel) -> File?,
    private val debugLogStore: DebugLogStore,
) {
    private val appContext = context.applicationContext
    private val memory = GpuBackendMemory.from(appContext)

    private data class Check(
        val running: Boolean,
        val result: String?,
        val failed: Boolean,
    )

    private val checks = MutableStateFlow<Map<LocalLlmModel, Check>>(emptyMap())
    private val refreshTick = MutableStateFlow(0L)

    val states: StateFlow<Map<LocalLlmModel, LocalBackendUiState>> =
        combine(modelStates, GpuBackendMemory.changes, checks, refreshTick) { models, _, checkMap, _ ->
            models
                .filterValues { it is LocalModelState.Ready }
                .keys
                .mapNotNull { model ->
                    val file = fileFor(model) ?: return@mapNotNull null
                    val check = checkMap[model]
                    model to
                        LocalBackendText.uiState(
                            memory.state(GpuBackendMemory.keyFor(file)),
                            checking = check?.running == true,
                            checkResult = check?.result,
                            checkFailed = check?.failed == true,
                        )
                }.toMap()
        }.flowOn(Dispatchers.IO)
            .stateIn(scope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), emptyMap())

    /** Reads the saved state again, e.g. when the screen opens after a job ran elsewhere. */
    fun refresh() = refreshTick.update { it + 1 }

    fun check(model: LocalLlmModel) {
        if (checks.value[model]?.running == true) return
        val file = fileFor(model) ?: return
        checks.update { it + (model to Check(running = true, result = it[model]?.result, failed = false)) }
        scope.launch {
            val startedAtMs = System.currentTimeMillis()
            log(file, op = "backend-check-start", startMarker = true, success = true, summary = "checking where the model runs")
            val outcome = runCatching { LocalBackendCheck.run(appContext, file) }
            outcome
                .onSuccess { result ->
                    val summary = LocalBackendText.checkSummary(result)
                    checks.update { it + (model to Check(running = false, result = summary, failed = false)) }
                    log(
                        file,
                        op = "backend-check",
                        success = true,
                        summary = LocalBackendText.loadSummary(result.onGpu, result.loadMs, result.gpuFallbackReason),
                        response = summary,
                        durationMs = System.currentTimeMillis() - startedAtMs,
                    )
                }.onFailure { error ->
                    val reason = GpuBackendMemory.describeFailure(error)
                    checks.update { it + (model to Check(running = false, result = "Check failed: $reason", failed = true)) }
                    log(
                        file,
                        op = "backend-check",
                        success = false,
                        summary = null,
                        response = reason,
                        durationMs = System.currentTimeMillis() - startedAtMs,
                        stackTrace = error.stackTraceToString(),
                    )
                }
        }
    }

    fun retryGpu(model: LocalLlmModel) {
        val file = fileFor(model) ?: return
        checks.update { it - model }
        scope.launch(Dispatchers.IO) {
            memory.reset(GpuBackendMemory.keyFor(file))
            log(file, op = "gpu-reset", success = true, summary = "GPU will be tried on the next load")
        }
    }

    private suspend fun log(
        file: File,
        op: String,
        success: Boolean,
        summary: String?,
        startMarker: Boolean = false,
        response: String? = null,
        durationMs: Long? = null,
        stackTrace: String? = null,
    ) = withContext(Dispatchers.IO) {
        debugLogStore.record(
            DebugLogEntry(
                timestampMs = System.currentTimeMillis(),
                type = DebugLogEntryType.AI_CALL,
                op = op,
                startMarker = startMarker,
                endpoint = "on-device",
                model = file.name,
                requestSummary = summary,
                success = success,
                responseSnippet = response,
                durationMs = durationMs,
                stackTrace = stackTrace,
            ),
        )
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
