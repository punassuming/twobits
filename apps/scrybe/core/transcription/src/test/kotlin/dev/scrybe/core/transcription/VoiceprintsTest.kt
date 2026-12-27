package dev.scrybe.core.transcription

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceprintsTest {
    private fun v(vararg x: Float) = Voiceprints.normalize(x)

    @Test
    fun `a close voice matches its person`() {
        val people = mapOf("dana" to v(1f, 0f, 0f), "rich" to v(0f, 1f, 0f))

        assertEquals("dana", Voiceprints.matchPerson(v(0.9f, 0.2f, 0.1f), people))
    }

    @Test
    fun `no match when nobody is close or two people are about as close`() {
        val people = mapOf("dana" to v(1f, 0f, 0f), "rich" to v(0f, 1f, 0f))

        assertNull(Voiceprints.matchPerson(v(0f, 0f, 1f), people))
        assertNull(Voiceprints.matchPerson(v(1f, 1f, 0f), people))
    }

    @Test
    fun `voiceprints keep through their text form and learn new voices`() {
        val first = Voiceprints.addVoice(null, v(1f, 0f))
        val second = Voiceprints.addVoice(first, v(0f, 1f))

        val back = Voiceprints.decode(Voiceprints.encode(second))!!
        assertEquals(2, back.count)
        assertTrue(Voiceprints.similarity(back.vector, v(1f, 1f)) > 0.99f)
        assertNull(Voiceprints.decode("nonsense"))
    }
}
