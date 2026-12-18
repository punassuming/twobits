package dev.scrybe.core.localai

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class SegmentCutsTest {
    private val rate = 16_000
    private val stretch = 180 * rate

    private fun seconds(value: Double) = (value * rate).toInt()

    @Test
    fun lastStretchIsAlwaysTakenWhole() {
        val spans = listOf(SampleSpan(seconds(170.0), stretch))
        assertEquals(stretch, SegmentCuts.speechCut(spans, stretch, rate, isLast = true))
    }

    @Test
    fun silenceAtTheEndTakesTheWholeStretch() {
        val spans = listOf(SampleSpan(seconds(10.0), seconds(50.0)), SampleSpan(seconds(100.0), seconds(170.0)))
        assertEquals(stretch, SegmentCuts.speechCut(spans, stretch, rate, isLast = false))
    }

    @Test
    fun speechRunningIntoTheEndIsCarriedToTheNextStretch() {
        val spans = listOf(SampleSpan(seconds(10.0), seconds(150.0)), SampleSpan(seconds(160.0), stretch))
        val cut = SegmentCuts.speechCut(spans, stretch, rate, isLast = false)
        // Cut just before the running speech starts, after the previous span ends.
        assertEquals(seconds(160.0) - seconds(SpeechWindows.PAD_SECONDS.toDouble()), cut)
    }

    @Test
    fun cutNeverReachesIntoThePreviousSpan() {
        val spans = listOf(SampleSpan(seconds(10.0), seconds(159.9)), SampleSpan(seconds(160.0), stretch))
        assertEquals(seconds(159.9), SegmentCuts.speechCut(spans, stretch, rate, isLast = false))
    }

    @Test
    fun oneLongMonologueIsCutAtTheEndRatherThanCarriedForever() {
        val spans = listOf(SampleSpan(seconds(30.0), stretch))
        assertEquals(stretch, SegmentCuts.speechCut(spans, stretch, rate, isLast = false))
    }

    @Test
    fun fixedCutKeepsWholeWindowsAndCarriesTheRest() {
        val window = SpeechWindows.MAX_WINDOW_SECONDS * rate
        assertEquals(6 * window, SegmentCuts.fixedCut(stretch, rate, isLast = false))
        assertEquals(stretch, SegmentCuts.fixedCut(stretch, rate, isLast = true))
        assertEquals(window / 2, SegmentCuts.fixedCut(window / 2, rate, isLast = false))
    }

    @Test
    fun spansBeforeClipsAtTheCut() {
        val spans = listOf(SampleSpan(0, 100), SampleSpan(150, 300), SampleSpan(400, 500))
        assertEquals(listOf(SampleSpan(0, 100), SampleSpan(150, 200)), SegmentCuts.spansBefore(spans, 200))
    }

    @Test
    fun fixedWindowsCoverTheCut() {
        val window = SpeechWindows.MAX_WINDOW_SECONDS * rate
        val windows = SegmentCuts.fixedWindows(window * 2 + 5, rate)
        assertEquals(3, windows.size)
        assertEquals(SampleSpan(window * 2, window * 2 + 5), windows.last().single())
    }

    @Test
    fun sampleBufferAppendsAndCarries() {
        val buffer = SampleBuffer(2)
        buffer.append(floatArrayOf(1f, 2f, 3f))
        buffer.append(floatArrayOf(4f, 5f))
        assertEquals(5, buffer.size)
        buffer.consume(3)
        assertEquals(2, buffer.size)
        assertArrayEquals(floatArrayOf(4f, 5f), buffer.samples.copyOf(buffer.size), 0f)
        buffer.append(floatArrayOf(6f))
        assertArrayEquals(floatArrayOf(4f, 5f, 6f), buffer.samples.copyOf(buffer.size), 0f)
    }
}
