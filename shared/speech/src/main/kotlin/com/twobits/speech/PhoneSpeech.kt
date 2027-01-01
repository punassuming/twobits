package com.twobits.speech

import android.content.Context
import com.twobits.core.localmodels.LocalModelState
import com.twobits.core.localmodels.SpeechModel
import com.twobits.localai.LocalInferenceGate
import com.twobits.localai.ModelDownloader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.io.File

/**
 * Transcription on the phone, for any app: the same sherpa-onnx models (Whisper, Parakeet) and the
 * same memory-flat pipeline as Scrybe. The recording is decoded a few minutes at a time, voice
 * detection (Silero) keeps silence out so the model can't make text up for it, and each stretch is
 * decoded in sub-30-second windows. Nothing leaves the phone.
 */
class PhoneSpeech(
    private val modelsDir: File,
    private val http: OkHttpClient,
    /**
     * Called, and awaited, just before the model loads: the app writes a start marker to its debug
     * log, so a native crash or low-memory kill during a transcription still shows there.
     */
    private val beforeLoad: suspend (model: SpeechModel, audio: File) -> Unit = { _, _ -> },
) {
    constructor(
        context: Context,
        http: OkHttpClient,
        beforeLoad: suspend (model: SpeechModel, audio: File) -> Unit = { _, _ -> },
    ) : this(File(context.filesDir, "speech-models"), http, beforeLoad)

    private val states = MutableStateFlow(SpeechModel.entries.associateWith { resolve(it) })

    /** Each model's state: absent, downloading with its percent, ready or failed. */
    val modelStates: StateFlow<Map<SpeechModel, LocalModelState>> = states.asStateFlow()

    /** The installed model to use: [preferred] when it is installed, else any installed one. */
    fun readyModel(preferred: SpeechModel? = null): SpeechModel? =
        preferred?.takeIf { SpeechModelFiles.dir(modelsDir, it) != null }
            ?: SpeechModel.entries.firstOrNull { SpeechModelFiles.dir(modelsDir, it) != null }

    suspend fun download(model: SpeechModel) {
        if (states.value[model] is LocalModelState.Acquiring) return
        withContext(Dispatchers.IO) {
            try {
                set(model, LocalModelState.Acquiring(0))
                modelsDir.mkdirs()
                val archive = File(modelsDir, model.archiveName)
                ModelDownloader.downloadFile(http, model.downloadUrl, archive) { set(model, LocalModelState.Acquiring(it)) }
                SpeechModelFiles.install(modelsDir, model, archive)
                // Voice detection is a small extra file; transcription works without it.
                runCatching { ensureVad() }
                set(model, resolve(model))
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                set(model, LocalModelState.Error(e.message ?: "Download failed"))
            }
        }
    }

    fun delete(model: SpeechModel) {
        SpeechModelFiles.delete(modelsDir, model)
        ModelDownloader.deletePartialFile(File(modelsDir, model.archiveName))
        set(model, LocalModelState.Absent)
    }

    /**
     * The words in [audio], or throws when no model is installed or the audio can't be read.
     * [spokenLanguages] names the languages spoken ("English", "Korean, English"); see [WhisperLanguage].
     */
    suspend fun transcribe(
        audio: File,
        preferred: SpeechModel? = null,
        spokenLanguages: String = "",
        onProgress: (doneMinutes: Int, totalMinutes: Int) -> Unit = { _, _ -> },
    ): String =
        withContext(Dispatchers.IO) {
            val model = readyModel(preferred) ?: throw NoSpeechModelException()
            val dir = checkNotNull(SpeechModelFiles.dir(modelsDir, model))
            val vad = vadFile()
            val language = WhisperLanguage.forModel(model.filePrefix, spokenLanguages)
            // One on-device model at a time, as in Scrybe: a notes model still loaded waits its turn
            // instead of sharing the phone's memory with Whisper.
            LocalInferenceGate.withGate {
                beforeLoad(model, audio)
                WhisperEngine(dir, model.filePrefix, language, model.engine).use { engine ->
                    var runner: StretchRunner? = null
                    var sampleRate = 0
                    var totalMinutes = 0
                    val parts = mutableListOf<String>()
                    AudioDecoder.stream(
                        audio,
                        onInfo = { info ->
                            sampleRate = info.sampleRateHz
                            totalMinutes = info.durationMs?.let { ((it + MINUTE_MS - 1) / MINUTE_MS).toInt() } ?: 0
                            val detect: ((FloatArray, Int) -> List<SampleSpan>)? =
                                vad?.let { file -> { samples, length -> SileroSpeechDetector(file).use { it.detect(samples, sampleRate, length) } } }
                            runner =
                                StretchRunner(sampleRate, STRETCH_SECONDS, detect) { samples, windows, offset ->
                                    val text = engine.transcribeSpeech(samples, sampleRate, windows)
                                    if (text.isNotBlank()) parts += text
                                    onProgress((offset / sampleRate / SECONDS_PER_MINUTE).toInt().coerceAtMost(totalMinutes), totalMinutes)
                                }
                        },
                    ) { block -> checkNotNull(runner).accept(block) }
                    checkNotNull(runner) { "The recording has no audio to transcribe." }.finish()
                    onProgress(totalMinutes, totalMinutes)
                    parts.joinToString(" ").trim()
                }
            }
        }

    private fun vadFile(): File? = File(modelsDir, VAD_FILE_NAME).takeIf { it.isFile && it.length() > 0 }

    private fun ensureVad() {
        if (vadFile() != null) return
        ModelDownloader.downloadFile(http, VAD_DOWNLOAD_URL, File(modelsDir, VAD_FILE_NAME), VAD_SHA256) { }
    }

    private fun resolve(model: SpeechModel): LocalModelState = SpeechModelFiles.dir(modelsDir, model)?.let { LocalModelState.Ready(it.absolutePath) } ?: LocalModelState.Absent

    private fun set(
        model: SpeechModel,
        state: LocalModelState,
    ) = states.update { it + (model to state) }

    companion object {
        private const val STRETCH_SECONDS = 180
        private const val MINUTE_MS = 60_000L
        private const val SECONDS_PER_MINUTE = 60
        private const val VAD_FILE_NAME = "silero_vad.onnx"
        private const val VAD_DOWNLOAD_URL = "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/silero_vad.onnx"
        private const val VAD_SHA256 = "9e2449e1087496d8d4caba907f23e0bd3f78d91fa552479bb9c23ac09cbb1fd6"
    }
}

/** No speech model is on the phone yet. */
class NoSpeechModelException : IllegalStateException("No transcription model is on this phone. Download one in settings.")
