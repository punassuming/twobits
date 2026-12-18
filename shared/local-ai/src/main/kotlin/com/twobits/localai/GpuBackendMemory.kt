package com.twobits.localai

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.File
import java.io.FileOutputStream
import java.util.Properties
import java.util.concurrent.ConcurrentHashMap

/**
 * Where an on-device text model runs on this phone, as last seen. Read by the AI settings screens,
 * so the user can tell whether the GPU path works, and why it doesn't when it doesn't.
 */
sealed interface GpuBackendState {
    /** The model has never been loaded since it was downloaded (or since "Try GPU again"). */
    data object NotTried : GpuBackendState

    /** A GPU load is running right now in this process. */
    data object Loading : GpuBackendState

    data class OnGpu(
        val loadMs: Long?,
        val atMs: Long?,
    ) : GpuBackendState

    /**
     * The GPU failed for this model, so it runs on the CPU until the user asks for another try.
     * [crashed] means the app closed during a GPU load and never came back to record why.
     */
    data class OnCpu(
        val reason: String,
        val crashed: Boolean,
        val loadMs: Long?,
        val atMs: Long?,
    ) : GpuBackendState
}

/**
 * Remembers, per model file, whether LiteRT-LM's GPU backend has worked on this device, so the
 * engine tries the GPU first and falls back to the CPU without paying for a failed GPU load on
 * every call. It also keeps why the GPU failed and how long the last load took, for [state].
 *
 * A GPU driver can fail in two ways. Most failures throw during engine setup, and
 * [LiteRtLmEngine] records them with [recordFailure]. Some abort the process from native code
 * instead, leaving no exception to catch. To survive those, [recordAttempt] is written
 * synchronously before the GPU load and cleared by [recordSuccess]: an attempt still pending on
 * the next launch means the last one never came back, and the model stays on the CPU from then on.
 * [reset] forgets all of it, so the next load tries the GPU again.
 *
 * Holds no LiteRT-LM types, so it can be tested on the JVM (LiteRT-LM's classes need Java 25).
 */
class GpuBackendMemory(
    private val store: Store,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    interface Store {
        fun get(key: String): String?

        /** Must be durable on return: a native abort can follow immediately. Null removes [key]. */
        fun putNow(
            key: String,
            value: String?,
        )
    }

    fun shouldTryGpu(modelKey: String): Boolean {
        val state = read(modelKey)?.state
        return state == null || state == WORKED
    }

    fun state(modelKey: String): GpuBackendState {
        val record = read(modelKey) ?: return GpuBackendState.NotTried
        return when (record.state) {
            WORKED -> GpuBackendState.OnGpu(record.loadMs, record.atMs)
            FAILED -> GpuBackendState.OnCpu(record.reason ?: UNKNOWN_REASON, crashed = false, record.loadMs, record.atMs)
            CRASHED -> GpuBackendState.OnCpu(CRASH_REASON, crashed = true, record.loadMs, record.atMs)
            PENDING ->
                if (modelKey in inFlight) {
                    GpuBackendState.Loading
                } else {
                    GpuBackendState.OnCpu(CRASH_REASON, crashed = true, record.loadMs, record.atMs)
                }
            else -> GpuBackendState.NotTried
        }
    }

    fun recordAttempt(modelKey: String) {
        inFlight += modelKey
        val current = read(modelKey)
        if (current?.state != WORKED) write(modelKey, Record(PENDING, clock(), current?.loadMs, null))
    }

    fun recordSuccess(
        modelKey: String,
        loadMs: Long? = null,
    ) {
        inFlight -= modelKey
        write(modelKey, Record(WORKED, clock(), loadMs, null))
    }

    fun recordFailure(
        modelKey: String,
        reason: String? = null,
    ) {
        inFlight -= modelKey
        write(modelKey, Record(FAILED, clock(), null, reason?.let(::tidyReason)))
    }

    /**
     * A pending attempt left by an earlier run means that run died during the GPU load. Turns it
     * into a settled crash, so the record stops reading as an attempt that might still finish.
     */
    fun settleAbandonedAttempt(modelKey: String) {
        val record = read(modelKey) ?: return
        if (record.state == PENDING && modelKey !in inFlight) {
            write(modelKey, Record(CRASHED, record.atMs ?: clock(), record.loadMs, null))
        }
    }

    /** Keeps how long the CPU load took, on a model that runs on the CPU because the GPU failed. */
    fun recordCpuLoad(
        modelKey: String,
        loadMs: Long,
    ) {
        val record = read(modelKey) ?: return
        if (record.state == FAILED || record.state == CRASHED) write(modelKey, record.copy(loadMs = loadMs))
    }

    /** Forgets everything about [modelKey]: the next load tries the GPU again. */
    fun reset(modelKey: String) {
        inFlight -= modelKey
        store.putNow(modelKey, null)
        changeCounter.update { it + 1 }
    }

    private data class Record(
        val state: String,
        val atMs: Long?,
        val loadMs: Long?,
        val reason: String?,
    )

    // One value per model, so every update is a single durable write: "state|atMs|loadMs|reason".
    // Values written before this format ("worked", "failed", "pending") still read as a state.
    private fun read(modelKey: String): Record? {
        val raw = store.get(modelKey) ?: return null
        val parts = raw.split(SEPARATOR, limit = 4)
        return Record(
            state = parts[0],
            atMs = parts.getOrNull(1)?.toLongOrNull(),
            loadMs = parts.getOrNull(2)?.toLongOrNull(),
            reason = parts.getOrNull(3)?.takeIf { it.isNotEmpty() },
        )
    }

    private fun write(
        modelKey: String,
        record: Record,
    ) {
        val value =
            listOf(record.state, record.atMs?.toString().orEmpty(), record.loadMs?.toString().orEmpty(), record.reason.orEmpty())
                .joinToString(SEPARATOR.toString())
        store.putNow(modelKey, value)
        changeCounter.update { it + 1 }
    }

    companion object {
        internal const val PENDING = "pending"
        internal const val WORKED = "worked"
        internal const val FAILED = "failed"
        internal const val CRASHED = "crashed"
        private const val SEPARATOR = '|'
        private const val MAX_REASON_CHARS = 200
        private const val PREFS = "twobits_local_ai_gpu"
        private const val FILE_NAME = "local_ai_gpu_backend.properties"
        const val CRASH_REASON = "The app closed while this model was loading on the GPU"
        private const val UNKNOWN_REASON = "The GPU load failed"

        /** GPU loads under way in this process, so a pending record reads as loading, not a crash. */
        private val inFlight: MutableSet<String> = ConcurrentHashMap.newKeySet()

        private val changeCounter = MutableStateFlow(0L)

        /** Stands in for a process restart in JVM tests: nothing is loading any more. */
        internal fun forgetInFlightForTest() = inFlight.clear()

        /** Ticks on every change made in this process, so a settings screen can read [state] again. */
        val changes: StateFlow<Long> = changeCounter.asStateFlow()

        /** Name plus size, so a replaced download of the same name gets a fresh try. */
        fun keyFor(modelFile: File): String = "${modelFile.name}:${modelFile.length()}"

        /** One line for a log or a screen: the exception's type and message, without newlines. */
        fun describeFailure(error: Throwable): String {
            val message = error.message?.takeIf { it.isNotBlank() }
            return tidyReason(if (message == null) error.javaClass.simpleName else "${error.javaClass.simpleName}: $message")
        }

        private fun tidyReason(reason: String): String =
            reason
                .replace(SEPARATOR, '/')
                .replace(Regex("\\s+"), " ")
                .trim()
                .let { if (it.length > MAX_REASON_CHARS) it.take(MAX_REASON_CHARS - 1) + "…" else it }

        @Volatile private var shared: GpuBackendMemory? = null

        fun from(context: Context): GpuBackendMemory {
            shared?.let { return it }
            return synchronized(this) {
                shared ?: GpuBackendMemory(FileStore.open(context.applicationContext)).also { shared = it }
            }
        }

        /**
         * A small properties file rather than SharedPreferences: the screen that shows the state
         * and the code that loads models may one day run in different processes, and
         * SharedPreferences caches per process, so one would never see the other's writes. A file
         * read afresh each time has no such cache. Each write goes to a temp file, is synced to
         * disk, then renamed over the old one, so it is on disk before a GPU load that may abort.
         */
        private class FileStore(
            private val file: File,
        ) : Store {
            private val lock = Any()

            override fun get(key: String): String? = synchronized(lock) { load().getProperty(key) }

            override fun putNow(
                key: String,
                value: String?,
            ) = synchronized(lock) {
                val props = load()
                if (value == null) props.remove(key) else props.setProperty(key, value)
                save(props)
            }

            private fun load(): Properties =
                Properties().apply {
                    if (file.exists()) runCatching { file.inputStream().use { load(it) } }
                }

            private fun save(props: Properties) {
                val temp = File(file.parentFile, "${file.name}.tmp")
                FileOutputStream(temp).use { out ->
                    props.store(out, null)
                    out.fd.sync()
                }
                if (!temp.renameTo(file)) {
                    file.delete()
                    temp.renameTo(file)
                }
            }

            companion object {
                fun open(context: Context): FileStore {
                    val store = FileStore(File(context.filesDir, FILE_NAME))
                    if (!store.file.exists()) {
                        // Carries over what the SharedPreferences version learned, above all a GPU
                        // that crashed the app: forgetting it would crash the app once more.
                        val old = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).all
                        val props = Properties()
                        old.forEach { (key, value) -> if (value is String) props.setProperty(key, value) }
                        store.save(props)
                    }
                    return store
                }
            }
        }
    }
}
