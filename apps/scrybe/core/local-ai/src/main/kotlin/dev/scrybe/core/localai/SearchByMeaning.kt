package dev.scrybe.core.localai

import android.util.Log
import com.twobits.localai.LiteRtEmbedder
import com.twobits.localai.LocalInferenceGate
import com.twobits.network.llm.CloudEmbeddingClient
import dev.scrybe.core.datastore.AppPreferencesDataStore
import dev.scrybe.core.model.LocalEmbeddingModel
import dev.scrybe.core.transcription.CloudEmbeddingRoute
import dev.scrybe.core.transcription.CloudEmbeddings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * "Search by meaning" over the recordings' titles, tags and transcripts, with vectors made on the
 * phone or in the cloud, as chosen in AI settings.
 *
 * - **On the phone** (the default): each call loads the downloaded embedding model, embeds what
 *   it needs, and closes it again, all under [LocalInferenceGate] so it never sits in memory
 *   beside a text model. Nothing leaves the phone, and nothing runs until the model is downloaded.
 * - **In the cloud**: Pro goes through the TwoBits Worker; otherwise the person's own OpenAI or
 *   Gemini key, with the model picked in settings. Titles, tags and the transcript text are sent.
 *
 * Either way, each recording's vectors are cached on the phone, so after the first search only
 * the query and new or changed recordings are embedded.
 */
@Singleton
class SearchByMeaning
    @Inject
    constructor(
        private val modelManager: LocalModelManager,
        private val preferences: AppPreferencesDataStore,
        private val cloudEmbeddings: CloudEmbeddings,
    ) {
        private val mutex = Mutex()
        private val localIndex = RecordingVectorIndex { vectorId -> modelManager.embeddingCacheDir(localModelFor(vectorId)) }
        private val cloudIndex = RecordingVectorIndex { vectorId -> modelManager.cloudEmbeddingCacheDir(vectorId) }

        /** The last few query vectors per cloud route, so going back over a query doesn't pay for it again. */
        private val cloudQueries =
            object : LinkedHashMap<String, EmbeddedTexts>(QUERY_CACHE_SIZE, 0.75f, true) {
                override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, EmbeddedTexts>?) = size > QUERY_CACHE_SIZE
            }

        /** Emits when the cloud route may have started or stopped working, such as a key saved. */
        fun cloudRouteChanges(): Flow<Unit> = cloudEmbeddings.routeChanges()

        /** True when the chosen source can run: the model is downloaded, or a cloud route exists. */
        suspend fun isAvailable(): Boolean =
            when (source()) {
                Source.LOCAL -> modelManager.activeEmbeddingModel() != null
                Source.CLOUD -> runCatching { cloudEmbeddings.routeOrNull() }.getOrNull() != null
            }

        /**
         * The ids of the recordings that match [query] by meaning, best first, or null when the
         * chosen source can't run (no model, no key, no connection). An empty list means it ran
         * and found nothing that stands out. [recordings] is the whole library: cached vectors of
         * recordings not in it are deleted.
         */
        suspend fun rank(
            query: String,
            recordings: List<SearchableRecording>,
        ): List<String>? {
            if (query.isBlank() || recordings.isEmpty()) return emptyList()
            return withContext(Dispatchers.IO) {
                mutex.withLock {
                    try {
                        when (source()) {
                            Source.LOCAL -> rankOnPhone(query, recordings)
                            Source.CLOUD -> rankInCloud(query, recordings)
                        }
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

        /**
         * The transcript passages closest to [query], best first, at most [limit], or null when the
         * chosen source can't run. Uses the same vectors (and cache) as [rank], so after a first
         * search only the query is embedded. Ask your recordings reads these.
         */
        suspend fun passages(
            query: String,
            recordings: List<SearchableRecording>,
            limit: Int,
        ): List<PassageMatch>? {
            if (query.isBlank() || recordings.isEmpty() || limit <= 0) return emptyList()
            return withContext(Dispatchers.IO) {
                mutex.withLock {
                    try {
                        when (source()) {
                            Source.LOCAL -> passagesOnPhone(query, recordings, limit)
                            Source.CLOUD -> passagesInCloud(query, recordings, limit)
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w(TAG, "Passage search failed", e)
                        null
                    } catch (e: UnsatisfiedLinkError) {
                        Log.w(TAG, "Passage search couldn't load its native library", e)
                        null
                    }
                }
            }
        }

        private suspend fun passagesOnPhone(
            query: String,
            recordings: List<SearchableRecording>,
            limit: Int,
        ): List<PassageMatch>? {
            val (modelFile, model) = modelManager.activeEmbeddingModel() ?: return null
            return LocalInferenceGate.withGate {
                LiteRtEmbedder(modelFile, modelManager.embeddingEngineCacheDir(), model.outputSize).use { embedder ->
                    localIndex.passages(query, recordings, PhoneEmbedder(embedder, model), limit)
                }
            }
        }

        private suspend fun passagesInCloud(
            query: String,
            recordings: List<SearchableRecording>,
            limit: Int,
        ): List<PassageMatch>? {
            val route = cloudEmbeddings.routeOrNull() ?: return null
            val scope =
                when (route) {
                    is CloudEmbeddingRoute.Pro -> "pro"
                    is CloudEmbeddingRoute.OwnKey -> "own:${route.model.apiName}"
                }
            return cloudIndex.passages(query, recordings, CloudEmbedder(route, scope), limit)
        }

        /**
         * Embeds every recording in [recordings] (the whole library) that isn't cached yet, a few
         * at a time, so searches can run between batches instead of waiting for the whole library.
         * [onProgress] gets how many recordings are done, of all. Null when the chosen source can't
         * run (no model, no key) or failed; otherwise how many recordings were newly embedded.
         */
        suspend fun embedAll(
            recordings: List<SearchableRecording>,
            onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
        ): Int? {
            if (!isAvailable()) return null
            if (recordings.isEmpty()) return 0
            var embedded = 0
            val chunks = recordings.chunked(EMBED_ALL_CHUNK)
            onProgress(0, recordings.size)
            chunks.forEachIndexed { index, chunk ->
                val count =
                    withContext(Dispatchers.IO) {
                        mutex.withLock {
                            try {
                                val pruneWith = if (index == 0) recordings else null
                                when (source()) {
                                    Source.LOCAL -> fillOnPhone(chunk, pruneWith)
                                    Source.CLOUD -> fillInCloud(chunk, pruneWith)
                                }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                Log.w(TAG, "Embedding the library failed", e)
                                null
                            } catch (e: UnsatisfiedLinkError) {
                                Log.w(TAG, "Embedding the library couldn't load its native library", e)
                                null
                            }
                        }
                    } ?: return null
                embedded += count
                onProgress(minOf(recordings.size, (index + 1) * EMBED_ALL_CHUNK), recordings.size)
            }
            return embedded
        }

        private suspend fun fillOnPhone(
            recordings: List<SearchableRecording>,
            pruneWith: List<SearchableRecording>?,
        ): Int? {
            val (modelFile, model) = modelManager.activeEmbeddingModel() ?: return null
            return LocalInferenceGate.withGate {
                LiteRtEmbedder(modelFile, modelManager.embeddingEngineCacheDir(), model.outputSize).use { embedder ->
                    localIndex.fill(recordings, PhoneEmbedder(embedder, model), pruneWith)
                }
            }
        }

        private suspend fun fillInCloud(
            recordings: List<SearchableRecording>,
            pruneWith: List<SearchableRecording>?,
        ): Int? {
            val route = cloudEmbeddings.routeOrNull() ?: return null
            val scope =
                when (route) {
                    is CloudEmbeddingRoute.Pro -> "pro"
                    is CloudEmbeddingRoute.OwnKey -> "own:${route.model.apiName}"
                }
            return cloudIndex.fill(recordings, CloudEmbedder(route, scope), pruneWith)
        }

        private suspend fun source(): Source = if (preferences.searchByMeaningSource.first() == CLOUD) Source.CLOUD else Source.LOCAL

        private suspend fun rankOnPhone(
            query: String,
            recordings: List<SearchableRecording>,
        ): List<String>? {
            val (modelFile, model) = modelManager.activeEmbeddingModel() ?: return null
            return LocalInferenceGate.withGate {
                LiteRtEmbedder(modelFile, modelManager.embeddingEngineCacheDir(), model.outputSize).use { embedder ->
                    localIndex.rank(query, recordings, PhoneEmbedder(embedder, model))
                }
            }
        }

        private suspend fun rankInCloud(
            query: String,
            recordings: List<SearchableRecording>,
        ): List<String>? {
            val route = cloudEmbeddings.routeOrNull() ?: return null
            val scope =
                when (route) {
                    is CloudEmbeddingRoute.Pro -> "pro"
                    is CloudEmbeddingRoute.OwnKey -> "own:${route.model.apiName}"
                }
            val embedder = CloudEmbedder(route, scope)
            val matches = cloudIndex.rank(query, recordings, embedder)
            // Vectors from a model that's no longer chosen would otherwise stay on the phone.
            val activeDir = embedder.vectorId?.let { modelManager.cloudEmbeddingCacheDir(it).name }
            modelManager.cloudEmbeddingCacheRoot().listFiles()?.forEach { dir ->
                if (dir.name != activeDir) dir.deleteRecursively()
            }
            return matches
        }

        private class PhoneEmbedder(
            private val embedder: LiteRtEmbedder,
            private val model: LocalEmbeddingModel,
        ) : PassageEmbedder {
            override val promptStyle = EmbeddingPromptStyle.TASK_PROMPTS
            override val batchSize = 1
            override val defaultBaseline = RecordingEmbeddings.DEFAULT_BASELINE
            override val margin = RecordingEmbeddings.MARGIN

            override suspend fun embed(texts: List<String>) = EmbeddedTexts(texts.map { embedder.embed(it) }, model.id)
        }

        private inner class CloudEmbedder(
            private val route: CloudEmbeddingRoute,
            private val scope: String,
        ) : PassageEmbedder {
            override val promptStyle =
                if (route.model.usesTaskPrompts) EmbeddingPromptStyle.TASK_PROMPTS else EmbeddingPromptStyle.PLAIN
            override val batchSize = CloudEmbeddingClient.MAX_BATCH
            override val defaultBaseline = route.model.matchBaseline
            override val margin = route.model.matchMargin

            /** The id of the vectors this search used, once the query has been embedded. */
            var vectorId: String? = null
                private set

            override suspend fun embed(texts: List<String>): EmbeddedTexts {
                val result = cloudEmbeddings.embed(route, texts)
                return EmbeddedTexts(result.vectors, "${result.model}-${result.vectors.first().size}")
            }

            override suspend fun embedQuery(text: String): EmbeddedTexts {
                val key = "$scope\n$text"
                val embedded = cloudQueries[key] ?: embed(listOf(text)).also { cloudQueries[key] = it }
                vectorId = embedded.vectorId
                return embedded
            }
        }

        private enum class Source { LOCAL, CLOUD }

        /** The on-device cache keeps the folder it had before cloud search existed. */
        private fun localModelFor(vectorId: String): LocalEmbeddingModel = LocalEmbeddingModel.entries.firstOrNull { it.id == vectorId } ?: LocalEmbeddingModel.default

        private companion object {
            const val TAG = "SearchByMeaning"
            const val CLOUD = "CLOUD"
            const val QUERY_CACHE_SIZE = 32

            /** Recordings embedded under one hold of the lock, so a search can run in between. */
            const val EMBED_ALL_CHUNK = 8
        }
    }
