package dev.scrybe.core.transcription

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.scrybe.core.model.SpeakerSegment
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/** One spoken word and when it was said, from a transcription that gives word times. */
data class TimedWord(
    val word: String,
    val startMs: Long,
    val endMs: Long,
)

/** A stretch of the transcript text, [start] to [end], said by one speaker (null: before anyone). */
data class SpeakerSpan(
    val speakerId: String?,
    val start: Int,
    val end: Int,
    val startMs: Long,
)

/**
 * Splits a transcript's text between the speakers that speaker separation found (Rich, Dec 31).
 *
 * Speaker separation gives times, the transcript gives words. With word times for the recording,
 * each word of the transcript is matched to a timed word and lands with whoever was speaking then.
 * Without them, or when too few words line up, the text is split by position as before: a speaker
 * who talks for the first third of the recording gets the first third of the text.
 */
object SpeakerText {
    /** How far ahead in the timed words a transcript word is looked for. */
    private const val MATCH_WINDOW = 12

    /** One- and two-letter words only match close by, so "a" or "I" can't jump far ahead. */
    private const val SHORT_WORD_WINDOW = 3

    /** Below this share of transcript words lined up, word times aren't trusted. */
    private const val MIN_MATCHED_SHARE = 0.3

    private const val MIN_MATCHED_WORDS = 3

    /** How far ahead two matching words in a row are looked for, after a stretch that didn't line up. */
    private const val RESYNC_WINDOW = 400

    /** More than this share of words after the last lined-up word, and word times aren't trusted. */
    private const val MAX_UNMATCHED_TAIL_SHARE = 0.2

    /** Where [word] then [following] appear together in [keys], from [from], or null. */
    private fun resync(
        keys: List<String>,
        from: Int,
        word: String,
        following: String?,
    ): Int? {
        if (word.length < 3 || following.isNullOrEmpty() || from > keys.lastIndex - 1) return null
        val last = minOf(keys.lastIndex - 1, from + RESYNC_WINDOW)
        return (from..last).firstOrNull { keys[it] == word && keys[it + 1] == following }
    }

    private val WORD = Regex("\\S+")

    fun spans(
        text: String,
        segments: List<SpeakerSegment>,
        durationMs: Long,
        timedWords: List<TimedWord> = emptyList(),
    ): List<SpeakerSpan> {
        if (text.isEmpty()) return emptyList()
        if (segments.isEmpty()) return listOf(SpeakerSpan(null, 0, text.length, 0L))
        val sorted = segments.sortedBy { it.startMs }
        return byWordTimes(text, sorted, timedWords) ?: byPosition(text, sorted, durationMs)
    }

    /** The time each word of [words] was said, or null when too few line up with [timed]. */
    fun wordTimes(
        words: List<String>,
        timed: List<TimedWord>,
    ): List<Long>? {
        if (words.isEmpty() || timed.isEmpty()) return null
        val keys = timed.map { normalize(it.word) }
        val anchors = arrayOfNulls<Long>(words.size)
        val norm = words.map(::normalize)
        var next = 0
        var matched = 0
        var lastMatch = -1
        norm.forEachIndexed { i, word ->
            if (word.isEmpty() || next > keys.lastIndex) return@forEachIndexed
            val window = if (word.length <= 2) SHORT_WORD_WINDOW else MATCH_WINDOW
            val last = minOf(keys.lastIndex, next + window)
            // Close by first; past a stretch the transcript left out, two words in a row that match
            // further on pick the alignment up again (Codex on #275).
            val hit =
                (next..last).firstOrNull { keys[it] == word }
                    ?: resync(keys, next + window + 1, word, norm.getOrNull(i + 1))
                    ?: return@forEachIndexed
            anchors[i] = timed[hit].startMs
            next = hit + 1
            matched++
            lastMatch = i
        }
        val counted = norm.count { it.isNotEmpty() }
        if (matched < MIN_MATCHED_WORDS || matched < counted * MIN_MATCHED_SHARE) return null
        // A long tail with no word lined up would all get the last match's time: don't trust it.
        val unmatchedTail = norm.drop(lastMatch + 1).count { it.isNotEmpty() }
        if (unmatchedTail > counted * MAX_UNMATCHED_TAIL_SHARE) return null
        return fillGaps(anchors)
    }

    /** Words between two lined-up words get times spread evenly between theirs. */
    private fun fillGaps(anchors: Array<Long?>): List<Long> {
        val known = anchors.indices.filter { anchors[it] != null }
        return anchors.indices.map { i ->
            anchors[i] ?: run {
                val before = known.lastOrNull { it < i }
                val after = known.firstOrNull { it > i }
                when {
                    before == null -> anchors[after!!]!!
                    after == null -> anchors[before]!!
                    else -> {
                        val from = anchors[before]!!
                        val to = anchors[after]!!
                        from + (to - from) * (i - before) / (after - before)
                    }
                }
            }
        }
    }

    private fun byWordTimes(
        text: String,
        segments: List<SpeakerSegment>,
        timed: List<TimedWord>,
    ): List<SpeakerSpan>? {
        val matches = WORD.findAll(text).toList()
        val times = wordTimes(matches.map { it.value }, timed) ?: return null
        val speakers = smooth(times.map { speakerAt(it, segments) })
        val spans = mutableListOf<SpeakerSpan>()
        matches.forEachIndexed { i, match ->
            val speaker = speakers[i]
            if (spans.isEmpty() || spans.last().speakerId != speaker) {
                val start = if (spans.isEmpty()) 0 else match.range.first
                spans.lastOrNull()?.let { spans[spans.lastIndex] = it.copy(end = start) }
                spans += SpeakerSpan(speaker, start, text.length, times[i])
            }
        }
        return spans
    }

    /** A single word given to another speaker in the middle of someone's turn stays with that turn. */
    private fun smooth(speakers: List<String>): List<String> =
        speakers.mapIndexed { i, s ->
            val before = speakers.getOrNull(i - 1)
            val after = speakers.getOrNull(i + 1)
            if (before != null && before == after && before != s) before else s
        }

    /** Whoever was speaking at [timeMs], or the nearest speaker when nobody was. */
    private fun speakerAt(
        timeMs: Long,
        segments: List<SpeakerSegment>,
    ): String =
        segments.firstOrNull { timeMs >= it.startMs && timeMs < it.endMs }?.speakerId
            ?: segments
                .minBy { seg ->
                    when {
                        timeMs < seg.startMs -> seg.startMs - timeMs
                        timeMs >= seg.endMs -> timeMs - seg.endMs
                        else -> 0L
                    }
                }.speakerId

    /** The old split, by where in the recording each speaker's turn falls. */
    private fun byPosition(
        text: String,
        segments: List<SpeakerSegment>,
        durationMs: Long,
    ): List<SpeakerSpan> {
        if (durationMs <= 0L) return listOf(SpeakerSpan(null, 0, text.length, 0L))
        val len = text.length
        val spans = mutableListOf<SpeakerSpan>()
        var lastSpeaker: String? = null
        var pos = 0
        for (segment in segments) {
            val rawStart = ((segment.startMs.toFloat() / durationMs) * len).toInt().coerceIn(0, len)
            val rawEnd = ((segment.endMs.toFloat() / durationMs) * len).toInt().coerceIn(0, len)
            val segEnd = rawEnd.coerceAtLeast(pos)
            if (segEnd <= pos) continue
            if (segment.speakerId != lastSpeaker) {
                val cut = snapToWordBoundary(text, rawStart).coerceAtLeast(pos)
                if (spans.isEmpty() && cut > 0) spans += SpeakerSpan(null, 0, cut, 0L)
                spans.lastOrNull()?.let { spans[spans.lastIndex] = it.copy(end = cut) }
                spans += SpeakerSpan(segment.speakerId, cut, len, segment.startMs)
                lastSpeaker = segment.speakerId
            }
            pos = segEnd
        }
        if (spans.isEmpty()) spans += SpeakerSpan(null, 0, len, 0L)
        return spans.filter { it.end > it.start }
    }

    private fun snapToWordBoundary(
        text: String,
        pos: Int,
    ): Int {
        if (pos <= 0) return 0
        if (pos >= text.length) return text.length
        val limit = (pos - 100).coerceAtLeast(0)
        var i = pos
        while (i > limit && !text[i - 1].isWhitespace()) i--
        return i
    }

    private fun normalize(word: String): String = word.lowercase().filter { it.isLetterOrDigit() }
}

/**
 * Each recording's word times, kept on the phone beside its voiceprints, so the transcript can be
 * split between speakers by when each word was said.
 */
@Singleton
class TimedWordStore
    @Inject
    constructor(
        @ApplicationContext context: Context,
    ) {
        private val dir = File(context.filesDir, "word-times")

        fun save(
            sessionId: String,
            words: List<TimedWord>,
        ) {
            dir.mkdirs()
            val file = fileFor(sessionId)
            val temp = File(dir, "${file.name}.tmp")
            temp.writeText(words.joinToString("\n") { "${it.startMs}\t${it.endMs}\t${it.word.replace('\t', ' ').replace('\n', ' ')}" })
            if (!temp.renameTo(file)) temp.delete()
        }

        fun load(sessionId: String): List<TimedWord> {
            val file = fileFor(sessionId)
            if (!file.isFile) return emptyList()
            return file.readLines().mapNotNull { line ->
                val parts = line.split('\t', limit = 3)
                if (parts.size != 3) return@mapNotNull null
                val start = parts[0].toLongOrNull() ?: return@mapNotNull null
                val end = parts[1].toLongOrNull() ?: return@mapNotNull null
                TimedWord(parts[2], start, end)
            }
        }

        fun delete(sessionId: String) {
            fileFor(sessionId).delete()
        }

        private fun fileFor(sessionId: String) = File(dir, sessionId.replace(Regex("[^A-Za-z0-9._-]"), "_"))
    }
