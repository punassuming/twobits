package dev.scrybe.core.localai

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/**
 * Pushes an hour of synthetic audio through [StretchRunner] the way the decoder delivers it, in
 * uneven blocks, and checks that every bit of speech is transcribed exactly once, from the right
 * samples, while only a few minutes of audio are ever held.
 */
class StretchRunnerTest {
    private val rate = 16_000
    private val stretchSeconds = 180
    private val hourSamples = 60 * 60 * rate

    /** Speech that follows a fixed pattern: 7 s of talk, 2 s of pause, and one 4-minute monologue. */
    private fun isSpeech(absolute: Long): Boolean {
        val second = absolute / rate
        if (second in 1_000L until 1_240L) return true
        return second % 9 < 7
    }

    /** Each sample carries its own position (mod 2^20, exact in a float), to check what is sent. */
    private fun sampleAt(absolute: Long) = (absolute % (1 shl 20)).toFloat()

    private class Sent(
        val start: Long,
        val end: Long,
    )

    /** [detectFor] builds the detector, given a way to ask the runner how far it has got. */
    private suspend fun runHour(
        sent: MutableList<Sent>,
        detectFor: ((() -> Long) -> (FloatArray, Int) -> List<SampleSpan>)?,
    ): StretchRunner {
        var current: StretchRunner? = null
        val detect = detectFor?.invoke { checkNotNull(current).processedSamples }
        val runner =
            StretchRunner(rate, stretchSeconds, detect) { samples, windows, offset ->
                windows.flatten().forEach { span ->
                    // The samples handed over are the recording's own, at the right place.
                    assertEquals(sampleAt(offset + span.start), samples[span.start], 0f)
                    assertEquals(sampleAt(offset + span.end - 1), samples[span.end - 1], 0f)
                    sent += Sent(offset + span.start, offset + span.end)
                }
            }
        current = runner
        val random = Random(7)
        var position = 0L
        while (position < hourSamples) {
            val size = minOf(random.nextInt(512, 9_000).toLong(), hourSamples - position).toInt()
            runner.accept(FloatArray(size) { sampleAt(position + it) })
            position += size
        }
        runner.finish()
        return runner
    }

    /** Fake voice detection that reads the pattern above, using how far the runner has got. */
    private fun patternDetector(runnerOffset: () -> Long): (FloatArray, Int) -> List<SampleSpan> =
        { _, length ->
            val offset = runnerOffset()
            val spans = mutableListOf<SampleSpan>()
            var start = -1
            for (i in 0 until length) {
                val speech = isSpeech(offset + i)
                if (speech && start < 0) start = i
                if (!speech && start >= 0) {
                    spans += SampleSpan(start, i)
                    start = -1
                }
            }
            if (start >= 0) spans += SampleSpan(start, length)
            spans
        }

    @Test
    fun anHourWithVoiceDetectionIsHeardOnceAndMemoryStaysFlat() =
        runTest {
            val sent = mutableListOf<Sent>()
            val r = runHour(sent) { offset -> patternDetector(offset) }

            assertEquals(hourSamples.toLong(), r.processedSamples)
            assertTrue(r.usedVoiceDetection)
            // Never more than a stretch and a half held, however long the recording.
            assertTrue("held ${r.peakHeldSamples}", r.peakHeldSamples <= r.stretchSamples * 3 / 2 + 9_000)

            // No sample is sent twice.
            val sorted = sent.sortedBy { it.start }
            sorted.zipWithNext().forEach { (a, b) -> assertTrue("overlap at ${b.start}", b.start >= a.end) }

            // Every speech sample is sent.
            var missed = 0L
            var cursor = 0
            for (absolute in 0L until hourSamples step 400L) {
                if (!isSpeech(absolute)) continue
                while (cursor < sorted.size && sorted[cursor].end <= absolute) cursor++
                if (cursor >= sorted.size || sorted[cursor].start > absolute) missed++
            }
            assertEquals("speech samples never transcribed", 0L, missed)
        }

    @Test
    fun withoutVoiceDetectionEverySampleIsSentInWholeWindows() =
        runTest {
            val sent = mutableListOf<Sent>()
            val runner = runHour(sent, null)
            assertFalse(runner.usedVoiceDetection)
            assertEquals(hourSamples.toLong(), runner.processedSamples)
            val sorted = sent.sortedBy { it.start }
            assertEquals(0L, sorted.first().start)
            assertEquals(hourSamples.toLong(), sorted.last().end)
            sorted.zipWithNext().forEach { (a, b) -> assertEquals(a.end, b.start) }
            val window = SpeechWindows.MAX_WINDOW_SECONDS * rate
            sorted.dropLast(1).forEach { assertEquals(window.toLong(), it.end - it.start) }
        }

    @Test
    fun detectionFailingFallsBackToFixedWindowsAndKeepsGoing() =
        runTest {
            val sent = mutableListOf<Sent>()
            val runner = runHour(sent) { { _, _ -> error("model failed to load") } }
            assertFalse(runner.usedVoiceDetection)
            assertEquals(hourSamples.toLong(), sent.sumOf { it.end - it.start })
        }
}
