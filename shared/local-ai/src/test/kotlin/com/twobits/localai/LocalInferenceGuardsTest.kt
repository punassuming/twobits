package com.twobits.localai

import com.twobits.core.localmodels.DEFAULT_MAX_CONTEXT_TOKENS
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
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

    private val realClock = LocalInferenceGate.clock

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
    fun `a gate held idle past the wait limit turns into LocalEngineBusyException instead of a hang`() =
        runTest {
            LocalInferenceGate.clock = { testScheduler.currentTime }
            LocalInferenceGate.acquire()
            try {
                val waiter = async { runCatching { LocalInferenceGate.acquire() } }
                advanceTimeBy(LocalInferenceGate.WAIT_TIMEOUT_MS + LocalInferenceGate.CHECK_INTERVAL_MS + 1)
                val outcome = waiter.await()
                assertTrue(outcome.exceptionOrNull() is LocalEngineBusyException)
            } finally {
                LocalInferenceGate.release()
                LocalInferenceGate.clock = realClock
            }
        }

    @Test
    fun `a waiter keeps waiting while the holder is still loading or generating`() =
        runTest {
            LocalInferenceGate.clock = { testScheduler.currentTime }
            try {
                val loadMs = LocalInferenceGate.WAIT_TIMEOUT_MS * 2
                val first =
                    launch {
                        LocalInferenceGate.withGate { delay(loadMs) }
                    }
                runCurrent()
                val second = async { runCatching { LocalInferenceGate.withGate { "second ran" } } }
                advanceTimeBy(loadMs + 1)
                first.join()
                assertEquals("second ran", second.await().getOrThrow())
            } finally {
                LocalInferenceGate.clock = realClock
            }
        }

    @Test
    fun `a holder that reports progress is not treated as stuck`() =
        runTest {
            LocalInferenceGate.clock = { testScheduler.currentTime }
            LocalInferenceGate.acquire()
            try {
                val waiter = async { runCatching { LocalInferenceGate.acquire() } }
                repeat(10) {
                    advanceTimeBy(LocalInferenceGate.WAIT_TIMEOUT_MS / 2)
                    LocalInferenceGate.touch()
                }
                assertFalse("still waiting, not failed", waiter.isCompleted)
                LocalInferenceGate.release()
                assertTrue(waiter.await().isSuccess)
            } finally {
                LocalInferenceGate.release()
                LocalInferenceGate.clock = realClock
            }
        }

    @Test
    fun `no wait lasts past the overall cap, however busy the holder looks`() =
        runTest {
            LocalInferenceGate.clock = { testScheduler.currentTime }
            try {
                val stuck = launch { LocalInferenceGate.withGate { delay(Long.MAX_VALUE / 4) } }
                runCurrent()
                val waiter = async { runCatching { LocalInferenceGate.acquire() } }
                advanceTimeBy(LocalInferenceGate.MAX_WAIT_MS + LocalInferenceGate.CHECK_INTERVAL_MS + 1)
                assertTrue(waiter.await().exceptionOrNull() is LocalEngineBusyException)
                stuck.cancel()
                stuck.join()
            } finally {
                LocalInferenceGate.clock = realClock
            }
        }

    @Test
    fun `another model's load closes the model kept from the last job, a text job's does not`() =
        runTest {
            var closed = 0
            LocalInferenceGate.acquire(keepResident = true)
            LocalInferenceGate.setResident { closed++ }
            LocalInferenceGate.release()

            LocalInferenceGate.acquire(keepResident = true)
            assertEquals("kept for a text job that may reuse it", 0, closed)
            LocalInferenceGate.release()

            LocalInferenceGate.withGate { }
            assertEquals("closed before a Whisper or embedding load", 1, closed)
            assertFalse(LocalInferenceGate.hasResident())
        }

    @Test
    fun `the refusal quotes the memory the decision used`() {
        val mb = MemorySnapshot.BYTES_PER_MB
        val message =
            LocalInferenceMemoryGuard.refusalMessage(
                "gemma-4-E2B-it",
                2_715 * mb,
                MemorySnapshot(availBytes = 2_834 * mb, totalBytes = 15_655 * mb, thresholdBytes = 300 * mb, lowMemory = false),
            )
        assertTrue(message, message.contains("needs about 2715 MB"))
        assertTrue(message, message.contains("only 2534 MB can be used"))
        assertTrue(message, message.contains("2834 MB free, of 15655 MB"))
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
