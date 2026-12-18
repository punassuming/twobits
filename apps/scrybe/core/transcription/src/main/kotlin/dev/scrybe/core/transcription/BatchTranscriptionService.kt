package dev.scrybe.core.transcription

import android.util.Log
import dev.scrybe.core.database.TranscriptChunkDao
import dev.scrybe.core.database.TranscriptChunkEntity
import dev.scrybe.core.model.ProviderType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

data class BatchTranscriptResult(
    val text: String,
    val isPartial: Boolean,
    val completedChunks: Int,
    val totalChunks: Int,
)

@Singleton
class BatchTranscriptionService
    @Inject
    constructor(
        private val audioChunker: OpenAiAudioChunker,
        private val chunkDao: TranscriptChunkDao,
        private val orchestrator: TranscriptionOrchestrator,
        private val chunkProgressTracker: TranscriptionChunkProgressTracker,
    ) {
        suspend fun transcribe(
            sessionId: String,
            audioFile: File,
            providerType: ProviderType,
            options: TranscriptionOptions = TranscriptionOptions(),
        ): Result<BatchTranscriptResult> {
            // OpenAiAudioChunker exists for cloud limits: OpenAI's per-request upload cap (~25 MB,
            // split at 20 MB here) and the newer models' limits on length (see AudioChunkPlan).
            // An on-device run uploads nothing, and the local provider streams the recording in
            // segments itself, so routing LOCAL through the file chunker was pure harm: every
            // chunk constructed a fresh WhisperEngine (a full model load from disk each time),
            // and any format the chunker can't split failed a local transcription with an
            // upload error for an upload that was never going to happen.
            val audioChunks =
                if (providerType == ProviderType.LOCAL) {
                    listOf(audioFile)
                } else {
                    withContext(Dispatchers.IO) {
                        runCatching { audioChunker.createChunksIfNeeded(audioFile) }
                    }.getOrElse { e -> return Result.failure(e) }
                }
            val totalChunks = audioChunks.size
            val isSingleChunk = totalChunks == 1 && audioChunks.first().absolutePath == audioFile.absolutePath

            if (isSingleChunk) {
                return orchestrator
                    .transcribe(sessionId, audioFile, providerType, options)
                    .map { result ->
                        BatchTranscriptResult(
                            text = result.text,
                            isPartial = false,
                            completedChunks = 1,
                            totalChunks = 1,
                        )
                    }
            }

            return try {
                transcribeChunks(sessionId, audioChunks, totalChunks, providerType, options)
            } finally {
                audioChunker.cleanupChunks(audioChunks, audioFile)
                // Covers every exit from transcribeChunks — full success, the partial-failure
                // early return inside it, and a thrown exception — so a finished or abandoned
                // batch never leaves a stale reading for the next transcription to inherit.
                chunkProgressTracker.clear()
            }
        }

        private suspend fun transcribeChunks(
            sessionId: String,
            audioChunks: List<File>,
            totalChunks: Int,
            providerType: ProviderType,
            options: TranscriptionOptions,
        ): Result<BatchTranscriptResult> {
            // Saved chunks from an attempt cut a different way (an older build split by size
            // only) don't line up with this attempt's chunks, so stitching them in would repeat
            // or skip audio. Start over rather than resume in that case.
            val saved = chunkDao.getChunksForSession(sessionId)
            if (saved.any { it.totalChunks != totalChunks }) {
                Log.i(TAG, "Session $sessionId has saved chunks from a different split; starting over")
                chunkDao.deleteForSession(sessionId)
            }
            chunkProgressTracker.update(completed = 0, total = totalChunks)
            for ((index, chunkFile) in audioChunks.withIndex()) {
                val existing = chunkDao.getChunkByIndex(sessionId, index)
                if (existing?.status == CHUNK_STATUS_DONE) {
                    Log.d(TAG, "Session $sessionId chunk $index already done, skipping")
                    // A resumed batch should report where it actually is on its very first
                    // update, not appear to start over from zero and jump on the next fresh chunk.
                    chunkProgressTracker.update(completed = index + 1, total = totalChunks)
                    continue
                }
                val chunkResult =
                    orchestrator.transcribe("$sessionId/chunk/$index", chunkFile, providerType, options)
                if (chunkResult.isFailure) {
                    Log.e(TAG, "Session $sessionId chunk $index failed", chunkResult.exceptionOrNull())
                    return Result.success(
                        BatchTranscriptResult(
                            text = buildPartialText(sessionId),
                            isPartial = true,
                            completedChunks =
                                chunkDao.getChunksForSession(sessionId).count { it.status == CHUNK_STATUS_DONE },
                            totalChunks = totalChunks,
                        ),
                    )
                }
                chunkDao.insertChunk(
                    TranscriptChunkEntity(
                        id = "$sessionId:$index",
                        sessionId = sessionId,
                        chunkIndex = index,
                        totalChunks = totalChunks,
                        status = CHUNK_STATUS_DONE,
                        text = chunkResult.getOrNull()?.text,
                        createdAt = System.currentTimeMillis(),
                    ),
                )
                chunkProgressTracker.update(completed = index + 1, total = totalChunks)
            }
            // Chunks overlap by a second or two (see AudioChunkPlan), so their edges are merged
            // rather than just placed side by side.
            val fullText =
                TranscriptSeams.join(
                    chunkDao
                        .getChunksForSession(sessionId)
                        .sortedBy { it.chunkIndex }
                        .mapNotNull { it.text },
                )
            chunkDao.deleteForSession(sessionId)
            return Result.success(
                BatchTranscriptResult(text = fullText.trim(), isPartial = false, completedChunks = totalChunks, totalChunks = totalChunks),
            )
        }

        suspend fun hasPartialProgress(sessionId: String): Boolean = chunkDao.getChunksForSession(sessionId).any { it.status == CHUNK_STATUS_DONE }

        suspend fun clearProgress(sessionId: String) {
            chunkDao.deleteForSession(sessionId)
        }

        private suspend fun buildPartialText(sessionId: String): String {
            val doneParts =
                chunkDao
                    .getChunksForSession(sessionId)
                    .filter { it.status == CHUNK_STATUS_DONE }
                    .sortedBy { it.chunkIndex }
                    .mapNotNull { it.text }
            return TranscriptSeams.join(doneParts)
        }

        private companion object {
            const val TAG = "BatchTranscription"
            const val CHUNK_STATUS_DONE = "DONE"
        }
    }
