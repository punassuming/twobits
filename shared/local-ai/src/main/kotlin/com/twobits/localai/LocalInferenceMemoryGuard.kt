package com.twobits.localai

import android.app.ActivityManager
import android.content.Context
import com.twobits.core.localmodels.DEFAULT_MAX_CONTEXT_TOKENS
import java.io.File

/** One reading of [ActivityManager.getMemoryInfo], in bytes. */
data class MemorySnapshot(
    val availBytes: Long,
    val totalBytes: Long,
    /** Below this much available memory the OS starts killing background processes. */
    val thresholdBytes: Long,
    val lowMemory: Boolean,
) {
    val availMb: Long get() = availBytes / BYTES_PER_MB
    val totalMb: Long get() = totalBytes / BYTES_PER_MB

    /** Short form for log lines, e.g. `mem=1432/5891 MB`. */
    fun summary(): String = "mem=$availMb/$totalMb MB"

    companion object {
        const val BYTES_PER_MB = 1024L * 1024L
    }
}

/** Thrown by [LocalInferenceMemoryGuard.requireHeadroom] — carries the actual numbers in [message]. */
class InsufficientMemoryException(
    message: String,
) : RuntimeException(message)

/**
 * Refuses to start a native model load the device can't fit. Without this, the only outcome of
 * loading a multi-GB LiteRT-LM model on a device that's short on RAM is the low-memory killer
 * SIGKILLing the process partway through — no Kotlin exception, no tombstone, nothing in the
 * app's own logs beyond a dangling "-start" entry. A refusal here is an ordinary exception every
 * caller's existing `runCatching` already turns into an in-app error and a Debug Log entry, with
 * the real numbers attached.
 *
 * The headroom factors are deliberately rough: LiteRT-LM memory-maps the weights, so the
 * resident footprint is roughly the file size plus KV cache/activations for text, and the image
 * encoder plus its soft tokens on top for vision. They're meant to catch the hopeless case
 * (a 2.4 GB model with 1 GB free), not to be a precise accounting.
 *
 * What the factors *do* track is the context window, because the KV cache is linear in token
 * count and used to be ignored entirely — the allowance was fixed at whatever suited a
 * 4096-token window and then applied to every model and every window size alike. It is now
 * scaled by the window actually being requested, calibrated so a default-sized window demands
 * exactly what it demanded before. No attempt is made to model layers or head dimensions per
 * architecture: that data is not in the catalog, and a precise-looking number derived from
 * guesses would be worse than an honestly rough one.
 */
object LocalInferenceMemoryGuard {
    private const val TEXT_HEADROOM_FACTOR = 1.1
    private const val VISION_HEADROOM_FACTOR = 1.3

    fun snapshot(context: Context): MemorySnapshot? {
        val activityManager = context.getSystemService(ActivityManager::class.java) ?: return null
        val info = ActivityManager.MemoryInfo()
        activityManager.getMemoryInfo(info)
        return MemorySnapshot(
            availBytes = info.availMem,
            totalBytes = info.totalMem,
            thresholdBytes = info.threshold,
            lowMemory = info.lowMemory,
        )
    }

    fun requiredBytes(
        modelFile: File,
        vision: Boolean,
        contextTokens: Int = DEFAULT_MAX_CONTEXT_TOKENS,
    ): Long {
        val factor = if (vision) VISION_HEADROOM_FACTOR else TEXT_HEADROOM_FACTOR
        // The part above 1.0 is the KV-cache/activation allowance, so that is the part that
        // scales with the window; the weights themselves are mapped and do not.
        val allowance = (factor - 1.0) * (contextTokens.toDouble() / DEFAULT_MAX_CONTEXT_TOKENS)
        return (modelFile.length() * (1.0 + allowance)).toLong()
    }

    /**
     * Throws [InsufficientMemoryException] when the device is already in its low-memory state or
     * the memory left above the OS's kill threshold is less than [requiredBytes]. A device whose
     * memory can't be read at all (no [ActivityManager]) is let through rather than blocked.
     */
    fun requireHeadroom(
        context: Context,
        modelFile: File,
        vision: Boolean,
        contextTokens: Int = DEFAULT_MAX_CONTEXT_TOKENS,
    ) {
        val snapshot = snapshot(context) ?: return
        val required = requiredBytes(modelFile, vision, contextTokens)
        val usable = snapshot.availBytes - snapshot.thresholdBytes
        if (!snapshot.lowMemory && usable >= required) return
        throw InsufficientMemoryException(refusalMessage(modelFile.nameWithoutExtension, required, snapshot))
    }

    /**
     * The numbers in the message are the ones the decision used. It used to quote the phone's
     * whole available memory while comparing against what is left above Android's kill line, so
     * a refusal could read "needs about 2715 MB free; only 2834 MB is available".
     */
    internal fun refusalMessage(
        modelName: String,
        requiredBytes: Long,
        snapshot: MemorySnapshot,
    ): String {
        val requiredMb = requiredBytes / MemorySnapshot.BYTES_PER_MB
        val usableMb = ((snapshot.availBytes - snapshot.thresholdBytes) / MemorySnapshot.BYTES_PER_MB).coerceAtLeast(0)
        val state =
            if (snapshot.lowMemory) {
                "the phone is already low on memory"
            } else {
                "only $usableMb MB can be used before Android starts closing apps " +
                    "(${snapshot.availMb} MB free, of ${snapshot.totalMb} MB)"
            }
        return "Not enough free memory to run $modelName (needs about $requiredMb MB; $state). " +
            "Close other apps or pick a smaller model."
    }
}
