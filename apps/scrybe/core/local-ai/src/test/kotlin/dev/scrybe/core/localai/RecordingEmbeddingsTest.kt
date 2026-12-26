package dev.scrybe.core.localai

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RecordingEmbeddingsTest {
    private fun recording(
        transcript: String,
        title: String = "Team sync",
        tags: List<String> = emptyList(),
    ) = SearchableRecording(id = "r1", title = title, tags = tags, transcript = transcript)

    @Test
    fun `the first passage is the title and tags`() {
        val passages = RecordingEmbeddings.passagesOf(recording("", tags = listOf("work", "q3")))
        assertEquals(listOf("title: Team sync | text: Team sync · work, q3"), passages)
    }

    @Test
    fun `a blank title is written as none`() {
        val passages = RecordingEmbeddings.passagesOf(recording("hello there", title = " "))
        assertEquals("title: none | text: none", passages[0])
        assertEquals("title: none | text: hello there", passages[1])
    }

    @Test
    fun `a long transcript is cut at spaces into pieces no longer than the limit`() {
        val words = List(600) { "word$it" }
        val passages = RecordingEmbeddings.passagesOf(recording(words.joinToString("\n  ")))
        val pieces = passages.drop(1).map { it.removePrefix("title: Team sync | text: ") }
        assertTrue(pieces.size > 1)
        assertTrue(pieces.all { it.length <= RecordingEmbeddings.PASSAGE_CHARS })
        assertEquals(words, pieces.flatMap { it.split(" ") })
    }

    @Test
    fun `plain passages carry the title without search prompts`() {
        val passages =
            RecordingEmbeddings.passagesOf(
                recording("hello there", tags = listOf("work")),
                EmbeddingPromptStyle.PLAIN,
            )
        assertEquals(listOf("Team sync · work", "Team sync\nhello there"), passages)
        assertEquals("Untitled recording", RecordingEmbeddings.passagesOf(recording("", title = ""), EmbeddingPromptStyle.PLAIN)[0])
        assertEquals("budget", RecordingEmbeddings.queryText("  budget ", EmbeddingPromptStyle.PLAIN))
        assertEquals("task: search result | query: budget", RecordingEmbeddings.queryText("budget"))
    }

    @Test
    fun `a model's own baseline and margin decide small-library matches`() {
        val scores = mapOf("a" to 0.36f, "b" to 0.30f)
        assertEquals(emptyList<String>(), RecordingEmbeddings.matches(scores))
        assertEquals(listOf("a"), RecordingEmbeddings.matches(scores, defaultBaseline = 0.25f, margin = 0.10f))
    }

    @Test
    fun `the cache key changes with the passages, model and size`() {
        val passages = listOf("a", "b")
        val key = RecordingEmbeddings.cacheKey("M", 256, passages)
        assertEquals(key, RecordingEmbeddings.cacheKey("M", 256, listOf("a", "b")))
        assertNotEquals(key, RecordingEmbeddings.cacheKey("M", 256, listOf("ab")))
        assertNotEquals(key, RecordingEmbeddings.cacheKey("N", 256, passages))
        assertNotEquals(key, RecordingEmbeddings.cacheKey("M", 128, passages))
    }

    @Test
    fun `cache file names stay inside the folder whatever the id`() {
        val name = RecordingEmbeddings.cacheFileName("../../etc/passwd")
        assertTrue(name.matches(Regex("[0-9a-f]{64}\\.emb")))
    }

    @Test
    fun `vectors survive a round trip through the cache`() {
        val vectors = listOf(floatArrayOf(0.1f, -0.2f, 0.3f), floatArrayOf(1f, 0f, -1f))
        val decoded = RecordingEmbeddings.decode(RecordingEmbeddings.encode("k", vectors), "k")!!
        assertEquals(2, decoded.size)
        assertArrayEquals(vectors[0], decoded[0], 0f)
        assertArrayEquals(vectors[1], decoded[1], 0f)
    }

    @Test
    fun `a cache made for other passages or damaged is ignored`() {
        val bytes = RecordingEmbeddings.encode("k", listOf(floatArrayOf(1f, 2f)))
        assertNull(RecordingEmbeddings.decode(bytes, "other"))
        assertNull(RecordingEmbeddings.decode(bytes.copyOf(bytes.size - 2), "k"))
        assertNull(RecordingEmbeddings.decode(bytes + byteArrayOf(0), "k"))
        assertNull(RecordingEmbeddings.decode(byteArrayOf(1, 2, 3), "k"))
    }

    @Test
    fun `a recording scores as its best passage`() {
        val query = floatArrayOf(1f, 0f)
        val score = RecordingEmbeddings.score(query, listOf(floatArrayOf(0.2f, 0.9f), floatArrayOf(0.7f, 0.1f)))
        assertEquals(0.7f, score, 1e-6f)
    }

    @Test
    fun `with few recordings a match must beat the default baseline`() {
        val cut = RecordingEmbeddings.DEFAULT_BASELINE + RecordingEmbeddings.MARGIN
        val matches = RecordingEmbeddings.matches(mapOf("a" to cut + 0.01f, "b" to cut - 0.01f, "c" to 0.9f))
        assertEquals(listOf("c", "a"), matches)
    }

    @Test
    fun `with many recordings a match must stand out from the median`() {
        val scores = mapOf("a" to 0.60f, "b" to 0.61f, "c" to 0.62f, "d" to 0.63f, "e" to 0.72f, "f" to 0.69f)
        // Median of the six is 0.625, so the cut is 0.705: only "e" stands out.
        assertEquals(listOf("e"), RecordingEmbeddings.matches(scores))
    }

    @Test
    fun `a query that matches everything equally matches nothing`() {
        val scores = (1..10).associate { "r$it" to 0.64f }
        assertTrue(RecordingEmbeddings.matches(scores).isEmpty())
    }

    @Test
    fun `at most twenty matches come back`() {
        val scores = (1..30).associate { "hit$it" to 0.9f } + (1..40).associate { "miss$it" to 0.5f }
        assertEquals(RecordingEmbeddings.MAX_MATCHES, RecordingEmbeddings.matches(scores).size)
    }

    @Test
    fun `transcript pieces are the passages after the title, with where each starts`() {
        val words = List(600) { "word$it" }
        val transcript = words.joinToString("  \n ")
        val passages = RecordingEmbeddings.passagesOf(recording(transcript), EmbeddingPromptStyle.PLAIN)
        val pieces = transcriptPiecesOf(transcript)

        assertEquals(passages.size - 1, pieces.size)
        pieces.forEachIndexed { index, piece -> assertEquals("Team sync\n${piece.text}", passages[index + 1]) }
        val collapsed = words.joinToString(" ")
        pieces.forEach { piece ->
            assertEquals(collapsed.length, piece.totalChars)
            assertTrue(collapsed.substring(piece.startChar).trimStart().startsWith(piece.text))
        }
    }

    @Test
    fun `search transcript prefers the newest edit, then the newest of any kind`() {
        data class T(
            val type: String,
            val at: Long,
            val text: String,
        )
        val picked = { list: List<T> -> searchTranscriptOf(list, { it.type }, { it.at }, { it.text }) }

        assertEquals("edit", picked(listOf(T("RAW", 1, "raw"), T("EDITED", 2, "edit"), T("TRANSFORMED", 3, "summary"))))
        assertEquals("summary", picked(listOf(T("RAW", 1, "raw"), T("TRANSFORMED", 3, "summary"))))
        assertNull(picked(emptyList()))
    }
}
