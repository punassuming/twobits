package com.twobits.appkit.ai

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.twobits.core.localmodels.LocalLlmModel
import com.twobits.core.localmodels.LocalModelState
import com.twobits.debuglog.DebugLogEntry
import com.twobits.debuglog.DebugLogEntryType
import com.twobits.debuglog.DebugLogStore
import com.twobits.localai.LiteRtBackend
import com.twobits.localai.LiteRtLmEngine
import com.twobits.localai.LlmDownloadSource
import com.twobits.localai.LlmModelDownloadCoordinator
import com.twobits.localai.ModelDownloadDiagnostics
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.io.File
import java.io.InputStream
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The app's on-device model: which one is picked, its download (through the shared
 * [LlmModelDownloadCoordinator]) and running a prompt on it, with or without a photo.
 * The same logic PriceDrop's LocalModelManager has, for the kit's apps.
 */
@Singleton
class LocalLlmManager
    @Inject
    constructor(
        @ApplicationContext private val appContext: Context,
        okHttpClient: OkHttpClient,
        private val dataStore: DataStore<Preferences>,
        private val debugLogStore: DebugLogStore,
    ) : LlmDownloadSource {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private val coordinator =
            LlmModelDownloadCoordinator(
                modelsDir = File(appContext.getExternalFilesDir(null), "local_models").also { it.mkdirs() },
                okHttpClient = okHttpClient,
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

        private object Keys {
            val SELECTED_LLM_MODEL = stringPreferencesKey("local_llm_model")
        }

        override val llmStates: StateFlow<Map<LocalLlmModel, LocalModelState>> = coordinator.states

        private val _selectedLlm = MutableStateFlow<LocalLlmModel?>(null)
        val selectedLlm: StateFlow<LocalLlmModel?> = _selectedLlm.asStateFlow()

        init {
            scope.launch {
                dataStore.data.map { it[Keys.SELECTED_LLM_MODEL] }.collect { name ->
                    _selectedLlm.value = name?.let { LocalLlmModel.fromName(it) }
                }
            }
        }

        fun llmFile(model: LocalLlmModel): File? = coordinator.file(model)

        fun anyLlmReady(): LocalLlmModel? = coordinator.anyReady()

        override suspend fun downloadLlm(model: LocalLlmModel) = coordinator.download(model)

        suspend fun importLlm(
            model: LocalLlmModel,
            source: InputStream,
        ): Result<Unit> = coordinator.importFrom(model, source)

        fun deleteLlm(model: LocalLlmModel) {
            coordinator.delete(model)
            if (_selectedLlm.value == model) {
                scope.launch { dataStore.edit { it.remove(Keys.SELECTED_LLM_MODEL) } }
            }
        }

        fun selectLlm(model: LocalLlmModel) {
            scope.launch { dataStore.edit { it[Keys.SELECTED_LLM_MODEL] = model.name } }
        }

        fun orphanedFileDetails(): List<Pair<String, Long>> = coordinator.orphanedFileDetails()

        fun deleteOrphanedFiles(): Long = coordinator.deleteOrphanedFiles()

        fun installedFileDetails(): List<Pair<String, Long>> = coordinator.installedFileDetails()

        fun storageDirPath(): String = coordinator.storageDirPath()

        /** The model a job would run on: the picked one when it's downloaded, else any downloaded one. */
        fun readyModel(needsImages: Boolean = false): LocalLlmModel? {
            val states = llmStates.value

            fun ready(model: LocalLlmModel) = states[model] is LocalModelState.Ready && (!needsImages || model.visionCapable)
            return _selectedLlm.value?.takeIf(::ready) ?: LocalLlmModel.entries.firstOrNull(::ready)
        }

        /**
         * Runs one prompt on the on-device model. With [image], only the first photo is sent: the
         * runtime takes one image per message. Blocks a background thread for the native load.
         */
        suspend fun generate(
            instructions: String?,
            prompt: String,
            image: ByteArray? = null,
            timeoutMs: Long = LiteRtLmEngine.DEFAULT_GENERATION_TIMEOUT_MS,
        ): String {
            val model = readyModel(needsImages = image != null) ?: throw NoOnDeviceModelException(image != null)
            val file = llmFile(model) ?: throw NoOnDeviceModelException(image != null)
            // A native crash in LiteRT-LM kills the process before any catch runs, so this start entry
            // is written first: the next launch sees it unfinished and shows the crash warning.
            withContext(Dispatchers.IO) {
                debugLogStore.record(
                    DebugLogEntry(
                        timestampMs = System.currentTimeMillis(),
                        type = DebugLogEntryType.AI_CALL,
                        op = "on-device-start",
                        startMarker = true,
                        endpoint = "on-device",
                        model = file.name,
                        requestSummary = "prompt ${prompt.length} chars" + if (image != null) ", 1 photo" else "",
                        success = true,
                    ),
                )
            }
            return try {
                runModel(file, instructions, prompt, image, timeoutMs)
            } catch (e: kotlinx.coroutines.CancellationException) {
                // A stopped run isn't a crash: close the start entry so no warning shows next launch.
                debugLogStore.record(
                    DebugLogEntry(
                        timestampMs = System.currentTimeMillis(),
                        type = DebugLogEntryType.AI_CALL,
                        op = "on-device-cancelled",
                        endpoint = "on-device",
                        model = file.name,
                        success = false,
                        responseSnippet = "Stopped before it finished",
                    ),
                )
                throw e
            }
        }

        private suspend fun runModel(
            file: File,
            instructions: String?,
            prompt: String,
            image: ByteArray?,
            timeoutMs: Long,
        ): String =
            withContext(Dispatchers.Default) {
                LiteRtLmEngine
                    .acquire(
                        appContext,
                        file,
                        systemInstruction = instructions,
                        // The runtime only takes an image when a vision backend is set.
                        visionBackend = if (image != null) LiteRtBackend.CPU else null,
                    ).use { engine ->
                        if (image == null) {
                            engine.generate(prompt, timeoutMs)
                        } else {
                            val photo = File.createTempFile("ondevice_", ".jpg", appContext.cacheDir)
                            try {
                                photo.writeBytes(image)
                                engine.generateWithImage(photo, prompt, timeoutMs)
                            } finally {
                                photo.delete()
                            }
                        }
                    }
            }
    }

class NoOnDeviceModelException(
    needsImages: Boolean,
) : IllegalStateException(
        if (needsImages) {
            "Download an on-device model that reads photos (Gemma 4) in AI settings first."
        } else {
            "Download an on-device model in AI settings first."
        },
    )
