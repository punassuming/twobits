package dev.scrybe.feature.sessiondetail

/**
 * Makes a transcript easier to read without changing what was said (Rich, Dec 27): drops
 * "uh"/"um"-style fillers and words said twice in a row, folds a run of the same short reply
 * ("Okay. Okay.") into one, and groups sentences into paragraphs instead of giving every
 * sentence its own. Only what's shown and copied changes; the stored transcript stays as it was.
 */
internal object TranscriptTidy {
    /** Paragraphs end once they hold this many full sentences... */
    private const val SENTENCES_PER_PARAGRAPH = 4

    /** ...or this many characters, whichever comes first. */
    private const val PARAGRAPH_CHARS = 420

    /** A sentence this short ("Okay.", "That's it.") doesn't count toward a paragraph's sentences. */
    private const val SHORT_SENTENCE_CHARS = 24

    private val FILLER = Regex("""(?i)(?:^|,?\s+)(?:uh+|um+|uhm+|erm+|er|ah|hmm+|mm+)(?=[\s,.?!]|$),?""")
    private val REPEATED_WORD = Regex("""(?iu)(?<![\p{L}'])([\p{L}']+)(\s+\1(?![\p{L}']))+""")
    private val SPACE_BEFORE_PUNCT = Regex("""\s+([,.?!;:])""")
    private val DOUBLE_COMMA = Regex(""",\s*,""")
    private val LEADING_COMMA = Regex("""^[\s,]+""")
    private val SPACES = Regex("""[ \t]+""")
    private val NOT_WORD = Regex("""[^\p{L}\p{N}' ]""")
    private val MEANT_TWICE = setOf("had", "that", "is")
    private val SENTENCE_END = Regex("""(?<=[.?!])\s+(?=["'(\[]?[\p{Lu}\p{N}])""")

    /** The transcript, tidied, with an empty line between paragraphs. */
    fun format(text: String): String = paragraphs(text).joinToString("\n\n")

    fun paragraphs(text: String): List<String> {
        val sentences =
            text
                .split(Regex("""\n\s*\n"""))
                .flatMap { block -> block.replace('\n', ' ').split(SENTENCE_END) }
                .map(::tidySentence)
                .filter { it.isNotEmpty() }
        val paragraphs = ArrayList<String>()
        val current = ArrayList<String>()
        var fullSentences = 0
        var chars = 0
        for (sentence in sentences) {
            val previous = current.lastOrNull() ?: paragraphs.lastOrNull()?.let(::lastSentenceOf)
            // "Okay. Okay." reads as one "Okay."
            if (sentence.length <= SHORT_SENTENCE_CHARS && previous != null && sameWords(previous, sentence)) continue
            current += sentence
            chars += sentence.length + 1
            if (sentence.length > SHORT_SENTENCE_CHARS) fullSentences++
            if (fullSentences >= SENTENCES_PER_PARAGRAPH || chars >= PARAGRAPH_CHARS) {
                paragraphs += current.joinToString(" ")
                current.clear()
                fullSentences = 0
                chars = 0
            }
        }
        if (current.isNotEmpty()) paragraphs += current.joinToString(" ")
        return paragraphs
    }

    /** One sentence without fillers or stutters, starting with a capital. */
    fun tidySentence(sentence: String): String {
        // A "filler" straight after a number is a unit, as in "10 mm" or "5 Ah", so it stays.
        var s =
            sentence.replace(FILLER) { m ->
                val afterNumber = !m.value.startsWith(",") && sentence.getOrNull(m.range.first - 1)?.isDigit() == true
                if (afterNumber) m.value else " "
            }
        // "we we" is a stutter; "had had" and "that that" can be meant.
        s = s.replace(REPEATED_WORD) { m -> if (m.groupValues[1].lowercase() in MEANT_TWICE) m.value else m.groupValues[1] }
        s = s.replace(DOUBLE_COMMA, ",").replace(SPACE_BEFORE_PUNCT, "$1").replace(SPACES, " ")
        s = s.replace(LEADING_COMMA, "").trim()
        if (s.isEmpty() || s.all { !it.isLetterOrDigit() }) return ""
        return s.replaceFirstChar { it.uppercaseChar() }
    }

    private fun lastSentenceOf(paragraph: String): String = paragraph.split(SENTENCE_END).last()

    private fun sameWords(
        a: String,
        b: String,
    ): Boolean = words(a) == words(b)

    // Letters and digits in any script, so "Привет." and "Спасибо." aren't the same reply.
    private fun words(s: String) = s.lowercase().replace(NOT_WORD, "").trim()
}
