package com.twobits.localai

import com.twobits.core.localmodels.LocalLlmModel
import com.twobits.core.localmodels.LocalModelState
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Install-state tracking shared by all three apps' local model screens. Network downloads are
 * covered by [ModelDownloaderTest]; this covers what the screens read: the state map, import with
 * checksum, delete, and the orphan/installed listings behind the storage viewer.
 */
class LlmModelDownloadCoordinatorTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private fun coordinator(recorded: MutableList<String> = mutableListOf()) =
        LlmModelDownloadCoordinator(
            tmp.root,
            OkHttpClient(),
            diagnostics = ModelDownloadDiagnostics { model, op, success, _, _, _ -> recorded += "${model.name}:$op:$success" },
        )

    @Test
    fun `a model already on disk starts Ready and the others start Absent`() {
        File(tmp.root, LocalLlmModel.QWEN_3_0_6B.fileName).writeBytes(ByteArray(3))

        val states = coordinator().states.value

        assertTrue(states[LocalLlmModel.QWEN_3_0_6B] is LocalModelState.Ready)
        assertEquals(LocalModelState.Absent, states[LocalLlmModel.GEMMA_4_E2B])
        assertEquals(LocalLlmModel.entries.size, states.size)
    }

    @Test
    fun `an empty file left on disk does not count as installed`() {
        File(tmp.root, LocalLlmModel.QWEN_3_0_6B.fileName).createNewFile()
        assertNull(coordinator().file(LocalLlmModel.QWEN_3_0_6B))
    }

    /** Every catalog entry now carries a checksum, so no model takes an unchecked import. */
    @Test
    fun `importing the wrong file is refused for every model`() =
        runTest {
            val recorded = mutableListOf<String>()
            val c = coordinator(recorded)

            LocalLlmModel.entries.forEach { model ->
                val result = c.importFrom(model, "weights".byteInputStream())
                assertTrue("${model.name} accepted a wrong file", result.isFailure)
                assertNull(c.file(model))
            }
            assertEquals(LocalLlmModel.entries.map { "${it.name}:model-import:false" }, recorded)
        }

    @Test
    fun `importing the wrong file for a model with a checksum is refused and leaves nothing behind`() =
        runTest {
            val c = coordinator()

            val result = c.importFrom(LocalLlmModel.GEMMA_4_E2B, "not gemma".byteInputStream())

            assertTrue(result.isFailure)
            assertTrue(c.states.value[LocalLlmModel.GEMMA_4_E2B] is LocalModelState.Error)
            assertNull(c.file(LocalLlmModel.GEMMA_4_E2B))
            assertFalse(File(tmp.root, "${LocalLlmModel.GEMMA_4_E2B.fileName}.importing").exists())
        }

    @Test
    fun `delete removes the file and its partial download and reports Absent`() {
        val model = LocalLlmModel.QWEN_3_1_7B
        File(tmp.root, model.fileName).writeBytes(ByteArray(3))
        File(tmp.root, "${model.fileName}.part").writeBytes(ByteArray(2))
        val c = coordinator()

        c.delete(model)

        assertEquals(LocalModelState.Absent, c.states.value[model])
        assertFalse(File(tmp.root, model.fileName).exists())
        assertFalse(File(tmp.root, "${model.fileName}.part").exists())
    }

    @Test
    fun `anyReady finds an installed model that matches the filter`() {
        File(tmp.root, LocalLlmModel.QWEN_3_0_6B.fileName).writeBytes(ByteArray(3))
        val c = coordinator()

        assertEquals(LocalLlmModel.QWEN_3_0_6B, c.anyReady())
        assertNull("only vision-capable models count for Shelf Snap's vision picker", c.anyReady { it.visionCapable })
    }

    @Test
    fun `files from a retired model show up as orphans and current ones do not`() {
        File(tmp.root, LocalLlmModel.QWEN_3_0_6B.fileName).writeBytes(ByteArray(3))
        File(tmp.root, "gemma-3n-E2B-it-int4.litertlm").writeBytes(ByteArray(9))
        val c = coordinator()

        assertEquals(listOf("gemma-3n-E2B-it-int4.litertlm" to 9L), c.orphanedFileDetails())
    }
}
