package dev.scrybe.core.localai

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.twobits.core.localmodels.LocalModelState
import com.twobits.debuglog.BreadcrumbStore
import com.twobits.debuglog.DebugLogStore
import dev.scrybe.core.datastore.AppPreferencesDataStore
import dev.scrybe.core.model.LocalWhisperModel
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * Scrybe's Whisper install path (archive -> temp dir -> atomic rename), driven through the same
 * Import entry point the Settings screen uses. The archives are built here with the exact layout
 * the sherpa-onnx `asr-models` release uses (checked against the real Tiny/Base/Small/Medium
 * archives on 2026-12-14).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class WhisperArchiveImportTest {
    private lateinit var context: Context
    private lateinit var manager: LocalModelManager

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        manager =
            LocalModelManager(
                context,
                OkHttpClient(),
                AppPreferencesDataStore(context),
                DebugLogStore(context, BreadcrumbStore(context)),
            )
    }

    private fun modelsDir() = File(context.getExternalFilesDir(null), "models")

    @Test
    fun `a well-formed archive installs and reports Ready`() =
        runTest {
            val model = LocalWhisperModel.TINY
            manager.importWhisper(model, archiveOf(validEntries(model)))

            assertTrue(manager.whisperStates.value[model] is LocalModelState.Ready)
            val dir = manager.whisperModelDir(model)!!
            assertTrue(File(dir, "tiny-encoder.int8.onnx").exists())
            assertTrue(File(dir, "tiny-tokens.txt").exists())
            assertFalse("the archive is scratch and is removed", File(modelsDir(), model.archiveName).exists())
            assertFalse("no half-extracted temp dir is left", File(modelsDir(), ".tmp-${model.dirName}").exists())
        }

    @Test
    fun `an archive for a different model fails and installs nothing`() =
        runTest {
            manager.importWhisper(LocalWhisperModel.SMALL_EN, archiveOf(validEntries(LocalWhisperModel.TINY)))

            assertTrue(manager.whisperStates.value[LocalWhisperModel.SMALL_EN] is LocalModelState.Error)
            assertEquals(null, manager.whisperModelDir(LocalWhisperModel.SMALL_EN))
        }

    @Test
    fun `the active model falls back to any installed one when the selected one is missing`() =
        runTest {
            manager.importWhisper(LocalWhisperModel.BASE_EN, archiveOf(validEntries(LocalWhisperModel.BASE_EN)))

            assertEquals(LocalWhisperModel.BASE_EN, manager.activeWhisperDir()?.second)
        }

    @Test
    fun `an archive entry cannot write outside the models folder`() =
        runTest {
            val model = LocalWhisperModel.TINY
            val escaped = File(modelsDir().parentFile, "escaped.txt")
            escaped.delete()

            manager.importWhisper(model, archiveOf(validEntries(model) + ("../../escaped.txt" to "x".toByteArray())))

            assertFalse("an entry escaped the models folder: $escaped", escaped.exists())
            assertTrue(manager.whisperStates.value[model] is LocalModelState.Error)
            assertEquals("a rejected archive installs nothing", null, manager.whisperModelDir(model))
            assertFalse("no half-extracted temp dir is left", File(modelsDir(), ".tmp-${model.dirName}").exists())
        }

    @Test
    fun `an archive with a link entry is refused`() =
        runTest {
            val model = LocalWhisperModel.TINY
            val link =
                TarArchiveEntry("${model.dirName}/escape", TarArchiveEntry.LF_SYMLINK).apply {
                    linkName = "../../.."
                }

            manager.importWhisper(model, archiveOf(validEntries(model), extra = listOf(link)))

            assertTrue(manager.whisperStates.value[model] is LocalModelState.Error)
            assertEquals(null, manager.whisperModelDir(model))
        }

    private fun validEntries(model: LocalWhisperModel): List<Pair<String, ByteArray>> {
        val p = model.filePrefix
        val d = model.dirName
        return listOf(
            "$d/$p-encoder.int8.onnx" to ByteArray(16),
            "$d/$p-decoder.int8.onnx" to ByteArray(16),
            "$d/$p-tokens.txt" to "a 0\n".toByteArray(),
        )
    }

    private fun archiveOf(
        entries: List<Pair<String, ByteArray>>,
        extra: List<TarArchiveEntry> = emptyList(),
    ): ByteArrayInputStream {
        val bytes = ByteArrayOutputStream()
        BZip2CompressorOutputStream(bytes).use { bz ->
            TarArchiveOutputStream(bz).use { tar ->
                entries.forEach { (name, data) ->
                    tar.putArchiveEntry(TarArchiveEntry(name).apply { size = data.size.toLong() })
                    tar.write(data)
                    tar.closeArchiveEntry()
                }
                extra.forEach {
                    tar.putArchiveEntry(it)
                    tar.closeArchiveEntry()
                }
            }
        }
        return ByteArrayInputStream(bytes.toByteArray())
    }
}
