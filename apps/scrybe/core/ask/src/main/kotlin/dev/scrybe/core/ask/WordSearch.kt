package dev.scrybe.core.ask

/**
 * Finds passages by their words, for when search by meaning can't run (no embedding model
 * downloaded and no cloud route). A passage scores one point for each distinct query word it holds,
 * plus a little for repeats, so a passage with more of the words beats one that repeats a single
 * word.
 */
object WordSearch {
    fun rank(
        query: String,
        passages: List<AskPassage>,
        limit: Int,
    ): List<AskPassage> {
        val terms = termsOf(query)
        if (terms.isEmpty() || limit <= 0) return emptyList()
        return passages
            .map { passage -> passage to score(terms, passage.text) }
            .filter { it.second > 0.0 }
            .sortedByDescending { it.second }
            .take(limit)
            .map { it.first }
    }

    internal fun termsOf(text: String): Set<String> =
        WORD
            .findAll(text.lowercase())
            .map { it.value }
            .filter { it.length >= MIN_TERM_CHARS && it !in STOP_WORDS }
            .toSet()

    private fun score(
        terms: Set<String>,
        text: String,
    ): Double {
        val words = WORD.findAll(text.lowercase()).map { it.value }.toList()
        var distinct = 0
        var repeats = 0
        for (term in terms) {
            val count = words.count { it == term || (it.startsWith(term) && it.length - term.length <= SUFFIX_CHARS) }
            if (count > 0) {
                distinct++
                repeats += count - 1
            }
        }
        return distinct + repeats * REPEAT_WEIGHT
    }

    private val WORD = Regex("[\\p{L}\\p{N}']+")
    private const val MIN_TERM_CHARS = 3

    /** "plan" also finds "plans" and "planned". */
    private const val SUFFIX_CHARS = 3
    private const val REPEAT_WEIGHT = 0.1
    private val STOP_WORDS =
        setOf(
            "the",
            "and",
            "for",
            "are",
            "but",
            "not",
            "you",
            "all",
            "any",
            "can",
            "had",
            "her",
            "was",
            "one",
            "our",
            "out",
            "has",
            "him",
            "his",
            "how",
            "its",
            "who",
            "did",
            "what",
            "when",
            "where",
            "which",
            "why",
            "with",
            "that",
            "this",
            "they",
            "them",
            "then",
            "than",
            "there",
            "their",
            "from",
            "about",
            "into",
            "have",
            "were",
            "will",
            "would",
            "could",
            "should",
            "been",
            "does",
            "said",
            "say",
            "tell",
            "me",
            "my",
            "your",
            "we",
            "us",
            "do",
            "is",
            "it",
            "of",
            "on",
            "in",
            "to",
            "a",
            "an",
            "anything",
            "something",
            "recording",
            "recordings",
            "talk",
            "talked",
            "mention",
            "mentioned",
        )
}
