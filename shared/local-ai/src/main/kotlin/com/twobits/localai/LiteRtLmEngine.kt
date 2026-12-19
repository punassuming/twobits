package com.twobits.localai

import android.content.ComponentCallbacks2
import android.content.Context
import android.content.res.Configuration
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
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
 *
 * An instance is a lease on the loaded model, not the model itself. When it is closed, its
 * conversation ends and the gate is released, but the model stays loaded for [IDLE_KEEP_MS] so
 * the next job can start straight away: Scrybe runs speakers, sentiment and topics one after
 * another on the same model, and loading a 3 GB model for each of them took minutes and left too
 * little free memory for the third. The model is closed when that time passes, when the app's UI
 * goes away or memory runs low, or as soon as anything else needs the gate for another model.
 */
class LiteRtLmEngine private constructor(
    private val loaded: LoadedLlm,
    systemInstruction: String?,
    private val reused: Boolean,
    private val onClosed: (keepModel: Boolean) -> Unit,
) : Closeable {
    private val conversation: Conversation = loaded.engine.createConversation(conversationConfig(systemInstruction))
    private val closed = AtomicBoolean(false)

    /** Set when a generation failed or was cut off, so the model is not kept for the next job. */
    private val unhealthy = AtomicBoolean(false)

    /** The backend the text model actually loaded on: the GPU when it worked, else the CPU. */
    val backend: LiteRtBackend get() = loaded.backend

    /**
     * How long this job waited for the model to load, the failed GPU attempt included when there
     * was one; 0 when it used the model a previous job left loaded.
     */
    val loadMs: Long get() = if (reused) 0L else loaded.loadMs

    /** Why the model is on the CPU: the GPU error now, or the one remembered from an earlier load. */
    val gpuFallbackReason: String? get() = loaded.gpuFallbackReason

    /**
     * One line for the Debug Log, e.g. "GPU, loaded in 2.1 s", "CPU (GPU failed: ...), loaded in
     * 6.0 s" or "GPU, already loaded (first load took 41.3 s)".
     */
    val loadSummary: String
        get() =
            if (reused) {
                LocalBackendText.reusedSummary(backend == LiteRtBackend.GPU, loaded.loadMs)
            } else {
                LocalBackendText.loadSummary(backend == LiteRtBackend.GPU, loaded.loadMs, gpuFallbackReason)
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
                    LocalInferenceGate.touch()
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
        return LocalInferenceGate.busy {
            coroutineScope {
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
                    try {
                        withTimeout(timeoutMs) { result.await() }
                    } catch (failure: Exception) {
                        unhealthy.set(true)
                        throw failure
                    }
                } catch (timeout: TimeoutCancellationException) {
                    throw LocalGenerationTimeoutException(
                        timeoutMs = timeoutMs,
                        receivedMessageCount = messageCount.get(),
                        wallElapsedMs = System.currentTimeMillis() - startedAtMs,
                        silentMs = lastMessageAtMs.get().takeIf { it > 0 }?.let { System.currentTimeMillis() - it },
                        cause = timeout,
                    )
                } finally {
                    // Covers both the timeout above and the caller's own coroutine being cancelled
                    // (e.g. a ViewModel cleared mid-generation): either way, if the deferred never
                    // completed, native generation is still running and must be told to stop. Such
                    // a model is not kept for the next job.
                    if (!result.isCompleted) {
                        unhealthy.set(true)
                        conversation.cancelProcess()
                    }
                    heartbeat.cancel()
                }
            }
        }
    }

    /**
     * Idempotent. Ends this job's conversation and releases the process-wide gate held since
     * [acquire]. The model itself stays loaded for the next job unless a generation failed.
     */
    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        var keepModel = !unhealthy.get()
        try {
            conversation.close()
        } catch (error: Throwable) {
            keepModel = false
            Log.w(TAG, "Closing a conversation failed; the model will be reloaded next time", error)
        } finally {
            onClosed(keepModel)
        }
    }

    companion object {
        private const val TAG = "LiteRtLmEngine"
        const val DEFAULT_GENERATION_TIMEOUT_MS = 90_000L

        /** How long a model stays loaded after its last job, for a job that follows right after. */
        const val IDLE_KEEP_MS = 45_000L

        /**
         * Context window (prompt + image soft tokens + response). Never set before, which left
         * the library's own default in charge — and a vision call's image tokens plus the full
         * JSON-schema system prompt reused from the cloud path can outrun a small default, which
         * a native runtime answers with an abort rather than an exception.
         */
        const val DEFAULT_MAX_NUM_TOKENS = 4096
        private const val PROGRESS_HEARTBEAT_MS = 5_000L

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
         * The only way to obtain an engine. Takes the process-wide gate, then either reuses the
         * model the previous job left loaded (when it is the same file and can serve this
         * request) or closes that one, checks free memory against the model on disk and performs
         * the blocking native load — the caller is responsible for being off the main thread,
         * exactly as with the old constructor. The gate is released by [close], or immediately
         * if anything here throws (including the caller being cancelled while waiting for it).
         *
         * [freshLoad] closes a kept model and loads it again, for a caller that measures the load
         * itself (the AI settings Check).
         */
        suspend fun acquire(
            context: Context,
            modelFile: File,
            systemInstruction: String? = null,
            visionBackend: LiteRtBackend? = null,
            maxNumTokens: Int = DEFAULT_MAX_NUM_TOKENS,
            freshLoad: Boolean = false,
        ): LiteRtLmEngine {
            require(maxNumTokens > 0) { "maxNumTokens must be positive" }
            val effectiveMaxNumTokens = contextBudgetFor(modelFile, maxNumTokens)
            val key = ResidentModelKey.of(modelFile, visionBackend, effectiveMaxNumTokens)
            val appContext = context.applicationContext ?: context
            // Not withGate {}: this hands the engine back to its caller, so the release belongs
            // to close(), not to the end of this function.
            LocalInferenceGate.acquire(keepResident = true)
            return runCatching {
                ResidentLlm.cancelIdleClose()
                val kept = ResidentLlm.current?.takeIf { !freshLoad && it.key.canServe(key) }
                val model =
                    kept ?: run {
                        // Closed before the memory check, not after: the previous model releasing
                        // its memory is exactly the event that can turn a refusal into a pass.
                        LocalInferenceGate.closeResident()
                        LocalInferenceGate
                            .busyBlocking {
                                LocalInferenceMemoryGuard.requireHeadroom(
                                    appContext,
                                    modelFile,
                                    vision = visionBackend != null,
                                    contextTokens = effectiveMaxNumTokens,
                                )
                                LoadedLlm.load(appContext, modelFile, key)
                            }.also { ResidentLlm.install(appContext, it) }
                    }
                try {
                    LiteRtLmEngine(model, systemInstruction, reused = kept != null) { keepModel ->
                        ResidentLlm.jobEnded(keepModel)
                        LocalInferenceGate.release()
                    }
                } catch (error: Throwable) {
                    // A model that can't start a conversation is not worth keeping.
                    LocalInferenceGate.closeResident()
                    throw error
                }
            }.onFailure { LocalInferenceGate.release() }.getOrThrow()
        }

        /**
         * Closes the model kept loaded between jobs, if no job is using it right now. For an app
         * that is about to be stopped or is short of memory; a running job keeps its model.
         */
        fun closeIdleModel() = ResidentLlm.closeIfIdle()
    }
}

/** One loaded LiteRT-LM model, shared by consecutive [LiteRtLmEngine] jobs. */
internal class LoadedLlm private constructor(
    val engine: Engine,
    val key: ResidentModelKey,
    val backend: LiteRtBackend,
    val loadMs: Long,
    val gpuFallbackReason: String?,
) : Closeable {
    private val closed = AtomicBoolean(false)

    override fun close() {
        if (closed.compareAndSet(false, true)) engine.close()
    }

    companion object {
        private const val TAG = "LiteRtLmEngine"
        private const val CACHE_SUBDIR = "litertlm"

        /** GPU first, CPU if the GPU load fails or failed before on this device for this model. */
        fun load(
            context: Context,
            modelFile: File,
            key: ResidentModelKey,
        ): LoadedLlm {
            fun config(textBackend: Backend) =
                EngineConfig(
                    modelPath = modelFile.absolutePath,
                    backend = textBackend,
                    visionBackend = key.visionBackend?.toEngineBackend(),
                    maxNumTokens = key.maxNumTokens,
                    // A dedicated subdirectory, not the app's whole cache dir: app code writes and
                    // deletes its own temp files there (downscaled vision JPEGs, for one), and
                    // LiteRT-LM treats this directory as its own to cache compiled artifacts in.
                    cacheDir = File(context.cacheDir, CACHE_SUBDIR).apply { mkdirs() }.path,
                )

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
            val engine =
                loaded ?: loadEngine(config(Backend.CPU())).also {
                    gpuMemory.recordCpuLoad(gpuKey, System.currentTimeMillis() - cpuStartedAtMs)
                }
            val model = LoadedLlm(engine, key, loadedOn, System.currentTimeMillis() - startedAtMs, fallbackReason)
            Log.i(TAG, "${modelFile.name}: ${LocalBackendText.loadSummary(loadedOn == LiteRtBackend.GPU, model.loadMs, fallbackReason)}")
            return model
        }

        /** Initializes a new engine, releasing its native memory if initialization throws. */
        private fun loadEngine(config: EngineConfig): Engine {
            val engine = Engine(config)
            runCatching { engine.initialize() }.onFailure { engine.close() }.getOrThrow()
            return engine
        }
    }
}

/**
 * The one model kept loaded between jobs. Every read and write of [current] happens while the
 * caller holds [LocalInferenceGate], which is what keeps it safe without a lock of its own; the
 * idle timer and the memory callbacks take the gate (only if it is free) before closing it.
 */
private object ResidentLlm {
    @Volatile
    var current: LoadedLlm? = null
        private set

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val timerLock = Any()
    private var idleClose: Job? = null
    private val callbacksRegistered = AtomicBoolean(false)

    /** Call while holding the gate, with any previous model already closed. */
    fun install(
        context: Context,
        model: LoadedLlm,
    ) {
        current = model
        LocalInferenceGate.setResident {
            current = null
            runCatching { model.close() }.onFailure { Log.w(TAG, "Closing the kept model failed", it) }
        }
        registerMemoryCallbacks(context)
    }

    /** Call while still holding the gate, as a job lets go of the model. */
    fun jobEnded(keepModel: Boolean) {
        if (keepModel && current != null) {
            scheduleIdleClose()
        } else {
            LocalInferenceGate.closeResident()
        }
    }

    fun cancelIdleClose() =
        synchronized(timerLock) {
            idleClose?.cancel()
            idleClose = null
        }

    private fun scheduleIdleClose() =
        synchronized(timerLock) {
            idleClose?.cancel()
            idleClose =
                scope.launch {
                    delay(LiteRtLmEngine.IDLE_KEEP_MS)
                    closeIfIdle()
                }
        }

    fun closeIfIdle() {
        if (!LocalInferenceGate.hasResident()) return
        if (!LocalInferenceGate.tryAcquire()) return
        try {
            LocalInferenceGate.closeResident()
        } finally {
            LocalInferenceGate.release()
        }
    }

    /**
     * Frees the kept model as soon as the app leaves the screen or Android asks for memory back:
     * a cached app holding a 3 GB model is the first one the low-memory killer picks, and a
     * frozen app's idle timer never fires.
     */
    private fun registerMemoryCallbacks(context: Context) {
        if (!callbacksRegistered.compareAndSet(false, true)) return
        context.registerComponentCallbacks(
            object : ComponentCallbacks2 {
                override fun onTrimMemory(level: Int) {
                    if (level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) closeIfIdle()
                }

                override fun onConfigurationChanged(newConfig: Configuration) = Unit

                @Deprecated("Deprecated in Java")
                override fun onLowMemory() = closeIfIdle()
            },
        )
    }

    private const val TAG = "LiteRtLmEngine"
}

/**
 * Load-use-close in one call — the shape every one-shot caller wants. See [LiteRtLmEngine.acquire]
 * for the memory check, one-engine-at-a-time gate and the model kept between jobs.
 */
suspend fun <T> withLocalLlmEngine(
    context: Context,
    modelFile: File,
    systemInstruction: String? = null,
    visionBackend: LiteRtBackend? = null,
    maxNumTokens: Int = LiteRtLmEngine.DEFAULT_MAX_NUM_TOKENS,
    freshLoad: Boolean = false,
    block: suspend (LiteRtLmEngine) -> T,
): T = LiteRtLmEngine.acquire(context, modelFile, systemInstruction, visionBackend, maxNumTokens, freshLoad).use { block(it) }
