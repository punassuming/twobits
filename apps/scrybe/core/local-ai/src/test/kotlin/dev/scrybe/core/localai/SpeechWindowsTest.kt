package dev.scrybe.core.localai

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeechWindowsTest {
    private val rate = 16_000
    private val pad = (SpeechWindows.PAD_SECONDS * rate).toInt()
    private val maxWindow = SpeechWindows.MAX_WINDOW_SECONDS * rate

    @Test
    fun `no speech gives no windows`() {
        assertTrue(SpeechWindows.group(emptyList(), totalSamples = 20 * rate, sampleRate = rate).isEmpty())
    }

    @Test
    fun `a span is padded on both sides and kept inside the recording`() {
        val windows = SpeechWindows.group(listOf(SampleSpan(100, 2 * rate)), totalSamples = 3 * rate, sampleRate = rate)
        assertEquals(listOf(listOf(SampleSpan(0, 2 * rate + pad))), windows)
    }

    @Test
    fun `spans that touch after padding merge into one`() {
        val windows =
            SpeechWindows.group(
                listOf(SampleSpan(rate, 2 * rate), SampleSpan(2 * rate + pad, 3 * rate)),
                totalSamples = 10 * rate,
                sampleRate = rate,
            )
        assertEquals(listOf(listOf(SampleSpan(rate - pad, 3 * rate + pad))), windows)
    }

    @Test
    fun `speech separated by silence shares a window and leaves the silence out`() {
        val windows =
            SpeechWindows.group(
                listOf(SampleSpan(rate, 5 * rate), SampleSpan(45 * rate, 50 * rate)),
                totalSamples = 60 * rate,
                sampleRate = rate,
            )
        assertEquals(1, windows.size)
        assertEquals(listOf(SampleSpan(rate - pad, 5 * rate + pad), SampleSpan(45 * rate - pad, 50 * rate + pad)), windows[0])
    }

    @Test
    fun `no window holds more than 28 seconds`() {
        val spans = (0 until 12).map { SampleSpan(it * 10 * rate, it * 10 * rate + 8 * rate) }
        val windows = SpeechWindows.group(spans, totalSamples = 130 * rate, sampleRate = rate)
        windows.forEach { window -> assertTrue(window.sumOf { it.length } <= maxWindow) }
        assertEquals(spans.size, windows.sumOf { it.size })
    }

    @Test
    fun `a long run of speech is split at the window length`() {
        val windows = SpeechWindows.group(listOf(SampleSpan(0, 70 * rate)), totalSamples = 70 * rate, sampleRate = rate)
        assertEquals(
            listOf(
                listOf(SampleSpan(0, maxWindow)),
                listOf(SampleSpan(maxWindow, 2 * maxWindow)),
                listOf(SampleSpan(2 * maxWindow, 70 * rate)),
            ),
            windows,
        )
    }

    @Test
    fun `out of order and empty spans are handled`() {
        val windows =
            SpeechWindows.group(
                listOf(SampleSpan(5 * rate, 6 * rate), SampleSpan(3 * rate, 3 * rate), SampleSpan(rate, 2 * rate)),
                totalSamples = 10 * rate,
                sampleRate = rate,
            )
        assertEquals(listOf(listOf(SampleSpan(rate - pad, 2 * rate + pad), SampleSpan(5 * rate - pad, 6 * rate + pad))), windows)
    }

    @Test
    fun `a window's samples are its spans back to back`() {
        val samples = FloatArray(10) { it.toFloat() }
        assertArrayEquals(
            floatArrayOf(1f, 2f, 6f, 7f, 8f),
            SpeechWindows.samplesOf(samples, listOf(SampleSpan(1, 3), SampleSpan(6, 9))),
            0f,
        )
    }

    @Test
    fun `resampling changes the length by the rate ratio and keeps a ramp a ramp`() {
        val ramp = FloatArray(44_100) { it / 44_100f }
        val out = SpeechWindows.resampleLinear(ramp, 44_100, rate)
        assertEquals(rate, out.size)
        assertEquals(0.5f, out[rate / 2], 0.001f)
        assertTrue(SpeechWindows.resampleLinear(ramp, rate, rate) === ramp)
    }

    @Test
    fun `spans found at 16 kHz map back onto a 48 kHz recording`() {
        assertEquals(
            SampleSpan(3_000, 9_000),
            SpeechWindows.rescale(SampleSpan(1_000, 3_000), fromRate = rate, toRate = 48_000, totalSamples = 100_000),
        )
        assertEquals(
            SampleSpan(3_000, 5_000),
            SpeechWindows.rescale(SampleSpan(1_000, 3_000), fromRate = rate, toRate = 48_000, totalSamples = 5_000),
        )
    }
}
