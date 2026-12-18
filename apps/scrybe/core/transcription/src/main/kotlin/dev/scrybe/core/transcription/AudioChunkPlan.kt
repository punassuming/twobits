package dev.scrybe.core.transcription

import kotlin.math.ceil
import kotlin.math.max

/** One piece of a recording to upload: [startMs] inclusive, [endMs] exclusive, both into the original. */
data class PlannedChunk(
    val startMs: Long,
    val endMs: Long,
)

/**
 * Decides where a recording is cut for a cloud transcription call. Pure, so it is unit-tested
 * without MediaExtractor.
 *
 * A cut has to respect two limits, not one. OpenAI takes at most 25 MB per request (split at
 * [maxBytes] here), but its newer transcription models also stop by length: gpt-4o-transcribe
 * refuses audio over 1500 s outright, and the gpt-4o family stops writing after about 2,000
 * output tokens, which a fast talker reaches in 8 to 10 minutes. The cut used to look at bytes
 * only, so a 128 kbps recording went up whole until about 22 minutes, and at 64 or 96 kbps until
 * 29 to 43 minutes; those calls came back refused or with the end of the transcript missing.
 *
 * Each chunk after the first also starts [overlapMs] early, so a word cut in half at one edge is
 * heard whole in the next chunk; [TranscriptSeams] then drops the words the two chunks share.
 */
object AudioChunkPlan {
    fun plan(
        durationMs: Long,
        fileSizeBytes: Long,
        maxBytes: Long,
        maxDurationMs: Long,
        overlapMs: Long,
    ): List<PlannedChunk> {
        require(durationMs > 0) { "durationMs must be positive, was $durationMs" }
        require(maxBytes > 0 && maxDurationMs > 0) { "limits must be positive" }
        if (fileSizeBytes <= maxBytes && durationMs <= maxDurationMs) {
            return listOf(PlannedChunk(0, durationMs))
        }
        // How long a chunk can be and still fit [maxBytes], including the overlap it carries.
        val bytesPerMs = max(fileSizeBytes.toDouble() / durationMs, 1e-9)
        val bySize = (maxBytes / bytesPerMs).toLong() - overlapMs
        val longest = minOf(bySize, maxDurationMs - overlapMs).coerceAtLeast(MIN_CHUNK_MS)
        val count = ceil(durationMs.toDouble() / longest).toInt().coerceAtLeast(1)
        // Even lengths, so the last chunk is never a few seconds of tail on its own.
        val step = durationMs.toDouble() / count
        return (0 until count).map { index ->
            val cut = (index * step).toLong()
            val start = if (index == 0) 0L else (cut - overlapMs).coerceAtLeast(0L)
            val end = if (index == count - 1) durationMs else ((index + 1) * step).toLong()
            PlannedChunk(start, end)
        }
    }

    private const val MIN_CHUNK_MS = 30_000L
}
