package com.twobits.localai

import android.annotation.SuppressLint
import android.content.Context
import java.io.File

/**
 * Remembers, per model file, whether LiteRT-LM's GPU backend has worked on this device, so the
 * engine tries the GPU first and falls back to the CPU without paying for a failed GPU load on
 * every call.
 *
 * A GPU driver can fail in two ways. Most failures throw during engine setup, and
 * [LiteRtLmEngine] records them with [recordFailure]. Some abort the process from native code
 * instead, leaving no exception to catch. To survive those, [recordAttempt] is written
 * synchronously before the GPU load and cleared by [recordSuccess]: an attempt still pending on
 * the next launch means the last one never came back, and the model stays on the CPU from then on.
 *
 * Holds no LiteRT-LM types, so it can be tested on the JVM (LiteRT-LM's classes need Java 25).
 */
class GpuBackendMemory(
    private val store: Store,
) {
    interface Store {
        fun get(key: String): String?

        /** Must be durable on return: a native abort can follow immediately. */
        fun putNow(
            key: String,
            value: String,
        )
    }

    fun shouldTryGpu(modelKey: String): Boolean = store.get(modelKey) == null || store.get(modelKey) == WORKED

    fun recordAttempt(modelKey: String) {
        if (store.get(modelKey) != WORKED) store.putNow(modelKey, PENDING)
    }

    fun recordSuccess(modelKey: String) = store.putNow(modelKey, WORKED)

    fun recordFailure(modelKey: String) = store.putNow(modelKey, FAILED)

    companion object {
        internal const val PENDING = "pending"
        internal const val WORKED = "worked"
        internal const val FAILED = "failed"
        private const val PREFS = "twobits_local_ai_gpu"

        /** Name plus size, so a replaced download of the same name gets a fresh try. */
        fun keyFor(modelFile: File): String = "${modelFile.name}:${modelFile.length()}"

        fun from(context: Context): GpuBackendMemory {
            val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            return GpuBackendMemory(
                object : Store {
                    override fun get(key: String): String? = prefs.getString(key, null)

                    // commit(), not apply(): the attempt marker must be on disk before a GPU load
                    // that may abort the process.
                    @SuppressLint("ApplySharedPref")
                    override fun putNow(
                        key: String,
                        value: String,
                    ) {
                        prefs.edit().putString(key, value).commit()
                    }
                },
            )
        }
    }
}
