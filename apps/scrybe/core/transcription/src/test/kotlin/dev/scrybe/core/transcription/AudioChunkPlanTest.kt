package dev.scrybe.core.transcription

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioChunkPlanTest {
    private val mb = 1024L * 1024L
    private val maxBytes = 20 * mb
    private val fiveMinutes = 5 * 60_000L
    private val overlap = 1_500L

    // 128 kbps AAC: 16,000 bytes per second.
    private fun bytesAt128k(durationMs: Long) = durationMs * 16

    @Test
    fun shortRecordingIsOneChunk() {
        val plan = AudioChunkPlan.plan(4 * 60_000L, bytesAt128k(4 * 60_000L), maxBytes, fiveMinutes, overlap)
        assertEquals(listOf(PlannedChunk(0, 4 * 60_000L)), plan)
    }

    @Test
    fun twentyFiveMinutesUnderTheSizeLimitIsStillSplitByLength() {
        val duration = 25 * 60_000L
        val size = bytesAt128k(duration) // about 24 MB
        val smallSize = 10 * mb // e.g. a low-bitrate recording
        for (bytes in listOf(size, smallSize)) {
            val plan = AudioChunkPlan.plan(duration, bytes, maxBytes, fiveMinutes, overlap)
            assertTrue("expected several chunks, got $plan", plan.size >= 6)
            plan.forEach { chunk ->
                assertTrue("chunk too long: $chunk", chunk.endMs - chunk.startMs <= fiveMinutes)
            }
        }
    }

    @Test
    fun chunksCoverTheWholeRecordingWithOverlap() {
        val duration = 2 * 60 * 60_000L + 17_345L
        val plan = AudioChunkPlan.plan(duration, bytesAt128k(duration), maxBytes, fiveMinutes, overlap)
        assertEquals(0L, plan.first().startMs)
        assertEquals(duration, plan.last().endMs)
        plan.zipWithNext().forEach { (a, b) ->
            assertEquals("chunks should overlap by $overlap ms", a.endMs - overlap, b.startMs)
        }
        plan.forEach { assertTrue(it.endMs - it.startMs <= fiveMinutes) }
    }

    @Test
    fun highBitrateIsLimitedBySize() {
        // 256 kbps: 32,000 bytes per second, so 20 MB holds about 10.9 minutes; a 5-minute cap still wins.
        // With a 20-minute cap, size decides.
        val duration = 60 * 60_000L
        val size = duration * 32
        val plan = AudioChunkPlan.plan(duration, size, maxBytes, 20 * 60_000L, overlap)
        val bytesPerMs = size.toDouble() / duration
        plan.forEach { chunk ->
            assertTrue("chunk over 20 MB: $chunk", (chunk.endMs - chunk.startMs) * bytesPerMs <= maxBytes)
        }
        assertEquals(duration, plan.last().endMs)
    }

    @Test
    fun zeroOverlapLeavesNoGapOrRepeat() {
        val duration = 47 * 60_000L
        val plan = AudioChunkPlan.plan(duration, bytesAt128k(duration), maxBytes, 20 * 60_000L, 0)
        plan.zipWithNext().forEach { (a, b) -> assertEquals(a.endMs, b.startMs) }
        assertEquals(3, plan.size)
    }
}
