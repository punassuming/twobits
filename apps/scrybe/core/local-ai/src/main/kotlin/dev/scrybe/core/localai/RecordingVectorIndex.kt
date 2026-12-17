package dev.scrybe.core.localai

import kotlinx.coroutines.ensureActive
import java.io.File
import kotlin.coroutines.coroutineContext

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
        val style = embedder.promptStyle
        val queryResult = embedder.embedQuery(RecordingEmbeddings.queryText(query, style))
        val queryVector = queryResult.vectors.single()
        val vectorId = queryResult.vectorId
        val cacheDir = cacheDirFor(vectorId).apply { mkdirs() }
        prune(cacheDir, recordings)

        val scores = HashMap<String, Float>(recordings.size)
        val pending = ArrayList<PendingRecording>()
        for (recording in recordings) {
            val passages = RecordingEmbeddings.passagesOf(recording, style)
            val key = RecordingEmbeddings.cacheKey(vectorId, queryVector.size, passages)
            val file = File(cacheDir, RecordingEmbeddings.cacheFileName(recording.id))
            val cached = if (file.isFile) RecordingEmbeddings.decode(file.readBytes(), key) else null
            if (cached != null && cached.all { it.size == queryVector.size }) {
                if (cached.isNotEmpty()) scores[recording.id] = RecordingEmbeddings.score(queryVector, cached)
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
                if (vectors.isNotEmpty()) scores[item.id] = RecordingEmbeddings.score(queryVector, vectors)
            }
        }
        return RecordingEmbeddings.matches(scores, embedder.defaultBaseline, embedder.margin)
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
