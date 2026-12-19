package com.twobits.localai

import java.util.Locale

/** What the AI settings screens show under a downloaded on-device text model. */
data class LocalBackendUiState(
    val headline: String,
    val detail: String?,
    /** True on the GPU, false on the CPU, null when it isn't known yet. */
    val onGpu: Boolean?,
    /** True when the model is on the CPU because the GPU failed, so another GPU try is possible. */
    val canRetryGpu: Boolean,
    val checking: Boolean = false,
    val checkResult: String? = null,
    val checkFailed: Boolean = false,
)

/** The outcome of [LocalBackendCheck]: one short reply, timed. */
data class LocalBackendCheckResult(
    val onGpu: Boolean,
    val loadMs: Long,
    val replyMs: Long,
    val replyWords: Int,
    val gpuFallbackReason: String?,
)

/**
 * The words for where a model runs. Pure, so it is covered by JVM tests, and shared, so the three
 * apps say it the same way.
 */
object LocalBackendText {
    fun uiState(
        state: GpuBackendState,
        checking: Boolean = false,
        checkResult: String? = null,
        checkFailed: Boolean = false,
    ): LocalBackendUiState =
        when (state) {
            GpuBackendState.NotTried ->
                LocalBackendUiState(
                    headline = "GPU not tried yet",
                    detail = "The first run tries the GPU. Tap Check to try it now.",
                    onGpu = null,
                    canRetryGpu = false,
                )
            GpuBackendState.Loading ->
                LocalBackendUiState(
                    headline = "Loading on the GPU…",
                    detail = null,
                    onGpu = null,
                    canRetryGpu = false,
                )
            is GpuBackendState.OnGpu ->
                LocalBackendUiState(
                    headline = "Runs on the GPU",
                    detail = joinDetail(state.loadMs?.let { "Last load took ${seconds(it)}" }, state.atMs?.let(::ago)),
                    onGpu = true,
                    canRetryGpu = false,
                )
            is GpuBackendState.OnCpu ->
                LocalBackendUiState(
                    headline = "Runs on the CPU",
                    detail =
                        joinDetail(
                            if (state.crashed) "${state.reason}, so it stays on the CPU" else "GPU failed: ${state.reason}",
                            state.loadMs?.let { "last load took ${seconds(it)}" },
                        ),
                    onGpu = false,
                    canRetryGpu = true,
                )
        }.copy(checking = checking, checkResult = checkResult, checkFailed = checkFailed)

    /** E.g. "GPU, loaded in 2.1 s" or "CPU (GPU failed: X), loaded in 6.0 s". */
    fun loadSummary(
        onGpu: Boolean,
        loadMs: Long,
        gpuFallbackReason: String?,
    ): String {
        val where =
            when {
                onGpu -> "GPU"
                gpuFallbackReason != null -> "CPU (GPU failed: $gpuFallbackReason)"
                else -> "CPU"
            }
        return "$where, loaded in ${seconds(loadMs)}"
    }

    /**
     * For a job that reused the model the previous job left loaded, e.g. "GPU, already loaded
     * (first load took 41.3 s)".
     */
    fun reusedSummary(
        onGpu: Boolean,
        firstLoadMs: Long,
    ): String = "${if (onGpu) "GPU" else "CPU"}, already loaded (first load took ${seconds(firstLoadMs)})"

    /** E.g. "GPU: loaded in 2.1 s, wrote 41 words in 1.8 s (23 words a second)". */
    fun checkSummary(result: LocalBackendCheckResult): String {
        val rate =
            if (result.replyMs > 0 && result.replyWords > 0) {
                val perSecond = result.replyWords * MS_PER_SECOND / result.replyMs.toDouble()
                " (${String.format(Locale.US, "%.0f", perSecond)} words a second)"
            } else {
                ""
            }
        val where = if (result.onGpu) "GPU" else "CPU"
        return "$where: loaded in ${seconds(result.loadMs)}, wrote ${result.replyWords} words in ${seconds(result.replyMs)}$rate"
    }

    fun seconds(ms: Long): String = String.format(Locale.US, "%.1f s", ms / MS_PER_SECOND)

    internal fun ago(
        atMs: Long,
        nowMs: Long = System.currentTimeMillis(),
    ): String {
        val minutes = ((nowMs - atMs) / MS_PER_MINUTE).coerceAtLeast(0)
        return when {
            minutes < 1 -> "just now"
            minutes < MINUTES_PER_HOUR -> "$minutes min ago"
            minutes < MINUTES_PER_DAY -> "${minutes / MINUTES_PER_HOUR} h ago"
            else -> "${minutes / MINUTES_PER_DAY} d ago"
        }
    }

    private fun joinDetail(vararg parts: String?): String? =
        parts
            .filterNotNull()
            .joinToString(" · ")
            .ifEmpty { null }
            ?.replaceFirstChar { it.uppercase() }

    private const val MS_PER_SECOND = 1_000.0
    private const val MS_PER_MINUTE = 60_000L
    private const val MINUTES_PER_HOUR = 60L
    private const val MINUTES_PER_DAY = 1_440L
}
