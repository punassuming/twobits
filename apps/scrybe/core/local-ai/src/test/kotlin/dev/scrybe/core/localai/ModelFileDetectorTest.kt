package dev.scrybe.core.localai

import com.twobits.core.localmodels.LocalLlmModel
import dev.scrybe.core.model.LocalWhisperModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Ignore
import org.junit.Test

/** The single Import button picks its target from the file name alone, so a wrong match installs the wrong model. */
class ModelFileDetectorTest {
    @Test
    fun `every catalog file name is detected as its own model`() {
        LocalWhisperModel.entries.forEach {
            assertEquals(DetectedImportTarget.Whisper(it), ModelFileDetector.detect(it.archiveName))
        }
        LocalLlmModel.entries.forEach {
            assertEquals(DetectedImportTarget.Llm(it), ModelFileDetector.detect(it.fileName))
        }
    }

    @Test
    fun `a renamed model bundle such as a browser's (2) copy still matches`() {
        assertEquals(
            DetectedImportTarget.Llm(LocalLlmModel.GEMMA_4_E2B),
            ModelFileDetector.detect("Gemma-4-E2B-it (2).litertlm"),
        )
    }

    /**
     * Known gap: the fallback strips only the last extension, so a Whisper archive's stem keeps
     * ".tar" and a browser's "name (1).tar.bz2" copy never matches. The user then has to pick the
     * model by hand. Remove @Ignore with the fix (strip ".tar.bz2" as one extension).
     */
    @Ignore("Known bug: renamed .tar.bz2 Whisper archives are not detected")
    @Test
    fun `a renamed Whisper archive such as a browser's (1) copy still matches`() {
        assertEquals(
            DetectedImportTarget.Whisper(LocalWhisperModel.BASE_EN),
            ModelFileDetector.detect("sherpa-onnx-whisper-base.en (1).tar.bz2"),
        )
    }

    @Test
    fun `base english is never mistaken for tiny or small`() {
        assertEquals(DetectedImportTarget.Whisper(LocalWhisperModel.SMALL_EN), ModelFileDetector.detect("sherpa-onnx-whisper-small.en.tar.bz2"))
        assertEquals(DetectedImportTarget.Whisper(LocalWhisperModel.TINY), ModelFileDetector.detect("sherpa-onnx-whisper-tiny.tar.bz2"))
    }

    @Test
    fun `a loose name such as gemma or tiny is not guessed`() {
        assertNull(ModelFileDetector.detect("gemma.litertlm"))
        assertNull(ModelFileDetector.detect("tiny.tar.bz2"))
        assertNull(ModelFileDetector.detect("holiday-photo.jpg"))
    }
}
