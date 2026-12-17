package dev.scrybe.core.localai

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.security.MessageDigest

/** What "search by meaning" knows about one recording. */
data class SearchableRecording(
    val id: String,
    val title: String,
    val tags: List<String>,
    val transcript: String,
)

/**
 * The plain parts of on-device "search by meaning": how a recording is split into passages,
 * how its vectors are cached on disk, and which scores count as a match. No native code, so
 * all of it is unit-tested; `scripts/local-models/check_embeddings.py` runs the same steps in
 * Python against the real model.
 */
internal object RecordingEmbeddings {
    /** About 300 tokens, well inside the 512-token input the engine is opened with. */
    const val PASSAGE_CHARS = 1_200

    /** EmbeddingGemma's search prompts: queries and documents are embedded differently. */
    fun queryText(query: String): String = "task: search result | query: ${query.trim()}"

    /** A title passage (title and tags), then the transcript in pieces cut at spaces. */
    fun passagesOf(recording: SearchableRecording): List<String> {
        val title = recording.title.ifBlank { "none" }
        val head = if (recording.tags.isEmpty()) title else "$title · ${recording.tags.joinToString(", ")}"
        val passages = mutableListOf("title: $title | text: $head")
        val text =
            recording.transcript
                .split(WHITESPACE)
                .filter { it.isNotEmpty() }
                .joinToString(" ")
        var start = 0
        while (start < text.length) {
            var end = (start + PASSAGE_CHARS).coerceAtMost(text.length)
            if (end < text.length) {
                val cut = text.lastIndexOf(' ', end)
                if (cut > start) end = cut
            }
            val piece = text.substring(start, end).trim()
            if (piece.isNotEmpty()) passages += "title: $title | text: $piece"
            start = end
        }
        return passages
    }

    /** Changes whenever the passages, the model or the vector size change, so a stale cache is never read. */
    fun cacheKey(
        modelId: String,
        outputSize: Int,
        passages: List<String>,
    ): String {
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update("$modelId/$outputSize".toByteArray())
        passages.forEach {
            digest.update(0)
            digest.update(it.toByteArray())
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /** A file name for a recording's cache that can't leave the cache folder, whatever the id. */
    fun cacheFileName(recordingId: String): String =
        MessageDigest
            .getInstance("SHA-256")
            .digest(recordingId.toByteArray())
            .joinToString("") { "%02x".format(it) } + ".emb"

    fun encode(
        key: String,
        vectors: List<FloatArray>,
    ): ByteArray {
        val dimension = vectors.firstOrNull()?.size ?: 0
        require(vectors.all { it.size == dimension }) { "vectors must all have the same size" }
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).use { out ->
            out.writeInt(MAGIC)
            out.writeInt(VERSION)
            out.writeUTF(key)
            out.writeInt(vectors.size)
            out.writeInt(dimension)
            vectors.forEach { vector -> vector.forEach(out::writeFloat) }
        }
        return bytes.toByteArray()
    }

    /** The cached vectors, or null when the bytes are damaged or were made for other passages. */
    fun decode(
        bytes: ByteArray,
        expectedKey: String,
    ): List<FloatArray>? =
        try {
            DataInputStream(ByteArrayInputStream(bytes)).use { input ->
                if (input.readInt() != MAGIC || input.readInt() != VERSION) return null
                if (input.readUTF() != expectedKey) return null
                val count = input.readInt()
                val dimension = input.readInt()
                if (count !in 0..MAX_PASSAGES || dimension !in 1..MAX_DIMENSION) return null
                List(count) { FloatArray(dimension) { input.readFloat() } }.takeIf { input.read() == -1 }
            }
        } catch (_: IOException) {
            null
        }

    fun dot(
        a: FloatArray,
        b: FloatArray,
    ): Float {
        require(a.size == b.size) { "vectors differ in size: ${a.size} and ${b.size}" }
        var sum = 0f
        for (i in a.indices) sum += a[i] * b[i]
        return sum
    }

    /** A recording scores as its best passage. Vectors are normalized, so the dot product is the cosine. */
    fun score(
        query: FloatArray,
        passages: List<FloatArray>,
    ): Float = passages.maxOfOrNull { dot(query, it) } ?: Float.NEGATIVE_INFINITY

    /**
     * Which recordings count as matches, best first. EmbeddingGemma scores almost any pair of
     * texts around 0.55 to 0.65, so a fixed cut-off can't tell a match from noise. A match
     * instead has to beat the library's typical (median) score by [MARGIN]. With only a few
     * recordings the median says little, so [DEFAULT_BASELINE], measured on test recordings,
     * stands in.
     */
    fun matches(scores: Map<String, Float>): List<String> {
        if (scores.isEmpty()) return emptyList()
        val sorted = scores.values.sorted()
        val baseline =
            if (sorted.size >= MIN_FOR_MEDIAN) {
                val mid = sorted.size / 2
                if (sorted.size % 2 == 0) (sorted[mid - 1] + sorted[mid]) / 2 else sorted[mid]
            } else {
                DEFAULT_BASELINE
            }
        return scores.entries
            .filter { it.value >= baseline + MARGIN }
            .sortedByDescending { it.value }
            .take(MAX_MATCHES)
            .map { it.key }
    }

    const val MARGIN = 0.08f
    const val DEFAULT_BASELINE = 0.58f
    const val MIN_FOR_MEDIAN = 4
    const val MAX_MATCHES = 20

    private const val MAGIC = 0x5343454D // "SCEM"
    private const val VERSION = 1
    private const val MAX_PASSAGES = 100_000
    private const val MAX_DIMENSION = 4_096
    private val WHITESPACE = Regex("\\s+")
}
