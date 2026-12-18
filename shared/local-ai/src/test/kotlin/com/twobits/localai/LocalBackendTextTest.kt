package com.twobits.localai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalBackendTextTest {
    @Test
    fun `a model on the GPU says so with its load time`() {
        val ui = LocalBackendText.uiState(GpuBackendState.OnGpu(loadMs = 2_140, atMs = null))
        assertEquals("Runs on the GPU", ui.headline)
        assertEquals("Last load took 2.1 s", ui.detail)
        assertEquals(true, ui.onGpu)
        assertFalse(ui.canRetryGpu)
    }

    @Test
    fun `a model on the CPU gives the GPU error and offers another try`() {
        val ui =
            LocalBackendText.uiState(
                GpuBackendState.OnCpu("RuntimeException: no OpenCL", crashed = false, loadMs = 6_000, atMs = null),
            )
        assertEquals("Runs on the CPU", ui.headline)
        assertEquals("GPU failed: RuntimeException: no OpenCL · last load took 6.0 s", ui.detail)
        assertEquals(false, ui.onGpu)
        assertTrue(ui.canRetryGpu)
    }

    @Test
    fun `a crash during a GPU load reads as that`() {
        val ui =
            LocalBackendText.uiState(
                GpuBackendState.OnCpu(GpuBackendMemory.CRASH_REASON, crashed = true, loadMs = null, atMs = null),
            )
        assertEquals("The app closed while this model was loading on the GPU, so it stays on the CPU", ui.detail)
        assertTrue(ui.canRetryGpu)
    }

    @Test
    fun `an untried model has no known backend`() {
        val ui = LocalBackendText.uiState(GpuBackendState.NotTried, checking = true)
        assertNull(ui.onGpu)
        assertTrue(ui.checking)
    }

    @Test
    fun `load summary names the backend and the fallback reason`() {
        assertEquals("GPU, loaded in 2.0 s", LocalBackendText.loadSummary(true, 2_000, null))
        assertEquals("CPU (GPU failed: boom), loaded in 5.5 s", LocalBackendText.loadSummary(false, 5_500, "boom"))
    }

    @Test
    fun `check summary gives a words-a-second rate`() {
        val summary =
            LocalBackendText.checkSummary(
                LocalBackendCheckResult(onGpu = true, loadMs = 1_500, replyMs = 2_000, replyWords = 40, gpuFallbackReason = null),
            )
        assertEquals("GPU: loaded in 1.5 s, wrote 40 words in 2.0 s (20 words a second)", summary)
    }

    @Test
    fun `ago rounds to minutes, hours and days`() {
        assertEquals("just now", LocalBackendText.ago(0, nowMs = 30_000))
        assertEquals("5 min ago", LocalBackendText.ago(0, nowMs = 300_000))
        assertEquals("2 h ago", LocalBackendText.ago(0, nowMs = 7_200_000))
        assertEquals("3 d ago", LocalBackendText.ago(0, nowMs = 3 * 86_400_000L))
    }
}
