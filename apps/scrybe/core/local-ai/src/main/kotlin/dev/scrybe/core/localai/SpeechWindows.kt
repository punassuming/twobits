package dev.scrybe.core.localai

import kotlin.math.roundToInt

/** A run of samples, [start] inclusive and [end] exclusive. */
internal data class SampleSpan(
    val start: Int,
    val end: Int,
) {
    val length: Int get() = end - start
}

/**
 * Turns the speech that voice detection found into the windows the speech model decodes.
 *
 * Whisper invents text on silence, hiss and hold music ("(eerie music)", "(whooshing)"), and a
 * fixed 28-second cut can split a word between two windows. Decoding only the speech, packed
 * into windows that each hold at most [MAX_WINDOW_SECONDS] of it, avoids both. Pure functions,
 * so the grouping is unit-tested without any native code. `scripts/local-models/check_vad.py`
 * runs the same steps in Python against real recordings.
 */
internal object SpeechWindows {
    /** Under sherpa-onnx's ~29.5 s Whisper cutoff; see WhisperEngine's CHUNK_SECONDS. */
    const val MAX_WINDOW_SECONDS = 28

    /** Kept on each side of a detected run, so the first and last sounds aren't clipped. */
    const val PAD_SECONDS = 0.25f

    /** Silero only runs at 8 or 16 kHz; recordings can be anything from 8 to 48 kHz. */
    const val VAD_SAMPLE_RATE = 16_000

    /**
     * Pads each span, merges spans that then touch, splits any span longer than a window, and
     * packs the pieces in order into windows of at most [MAX_WINDOW_SECONDS] of audio each.
     * An empty result means no speech at all: the caller then decodes nothing.
     */
    fun group(
        spans: List<SampleSpan>,
        totalSamples: Int,
        sampleRate: Int,
    ): List<List<SampleSpan>> {
        require(sampleRate > 0) { "sampleRate must be positive, was $sampleRate" }
        val maxLength = MAX_WINDOW_SECONDS * sampleRate
        val pad = (PAD_SECONDS * sampleRate).roundToInt()

        val merged = mutableListOf<SampleSpan>()
        spans
            .filter { it.end > it.start }
            .map { SampleSpan((it.start - pad).coerceAtLeast(0), (it.end + pad).coerceAtMost(totalSamples)) }
            .filter { it.end > it.start }
            .sortedBy { it.start }
            .forEach { span ->
                val last = merged.lastOrNull()
                if (last != null && span.start <= last.end) {
                    merged[merged.lastIndex] = SampleSpan(last.start, maxOf(last.end, span.end))
                } else {
                    merged += span
                }
            }

        val pieces = mutableListOf<SampleSpan>()
        merged.forEach { span ->
            var start = span.start
            while (span.end - start > maxLength) {
                pieces += SampleSpan(start, start + maxLength)
                start += maxLength
            }
            pieces += SampleSpan(start, span.end)
        }

        val windows = mutableListOf<List<SampleSpan>>()
        var current = mutableListOf<SampleSpan>()
        var currentLength = 0
        pieces.forEach { piece ->
            if (current.isNotEmpty() && currentLength + piece.length > maxLength) {
                windows += current
                current = mutableListOf()
                currentLength = 0
            }
            current += piece
            currentLength += piece.length
        }
        if (current.isNotEmpty()) windows += current
        return windows
    }

    /** The samples of one window's spans, back to back. */
    fun samplesOf(
        samples: FloatArray,
        window: List<SampleSpan>,
    ): FloatArray {
        val out = FloatArray(window.sumOf { it.length })
        var offset = 0
        window.forEach { span ->
            samples.copyInto(out, destinationOffset = offset, startIndex = span.start, endIndex = span.end)
            offset += span.length
        }
        return out
    }

    /**
     * Linear-interpolation resample of the first [length] samples; only feeds voice detection,
     * never the speech model.
     */
    fun resampleLinear(
        samples: FloatArray,
        fromRate: Int,
        toRate: Int,
        length: Int = samples.size,
    ): FloatArray {
        require(fromRate > 0 && toRate > 0) { "rates must be positive, were $fromRate and $toRate" }
        require(length in 0..samples.size) { "length $length is outside 0..${samples.size}" }
        if (length == 0) return FloatArray(0)
        if (fromRate == toRate) return if (length == samples.size) samples else samples.copyOf(length)
        val lastIndex = length - 1
        val outLength = (length.toLong() * toRate / fromRate).toInt()
        val step = fromRate.toDouble() / toRate
        return FloatArray(outLength) { i ->
            val position = i * step
            val left = position.toInt().coerceAtMost(lastIndex)
            val right = (left + 1).coerceAtMost(lastIndex)
            val fraction = (position - left).toFloat()
            samples[left] + (samples[right] - samples[left]) * fraction
        }
    }

    /** Maps a span found at [fromRate] back onto a recording at [toRate]. */
    fun rescale(
        span: SampleSpan,
        fromRate: Int,
        toRate: Int,
        totalSamples: Int,
    ): SampleSpan {
        if (fromRate == toRate) return span
        val scale = toRate.toDouble() / fromRate
        val start = (span.start * scale).roundToInt().coerceIn(0, totalSamples)
        val end = (span.end * scale).roundToInt().coerceIn(start, totalSamples)
        return SampleSpan(start, end)
    }
}
