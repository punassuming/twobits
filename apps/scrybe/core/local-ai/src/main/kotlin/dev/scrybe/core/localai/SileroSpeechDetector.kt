package dev.scrybe.core.localai

import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import java.io.Closeable
import java.io.File

/**
 * Finds where people speak in a recording, with the Silero voice-activity model through
 * sherpa-onnx. Runs at 16 kHz, so other rates are resampled for detection only and the spans
 * are mapped back onto the original samples.
 */
internal class SileroSpeechDetector(
    modelFile: File,
) : Closeable {
    private val vad =
        Vad(
            config =
                VadModelConfig(
                    sileroVadModelConfig =
                        SileroVadModelConfig(
                            model = modelFile.absolutePath,
                            threshold = THRESHOLD,
                            minSilenceDuration = MIN_SILENCE_SECONDS,
                            minSpeechDuration = MIN_SPEECH_SECONDS,
                            windowSize = WINDOW_SAMPLES,
                            maxSpeechDuration = MAX_SPEECH_SECONDS,
                        ),
                    sampleRate = SpeechWindows.VAD_SAMPLE_RATE,
                    numThreads = 1,
                ),
        )

    /**
     * Speech spans in the first [length] samples of [samples], at [sampleRate]. Empty when
     * nobody speaks. The detector counts samples from its creation, so use a fresh one for each
     * stretch of audio.
     */
    fun detect(
        samples: FloatArray,
        sampleRate: Int,
        length: Int = samples.size,
    ): List<SampleSpan> {
        val audio = SpeechWindows.resampleLinear(samples, sampleRate, SpeechWindows.VAD_SAMPLE_RATE, length)
        val spans = mutableListOf<SampleSpan>()

        // Drained after every block, not once at the end: the detector keeps found speech in a
        // fixed-size buffer, which a long recording would overflow.
        fun drain() {
            while (!vad.empty()) {
                val segment = vad.front()
                spans += SampleSpan(segment.start, segment.start + segment.samples.size)
                vad.pop()
            }
        }

        var offset = 0
        while (offset < audio.size) {
            val end = (offset + WINDOW_SAMPLES).coerceAtMost(audio.size)
            vad.acceptWaveform(audio.copyOfRange(offset, end))
            drain()
            offset = end
        }
        vad.flush()
        drain()
        return spans.map { SpeechWindows.rescale(it, SpeechWindows.VAD_SAMPLE_RATE, sampleRate, length) }
    }

    override fun close() = vad.release()

    private companion object {
        const val THRESHOLD = 0.5f
        const val MIN_SILENCE_SECONDS = 0.5f
        const val MIN_SPEECH_SECONDS = 0.25f
        const val MAX_SPEECH_SECONDS = 27f
        const val WINDOW_SAMPLES = 512
    }
}
