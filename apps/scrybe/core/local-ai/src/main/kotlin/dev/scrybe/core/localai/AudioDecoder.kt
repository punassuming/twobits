package dev.scrybe.core.localai

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.SystemClock
import kotlinx.coroutines.ensureActive
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.coroutines.coroutineContext

internal class AudioDecodeTimeoutException(
    fileName: String,
    timeoutMs: Long,
) : RuntimeException(
        "Decoding $fileName stopped making progress for ${timeoutMs / 1_000}s " +
            "(MediaCodec never signaled end-of-stream)",
    )

/** What [AudioDecoder.stream] learns from the file before the first samples arrive. */
internal data class AudioStreamInfo(
    val sampleRateHz: Int,
    /** From the container; null when it doesn't say. */
    val durationMs: Long?,
)

internal object AudioDecoder {
    private const val TIMEOUT_US = 10_000L

    // Bounds a genuine infinite spin (see the loop below): the time since the codec last handed
    // back any audio, not the time since decoding started. A fixed total used to cap the whole
    // decode at 3 minutes, which a long recording on a slow software codec could need for real.
    private const val STALL_TIMEOUT_MS = 60_000L

    /**
     * Decodes [audioFile] and hands it over as mono float blocks at the file's own sample rate,
     * a few thousand samples at a time, so a caller can work through any length of recording
     * holding only the part it needs. Decoding a whole recording at once kept the raw bytes, a
     * copy of them, a ShortArray and a FloatArray alive together: about 700 MB at the peak for
     * a 25-minute recording at the default 48 kHz, more than a phone gives one app, which is
     * why on-device transcription failed past about 20 minutes.
     *
     * Scrybe's recorder is user-configurable from 8kHz to 48kHz (see
     * `AppPreferencesDataStore.sampleRateHz`), so callers must pass [AudioStreamInfo.sampleRateHz]
     * through to whatever expects a fixed rate rather than assuming 16kHz here.
     */
    suspend fun stream(
        audioFile: File,
        onInfo: (AudioStreamInfo) -> Unit = {},
        onSamples: suspend (FloatArray) -> Unit,
    ) {
        val extractor = MediaExtractor()
        extractor.setDataSource(audioFile.absolutePath)

        val trackIndex =
            (0 until extractor.trackCount).firstOrNull { i ->
                extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: run {
                extractor.release()
                throw IllegalArgumentException("No audio track found in ${audioFile.name}")
            }

        extractor.selectTrack(trackIndex)
        val format = extractor.getTrackFormat(trackIndex)
        val mime = format.getString(MediaFormat.KEY_MIME)!!
        val sourceSampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        var channelCount = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        val durationMs =
            if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) / 1_000L else null
        onInfo(AudioStreamInfo(sourceSampleRate, durationMs))

        val codec = MediaCodec.createDecoderByType(mime)
        codec.configure(format, null, null, 0)
        codec.start()

        val bufferInfo = MediaCodec.BufferInfo()
        var inputDone = false
        var outputDone = false
        var lastProgressAtMs = SystemClock.elapsedRealtime()

        try {
            while (!outputDone) {
                // A device whose codec never signals BUFFER_FLAG_END_OF_STREAM (a known
                // MediaCodec quirk, or a truncated/corrupt recording) would otherwise spin here
                // forever — this loop already re-enters every ~10-20ms via the bounded
                // dequeueInputBuffer/dequeueOutputBuffer waits below, so both checks are cheap.
                coroutineContext.ensureActive()
                if (SystemClock.elapsedRealtime() - lastProgressAtMs > STALL_TIMEOUT_MS) {
                    throw AudioDecodeTimeoutException(audioFile.name, STALL_TIMEOUT_MS)
                }

                if (!inputDone) {
                    // No wait when the codec has no free input buffer: the output side below is
                    // what frees one, so waiting here only slows a long decode down.
                    val inputIdx = codec.dequeueInputBuffer(0L)
                    if (inputIdx >= 0) {
                        val inputBuffer = codec.getInputBuffer(inputIdx)!!
                        val sampleSize = extractor.readSampleData(inputBuffer, 0)
                        if (sampleSize < 0) {
                            codec.queueInputBuffer(inputIdx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(inputIdx, 0, sampleSize, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }

                val outputIdx = codec.dequeueOutputBuffer(bufferInfo, TIMEOUT_US)
                if (outputIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val outFormat = codec.outputFormat
                    if (outFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                        channelCount = outFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    }
                } else if (outputIdx >= 0) {
                    lastProgressAtMs = SystemClock.elapsedRealtime()
                    val outputBuffer = codec.getOutputBuffer(outputIdx)
                    val block =
                        if (outputBuffer != null && bufferInfo.size > 0) {
                            outputBuffer.position(bufferInfo.offset)
                            outputBuffer.limit(bufferInfo.offset + bufferInfo.size)
                            toMonoFloat(outputBuffer.slice().order(ByteOrder.LITTLE_ENDIAN), channelCount)
                        } else {
                            null
                        }
                    codec.releaseOutputBuffer(outputIdx, false)
                    if (block != null && block.isNotEmpty()) onSamples(block)
                    if (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                        outputDone = true
                    }
                }
            }
        } finally {
            // Was previously only reached on the loop's normal exit path — cancellation or the
            // timeout above would otherwise leak the codec instance.
            runCatching { codec.stop() }
            codec.release()
            extractor.release()
        }
    }

    /**
     * sherpa-onnx's `acceptWaveform(samples, sampleRate)` takes one flat mono `FloatArray` with
     * no channel dimension at all (confirmed against its actual C++ source, not just the Kotlin
     * API shape) — feeding it interleaved stereo PCM as if it were sequential mono samples
     * scrambles every frame into noise-shaped input, which Whisper then "transcribes" as a
     * short, wrong, non-crashing result (empty/mumbled output, not an error) rather than failing
     * loudly. Stereo recordings are reachable here (a user's own Settings → Channels → Stereo
     * choice, or any imported audio file), so this downmixes rather than assumes mono.
     */
    private fun toMonoFloat(
        pcm16: ByteBuffer,
        channelCount: Int,
    ): FloatArray {
        val shorts = pcm16.asShortBuffer()
        val channels = channelCount.coerceAtLeast(1)
        val frameCount = shorts.remaining() / channels
        return FloatArray(frameCount) { frame ->
            var sum = 0f
            for (channel in 0 until channels) {
                sum += shorts.get(frame * channels + channel) / 32768f
            }
            sum / channels
        }
    }
}
