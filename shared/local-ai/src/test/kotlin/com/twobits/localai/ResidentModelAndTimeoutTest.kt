package com.twobits.localai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pure pieces of the kept-model and generation-deadline logic; no LiteRT-LM class is loaded. */
class ResidentModelAndTimeoutTest {
    private val text = ResidentModelKey("/m/qwen.litertlm", 3_000, 1, null, 4096)

    @Test
    fun `the same text model serves the next text job`() {
        assertTrue(text.canServe(text.copy()))
        assertTrue("a smaller window fits", text.canServe(text.copy(maxNumTokens = 1024)))
    }

    @Test
    fun `a different file, a changed file or a bigger window needs a fresh load`() {
        assertFalse(text.canServe(text.copy(path = "/m/gemma.litertlm")))
        assertFalse(text.canServe(text.copy(fileLength = 3_001)))
        assertFalse(text.canServe(text.copy(lastModified = 2)))
        assertFalse(text.canServe(text.copy(maxNumTokens = 8192)))
    }

    @Test
    fun `an image job needs the image encoder, a text job does not mind it`() {
        val vision = text.copy(visionBackend = LiteRtBackend.GPU)
        assertFalse(text.canServe(vision))
        assertTrue(vision.canServe(text))
        assertTrue(vision.canServe(vision.copy()))
        assertFalse(vision.canServe(vision.copy(visionBackend = LiteRtBackend.CPU)))
    }

    @Test
    fun `a deadline hit while the app was paused says so`() {
        val message = describeGenerationTimeout(90_000, 2, wallElapsedMs = 400_000, silentMs = 392_000)
        assertTrue(message, message.contains("2 chunks received, the last 392s before it was stopped"))
        assertTrue(message, message.contains("paused for about 310s"))
    }

    @Test
    fun `an ordinary deadline has no pause note`() {
        val message = describeGenerationTimeout(90_000, 0, wallElapsedMs = 90_500, silentMs = null)
        assertEquals("Local generation timed out after 90s with no output at all, and was cancelled", message)
    }
}
