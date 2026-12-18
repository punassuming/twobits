package com.twobits.localai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class GpuBackendMemoryTest {
    private class MapStore : GpuBackendMemory.Store {
        val values = mutableMapOf<String, String>()

        override fun get(key: String): String? = values[key]

        override fun putNow(
            key: String,
            value: String?,
        ) {
            if (value == null) values.remove(key) else values[key] = value
        }
    }

    private val store = MapStore()
    private var now = 1_000L
    private val memory = GpuBackendMemory(store) { now }

    @Test
    fun `a model never tried goes to the GPU`() {
        assertTrue(memory.shouldTryGpu("gemma.litertlm:10"))
        assertEquals(GpuBackendState.NotTried, memory.state("gemma.litertlm:10"))
    }

    @Test
    fun `a model whose GPU load worked keeps using the GPU`() {
        memory.recordAttempt("m:1")
        memory.recordSuccess("m:1", loadMs = 2_100)
        assertTrue(memory.shouldTryGpu("m:1"))
        assertEquals(GpuBackendState.OnGpu(loadMs = 2_100, atMs = 1_000), memory.state("m:1"))
        // A later attempt on a model that already worked must not demote it if the app dies
        // mid-load for an unrelated reason.
        memory.recordAttempt("m:1")
        assertTrue(memory.shouldTryGpu("m:1"))
    }

    @Test
    fun `a GPU load that threw sends the model to the CPU and keeps why`() {
        memory.recordAttempt("m:1")
        memory.recordFailure("m:1", "IllegalStateException: OpenCL not found")
        memory.recordCpuLoad("m:1", 6_000)
        assertFalse(memory.shouldTryGpu("m:1"))
        val state = memory.state("m:1") as GpuBackendState.OnCpu
        assertEquals("IllegalStateException: OpenCL not found", state.reason)
        assertFalse(state.crashed)
        assertEquals(6_000L, state.loadMs)
    }

    @Test
    fun `an attempt that never came back counts as a crash`() {
        memory.recordAttempt("m:1")
        assertEquals(GpuBackendState.Loading, memory.state("m:1"))
        // Process dies here; the next launch reads the same store with nothing in flight.
        GpuBackendMemory.forgetInFlightForTest()
        val next = GpuBackendMemory(store)
        assertFalse(next.shouldTryGpu("m:1"))
        assertTrue((next.state("m:1") as GpuBackendState.OnCpu).crashed)
        next.settleAbandonedAttempt("m:1")
        assertTrue((next.state("m:1") as GpuBackendState.OnCpu).crashed)
        assertFalse(next.shouldTryGpu("m:1"))
    }

    @Test
    fun `reset forgets a failure so the GPU is tried again`() {
        memory.recordAttempt("m:1")
        memory.recordFailure("m:1", "boom")
        memory.reset("m:1")
        assertTrue(memory.shouldTryGpu("m:1"))
        assertEquals(GpuBackendState.NotTried, memory.state("m:1"))
    }

    @Test
    fun `values from the older format still read`() {
        store.values["a:1"] = "worked"
        store.values["b:1"] = "failed"
        assertEquals(GpuBackendState.OnGpu(null, null), memory.state("a:1"))
        assertFalse(memory.shouldTryGpu("b:1"))
        assertFalse((memory.state("b:1") as GpuBackendState.OnCpu).crashed)
    }

    @Test
    fun `a reason with separators and newlines stays one readable line`() {
        memory.recordAttempt("m:1")
        memory.recordFailure("m:1", "first | second\n  third")
        assertEquals("first / second third", (memory.state("m:1") as GpuBackendState.OnCpu).reason)
    }

    @Test
    fun `each change ticks the counter`() {
        val before = GpuBackendMemory.changes.value
        memory.recordAttempt("m:1")
        memory.recordSuccess("m:1")
        assertTrue(GpuBackendMemory.changes.value >= before + 2)
    }

    @Test
    fun `each model is remembered on its own`() {
        memory.recordAttempt("a:1")
        memory.recordFailure("a:1")
        assertTrue(memory.shouldTryGpu("b:1"))
    }

    @Test
    fun `a replaced file of the same name gets a fresh key`() {
        val dir = Files.createTempDirectory("gpu-key").toFile()
        val file = File(dir, "model.litertlm").apply { writeBytes(ByteArray(3)) }
        val first = GpuBackendMemory.keyFor(file)
        file.writeBytes(ByteArray(5))
        assertEquals("model.litertlm:3", first)
        assertEquals("model.litertlm:5", GpuBackendMemory.keyFor(file))
        dir.deleteRecursively()
    }
}
