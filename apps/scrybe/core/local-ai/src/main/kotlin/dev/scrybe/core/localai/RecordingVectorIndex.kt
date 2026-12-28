package dev.scrybe.core.localai

import kotlinx.coroutines.ensureActive
import java.io.File
import kotlin.coroutines.coroutineContext

/** One transcript piece ([pieceIndex], as in [transcriptPiecesOf]) of a recording and how close it is to a query. */
data class PassageMatch(
    val recordingId: String,
    val pieceIndex: Int,
    val score: Float,
)

/** Vectors for a list of texts, in order, and an id for the model and size that made them. */
internal class EmbeddedTexts(
    val vectors: List<FloatArray>,
    val vectorId: String,
)

/** One way of turning text into vectors for search by meaning: the phone's model or a cloud one. */
internal interface PassageEmbedder {
    val promptStyle: EmbeddingPromptStyle

    /** How many passages to embed in one go. Whole recordings go together, at least one at a time. */
    val batchSize: Int

    /** Stands in for the library's middle score when there are only a few recordings. */
    val defaultBaseline: Float

    /** How far above the library's middle score a match must be. */
    val margin: Float

    suspend fun embed(texts: List<String>): EmbeddedTexts

    /** The search's own text; a cloud embedder can answer a repeated query from memory. */
    suspend fun embedQuery(text: String): EmbeddedTexts = embed(listOf(text))
}

/**
 * Ranks recordings against a query with any [PassageEmbedder], keeping each recording's vectors
 * in a cache folder so only new or changed recordings are embedded again. The folder comes from
 * [cacheDirFor], keyed by the id of the vectors the query came back with, so vectors from two
 * models or sizes never mix even if a cloud model changes between searches.
 *
 * Each batch is written to the cache as soon as it's done, so a search cancelled halfway (the
 * person kept typing) still keeps the work it finished.
 */
internal class RecordingVectorIndex(
    private val cacheDirFor: (vectorId: String) -> File,
) {
    suspend fun rank(
        query: String,
        recordings: List<SearchableRecording>,
        embedder: PassageEmbedder,
    ): List<String> {
        val scores = HashMap<String, Float>(recordings.size)
        forEachRecording(query, recordings, embedder) { id, queryVector, vectors ->
            if (vectors.isNotEmpty()) scores[id] = RecordingEmbeddings.score(queryVector, vectors)
        }
        return RecordingEmbeddings.matches(scores, embedder.defaultBaseline, embedder.margin)
    }

    /**
     * The transcript passages closest to [query] across the library, best first, at most [limit].
     * Uses (and fills) the same cache as [rank]. Title passages are left out, since they hold no
     * words from the recording.
     */
    suspend fun passages(
        query: String,
        recordings: List<SearchableRecording>,
        embedder: PassageEmbedder,
        limit: Int,
    ): List<PassageMatch> {
        val best = ArrayList<PassageMatch>()
        forEachRecording(query, recordings, embedder) { id, queryVector, vectors ->
            // Vector 0 is the title passage; vector i is transcript piece i - 1.
            for (index in 1 until vectors.size) {
                best += PassageMatch(id, index - 1, RecordingEmbeddings.dot(queryVector, vectors[index]))
            }
            if (best.size > limit * PRUNE_FACTOR) {
                best.sortByDescending { it.score }
                best.subList(limit, best.size).clear()
            }
        }
        return best.sortedByDescending { it.score }.take(limit)
    }

    /**
     * Embeds every recording in [recordings] that isn't in the cache yet, ahead of any search, so
     * the first search after a transcript is made doesn't have to (Rich: pre-embed, Dec 27).
     * Returns how many recordings were newly embedded. Cached vectors of recordings not in
     * [pruneWith] are deleted, as a search would; pass null to leave the cache as it is, when
     * [recordings] is only part of the library.
     */
    suspend fun fill(
        recordings: List<SearchableRecording>,
        embedder: PassageEmbedder,
        pruneWith: List<SearchableRecording>?,
    ): Int {
        var embedded = 0
        forEachRecording(PROBE_QUERY, recordings, embedder, pruneWith, onEmbedded = { embedded++ }) { _, _, _ -> }
        return embedded
    }

    /** Embeds [query], then hands each recording's passage vectors to [consumer], from the cache or newly made. */
    private suspend fun forEachRecording(
        query: String,
        recordings: List<SearchableRecording>,
        embedder: PassageEmbedder,
        pruneWith: List<SearchableRecording>? = recordings,
        onEmbedded: () -> Unit = {},
        consumer: (id: String, queryVector: FloatArray, vectors: List<FloatArray>) -> Unit,
    ) {
        val style = embedder.promptStyle
        val queryResult = embedder.embedQuery(RecordingEmbeddings.queryText(query, style))
        val queryVector = queryResult.vectors.single()
        val vectorId = queryResult.vectorId
        val cacheDir = cacheDirFor(vectorId).apply { mkdirs() }
        if (pruneWith != null) prune(cacheDir, pruneWith)

        val pending = ArrayList<PendingRecording>()
        for (recording in recordings) {
            val passages = RecordingEmbeddings.passagesOf(recording, style)
            val key = RecordingEmbeddings.cacheKey(vectorId, queryVector.size, passages)
            val file = File(cacheDir, RecordingEmbeddings.cacheFileName(recording.id))
            val cached = if (file.isFile) RecordingEmbeddings.decode(file.readBytes(), key) else null
            if (cached != null && cached.all { it.size == queryVector.size }) {
                consumer(recording.id, queryVector, cached)
            } else {
                pending += PendingRecording(recording.id, passages, key, file)
            }
        }

        for (group in groups(pending, embedder.batchSize)) {
            coroutineContext.ensureActive()
            val result = embedder.embed(group.flatMap { it.passages })
            check(result.vectorId == vectorId) { "Vectors came back from ${result.vectorId}, not $vectorId" }
            var start = 0
            for (item in group) {
                val vectors = result.vectors.subList(start, start + item.passages.size)
                start += item.passages.size
                write(cacheDir, item, vectors)
                onEmbedded()
                consumer(item.id, queryVector, vectors)
            }
        }
    }

    private class PendingRecording(
        val id: String,
        val passages: List<String>,
        val key: String,
        val file: File,
    )

    private fun write(
        cacheDir: File,
        item: PendingRecording,
        vectors: List<FloatArray>,
    ) {
        val temp = File(cacheDir, "${item.file.name}.tmp")
        temp.writeBytes(RecordingEmbeddings.encode(item.key, vectors))
        if (!temp.renameTo(item.file)) temp.delete()
    }

    /** Drops the vectors of recordings that were deleted, so nothing of them stays on the phone. */
    private fun prune(
        cacheDir: File,
        recordings: List<SearchableRecording>,
    ) {
        val keep = recordings.mapTo(HashSet()) { RecordingEmbeddings.cacheFileName(it.id) }
        cacheDir.listFiles()?.forEach { if (it.name !in keep) it.delete() }
    }

    private companion object {
        /** How far past the limit the running list may grow before it is cut back. */
        const val PRUNE_FACTOR = 4

        /** A short query [fill] embeds only to learn which model and size the vectors come from. */
        const val PROBE_QUERY = "recording"

        /** Whole recordings, in order, until the next would pass [batchSize] passages. */
        fun groups(
            pending: List<PendingRecording>,
            batchSize: Int,
        ): List<List<PendingRecording>> {
            val groups = ArrayList<List<PendingRecording>>()
            var current = ArrayList<PendingRecording>()
            var count = 0
            for (item in pending) {
                if (current.isNotEmpty() && count + item.passages.size > batchSize) {
                    groups += current
                    current = ArrayList()
                    count = 0
                }
                current += item
                count += item.passages.size
            }
            if (current.isNotEmpty()) groups += current
            return groups
        }
    }
}
