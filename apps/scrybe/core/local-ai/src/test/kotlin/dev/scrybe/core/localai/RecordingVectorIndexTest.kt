package dev.scrybe.core.localai

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class RecordingVectorIndexTest {
    @get:Rule
    val temp = TemporaryFolder()

    /**
     * Scores by shared topic words: each vector has one slot per topic and one for none, so a
     * query about "budget" points the same way as a passage that mentions it.
     */
    private class TopicEmbedder(
        var vectorId: String = "fake-model-3",
        override val batchSize: Int = 64,
        override val promptStyle: EmbeddingPromptStyle = EmbeddingPromptStyle.PLAIN,
    ) : PassageEmbedder {
        override val defaultBaseline = 0.25f
        override val margin = 0.10f
        val calls = mutableListOf<List<String>>()
        var queryCalls = 0

        override suspend fun embed(texts: List<String>): EmbeddedTexts {
            calls += texts
            return EmbeddedTexts(texts.map(::vectorOf), vectorId)
        }

        override suspend fun embedQuery(text: String): EmbeddedTexts {
            queryCalls++
            return EmbeddedTexts(listOf(vectorOf(text)), vectorId)
        }

        private fun vectorOf(text: String): FloatArray {
            val topics = TOPICS.map { if (text.contains(it, ignoreCase = true)) 1f else 0f }
            // Text about none of the topics points its own way, so it matches nothing.
            val raw = topics + if (topics.all { it == 0f }) 1f else 0f
            val length = kotlin.math.sqrt(raw.sumOf { (it * it).toDouble() }).toFloat()
            return FloatArray(raw.size) { raw[it] / length }
        }

        companion object {
            val TOPICS = listOf("budget", "garden", "guitar")
        }
    }

    private val library =
        listOf(
            SearchableRecording("1", "Q3 planning", listOf("work"), "We went over the budget for next quarter."),
            SearchableRecording("2", "Saturday", emptyList(), "Planted tomatoes in the garden."),
            SearchableRecording("3", "Practice", emptyList(), "Thirty minutes of guitar scales."),
        )

    private fun index(dirs: MutableList<String> = mutableListOf()) =
        RecordingVectorIndex { vectorId ->
            dirs += vectorId
            File(temp.root, vectorId)
        }

    @Test
    fun `finds the recording about the query and caches every recording`() =
        runBlocking {
            val embedder = TopicEmbedder()
            val matches = index().rank("budget", library, embedder)

            assertEquals(listOf("1"), matches)
            assertEquals(1, embedder.calls.size) // all three recordings in one batch
            assertEquals(3, File(temp.root, "fake-model-3").listFiles()!!.size)
        }

    @Test
    fun `a second search embeds only the query`() =
        runBlocking {
            val embedder = TopicEmbedder()
            index().rank("budget", library, embedder)
            embedder.calls.clear()

            val matches = index().rank("garden", library, embedder)

            assertEquals(listOf("2"), matches)
            assertTrue(embedder.calls.isEmpty())
            assertEquals(2, embedder.queryCalls)
        }

    @Test
    fun `a changed recording is embedded again and a deleted one leaves the cache`() =
        runBlocking {
            val embedder = TopicEmbedder()
            index().rank("budget", library, embedder)
            embedder.calls.clear()

            val edited = listOf(library[0], library[1].copy(transcript = "Bought a new guitar strap."))
            val matches = index().rank("guitar", edited, embedder)

            assertEquals(listOf("2"), matches)
            assertEquals(1, embedder.calls.size)
            assertTrue(embedder.calls.single().any { it.contains("guitar strap") })
            assertEquals(2, File(temp.root, "fake-model-3").listFiles()!!.size)
        }

    @Test
    fun `another model keeps its vectors in its own folder`() =
        runBlocking {
            val dirs = mutableListOf<String>()
            val embedder = TopicEmbedder()
            index(dirs).rank("budget", library, embedder)
            embedder.vectorId = "fake-model-4"
            embedder.calls.clear()

            index(dirs).rank("budget", library, embedder)

            assertEquals(listOf("fake-model-3", "fake-model-4"), dirs)
            assertEquals(1, embedder.calls.size) // nothing reused across models
        }

    @Test
    fun `batches hold whole recordings and stay within the batch size`() =
        runBlocking {
            val embedder = TopicEmbedder(batchSize = 3)
            val long = "budget " + "words ".repeat(300) // two transcript passages
            val recordings = library + SearchableRecording("4", "Long one", emptyList(), long)

            index().rank("budget", recordings, embedder)

            // Passages per recording: 2, 2, 2, 3 -> batches of one recording each, except none may split.
            assertTrue(embedder.calls.all { it.size <= 3 })
            assertEquals(4, embedder.calls.size)
            assertEquals(9, embedder.calls.sumOf { it.size })
        }

    @Test
    fun `vectors from a different model partway through are refused`() {
        val embedder =
            object : PassageEmbedder by TopicEmbedder() {
                override suspend fun embed(texts: List<String>) = EmbeddedTexts(texts.map { FloatArray(4) { 0.5f } }, "switched")
            }
        val failed =
            runCatching { runBlocking { index().rank("budget", library, embedder) } }
        assertTrue(failed.isFailure)
        assertFalse(File(temp.root, "fake-model-3").listFiles()!!.any { it.name.endsWith(".emb") })
    }

    @Test
    fun `passages returns the best transcript pieces, never the title passage`() =
        runBlocking {
            val long = "Budget talk. " + "x".repeat(RecordingEmbeddings.PASSAGE_CHARS) + " Garden plans later."
            val recordings =
                library + SearchableRecording("4", "Review", emptyList(), long)
            val embedder = TopicEmbedder()

            val matches = index().passages("garden", recordings, embedder, limit = 2)

            assertEquals(2, matches.size)
            assertEquals(setOf("2", "4"), matches.map { it.recordingId }.toSet())
            val piece = matches.first { it.recordingId == "4" }.pieceIndex
            assertTrue(transcriptPiecesOf(long)[piece].text.contains("Garden"))
        }

    @Test
    fun `passages and rank share one cache`() =
        runBlocking {
            val embedder = TopicEmbedder()
            index().rank("budget", library, embedder)
            val batches = embedder.calls.size

            index().passages("guitar", library, embedder, limit = 3)

            assertEquals(batches, embedder.calls.size)
        }

    @Test
    fun `fill embeds the library ahead of a search, which then embeds only its query`() =
        runBlocking {
            val embedder = TopicEmbedder()
            val embedded = index().fill(library, embedder, pruneWith = library)
            assertEquals(3, embedded)
            embedder.calls.clear()

            val matches = index().rank("garden", library, embedder)

            assertEquals(listOf("2"), matches)
            assertTrue(embedder.calls.isEmpty())
        }

    @Test
    fun `fill of part of the library leaves the rest of the cache alone`() =
        runBlocking {
            val embedder = TopicEmbedder()
            index().fill(library, embedder, pruneWith = library)

            val again = index().fill(library.take(1), embedder, pruneWith = null)

            assertEquals(0, again)
            assertEquals(3, File(temp.root, "fake-model-3").listFiles()!!.size)
        }
}
