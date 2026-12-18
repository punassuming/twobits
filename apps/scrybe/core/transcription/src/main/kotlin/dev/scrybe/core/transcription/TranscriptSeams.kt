package dev.scrybe.core.transcription

/**
 * Joins the transcripts of chunks that overlap in time (see [AudioChunkPlan]). Each chunk after
 * the first starts a second or two before the previous one ended, so the same few words appear
 * at the end of one text and the start of the next, and the words right at a cut are often
 * garbled or half there. This looks for the longest run of words the two edges share, keeps the
 * earlier text up to the end of that run and the later text after it, which also drops the
 * garbled edge words on both sides. With no shared run it keeps both texts whole, because a few
 * repeated words cost less than a lost sentence.
 */
object TranscriptSeams {
    /** How many words at each edge are compared. About 10 s of speech, well past the overlap. */
    private const val EDGE_WORDS = 30

    /** A run has to end this close to the earlier text's end, and start this close to the later one's start. */
    private const val EDGE_SLACK_WORDS = 4

    /** Shorter shared runs are too likely to be chance ("and the"). */
    private const val MIN_RUN_WORDS = 2

    private val wordPattern = Regex("\\S+")

    fun join(parts: List<String>): String =
        parts
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .fold("") { joined, next -> if (joined.isEmpty()) next else merge(joined, next) }

    fun merge(
        earlier: String,
        later: String,
    ): String {
        val head = earlier.trimEnd()
        val tail = later.trimStart()
        if (head.isEmpty()) return tail
        if (tail.isEmpty()) return head

        val headWords = wordPattern.findAll(head).toList().takeLast(EDGE_WORDS)
        val tailWords = wordPattern.findAll(tail).toList().take(EDGE_WORDS)
        val headKeys = headWords.map { normalize(it.value) }
        val tailKeys = tailWords.map { normalize(it.value) }

        var best: Pair<Int, Int>? = null // (run end in headWords, run end in tailWords)
        var bestLength = 0
        for (i in headKeys.indices) {
            for (j in tailKeys.indices) {
                if (j > EDGE_SLACK_WORDS) break
                var length = 0
                while (i + length < headKeys.size &&
                    j + length < tailKeys.size &&
                    headKeys[i + length].isNotEmpty() &&
                    headKeys[i + length] == tailKeys[j + length]
                ) {
                    length++
                }
                if (length < MIN_RUN_WORDS) continue
                val runEndInHead = i + length - 1
                if (headKeys.size - 1 - runEndInHead > EDGE_SLACK_WORDS) continue
                if (length > bestLength) {
                    bestLength = length
                    best = runEndInHead to (j + length - 1)
                }
            }
        }

        val match = best ?: return "$head $tail"
        val keepHeadUntil = headWords[match.first].range.last + 1
        val resumeTailAt = tailWords[match.second].range.last + 1
        val rest = tail.substring(resumeTailAt).trimStart()
        val kept = head.substring(0, keepHeadUntil)
        return if (rest.isEmpty()) kept else "$kept $rest"
    }

    private fun normalize(word: String): String = word.lowercase().filter { it.isLetterOrDigit() }
}
