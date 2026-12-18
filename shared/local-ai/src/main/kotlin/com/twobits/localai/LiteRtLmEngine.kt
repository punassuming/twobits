package com.twobits.localai

import android.content.Context
import android.util.Log
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.MessageCallback
import com.google.ai.edge.litertlm.SamplerConfig
import com.google.ai.edge.litertlm.ThinkingConfig
import com.twobits.core.localmodels.LocalLlmModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import java.io.Closeable
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * Public stand-in for `com.google.ai.edge.litertlm.Backend`, which callers outside this module
 * can't reference directly — `shared/local-ai` depends on `litertlm-android` via
 * `implementation`, not `api`, deliberately keeping the third-party library an internal
 * implementation detail (no app module lists it as a direct dependency). [LiteRtLmEngine]
 * translates this to the real `Backend` internally.
 */
enum class LiteRtBackend {
    CPU,
    GPU,
}

/** A non-content heartbeat emitted while a native LiteRT-LM request is still running. */
data class LiteRtGenerationProgress(
    val elapsedMs: Long,
    val receivedMessageCount: Int,
)

private fun LiteRtBackend.toEngineBackend(): Backend =
    when (this) {
        LiteRtBackend.CPU -> Backend.CPU()
        LiteRtBackend.GPU -> Backend.GPU()
    }

/**
 * Shared LiteRT-LM wrapper for Scrybe, Shelf Snap, and PriceDrop's on-device text (and,
 * experimentally, vision) inference — one `Conversation` per instance, used for exactly one
 * logical exchange (a single [generate]/[generateWithImage] call for one-shot callers, or
 * repeated calls on the same instance for a caller that wants multi-turn history — the
 * underlying `Conversation` accumulates turns across calls on the same instance by itself).
 *
 * [generateWithImage] is EXPERIMENTAL: `litert-community`'s Gemma 4 E2B/E4B repos are listed
 * under its "Multi-Modality Models" collection, and LiteRT-LM's own Kotlin API documents
 * `Content.ImageFile`/`Content.Text` for "models with multi-modality support" — but the only
 * worked example in that documentation is Gemma3n, not Gemma 4 specifically, and nobody has
 * independently verified end-to-end that a Gemma 4 E2B/E4B `.litertlm` bundle actually answers
 * an image-plus-text prompt correctly. Verify on a real device before removing this caveat.
 *
 * Instances are only obtainable through [acquire] (or the [withLocalLlmEngine] convenience for
 * the common load-use-close shape), which is where two process-wide protections live:
 * a free-memory check before any native allocation ([LocalInferenceMemoryGuard]) and a gate that
 * keeps at most one engine resident per process. Both exist because the failure mode they
 * prevent — a multi-GB model load pushing the process past the low-memory killer — leaves no
 * exception and no stack trace, only a dead app.
 */
class LiteRtLmEngine internal constructor(
    context: Context,
    modelFile: File,
    systemInstruction: String?,
    visionBackend: LiteRtBackend?,
    maxNumTokens: Int,
    private val onClosed: () -> Unit,
) : Closeable {
    private val engine: Engine
    private val conversation: Conversation
    private val closed = AtomicBoolean(false)

    /** The backend the text model actually loaded on: the GPU when it worked, else the CPU. */
    val backend: LiteRtBackend

    /** How long the model took to load, the failed GPU attempt included when there was one. */
    val loadMs: Long

    /** Why the model is on the CPU: the GPU error now, or the one remembered from an earlier load. */
    val gpuFallbackReason: String?

    /** One line for the Debug Log, e.g. "GPU, loaded in 2.1 s" or "CPU (GPU failed: ...), loaded in 6.0 s". */
    val loadSummary: String
        get() = LocalBackendText.loadSummary(backend == LiteRtBackend.GPU, loadMs, gpuFallbackReason)

    init {
        fun config(textBackend: Backend) =
            EngineConfig(
                modelPath = modelFile.absolutePath,
                backend = textBackend,
                visionBackend = visionBackend?.toEngineBackend(),
                maxNumTokens = maxNumTokens,
                // A dedicated subdirectory, not the app's whole cache dir: app code writes and
                // deletes its own temp files there (downscaled vision JPEGs, for one), and
                // LiteRT-LM treats this directory as its own to cache compiled artifacts in.
                cacheDir = File(context.cacheDir, CACHE_SUBDIR).apply { mkdirs() }.path,
            )

        // GPU first, CPU if the GPU load fails or failed before on this device for this model.
        val startedAtMs = System.currentTimeMillis()
        val gpuMemory = GpuBackendMemory.from(context)
        val gpuKey = GpuBackendMemory.keyFor(modelFile)
        gpuMemory.settleAbandonedAttempt(gpuKey)
        var loaded: Engine? = null
        var loadedOn = LiteRtBackend.CPU
        var fallbackReason: String? = null
        if (gpuMemory.shouldTryGpu(gpuKey)) {
            gpuMemory.recordAttempt(gpuKey)
            runCatching { loadEngine(config(Backend.GPU())) }
                .onSuccess {
                    gpuMemory.recordSuccess(gpuKey, System.currentTimeMillis() - startedAtMs)
                    loaded = it
                    loadedOn = LiteRtBackend.GPU
                }.onFailure {
                    fallbackReason = GpuBackendMemory.describeFailure(it)
                    gpuMemory.recordFailure(gpuKey, fallbackReason)
                    Log.w(TAG, "GPU backend failed for ${modelFile.name}; using CPU", it)
                }
        } else {
            fallbackReason = (gpuMemory.state(gpuKey) as? GpuBackendState.OnCpu)?.reason
        }
        val cpuStartedAtMs = System.currentTimeMillis()
        engine = loaded ?: loadEngine(config(Backend.CPU())).also {
            gpuMemory.recordCpuLoad(gpuKey, System.currentTimeMillis() - cpuStartedAtMs)
        }
        backend = loadedOn
        loadMs = System.currentTimeMillis() - startedAtMs
        gpuFallbackReason = fallbackReason
        Log.i(TAG, "${modelFile.name}: $loadSummary")
        conversation =
            runCatching {
                engine.createConversation(conversationConfig(systemInstruction))
            }.onFailure {
                // The engine's native memory would otherwise stay allocated with no owner to
                // ever release it — a construction failure must not leak a loaded model.
                engine.close()
            }.getOrThrow()
    }

    /**
     * Generates one response with a hard deadline. LiteRT-LM's synchronous API blocks inside
     * JNI and ignores coroutine cancellation; its callback API plus [Conversation.cancelProcess]
     * is required to actually stop native generation when the deadline expires.
     */
    suspend fun generate(
        prompt: String,
        timeoutMs: Long = DEFAULT_GENERATION_TIMEOUT_MS,
        onProgress: (LiteRtGenerationProgress) -> Unit = {},
    ): String = generateAsync(timeoutMs, onProgress) { callback -> conversation.sendMessageAsync(prompt, callback) }

    /** EXPERIMENTAL — see class doc. [imageFile] is sent as a single image alongside [prompt]. */
    suspend fun generateWithImage(
        imageFile: File,
        prompt: String,
        timeoutMs: Long = DEFAULT_GENERATION_TIMEOUT_MS,
        onProgress: (LiteRtGenerationProgress) -> Unit = {},
    ): String =
        generateAsync(timeoutMs, onProgress) { callback ->
            conversation.sendMessageAsync(
                Contents.of(
                    Content.ImageFile(imageFile.absolutePath),
                    Content.Text(prompt),
                ),
                callback,
            )
        }

    private suspend fun generateAsync(
        timeoutMs: Long,
        onProgress: (LiteRtGenerationProgress) -> Unit,
        start: (MessageCallback) -> Unit,
    ): String {
        require(timeoutMs > 0) { "timeoutMs must be positive" }
        val startedAtMs = System.currentTimeMillis()
        val result = CompletableDeferred<String>()
        val accumulatedResponse = StringBuilder()
        val messageCount = AtomicInteger(0)
        val lastMessageAtMs = AtomicLong(0L)
        val callback =
            object : MessageCallback {
                override fun onMessage(message: Message) {
                    lastMessageAtMs.set(System.currentTimeMillis())
                    synchronized(accumulatedResponse) { accumulatedResponse.append(message.toString()) }
                    onProgress(
                        LiteRtGenerationProgress(
                            System.currentTimeMillis() - startedAtMs,
                            messageCount.incrementAndGet(),
                        ),
                    )
                }

                override fun onDone() {
                    val response = synchronized(accumulatedResponse) { accumulatedResponse.toString() }
                    if (response.isEmpty()) {
                        result.completeExceptionally(IllegalStateException("LiteRT-LM completed without a response"))
                    } else {
                        result.complete(response)
                    }
                }

                override fun onError(throwable: Throwable) {
                    result.completeExceptionally(throwable)
                }
            }
        return coroutineScope {
            val heartbeat =
                launch {
                    while (isActive) {
                        delay(PROGRESS_HEARTBEAT_MS)
                        onProgress(
                            LiteRtGenerationProgress(
                                System.currentTimeMillis() - startedAtMs,
                                messageCount.get(),
                            ),
                        )
                    }
                }
            try {
                onProgress(LiteRtGenerationProgress(elapsedMs = 0, receivedMessageCount = 0))
                start(callback)
                withTimeout(timeoutMs) { result.await() }
            } catch (timeout: TimeoutCancellationException) {
                throw LocalGenerationTimeoutException(timeoutMs, messageCount.get(), lastMessageAtMs.get(), timeout)
            } finally {
                // Covers both the timeout above and the caller's own coroutine being cancelled
                // (e.g. a ViewModel cleared mid-generation): either way, if the deferred never
                // completed, native generation is still running and must be told to stop.
                if (!result.isCompleted) conversation.cancelProcess()
                heartbeat.cancel()
            }
        }
    }

    /** Idempotent. Releases the native engine and then the process-wide gate held since [acquire]. */
    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        try {
            conversation.close()
            engine.close()
        } finally {
            onClosed()
        }
    }

    companion object {
        private const val TAG = "LiteRtLmEngine"
        const val DEFAULT_GENERATION_TIMEOUT_MS = 90_000L

        /** Initializes a new engine, releasing its native memory if initialization throws. */
        private fun loadEngine(config: EngineConfig): Engine {
            val engine = Engine(config)
            runCatching { engine.initialize() }.onFailure { engine.close() }.getOrThrow()
            return engine
        }

        /**
         * Context window (prompt + image soft tokens + response). Never set before, which left
         * the library's own default in charge — and a vision call's image tokens plus the full
         * JSON-schema system prompt reused from the cloud path can outrun a small default, which
         * a native runtime answers with an abort rather than an exception.
         */
        const val DEFAULT_MAX_NUM_TOKENS = 4096
        private const val PROGRESS_HEARTBEAT_MS = 5_000L
        private const val CACHE_SUBDIR = "litertlm"

        /**
         * Every conversation's settings. Thinking is off: every caller wants the answer alone. On
         * Qwen3 it makes replies about 2.5x faster, and since a reply's text leaves out the
         * thinking channel, a reply that spent its budget thinking would otherwise come back
         * empty. Models without a thinking mode ignore it.
         */
        internal fun conversationConfig(systemInstruction: String?): ConversationConfig =
            ConversationConfig(
                systemInstruction = systemInstruction?.let { Contents.of(it) },
                samplerConfig = SamplerConfig(topK = 10, topP = 0.95, temperature = 0.8),
                thinkingConfig = ThinkingConfig(enableThinking = false),
            )

        /**
         * The context window to actually ask for, never larger than the bundle can serve. A
         * `.litertlm` file bakes its KV cache size in at conversion time (the older Qwen 3 0.6B file's
         * name said `ekv1280` outright), and requesting more is answered with a process abort rather
         * than an exception — so a caller's request is a ceiling, not a promise.
         *
         * Resolved from the file name here rather than threaded through every call site: the six
         * existing callers cannot each be relied on to remember, and a seventh would silently
         * reintroduce the crash. A file that matches no catalog entry (a user-imported model) is
         * left to the caller's own value, which is the best information available for it.
         */
        private fun contextBudgetFor(
            modelFile: File,
            requested: Int,
        ): Int {
            val declared = LocalLlmModel.forFileName(modelFile.name)?.maxContextTokens
            return declared?.coerceAtMost(requested) ?: requested
        }

        /**
         * The only way to obtain an engine. Takes the process-wide gate, checks free memory
         * against the model on disk, then performs the blocking native load — the caller is
         * responsible for being off the main thread, exactly as with the old constructor. The
         * gate is released by [close], or immediately if anything here throws (including the
         * caller being cancelled while waiting for it).
         */
        suspend fun acquire(
            context: Context,
            modelFile: File,
            systemInstruction: String? = null,
            visionBackend: LiteRtBackend? = null,
            maxNumTokens: Int = DEFAULT_MAX_NUM_TOKENS,
        ): LiteRtLmEngine {
            require(maxNumTokens > 0) { "maxNumTokens must be positive" }
            val effectiveMaxNumTokens = contextBudgetFor(modelFile, maxNumTokens)
            // Not withGate {}: this hands the engine back to its caller, so the release belongs
            // to close(), not to the end of this function.
            LocalInferenceGate.acquire()
            return runCatching {
                // Checked after taking the gate, not before: the previous engine releasing its
                // memory is exactly the event that can turn a refusal into a pass.
                LocalInferenceMemoryGuard.requireHeadroom(
                    context,
                    modelFile,
                    vision = visionBackend != null,
                    contextTokens = effectiveMaxNumTokens,
                )
                LiteRtLmEngine(context, modelFile, systemInstruction, visionBackend, effectiveMaxNumTokens) {
                    LocalInferenceGate.release()
                }
            }.onFailure { LocalInferenceGate.release() }.getOrThrow()
        }
    }
}

/**
 * Load-use-close in one call — the shape every one-shot caller wants. See [LiteRtLmEngine.acquire]
 * for the memory check and one-engine-at-a-time gate this goes through.
 */
suspend fun <T> withLocalLlmEngine(
    context: Context,
    modelFile: File,
    systemInstruction: String? = null,
    visionBackend: LiteRtBackend? = null,
    maxNumTokens: Int = LiteRtLmEngine.DEFAULT_MAX_NUM_TOKENS,
    block: suspend (LiteRtLmEngine) -> T,
): T = LiteRtLmEngine.acquire(context, modelFile, systemInstruction, visionBackend, maxNumTokens).use { block(it) }

/**
 * A generation deadline expired. The message distinguishes *where* it stalled, because that
 * separates two opposite diagnoses that previously read identically in the Debug Log.
 *
 * No output at all points at the model or the engine — a load that never produced a token.
 * Output that stopped arriving long before the deadline points at the completion path instead:
 * the library finished generating and then failed to hand the result back. A throw on LiteRT-LM's
 * own callback thread cannot be caught from here, so a deadline is the only symptom this side
 * ever sees, and the counts are the only way to tell which one it was.
 */
class LocalGenerationTimeoutException(
    timeoutMs: Long,
    receivedMessageCount: Int,
    lastMessageAtMs: Long,
    cause: Throwable,
) : RuntimeException(describeTimeout(timeoutMs, receivedMessageCount, lastMessageAtMs), cause)

private fun describeTimeout(
    timeoutMs: Long,
    receivedMessageCount: Int,
    lastMessageAtMs: Long,
): String {
    val seconds = timeoutMs / 1_000
    if (receivedMessageCount == 0) {
        return "Local generation timed out after ${seconds}s with no output at all, and was cancelled"
    }
    val silentMs = System.currentTimeMillis() - lastMessageAtMs
    return "Local generation timed out after ${seconds}s and was cancelled — " +
        "$receivedMessageCount chunks received, last ${silentMs / 1_000}s before the deadline"
}
