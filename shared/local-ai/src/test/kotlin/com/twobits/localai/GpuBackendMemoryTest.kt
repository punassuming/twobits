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
            value: String,
        ) {
            values[key] = value
        }
    }

    private val store = MapStore()
    private val memory = GpuBackendMemory(store)

    @Test
    fun `a model never tried goes to the GPU`() {
        assertTrue(memory.shouldTryGpu("gemma.litertlm:10"))
    }

    @Test
    fun `a model whose GPU load worked keeps using the GPU`() {
        memory.recordAttempt("m:1")
        memory.recordSuccess("m:1")
        assertTrue(memory.shouldTryGpu("m:1"))
        // A later attempt on a model that already worked must not demote it if the app dies
        // mid-load for an unrelated reason.
        memory.recordAttempt("m:1")
        assertTrue(memory.shouldTryGpu("m:1"))
    }

    @Test
    fun `a GPU load that threw sends the model to the CPU`() {
        memory.recordAttempt("m:1")
        memory.recordFailure("m:1")
        assertFalse(memory.shouldTryGpu("m:1"))
    }

    @Test
    fun `an attempt that never came back counts as a crash`() {
        memory.recordAttempt("m:1")
        // Process dies here; the next launch reads the same store.
        assertFalse(GpuBackendMemory(store).shouldTryGpu("m:1"))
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
