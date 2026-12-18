package dev.scrybe.core.transcription

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.os.Build
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.nio.ByteBuffer
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/** One file to upload and where it starts in the original recording. */
data class AudioChunk(
    val file: File,
    val startMs: Long,
)

@Singleton
class OpenAiAudioChunker
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) {
        /**
         * The recording as one or more files short and small enough for one transcription call,
         * each with where it starts in the original. A recording within both limits comes back as
         * itself, so callers can compare paths to tell a split from no split.
         */
        fun split(
            audioFile: File,
            maxDurationMs: Long = MAX_CHUNK_DURATION_MS,
            maxBytes: Long = MAX_DIRECT_UPLOAD_BYTES,
            overlapMs: Long = CHUNK_OVERLAP_MS,
        ): List<AudioChunk> {
            val durationMs = readDurationMs(audioFile)
            if (durationMs == null || durationMs <= 0L) {
                if (audioFile.length() <= maxBytes) return listOf(AudioChunk(audioFile, 0L))
                throw UnsupportedOperationException(
                    "Could not read the length of ${audioFile.name}, so it can't be split for upload. " +
                        "The file may be damaged.",
                )
            }
            val plan =
                AudioChunkPlan.plan(
                    durationMs = durationMs,
                    fileSizeBytes = audioFile.length(),
                    maxBytes = maxBytes,
                    maxDurationMs = maxDurationMs,
                    overlapMs = overlapMs,
                )
            if (plan.size == 1) return listOf(AudioChunk(audioFile, 0L))

            val outputFormat =
                muxerOutputFormatFor(audioFile)
                    ?: throw UnsupportedOperationException(
                        "This ${durationMs / 60_000}-minute recording is too long to send in one piece, and " +
                            "'${audioFile.extension}' files can't be split. Record in M4A (AAC) to transcribe it.",
                    )

            Log.i(TAG, "Splitting ${audioFile.name} (${audioFile.length()} bytes, ${durationMs}ms) into ${plan.size} chunks")

            val chunkDirectory =
                context.cacheDir
                    .resolve("transcription-chunks")
                    .resolve(UUID.randomUUID().toString())
                    .apply { mkdirs() }

            return try {
                splitAudioFile(audioFile, outputFormat, chunkDirectory, plan)
            } catch (e: Exception) {
                chunkDirectory.deleteRecursively()
                throw e
            }
        }

        /** Files only, for callers that don't need start times. Same rules as [split]. */
        fun createChunksIfNeeded(audioFile: File): List<File> = split(audioFile).map { it.file }

        fun cleanupChunks(
            files: List<File>,
            originalFile: File,
        ) {
            files
                .filterNot { it.absolutePath == originalFile.absolutePath }
                .forEach { file ->
                    runCatching {
                        file.delete()
                        file.parentFile?.takeIf { parent -> parent.isDirectory }?.delete()
                    }
                }
        }

        private fun readDurationMs(audioFile: File): Long? =
            runCatching {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(audioFile.absolutePath)
                    retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLong()
                } finally {
                    retriever.release()
                }
            }.getOrNull()

        /**
         * Copies each planned stretch into its own file without re-encoding. Audio frames are all
         * sync frames, so seeking to a chunk's start lands within one frame (about 21 ms) of it.
         */
        private fun splitAudioFile(
            audioFile: File,
            outputFormat: Int,
            outputDirectory: File,
            plan: List<PlannedChunk>,
        ): List<AudioChunk> {
            val extractor = MediaExtractor()
            extractor.setDataSource(audioFile.absolutePath)

            try {
                val trackIndex = findAudioTrackIndex(extractor)
                require(trackIndex >= 0) { "No audio track found in ${audioFile.name}" }
                extractor.selectTrack(trackIndex)

                val trackFormat = requireNotNull(extractor.getTrackFormat(trackIndex))
                val buffer = ByteBuffer.allocateDirect(BUFFER_SIZE_BYTES)
                val bufferInfo = MediaCodec.BufferInfo()
                val chunks = mutableListOf<AudioChunk>()

                plan.forEachIndexed { index, planned ->
                    extractor.seekTo(planned.startMs * 1_000L, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
                    val endUs = planned.endMs * 1_000L
                    var firstSampleUs = -1L
                    val muxerState =
                        openChunkMuxer(
                            audioFile = audioFile,
                            outputDirectory = outputDirectory,
                            outputFormat = outputFormat,
                            trackFormat = trackFormat,
                            index = index,
                        )
                    try {
                        while (true) {
                            val sampleTimeUs = extractor.sampleTime
                            if (sampleTimeUs < 0L || sampleTimeUs >= endUs) break
                            buffer.clear()
                            val sampleSize = extractor.readSampleData(buffer, 0)
                            if (sampleSize <= 0) break
                            if (firstSampleUs < 0L) firstSampleUs = sampleTimeUs
                            bufferInfo.set(
                                0,
                                sampleSize,
                                sampleTimeUs - firstSampleUs,
                                toCodecBufferFlags(extractor.sampleFlags),
                            )
                            muxerState.writeSampleData(buffer, bufferInfo)
                            extractor.advance()
                        }
                    } finally {
                        muxerState.close()
                    }
                    if (muxerState.hasSamples) {
                        chunks += AudioChunk(muxerState.file, startMs = firstSampleUs / 1_000L)
                    } else {
                        muxerState.file.delete()
                    }
                }
                return chunks.ifEmpty { listOf(AudioChunk(audioFile, 0L)) }
            } finally {
                extractor.release()
            }
        }

        private fun findAudioTrackIndex(extractor: MediaExtractor): Int =
            (0 until extractor.trackCount).firstOrNull { index ->
                extractor
                    .getTrackFormat(index)
                    .getString(MediaFormat.KEY_MIME)
                    ?.startsWith("audio/") == true
            } ?: -1

        private fun openChunkMuxer(
            audioFile: File,
            outputDirectory: File,
            outputFormat: Int,
            trackFormat: MediaFormat,
            index: Int,
        ): ChunkMuxerState {
            val chunkFile =
                outputDirectory.resolve(
                    "${audioFile.nameWithoutExtension}_part_${index + 1}.${audioFile.extension}",
                )
            val muxer = MediaMuxer(chunkFile.absolutePath, outputFormat)
            val muxerTrackIndex = muxer.addTrack(trackFormat)
            muxer.start()
            return ChunkMuxerState(
                file = chunkFile,
                muxer = muxer,
                muxerTrackIndex = muxerTrackIndex,
            )
        }

        private fun muxerOutputFormatFor(audioFile: File): Int? =
            when (audioFile.extension.lowercase()) {
                "aac", "m4a", "mp4" -> MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4
                "webm" -> MediaMuxer.OutputFormat.MUXER_OUTPUT_WEBM
                "ogg", "opus" ->
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) MediaMuxer.OutputFormat.MUXER_OUTPUT_OGG else null
                else -> null
            }

        private fun toCodecBufferFlags(sampleFlags: Int): Int {
            var codecFlags = 0
            if ((sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                codecFlags = codecFlags or MediaCodec.BUFFER_FLAG_KEY_FRAME
            }
            if ((sampleFlags and MediaExtractor.SAMPLE_FLAG_PARTIAL_FRAME) != 0) {
                codecFlags = codecFlags or MediaCodec.BUFFER_FLAG_PARTIAL_FRAME
            }
            return codecFlags
        }

        private data class ChunkMuxerState(
            val file: File,
            val muxer: MediaMuxer,
            val muxerTrackIndex: Int,
            var hasSamples: Boolean = false,
        ) {
            fun writeSampleData(
                buffer: ByteBuffer,
                bufferInfo: MediaCodec.BufferInfo,
            ) {
                muxer.writeSampleData(muxerTrackIndex, buffer, bufferInfo)
                hasSamples = true
            }

            fun close() {
                runCatching { muxer.stop() }
                runCatching { muxer.release() }
            }
        }

        companion object {
            /** OpenAI takes 25 MB per request; this leaves room for the multipart wrapper. */
            const val MAX_DIRECT_UPLOAD_BYTES: Long = 20L * 1024L * 1024L

            /**
             * Short enough that no model OpenAI serves stops early: gpt-4o-transcribe refuses
             * audio over 25 minutes, and the gpt-4o family stops after about 2,000 output tokens,
             * which fast or non-English speech reaches in under 10 minutes. gpt-transcribe's own
             * limits aren't published, so it gets the same margin.
             */
            const val MAX_CHUNK_DURATION_MS: Long = 5L * 60L * 1_000L

            /** How far each chunk after the first reaches back into the one before it. */
            const val CHUNK_OVERLAP_MS: Long = 1_500L

            private const val TAG = "OpenAiAudioChunker"
            private const val BUFFER_SIZE_BYTES = 1 shl 20
        }
    }
