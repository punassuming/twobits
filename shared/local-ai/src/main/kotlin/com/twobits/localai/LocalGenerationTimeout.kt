package com.twobits.localai

/**
 * A generation deadline expired. The message distinguishes *where* it stalled, because that
 * separates opposite diagnoses that previously read identically in the Debug Log.
 *
 * No output at all points at the model or the engine — a load that never produced a token.
 * Output that stopped arriving long before the deadline points at the completion path instead:
 * the library finished generating and then failed to hand the result back. A throw on LiteRT-LM's
 * own callback thread cannot be caught from here, so a deadline is the only symptom this side
 * ever sees, and the counts are the only way to tell which one it was.
 *
 * The deadline runs on a clock that stops while the phone sleeps or Android has frozen the app,
 * and the times in the message are wall-clock times, so a gap between the two means the app was
 * paused rather than the model being slow. That is said outright, because it used to read as a
 * contradiction ("timed out after 90s ... last 392s before the deadline").
 */
class LocalGenerationTimeoutException(
    timeoutMs: Long,
    receivedMessageCount: Int,
    wallElapsedMs: Long,
    silentMs: Long?,
    cause: Throwable,
) : RuntimeException(describeGenerationTimeout(timeoutMs, receivedMessageCount, wallElapsedMs, silentMs), cause)

/** Pure, so JVM tests cover it without loading LiteRT-LM. */
internal fun describeGenerationTimeout(
    timeoutMs: Long,
    receivedMessageCount: Int,
    wallElapsedMs: Long,
    silentMs: Long?,
): String {
    val seconds = timeoutMs / 1_000
    val base =
        if (receivedMessageCount == 0 || silentMs == null) {
            "Local generation timed out after ${seconds}s with no output at all, and was cancelled"
        } else {
            "Local generation timed out after ${seconds}s and was cancelled — " +
                "$receivedMessageCount chunks received, the last ${silentMs / 1_000}s before it was stopped"
        }
    val pausedMs = wallElapsedMs - timeoutMs
    return if (pausedMs >= PAUSE_NOTE_THRESHOLD_MS) {
        "$base. It took ${wallElapsedMs / 1_000}s in all, so the app was paused for about " +
            "${pausedMs / 1_000}s (phone asleep or app in the background)"
    } else {
        base
    }
}

private const val PAUSE_NOTE_THRESHOLD_MS = 15_000L
