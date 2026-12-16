package dev.scrybe.core.localai

import android.util.Log
import com.twobits.localai.LiteRtEmbedder
import com.twobits.localai.LocalInferenceGate
import dev.scrybe.core.model.LocalEmbeddingModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.coroutineContext

/**
 * On-device "search by meaning" over the recordings' titles, tags and transcripts.
 *
 * Each call loads the embedding model, embeds any recording that is new or has changed since it
 * was last cached, embeds the query, and closes the model again, all under [LocalInferenceGate]
 * so it never sits in memory beside a text model. Vectors are cached per recording in app-private
 * storage, so after the first search only the query and changed recordings are embedded. Each
 * recording is written to the cache as soon as it's done, so a search cancelled halfway (the
 * person kept typing) still keeps the work it finished.
 *
 * Nothing leaves the phone, and nothing runs until the person has downloaded the model.
 */
@Singleton
class LocalSemanticSearch
    @Inject
    constructor(
        private val modelManager: LocalModelManager,
    ) {
        private val mutex = Mutex()

        /** True once an embedding model is on disk, so the UI can skip the call entirely. */
        fun isAvailable(): Boolean = modelManager.activeEmbeddingModel() != null

        /**
         * The ids of the recordings that match [query] by meaning, best first, or null when no
         * embedding model is installed or the model couldn't run. An empty list means it ran and
         * found nothing that stands out. [recordings] is the whole library: cached vectors of
         * recordings not in it are deleted.
         */
        suspend fun rank(
            query: String,
            recordings: List<SearchableRecording>,
        ): List<String>? {
            if (query.isBlank() || recordings.isEmpty()) return emptyList()
            val (modelFile, model) = modelManager.activeEmbeddingModel() ?: return null
            return withContext(Dispatchers.IO) {
                mutex.withLock {
                    try {
                        LocalInferenceGate.withGate { rankWithModel(query, recordings, modelFile, model) }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w(TAG, "Search by meaning failed", e)
                        null
                    } catch (e: UnsatisfiedLinkError) {
                        Log.w(TAG, "Search by meaning couldn't load its native library", e)
                        null
                    }
                }
            }
        }

        private suspend fun rankWithModel(
            query: String,
            recordings: List<SearchableRecording>,
            modelFile: File,
            model: LocalEmbeddingModel,
        ): List<String> {
            val cacheDir = modelManager.embeddingCacheDir(model).apply { mkdirs() }
            pruneCache(cacheDir, recordings)
            return LiteRtEmbedder(modelFile, modelManager.embeddingEngineCacheDir(), model.outputSize).use { embedder ->
                val scores = HashMap<String, Float>(recordings.size)
                val queryVector = embedder.embed(RecordingEmbeddings.queryText(query))
                for (recording in recordings) {
                    coroutineContext.ensureActive()
                    val vectors = vectorsFor(recording, model, cacheDir, embedder)
                    if (vectors.isNotEmpty()) scores[recording.id] = RecordingEmbeddings.score(queryVector, vectors)
                }
                RecordingEmbeddings.matches(scores)
            }
        }

        private fun vectorsFor(
            recording: SearchableRecording,
            model: LocalEmbeddingModel,
            cacheDir: File,
            embedder: LiteRtEmbedder,
        ): List<FloatArray> {
            val passages = RecordingEmbeddings.passagesOf(recording)
            val key = RecordingEmbeddings.cacheKey(model.id, model.outputSize, passages)
            val file = File(cacheDir, RecordingEmbeddings.cacheFileName(recording.id))
            if (file.isFile) {
                RecordingEmbeddings.decode(file.readBytes(), key)?.let { return it }
            }
            val vectors = passages.map { embedder.embed(it) }
            val temp = File(cacheDir, "${file.name}.tmp")
            temp.writeBytes(RecordingEmbeddings.encode(key, vectors))
            if (!temp.renameTo(file)) temp.delete()
            return vectors
        }

        /** Drops the vectors of recordings that were deleted, so nothing of them stays on the phone. */
        private fun pruneCache(
            cacheDir: File,
            recordings: List<SearchableRecording>,
        ) {
            val keep = recordings.mapTo(HashSet()) { RecordingEmbeddings.cacheFileName(it.id) }
            cacheDir.listFiles()?.forEach { if (it.name !in keep) it.delete() }
        }

        private companion object {
            const val TAG = "LocalSemanticSearch"
        }
    }
