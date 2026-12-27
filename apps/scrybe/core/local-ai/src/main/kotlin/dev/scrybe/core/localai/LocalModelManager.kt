package dev.scrybe.core.localai

import android.content.Context
import com.twobits.core.localmodels.LocalLlmModel
import com.twobits.core.localmodels.LocalModelState
import com.twobits.debuglog.DebugLogEntry
import com.twobits.debuglog.DebugLogEntryType
import com.twobits.debuglog.DebugLogStore
import com.twobits.localai.LlmDownloadSource
import com.twobits.localai.LlmModelDownloadCoordinator
import com.twobits.localai.ModelDownloadDiagnostics
import com.twobits.localai.ModelDownloader
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.scrybe.core.datastore.AppPreferencesDataStore
import dev.scrybe.core.model.LocalEmbeddingModel
import dev.scrybe.core.model.LocalWhisperModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Tracks Scrybe's on-device models: Gemma (text) and Whisper (transcription). Gemma's
 * download/state-tracking logic lives in [LlmModelDownloadCoordinator], shared with Shelf Snap
 * and PriceDrop's equivalents; Whisper (archive download + extract) stays here since it's
 * Scrybe-only and a different acquisition shape entirely.
 */
@Singleton
class LocalModelManager
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val okHttpClient: OkHttpClient,
        private val preferencesDataStore: AppPreferencesDataStore,
        private val debugLogStore: DebugLogStore,
    ) : LlmDownloadSource {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private val modelsDir: File = File(context.getExternalFilesDir(null), "models").also { it.mkdirs() }
        private val llmCoordinator =
            LlmModelDownloadCoordinator(
                modelsDir,
                okHttpClient,
                diagnostics =
                    ModelDownloadDiagnostics { model, op, success, message, stackTraceText, durationMs ->
                        debugLogStore.record(
                            DebugLogEntry(
                                timestampMs = System.currentTimeMillis(),
                                type = DebugLogEntryType.SERVICE_CALL,
                                op = op,
                                endpoint = model.downloadUrl,
                                model = model.fileName,
                                success = success,
                                responseSnippet = message,
                                durationMs = durationMs,
                                stackTrace = stackTraceText,
                            ),
                        )
                    },
            )

        private val _whisperStates =
            MutableStateFlow<Map<LocalWhisperModel, LocalModelState>>(
                LocalWhisperModel.entries.associateWith { LocalModelState.Absent },
            )
        val whisperStates: StateFlow<Map<LocalWhisperModel, LocalModelState>> = _whisperStates.asStateFlow()

        private val _selectedWhisperModel = MutableStateFlow(LocalWhisperModel.default)
        val selectedWhisperModel: StateFlow<LocalWhisperModel> = _selectedWhisperModel.asStateFlow()

        override val llmStates: StateFlow<Map<LocalLlmModel, LocalModelState>> = llmCoordinator.states

        private val _embeddingStates =
            MutableStateFlow<Map<LocalEmbeddingModel, LocalModelState>>(
                LocalEmbeddingModel.entries.associateWith { LocalModelState.Absent },
            )

        /** The "search by meaning" models; there is no choice to make, so no selection. */
        val embeddingStates: StateFlow<Map<LocalEmbeddingModel, LocalModelState>> = _embeddingStates.asStateFlow()

        init {
            refreshWhisperStates()
            scope.launch {
                preferencesDataStore.localWhisperModel.collect { model ->
                    _selectedWhisperModel.value = model
                }
            }
        }

        private fun refreshWhisperStates() {
            _whisperStates.value = LocalWhisperModel.entries.associateWith { resolveWhisperState(it) }
            _embeddingStates.value = LocalEmbeddingModel.entries.associateWith { resolveEmbeddingState(it) }
        }

        fun whisperModelDir(model: LocalWhisperModel): File? {
            val dir = File(modelsDir, model.dirName)
            return if (dir.exists() && dir.isDirectory) dir else null
        }

        fun activeWhisperDir(): Pair<File, LocalWhisperModel>? {
            val selected = _selectedWhisperModel.value
            whisperModelDir(selected)?.let { return it to selected }
            return LocalWhisperModel.entries.firstNotNullOfOrNull { m ->
                whisperModelDir(m)?.let { it to m }
            }
        }

        fun llmModelFile(model: LocalLlmModel): File? = llmCoordinator.file(model)

        fun anyLlmReady(): LocalLlmModel? = llmCoordinator.anyReady()

        private fun resolveWhisperState(model: LocalWhisperModel): LocalModelState =
            whisperModelDir(model)?.let { LocalModelState.Ready(it.absolutePath) }
                ?: LocalModelState.Absent

        suspend fun downloadWhisper(model: LocalWhisperModel) {
            if (_whisperStates.value[model] is LocalModelState.Acquiring) return
            withContext(Dispatchers.IO) {
                val startedAtMs = System.currentTimeMillis()
                try {
                    updateWhisperState(model, LocalModelState.Acquiring(0))
                    val archiveFile = File(modelsDir, model.archiveName)
                    ModelDownloader.downloadFile(okHttpClient, model.downloadUrl, archiveFile) { progress ->
                        updateWhisperState(model, LocalModelState.Acquiring(progress))
                    }
                    extractAndInstallWhisperArchive(model, archiveFile)
                    updateWhisperState(model, resolveWhisperState(model))
                    debugLogStore.record(
                        whisperLogEntry(model, op = "model-download", success = true, durationMs = System.currentTimeMillis() - startedAtMs),
                    )
                    ensureVadModel()
                } catch (e: Exception) {
                    updateWhisperState(model, LocalModelState.Error(e.message ?: "Download failed"))
                    debugLogStore.record(
                        whisperLogEntry(
                            model,
                            op = "model-download",
                            success = false,
                            message = e.message ?: "Download failed",
                            stackTrace = e.stackTraceToString(),
                            durationMs = System.currentTimeMillis() - startedAtMs,
                        ),
                    )
                }
            }
        }

        /** Same install path as [downloadWhisper], sourced from a SAF-picked file instead of a network download. */
        suspend fun importWhisper(
            model: LocalWhisperModel,
            source: InputStream,
        ) {
            if (_whisperStates.value[model] is LocalModelState.Acquiring) return
            withContext(Dispatchers.IO) {
                val startedAtMs = System.currentTimeMillis()
                try {
                    updateWhisperState(model, LocalModelState.Acquiring(0))
                    val archiveFile = File(modelsDir, model.archiveName)
                    val tempArchive = File(modelsDir, "${model.archiveName}.importing")
                    source.use { input -> tempArchive.outputStream().use { output -> input.copyTo(output) } }
                    if (!tempArchive.renameTo(archiveFile)) {
                        tempArchive.delete()
                        throw IOException("Couldn't finalize import (rename failed)")
                    }
                    extractAndInstallWhisperArchive(model, archiveFile)
                    updateWhisperState(model, resolveWhisperState(model))
                    debugLogStore.record(
                        whisperLogEntry(model, op = "model-import", success = true, durationMs = System.currentTimeMillis() - startedAtMs),
                    )
                    // An import may be offline on purpose; this only tries, and transcription
                    // works without it (fixed windows instead of speech-only ones).
                    ensureVadModel()
                } catch (e: Exception) {
                    updateWhisperState(model, LocalModelState.Error(e.message ?: "Import failed"))
                    debugLogStore.record(
                        whisperLogEntry(
                            model,
                            op = "model-import",
                            success = false,
                            message = e.message ?: "Import failed",
                            stackTrace = e.stackTraceToString(),
                            durationMs = System.currentTimeMillis() - startedAtMs,
                        ),
                    )
                }
            }
        }

        /**
         * Extracted to a temporary sibling directory and only moved into place with an atomic
         * rename on full success — model.dirName itself must never exist in a half-written
         * state, since resolveWhisperState() only checks dir.exists() and would otherwise report
         * an interrupted extraction as "Ready." A plain try/catch(Exception) around extraction
         * straight into dirName can't guarantee that: OutOfMemoryError (a real risk unpacking a
         * multi-GB Whisper Medium archive) is an Error, not an Exception, so it skips that catch
         * entirely, and a hard process kill runs neither catch nor finally block at all — only
         * "extraction never touches the real name until it's fully done" is safe against every
         * one of those. tempDir is cleaned up in the finally below regardless of how extraction
         * ends, including the now-empty husk left behind after a successful rename. Shared by
         * [downloadWhisper] and [importWhisper] — identical once the archive is on disk,
         * regardless of how it got there.
         */
        private fun extractAndInstallWhisperArchive(
            model: LocalWhisperModel,
            archiveFile: File,
        ) {
            val tempDir = File(modelsDir, ".tmp-${model.dirName}")
            try {
                tempDir.deleteRecursively()
                extractTarBz2(archiveFile, tempDir)
                val extractedDir = File(tempDir, model.dirName)
                if (!extractedDir.isDirectory) {
                    throw IOException("Archive ${model.archiveName} didn't produce the expected ${model.dirName} directory")
                }
                val finalDir = File(modelsDir, model.dirName)
                finalDir.deleteRecursively()
                if (!extractedDir.renameTo(finalDir)) {
                    throw IOException("Couldn't finalize Whisper model install (rename failed)")
                }
            } finally {
                tempDir.deleteRecursively()
                // The archive is scratch space either way once extraction has been attempted —
                // on success its contents are already on disk under dirName, and on failure
                // nothing downstream needs it either.
                archiveFile.delete()
            }
        }

        /** An installed embedding model's file, the default one first. */
        fun activeEmbeddingModel(): Pair<File, LocalEmbeddingModel>? =
            LocalEmbeddingModel.entries
                .sortedBy { if (it == LocalEmbeddingModel.default) 0 else 1 }
                .firstNotNullOfOrNull { model -> embeddingModelFile(model)?.let { it to model } }

        private fun embeddingModelFile(model: LocalEmbeddingModel): File? = File(modelsDir, model.fileName).takeIf { it.isFile && it.length() > 0 }

        private fun resolveEmbeddingState(model: LocalEmbeddingModel): LocalModelState = embeddingModelFile(model)?.let { LocalModelState.Ready(it.absolutePath) } ?: LocalModelState.Absent

        suspend fun downloadEmbedding(model: LocalEmbeddingModel) {
            if (_embeddingStates.value[model] is LocalModelState.Acquiring) return
            withContext(Dispatchers.IO) {
                val startedAtMs = System.currentTimeMillis()
                try {
                    updateEmbeddingState(model, LocalModelState.Acquiring(0))
                    ModelDownloader.downloadFile(okHttpClient, model.downloadUrl, File(modelsDir, model.fileName), model.sha256) { progress ->
                        updateEmbeddingState(model, LocalModelState.Acquiring(progress))
                    }
                    updateEmbeddingState(model, resolveEmbeddingState(model))
                    debugLogStore.record(
                        embeddingLogEntry(model, success = true, durationMs = System.currentTimeMillis() - startedAtMs),
                    )
                } catch (e: Exception) {
                    updateEmbeddingState(model, LocalModelState.Error(e.message ?: "Download failed"))
                    debugLogStore.record(
                        embeddingLogEntry(
                            model,
                            success = false,
                            message = e.message ?: "Download failed",
                            stackTrace = e.stackTraceToString(),
                            durationMs = System.currentTimeMillis() - startedAtMs,
                        ),
                    )
                }
            }
        }

        /** Removes the model and every recording vector made with it, so nothing derived from a recording is left behind. */
        fun deleteEmbedding(model: LocalEmbeddingModel) {
            File(modelsDir, model.fileName).delete()
            ModelDownloader.deletePartialFile(File(modelsDir, model.fileName))
            embeddingCacheDir(model).deleteRecursively()
            updateEmbeddingState(model, LocalModelState.Absent)
        }

        /** Where a model's per-recording vectors are cached: app-private storage, not the shared models folder. */
        fun embeddingCacheDir(model: LocalEmbeddingModel): File = File(context.filesDir, "embeddings/${model.name}")

        /**
         * Where vectors made by a cloud embedding model are cached on the phone, one folder per
         * model and vector size ([vectorId], e.g. "text-embedding-3-small-768").
         */
        fun cloudEmbeddingCacheDir(vectorId: String): File = File(cloudEmbeddingCacheRoot(), vectorId.replace(UNSAFE_FILE_CHARS, "_"))

        fun cloudEmbeddingCacheRoot(): File = File(context.filesDir, "embeddings/cloud")

        /** LiteRT-LM's own compiled-model cache for the embedding engine. */
        fun embeddingEngineCacheDir(): File = File(context.cacheDir, "litertlm-embedding")

        private fun updateEmbeddingState(
            model: LocalEmbeddingModel,
            state: LocalModelState,
        ) {
            _embeddingStates.value = _embeddingStates.value + (model to state)
        }

        private fun embeddingLogEntry(
            model: LocalEmbeddingModel,
            success: Boolean,
            message: String? = null,
            stackTrace: String? = null,
            durationMs: Long,
        ) = DebugLogEntry(
            timestampMs = System.currentTimeMillis(),
            type = DebugLogEntryType.SERVICE_CALL,
            op = "model-download",
            endpoint = model.downloadUrl,
            model = model.fileName,
            success = success,
            responseSnippet = message,
            durationMs = durationMs,
            stackTrace = stackTrace,
        )

        /** The voice-detection model, once it's on disk and checked. */
        fun vadModelFile(): File? = File(modelsDir, VAD_FILE_NAME).takeIf { it.isFile && it.length() > 0 }

        /**
         * Fetches the voice-detection model (about 640 KB) if it isn't on disk yet. Best-effort:
         * a failure is logged and transcription falls back to fixed windows. The checksum is
         * pinned, so a changed or tampered file is never loaded.
         */
        suspend fun ensureVadModel() {
            if (vadModelFile() != null) return
            withContext(Dispatchers.IO) {
                val startedAtMs = System.currentTimeMillis()
                runCatching {
                    ModelDownloader.downloadFile(okHttpClient, VAD_DOWNLOAD_URL, File(modelsDir, VAD_FILE_NAME), VAD_SHA256) { }
                }.onFailure { e ->
                    debugLogStore.record(
                        DebugLogEntry(
                            timestampMs = System.currentTimeMillis(),
                            type = DebugLogEntryType.SERVICE_CALL,
                            op = "model-download",
                            endpoint = VAD_DOWNLOAD_URL,
                            model = VAD_FILE_NAME,
                            success = false,
                            responseSnippet = e.message ?: "Download failed",
                            durationMs = System.currentTimeMillis() - startedAtMs,
                            stackTrace = e.stackTraceToString(),
                        ),
                    )
                }
            }
        }

        /**
         * The speaker models, once both are on disk: the segmentation model that finds where voices
         * change, and the voice model that makes voiceprints. Null until both are downloaded.
         */
        fun speakerModelFiles(): Pair<File, File>? {
            val segmentation = File(modelsDir, SPEAKER_SEGMENTATION_FILE).takeIf { it.isFile && it.length() > 0 } ?: return null
            val embedding = File(modelsDir, SPEAKER_EMBEDDING_FILE).takeIf { it.isFile && it.length() > 0 } ?: return null
            return segmentation to embedding
        }

        /**
         * Fetches the two speaker models (about 6 MB and 26 MB, from sherpa-onnx's releases) if
         * they aren't on disk yet, and returns them; null when a download failed, which is logged.
         * Checksums are pinned, so a changed or tampered file is never loaded.
         */
        suspend fun ensureSpeakerModels(): Pair<File, File>? {
            speakerModelFiles()?.let { return it }
            return withContext(Dispatchers.IO) {
                val startedAtMs = System.currentTimeMillis()
                runCatching {
                    val embedding = File(modelsDir, SPEAKER_EMBEDDING_FILE)
                    if (!embedding.isFile) {
                        ModelDownloader.downloadFile(okHttpClient, SPEAKER_EMBEDDING_URL, embedding, SPEAKER_EMBEDDING_SHA256) { }
                    }
                    val segmentation = File(modelsDir, SPEAKER_SEGMENTATION_FILE)
                    if (!segmentation.isFile) {
                        val archive = File(modelsDir, SPEAKER_SEGMENTATION_ARCHIVE)
                        val tempDir = File(modelsDir, ".tmp-speaker-segmentation")
                        try {
                            ModelDownloader.downloadFile(okHttpClient, SPEAKER_SEGMENTATION_URL, archive, SPEAKER_SEGMENTATION_SHA256) { }
                            tempDir.deleteRecursively()
                            extractTarBz2(archive, tempDir)
                            val model =
                                tempDir.walkTopDown().firstOrNull { it.isFile && it.name == "model.onnx" }
                                    ?: throw IOException("The speaker segmentation archive had no model.onnx")
                            if (!model.renameTo(segmentation)) throw IOException("Couldn't install the speaker segmentation model")
                        } finally {
                            tempDir.deleteRecursively()
                            archive.delete()
                        }
                    }
                    checkNotNull(speakerModelFiles()) { "Speaker models missing after download" }
                }.onFailure { e ->
                    debugLogStore.record(
                        DebugLogEntry(
                            timestampMs = System.currentTimeMillis(),
                            type = DebugLogEntryType.SERVICE_CALL,
                            op = "model-download",
                            endpoint = SPEAKER_EMBEDDING_URL,
                            model = "speaker models",
                            success = false,
                            responseSnippet = e.message ?: "Download failed",
                            durationMs = System.currentTimeMillis() - startedAtMs,
                            stackTrace = e.stackTraceToString(),
                        ),
                    )
                }.getOrNull()
            }
        }

        /** Starts [ensureVadModel] without waiting, so the next transcription can use it. */
        fun ensureVadModelInBackground() {
            scope.launch { ensureVadModel() }
        }

        private fun whisperLogEntry(
            model: LocalWhisperModel,
            op: String,
            success: Boolean,
            message: String? = null,
            stackTrace: String? = null,
            durationMs: Long,
        ) = DebugLogEntry(
            timestampMs = System.currentTimeMillis(),
            type = DebugLogEntryType.SERVICE_CALL,
            op = op,
            endpoint = model.downloadUrl,
            model = model.archiveName,
            success = success,
            responseSnippet = message,
            durationMs = durationMs,
            stackTrace = stackTrace,
        )

        override suspend fun downloadLlm(model: LocalLlmModel) = llmCoordinator.download(model)

        suspend fun importLlm(
            model: LocalLlmModel,
            source: InputStream,
        ): Result<Unit> = llmCoordinator.importFrom(model, source)

        fun deleteWhisper(model: LocalWhisperModel) {
            File(modelsDir, model.dirName).deleteRecursively()
            File(modelsDir, ".tmp-${model.dirName}").deleteRecursively()
            // Belt-and-suspenders alongside downloadWhisper()'s own cleanup: a device already
            // carrying a pre-fix leaked archive (extraction failed before this existed, or the
            // process died before the finally block ran) still needs this delete button to
            // actually reclaim it.
            File(modelsDir, model.archiveName).delete()
            ModelDownloader.deletePartialFile(File(modelsDir, model.archiveName))
            updateWhisperState(model, LocalModelState.Absent)
        }

        fun deleteLlm(model: LocalLlmModel) = llmCoordinator.delete(model)

        /**
         * Names under [modelsDir] Whisper's downloads produce or are entitled to leave behind —
         * the extracted directory, the archive (transient, but see [downloadWhisper]'s cleanup;
         * a pre-fix leak may still be sitting on disk), and the archive's `.part`. Combined with
         * [LlmModelDownloadCoordinator.knownFileNames] (Gemma/Qwen share this same directory)
         * this is the full set of names [orphanedFileDetails]/[deleteOrphanedFiles] treat as
         * legitimate, so only genuinely unaccounted-for bytes get flagged.
         */
        private fun whisperKnownFileNames(): Set<String> =
            LocalWhisperModel.entries.flatMap { listOf(it.dirName, it.archiveName, "${it.archiveName}.part") }.toSet() +
                setOf(VAD_FILE_NAME, "$VAD_FILE_NAME.part") +
                setOf(
                    SPEAKER_EMBEDDING_FILE,
                    "$SPEAKER_EMBEDDING_FILE.part",
                    SPEAKER_SEGMENTATION_FILE,
                    SPEAKER_SEGMENTATION_ARCHIVE,
                    "$SPEAKER_SEGMENTATION_ARCHIVE.part",
                ) +
                LocalEmbeddingModel.entries.flatMap { listOf(it.fileName, "${it.fileName}.part") }

        private fun knownFileNames(): Set<String> = llmCoordinator.knownFileNames() + whisperKnownFileNames()

        fun orphanedFileDetails(): List<Pair<String, Long>> = ModelDownloader.orphanedEntries(modelsDir, knownFileNames()).map { it.name to ModelDownloader.sizeBytes(it) }

        fun deleteOrphanedFiles(): Long = ModelDownloader.deleteOrphanedEntries(modelsDir, knownFileNames())

        /** Every installed model file/directory on disk (Whisper + Gemma/Qwen), as (name, sizeBytes) pairs — for a storage viewer. */
        fun installedFileDetails(): List<Pair<String, Long>> =
            llmCoordinator.installedFileDetails() +
                LocalWhisperModel.entries.mapNotNull { model -> whisperModelDir(model)?.let { model.dirName to ModelDownloader.sizeBytes(it) } } +
                listOfNotNull(vadModelFile()?.let { it.name to it.length() }) +
                LocalEmbeddingModel.entries.mapNotNull { model -> embeddingModelFile(model)?.let { it.name to it.length() } }

        /** Absolute path to the directory models are stored under — informational only; not independently browsable outside the app (Android scopes `Android/data/<package>` to this app). */
        fun storageDirPath(): String = modelsDir.absolutePath

        fun selectWhisperModel(model: LocalWhisperModel) {
            scope.launch { preferencesDataStore.setLocalWhisperModel(model) }
        }

        private fun updateWhisperState(
            model: LocalWhisperModel,
            state: LocalModelState,
        ) {
            _whisperStates.value = _whisperStates.value + (model to state)
        }

        private fun extractTarBz2(
            archive: File,
            destDir: File,
        ) {
            val root = destDir.canonicalFile
            BZip2CompressorInputStream(archive.inputStream().buffered()).use { bz2 ->
                TarArchiveInputStream(bz2).use { tar ->
                    var entry = tar.nextEntry
                    while (entry != null) {
                        val outFile = safeEntryFile(root, entry)
                        if (entry.isDirectory) {
                            outFile.mkdirs()
                        } else {
                            outFile.parentFile?.mkdirs()
                            outFile.outputStream().use { tar.copyTo(it) }
                        }
                        entry = tar.nextEntry
                    }
                }
            }
        }

        /**
         * Resolves where an archive entry may be written, refusing anything that would land outside
         * [root] (a "../" or absolute name) and any entry that isn't a plain file or folder. The
         * sherpa-onnx archives hold only files and folders, so a link or device entry means the
         * archive isn't one of them. A user-imported file or a tampered download could otherwise
         * write anywhere the app can.
         */
        private fun safeEntryFile(
            root: File,
            entry: TarArchiveEntry,
        ): File {
            val special =
                entry.isSymbolicLink || entry.isLink || entry.isCharacterDevice || entry.isBlockDevice || entry.isFIFO
            if (special) {
                throw IOException("Archive entry ${entry.name} isn't a plain file or folder")
            }
            val outFile = File(root, entry.name).canonicalFile
            if ((outFile == root && !entry.isDirectory) || !outFile.toPath().startsWith(root.toPath())) {
                throw IOException("Archive entry ${entry.name} points outside the model folder")
            }
            return outFile
        }

        private companion object {
            val UNSAFE_FILE_CHARS = Regex("[^A-Za-z0-9._-]")
            const val VAD_FILE_NAME = "silero_vad.onnx"
            const val VAD_DOWNLOAD_URL = "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/silero_vad.onnx"
            const val VAD_SHA256 = "9e2449e1087496d8d4caba907f23e0bd3f78d91fa552479bb9c23ac09cbb1fd6"

            // Speaker separation (pyannote segmentation 3.0, MIT) and voiceprints (WeSpeaker
            // ResNet34 trained on VoxCeleb, Apache-2.0), as sherpa-onnx publishes them.
            const val SPEAKER_SEGMENTATION_FILE = "speaker-segmentation-3-0.onnx"
            const val SPEAKER_SEGMENTATION_ARCHIVE = "sherpa-onnx-pyannote-segmentation-3-0.tar.bz2"
            const val SPEAKER_SEGMENTATION_URL =
                "https://github.com/k2-fsa/sherpa-onnx/releases/download/speaker-segmentation-models/$SPEAKER_SEGMENTATION_ARCHIVE"
            const val SPEAKER_SEGMENTATION_SHA256 = "24615ee884c897d9d2ba09bb4d30da6bb1b15e685065962db5b02e76e4996488"
            const val SPEAKER_EMBEDDING_FILE = "wespeaker_en_voxceleb_resnet34_LM.onnx"
            const val SPEAKER_EMBEDDING_URL =
                "https://github.com/k2-fsa/sherpa-onnx/releases/download/speaker-recongition-models/$SPEAKER_EMBEDDING_FILE"
            const val SPEAKER_EMBEDDING_SHA256 = "ce2c5db3fb2c438f1d58de35577c951bc27ea0d41ef74968de4a480a1a59e39b"
        }
    }
