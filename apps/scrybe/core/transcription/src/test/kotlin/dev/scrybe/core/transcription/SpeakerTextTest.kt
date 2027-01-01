package dev.scrybe.core.transcription

import dev.scrybe.core.model.SpeakerSegment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SpeakerTextTest {
    private fun seg(
        speaker: String,
        startMs: Long,
        endMs: Long,
    ) = SpeakerSegment(id = "$speaker$startMs", sessionId = "s", speakerId = speaker, speakerLabel = null, personId = null, startMs = startMs, endMs = endMs)

    /** One timed word a second, from [startMs]. */
    private fun timed(
        text: String,
        startMs: Long = 0L,
    ) = text.split(' ').mapIndexed { i, w -> TimedWord(w, startMs + i * 1000L, startMs + i * 1000L + 900L) }

    private fun texts(
        text: String,
        spans: List<SpeakerSpan>,
    ) = spans.map { (it.speakerId ?: "-") + ": " + text.substring(it.start, it.end).trim() }

    @Test
    fun `words land with whoever was speaking when they were said`() {
        // Speaker 1 says three words, then a long pause, then speaker 2 says six: by position
        // the split would fall near the middle of the text, not at the turn.
        val text = "Hello there Dana. How was the trip last week?"
        val words = timed("Hello there Dana.") + timed("How was the trip last week?", startMs = 20_000L)
        val segments = listOf(seg("speaker_1", 0, 3_000), seg("speaker_2", 19_500, 26_000))

        val spans = SpeakerText.spans(text, segments, durationMs = 26_000, timedWords = words)

        assertEquals(listOf("speaker_1: Hello there Dana.", "speaker_2: How was the trip last week?"), texts(text, spans))
        assertEquals(20_000L, spans[1].startMs)
    }

    @Test
    fun `a transcript worded a little differently still lines up`() {
        // The transcript was tidied: "um" dropped and "gonna" written out.
        val text = "We are going to ship Friday. Sounds good to me."
        val words = timed("We are um gonna ship Friday.") + timed("Sounds good to me.", startMs = 10_000L)
        val segments = listOf(seg("speaker_1", 0, 6_000), seg("speaker_2", 9_000, 14_000))

        val spans = SpeakerText.spans(text, segments, durationMs = 14_000, timedWords = words)

        assertEquals(listOf("speaker_1: We are going to ship Friday.", "speaker_2: Sounds good to me."), texts(text, spans))
    }

    @Test
    fun `one stray word inside a turn stays with that turn`() {
        val text = "one two three four five"
        val words = timed(text)
        // A blip of speaker 2 right on "three".
        val segments = listOf(seg("speaker_1", 0, 2_000), seg("speaker_2", 2_000, 2_900), seg("speaker_1", 2_900, 6_000))

        val spans = SpeakerText.spans(text, segments, durationMs = 6_000, timedWords = words)

        assertEquals(listOf("speaker_1: one two three four five"), texts(text, spans))
    }

    @Test
    fun `without word times the text splits by position as before`() {
        val text = "aaaa bbbb cccc dddd"
        val segments = listOf(seg("speaker_1", 0, 5_000), seg("speaker_2", 5_000, 10_000))

        val spans = SpeakerText.spans(text, segments, durationMs = 10_000)

        assertEquals(listOf("speaker_1: aaaa bbbb", "speaker_2: cccc dddd"), texts(text, spans))
    }

    @Test
    fun `word times that don't match the transcript aren't used`() {
        assertNull(SpeakerText.wordTimes(listOf("alpha", "beta", "gamma", "delta"), timed("one two three four")))
    }

    @Test
    fun `words between matches get times in between`() {
        val times = SpeakerText.wordTimes(listOf("start", "x", "y", "middle", "end"), timed("start a b middle end"))

        assertEquals(listOf(0L, 1_000L, 2_000L, 3_000L, 4_000L), times)
    }

    @Test
    fun `alignment picks up again after a stretch the transcript left out`() {
        // Thirteen timed words the transcript doesn't have, then the transcript goes on (Codex on #275).
        val extra = (1..13).joinToString(" ") { "filler$it" }
        val times = SpeakerText.wordTimes(listOf("alpha", "bravo", "charlie", "delta", "echo", "foxtrot"), timed("alpha bravo charlie $extra delta echo foxtrot"))

        assertEquals(listOf(0L, 1_000L, 2_000L, 16_000L, 17_000L, 18_000L), times)
    }

    @Test
    fun `a long tail with nothing lined up isn't trusted`() {
        assertNull(SpeakerText.wordTimes(listOf("alpha", "bravo", "charlie", "x1", "x2", "x3"), timed("alpha bravo charlie")))
    }
}
