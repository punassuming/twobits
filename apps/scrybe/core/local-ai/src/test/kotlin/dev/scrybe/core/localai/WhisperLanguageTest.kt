package dev.scrybe.core.localai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WhisperLanguageTest {
    @Test
    fun `english-only models always get english`() {
        assertEquals("en", WhisperLanguage.forModel("base.en", "Korean"))
    }

    @Test
    fun `a blank setting keeps english`() {
        assertEquals("en", WhisperLanguage.forModel("tiny", "  "))
    }

    @Test
    fun `one named language is passed by its code`() {
        assertEquals("ko", WhisperLanguage.forModel("medium", "Korean"))
        assertEquals("de", WhisperLanguage.forModel("tiny", "de"))
    }

    @Test
    fun `several languages or an unknown name let whisper detect`() {
        assertEquals("", WhisperLanguage.forModel("medium", "English, Korean"))
        assertEquals("", WhisperLanguage.forModel("medium", "Klingonese"))
    }

    @Test
    fun `unknown names have no code`() {
        assertNull(WhisperLanguage.codeFor("Klingonese"))
        assertEquals("es", WhisperLanguage.codeFor("spanish"))
    }
}
