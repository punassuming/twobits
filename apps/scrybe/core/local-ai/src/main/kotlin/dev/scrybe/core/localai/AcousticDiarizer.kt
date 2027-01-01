package dev.scrybe.core.localai

import com.k2fsa.sherpa.onnx.FastClusteringConfig
import com.k2fsa.sherpa.onnx.OfflineSpeakerDiarization
import com.k2fsa.sherpa.onnx.OfflineSpeakerDiarizationConfig
import com.k2fsa.sherpa.onnx.OfflineSpeakerSegmentationModelConfig
import com.k2fsa.sherpa.onnx.OfflineSpeakerSegmentationPyannoteModelConfig
import com.k2fsa.sherpa.onnx.SpeakerEmbeddingExtractor
import com.k2fsa.sherpa.onnx.SpeakerEmbeddingExtractorConfig
import com.twobits.speech.AudioDecoder
import com.twobits.speech.SpeechWindows
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.Closeable
import java.io.File

/** Who spoke when in one recording, and a voiceprint for each voice. */
data class AcousticDiarization(
    val turns: List<VoiceTurn>,
    /** Each voice's voiceprint, by its number in [turns]. */
    val voiceprints: Map<Int, FloatArray>,
)

/**
 * Separates speakers by their voices, on the phone (Rich, Dec 27: on-device transcripts showed
 * everyone as "Speaker 1", because the old pass guessed turns from the words alone). The
 * recording is decoded to 16 kHz and handled a few minutes at a time, so memory stays the same for
 * any length: in each stretch a segmentation model finds where voices change and a voice model
 * groups them; each stretch's voices get a voiceprint, and [VoiceClusters.tidy] joins the same
 * voice across stretches and folds away the stray small voices the clustering leaves.
 */
internal class AcousticDiarizer(
    segmentationModel: File,
    embeddingModel: File,
) : Closeable {
    private val diarizer =
        OfflineSpeakerDiarization(
            config =
                OfflineSpeakerDiarizationConfig(
                    segmentation =
                        OfflineSpeakerSegmentationModelConfig(
                            pyannote = OfflineSpeakerSegmentationPyannoteModelConfig(model = segmentationModel.absolutePath),
                            numThreads = THREADS,
                        ),
                    embedding = SpeakerEmbeddingExtractorConfig(model = embeddingModel.absolutePath, numThreads = THREADS),
                    // Splits generously; VoiceClusters.tidy merges back what sounds alike.
                    clustering = FastClusteringConfig(numClusters = -1, threshold = CLUSTER_THRESHOLD),
                    minDurationOn = MIN_DURATION_ON_S,
                    minDurationOff = MIN_DURATION_OFF_S,
                ),
        )
    private val extractor =
        SpeakerEmbeddingExtractor(config = SpeakerEmbeddingExtractorConfig(model = embeddingModel.absolutePath, numThreads = THREADS))

    suspend fun diarize(audioFile: File): AcousticDiarization {
        val rate = diarizer.sampleRate()
        val stretch = FloatArray(rate * STRETCH_SECONDS)
        var filled = 0
        var offsetSamples = 0L
        var stretchIndex = 0
        var sourceRate = 0
        val turns = ArrayList<VoiceTurn>()
        val prints = HashMap<Int, FloatArray>()

        suspend fun flush() {
            if (filled >= rate) {
                val samples = if (filled == stretch.size) stretch else stretch.copyOf(filled)
                processStretch(samples, rate, offsetSamples, stretchIndex, turns, prints)
            }
            offsetSamples += filled
            filled = 0
            stretchIndex++
        }

        AudioDecoder.stream(audioFile, onInfo = { sourceRate = it.sampleRateHz }) { block ->
            var resampled = SpeechWindows.resampleLinear(block, sourceRate, rate)
            while (resampled.isNotEmpty()) {
                val n = minOf(resampled.size, stretch.size - filled)
                System.arraycopy(resampled, 0, stretch, filled, n)
                filled += n
                resampled = if (n == resampled.size) FloatArray(0) else resampled.copyOfRange(n, resampled.size)
                if (filled == stretch.size) flush()
            }
        }
        flush()
        val (tidied, voiceprints) = VoiceClusters.tidy(turns, prints)
        return AcousticDiarization(tidied, voiceprints)
    }

    private suspend fun processStretch(
        samples: FloatArray,
        rate: Int,
        offsetSamples: Long,
        stretchIndex: Int,
        turns: MutableList<VoiceTurn>,
        prints: MutableMap<Int, FloatArray>,
    ) {
        currentCoroutineContext().ensureActive()
        val segments = diarizer.process(samples)
        val offsetMs = offsetSamples * 1_000L / rate
        for (segment in segments) {
            turns +=
                VoiceTurn(
                    startMs = offsetMs + (segment.start * 1_000).toLong(),
                    endMs = offsetMs + (segment.end * 1_000).toLong(),
                    speaker = stretchIndex * VOICES_PER_STRETCH + segment.speaker,
                )
        }
        for ((speaker, own) in segments.groupBy { it.speaker }) {
            currentCoroutineContext().ensureActive()
            // The voice's longest stretches, up to PRINT_SECONDS of speech, make its voiceprint.
            val clip = ArrayList<FloatArray>()
            var seconds = 0f
            for (segment in own.sortedByDescending { it.end - it.start }) {
                val from = (segment.start * rate).toInt().coerceIn(0, samples.size)
                val to = (segment.end * rate).toInt().coerceIn(from, samples.size)
                if (to > from) clip += samples.copyOfRange(from, to)
                seconds += segment.end - segment.start
                if (seconds >= PRINT_SECONDS) break
            }
            val audio = FloatArray(clip.sumOf { it.size })
            var at = 0
            for (piece in clip) {
                System.arraycopy(piece, 0, audio, at, piece.size)
                at += piece.size
            }
            voiceprint(audio, rate)?.let { prints[stretchIndex * VOICES_PER_STRETCH + speaker] = it }
        }
    }

    /** A normalized voiceprint for [audio], or null when it's too short for the voice model. */
    fun voiceprint(
        audio: FloatArray,
        rate: Int,
    ): FloatArray? {
        if (audio.size < rate / 2) return null
        val stream = extractor.createStream()
        return try {
            stream.acceptWaveform(audio, rate)
            stream.inputFinished()
            if (!extractor.isReady(stream)) null else VoiceClusters.normalize(extractor.compute(stream))
        } finally {
            stream.release()
        }
    }

    override fun close() {
        diarizer.release()
        extractor.release()
    }

    private companion object {
        const val THREADS = 2
        const val STRETCH_SECONDS = 5 * 60
        const val VOICES_PER_STRETCH = 1_000
        const val PRINT_SECONDS = 30f
        const val CLUSTER_THRESHOLD = 0.8f
        const val MIN_DURATION_ON_S = 0.3f
        const val MIN_DURATION_OFF_S = 0.5f
    }
}
