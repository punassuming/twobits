package com.twobits.ruled.domain

/** Lectures are recorded in pieces this long, so each piece is small enough to send and gets its own time mark. */
const val SEGMENT_MS = 5 * 60_000L

/** "4:05" or "1:02:10". */
fun stamp(ms: Long): String {
    val total = ms / 1000
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
}

/** The pieces' texts joined into one transcript, each starting with its time mark, e.g. "[05:00]". */
fun joinSegments(
    texts: List<String>,
    segmentMs: Long = SEGMENT_MS,
): String =
    texts
        .mapIndexedNotNull { index, text ->
            text.trim().takeIf { it.isNotEmpty() }?.let { "[${stamp(index * segmentMs)}] $it" }
        }.joinToString("\n\n")

/** One marked passage of a transcript. */
data class Passage(
    val atMs: Long,
    val text: String,
)

private val MARK = Regex("""^\[(\d{1,2}:)?(\d{2}):(\d{2})]\s*""")

/** A transcript back into its marked passages, for showing times beside the text. */
fun passages(transcript: String): List<Passage> =
    transcript.split("\n\n").mapNotNull { block ->
        val text = block.trim()
        if (text.isEmpty()) return@mapNotNull null
        val match = MARK.find(text) ?: return@mapNotNull Passage(0, text)
        val h = match.groupValues[1].trimEnd(':').toLongOrNull() ?: 0
        val ms = ((h * 3600) + match.groupValues[2].toLong() * 60 + match.groupValues[3].toLong()) * 1000
        Passage(ms, text.substring(match.range.last + 1))
    }
