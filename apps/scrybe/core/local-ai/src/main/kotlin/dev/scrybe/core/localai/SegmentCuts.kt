package dev.scrybe.core.localai

import kotlin.math.roundToInt

/**
 * The on-device path reads a recording a few minutes at a time (see
 * [WhisperTranscriptionProvider]) instead of holding all of it in memory. These pure functions
 * decide how much of each stretch is transcribed now and how much is carried into the next one,
 * so a cut between stretches never falls in the middle of someone's sentence.
 */
internal object SegmentCuts {
    /** Speech that reaches this close to the end of a stretch counts as still going on. */
    const val EDGE_SECONDS = 0.5f

    /**
     * With voice detection: everything up to the start of speech that runs into the end of the
     * stretch, so that speech is heard whole with what follows it. The rest of the stretch when
     * nothing runs into its end, or when [isLast]. If the running speech began in the first half
     * of the stretch (one person talking for minutes without a pause), it is cut at the end of
     * the stretch rather than carried, so a stretch never grows without bound.
     *
     * [spans] are speech spans as voice detection gave them, before padding, in samples from the
     * start of the stretch.
     */
    fun speechCut(
        spans: List<SampleSpan>,
        size: Int,
        sampleRate: Int,
        isLast: Boolean,
    ): Int {
        if (isLast || size <= 0) return size
        val sorted = spans.filter { it.end > it.start }.sortedBy { it.start }
        val last = sorted.lastOrNull() ?: return size
        val edge = (EDGE_SECONDS * sampleRate).roundToInt()
        if (last.end < size - edge) return size
        val pad = (SpeechWindows.PAD_SECONDS * sampleRate).roundToInt()
        val previousEnd = sorted.getOrNull(sorted.lastIndex - 1)?.end ?: 0
        val cut = (last.start - pad).coerceAtLeast(previousEnd).coerceAtLeast(0)
        return if (cut >= size / 2) cut else size
    }

    /**
     * Without voice detection: whole fixed windows only, so the windows line up the same way they
     * would have over the whole recording, and the part-window left over is carried.
     */
    fun fixedCut(
        size: Int,
        sampleRate: Int,
        isLast: Boolean,
    ): Int {
        if (isLast) return size
        val window = SpeechWindows.MAX_WINDOW_SECONDS * sampleRate
        val whole = (size / window) * window
        return if (whole > 0) whole else size
    }

    /** Speech spans that end before [cut], clipped to it; what's after [cut] is carried. */
    fun spansBefore(
        spans: List<SampleSpan>,
        cut: Int,
    ): List<SampleSpan> =
        spans
            .filter { it.start < cut }
            .map { SampleSpan(it.start, it.end.coerceAtMost(cut)) }
            .filter { it.end > it.start }

    /** Fixed windows of [SpeechWindows.MAX_WINDOW_SECONDS] across the first [cut] samples. */
    fun fixedWindows(
        cut: Int,
        sampleRate: Int,
    ): List<List<SampleSpan>> {
        val window = SpeechWindows.MAX_WINDOW_SECONDS * sampleRate
        return (0 until cut step window).map { start -> listOf(SampleSpan(start, (start + window).coerceAtMost(cut))) }
    }
}

/**
 * Holds the stretch of a recording that is being worked on, growing as decoded audio arrives,
 * and keeps whatever the last cut carried at its start. Its size stays near one stretch plus a
 * carry, however long the recording is.
 */
internal class SampleBuffer(
    initialCapacity: Int,
) {
    var samples = FloatArray(initialCapacity.coerceAtLeast(1))
        private set
    var size = 0
        private set

    fun append(block: FloatArray) {
        if (size + block.size > samples.size) {
            samples = samples.copyOf(maxOf(size + block.size, samples.size + samples.size / 2))
        }
        block.copyInto(samples, size)
        size += block.size
    }

    /** Drops the first [count] samples and moves the rest to the front. */
    fun consume(count: Int) {
        require(count in 0..size) { "count $count is outside 0..$size" }
        samples.copyInto(samples, destinationOffset = 0, startIndex = count, endIndex = size)
        size -= count
    }
}

/**
 * Runs a long recording through transcription a stretch at a time: decoded audio goes in with
 * [accept] as it arrives, and each time a stretch's worth is held, the part [SegmentCuts] says
 * is ready goes to [transcribeWindows] and the rest is carried. [finish] sends what is left.
 * Kept apart from the decoder and the speech engine so a whole recording's worth of audio can be
 * pushed through it in a unit test.
 *
 * [detectSpeech] returns speech spans in samples from the start of what it is given, or is null
 * when there is no voice detection. If it throws, this stretch and the rest use fixed windows,
 * because detection failing is never a reason to fail the transcription.
 *
 * [transcribeWindows] gets the held samples, the windows to transcribe in them, and how many
 * samples of the recording came before the first of them.
 */
internal class StretchRunner(
    private val sampleRate: Int,
    stretchSeconds: Int,
    private val detectSpeech: ((samples: FloatArray, length: Int) -> List<SampleSpan>)?,
    private val transcribeWindows: suspend (
        samples: FloatArray,
        windows: List<List<SampleSpan>>,
        offsetSamples: Long,
    ) -> Unit,
) {
    init {
        require(sampleRate > 0) { "sampleRate must be positive, was $sampleRate" }
        require(stretchSeconds > 0) { "stretchSeconds must be positive, was $stretchSeconds" }
    }

    val stretchSamples = stretchSeconds * sampleRate
    private val buffer = SampleBuffer(stretchSamples + stretchSamples / 4)

    /** Samples of the recording already sent to [transcribeWindows] or skipped as silence. */
    var processedSamples = 0L
        private set
    var stretches = 0
        private set

    /** Samples inside speech windows, while voice detection is in use. */
    var speechSamples = 0L
        private set
    var usedVoiceDetection = detectSpeech != null
        private set

    /** The most samples held at once, to check memory stays flat however long the recording. */
    var peakHeldSamples = 0
        private set

    suspend fun accept(block: FloatArray) {
        buffer.append(block)
        peakHeldSamples = maxOf(peakHeldSamples, buffer.size)
        if (buffer.size >= stretchSamples) runStretch(isLast = false)
    }

    suspend fun finish() = runStretch(isLast = true)

    private suspend fun runStretch(isLast: Boolean) {
        if (buffer.size == 0) return
        stretches++
        val detect = detectSpeech
        val spans =
            if (usedVoiceDetection && detect != null) {
                runCatching { detect(buffer.samples, buffer.size) }
                    .onFailure { usedVoiceDetection = false }
                    .getOrNull()
            } else {
                null
            }
        val cut: Int
        val windows: List<List<SampleSpan>>
        if (spans != null) {
            cut = SegmentCuts.speechCut(spans, buffer.size, sampleRate, isLast)
            windows = SpeechWindows.group(SegmentCuts.spansBefore(spans, cut), cut, sampleRate)
            speechSamples += windows.sumOf { window -> window.sumOf { it.length.toLong() } }
        } else {
            cut = SegmentCuts.fixedCut(buffer.size, sampleRate, isLast)
            windows = SegmentCuts.fixedWindows(cut, sampleRate)
        }
        if (windows.isNotEmpty()) transcribeWindows(buffer.samples, windows, processedSamples)
        processedSamples += cut
        buffer.consume(cut)
    }
}
