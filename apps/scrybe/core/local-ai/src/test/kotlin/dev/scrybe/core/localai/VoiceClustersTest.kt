package dev.scrybe.core.localai

import org.junit.Assert.assertEquals
import org.junit.Test

class VoiceClustersTest {
    private fun v(vararg x: Float) = VoiceClusters.normalize(x)

    @Test
    fun `alike voices merge and stray small ones fold into the closest`() {
        val turns =
            listOf(
                VoiceTurn(0, 60_000, 0),
                VoiceTurn(60_000, 90_000, 1),
                VoiceTurn(90_000, 150_000, 2),
                VoiceTurn(150_000, 153_000, 3),
            )
        // 0 and 2 are the same voice heard twice; 3 is a few seconds of someone close to 1.
        val prints = mapOf(0 to v(1f, 0f, 0f), 1 to v(0f, 1f, 0f), 2 to v(0.95f, 0.1f, 0f), 3 to v(0.2f, 0.9f, 0.3f))

        val (tidied, voiceprints) = VoiceClusters.tidy(turns, prints)

        assertEquals(2, voiceprints.size)
        assertEquals(setOf(0, 1), tidied.map { it.speaker }.toSet())
        // The voice that spoke most is voice 0, and its two stretches stay apart in time.
        assertEquals(120_000L, VoiceClusters.speechMs(tidied)[0])
        assertEquals(33_000L, VoiceClusters.speechMs(tidied)[1])
    }

    @Test
    fun `turns of one voice close together join`() {
        val joined = VoiceClusters.join(listOf(VoiceTurn(0, 1_000, 0), VoiceTurn(1_500, 3_000, 0), VoiceTurn(3_100, 4_000, 1)))

        assertEquals(listOf(VoiceTurn(0, 3_000, 0), VoiceTurn(3_100, 4_000, 1)), joined)
    }

    @Test
    fun `one voice stays one voice`() {
        val (tidied, prints) = VoiceClusters.tidy(listOf(VoiceTurn(0, 2_000, 7)), mapOf(7 to v(1f, 0f)))

        assertEquals(listOf(VoiceTurn(0, 2_000, 0)), tidied)
        assertEquals(setOf(0), prints.keys)
    }
}
