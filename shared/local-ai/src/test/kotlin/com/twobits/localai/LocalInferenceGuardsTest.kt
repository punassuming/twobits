package com.twobits.localai

import com.twobits.core.localmodels.DEFAULT_MAX_CONTEXT_TOKENS
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * The two process-wide protections every on-device model load goes through: one native model
 * resident at a time ([LocalInferenceGate]) and a free-memory estimate before loading
 * ([LocalInferenceMemoryGuard]). Both exist because their failure mode is a silent process kill,
 * so a regression here would only show up as a dead app on a phone.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class LocalInferenceGuardsTest {
    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun `a second caller waits for the first to release the gate`() =
        runTest {
            val order = mutableListOf<String>()
            LocalInferenceGate.acquire()
            val second =
                launch {
                    LocalInferenceGate.withGate { order += "second" }
                }
            runCurrent()
            assertTrue("second caller must still be waiting", order.isEmpty())
            order += "first-done"
            LocalInferenceGate.release()
            second.join()
            assertEquals(listOf("first-done", "second"), order)
        }

    @Test
    fun `withGate releases the gate when its block throws`() =
        runTest {
            try {
                LocalInferenceGate.withGate { error("model load failed") }
                fail("expected the block's exception")
            } catch (expected: IllegalStateException) {
                // expected
            }
            // Would hang (and then time out) if the gate leaked.
            LocalInferenceGate.withGate { }
        }

    @Test
    fun `a gate held past the wait limit turns into LocalEngineBusyException instead of a hang`() =
        runTest {
            LocalInferenceGate.acquire()
            try {
                val waiter = async { runCatching { LocalInferenceGate.acquire() } }
                advanceTimeBy(LocalInferenceGate.WAIT_TIMEOUT_MS + 1)
                val outcome = waiter.await()
                assertTrue(outcome.exceptionOrNull() is LocalEngineBusyException)
            } finally {
                LocalInferenceGate.release()
            }
        }

    @Test
    fun `text needs the file size plus a tenth at the default window`() {
        val model = sizedFile(1_000_000)
        assertEquals(1_100_000L, LocalInferenceMemoryGuard.requiredBytes(model, vision = false))
    }

    @Test
    fun `vision needs the file size plus thirty percent at the default window`() {
        val model = sizedFile(1_000_000)
        assertEquals(1_300_000L, LocalInferenceMemoryGuard.requiredBytes(model, vision = true))
    }

    @Test
    fun `the KV allowance scales with the requested window and the weights do not`() {
        val model = sizedFile(1_000_000)
        val small = LocalInferenceMemoryGuard.requiredBytes(model, vision = false, contextTokens = 1280)
        val big = LocalInferenceMemoryGuard.requiredBytes(model, vision = false, contextTokens = DEFAULT_MAX_CONTEXT_TOKENS * 2)
        assertEquals(1_031_250L, small)
        assertEquals(1_200_000L, big)
        assertFalse("never less than the weights themselves", small < model.length())
    }

    private fun sizedFile(bytes: Int) = tmp.newFile().apply { writeBytes(ByteArray(bytes)) }
}
