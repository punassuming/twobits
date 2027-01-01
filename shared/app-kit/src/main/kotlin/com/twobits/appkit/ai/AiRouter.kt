package com.twobits.appkit.ai

import com.twobits.agent.ModelAdapter
import com.twobits.agent.TextCompletion
import com.twobits.agent.TextToolAdapter
import com.twobits.appkit.AiJob
import com.twobits.appkit.AppProfile
import com.twobits.debuglog.DebugLogEntry
import com.twobits.debuglog.DebugLogEntryType
import com.twobits.debuglog.DebugLogStore
import com.twobits.items.AiSettingsStore
import com.twobits.items.TextModel
import com.twobits.network.llm.CloudLlmVendor
import com.twobits.network.llm.CloudTextClient
import com.twobits.network.llm.CloudTextException
import com.twobits.network.llm.CloudTextRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import okhttp3.OkHttpClient
import java.io.File

/** No source can run a job: no Pro, no key, no downloaded model. */
open class NoAiSourceException(
    message: String,
) : IllegalStateException(message) {
    constructor(job: AiJob) : this(
        "To ${job.label.lowercase()}, get Pro, add an AI key, or download an on-device model" +
            (if (job.onDevice) "" else " (this job can't run on the phone)") + ". See AI settings.",
    )
}

/** What the router can see about the person's AI setup right now. */
data class AiAvailability(
    val hasPro: Boolean,
    val hasOwnKey: Boolean,
    val onDeviceReady: Boolean,
    val onDeviceReadsPhotos: Boolean,
)

/** Something that can transcribe audio. */
fun interface AudioTranscriber {
    suspend fun transcribe(
        audio: File,
        prompt: String?,
    ): String
}

/**
 * Transcription on the phone, for an app that ships a speech model (Ruled, through the shared
 * speech module). The kit holds only this interface, so apps that don't transcribe carry no
 * speech library.
 */
interface OnDeviceSpeech {
    /** True when a speech model is installed. */
    fun ready(): Boolean

    suspend fun transcribe(audio: File): String
}

/**
 * Sends each AI job where the person picked in AI settings: Pro through the TwoBits worker, their
 * own key straight to their provider, or the on-device model. Automatic takes the first of those
 * that can run the job. Every call goes in the debug log with its source, time and outcome.
 */
class AiRouter(
    private val profile: AppProfile,
    private val jobSettings: AiJobSettings,
    private val keys: AiSettingsStore,
    private val cloud: CloudTextClient,
    private val http: OkHttpClient,
    private val pro: ProGateway,
    private val local: LocalLlmManager,
    /** Whether Pro is active; refreshed from the store before the first decision after a cold start. */
    private val hasPro: suspend () -> Boolean,
    private val log: DebugLogStore,
    private val clock: () -> Long = System::currentTimeMillis,
    /** The app's on-phone transcription, when it has one. */
    private val speech: OnDeviceSpeech? = null,
) {
    /** A text model for one job, for code that takes the items module's [TextModel]. */
    fun model(op: String): TextModel = TextModel { instructions, text, images, maxTokens -> complete(op, instructions, text, images, maxTokens) }

    /**
     * The shared agent loop for one job on whatever runs it: Pro, the person's own key with any
     * vendor, or the model on the phone. Tools are called as JSON in plain text ([TextToolAdapter]),
     * so chat and research work the same on every source.
     */
    fun agent(op: String): ModelAdapter = TextToolAdapter(TextCompletion { system, conversation, maxTokens -> complete(op, system, conversation, emptyList(), maxTokens) })

    suspend fun availability(): AiAvailability {
        val vendor = keys.setup.first().vendor
        return AiAvailability(
            hasPro = hasPro(),
            hasOwnKey = keys.key(vendor) != null,
            onDeviceReady = local.readyModel() != null,
            onDeviceReadsPhotos = local.readyModel(needsImages = true) != null,
        )
    }

    /** Where [op] would run now; throws [NoAiSourceException] when nothing can run it. */
    suspend fun sourceFor(op: String): AiSource = resolve(profile.job(op), jobSettings.current(op), availability())

    suspend fun complete(
        op: String,
        instructions: String?,
        text: String,
        images: List<ByteArray>,
        maxOutputTokens: Int,
    ): String {
        val job = profile.job(op)
        val sources = candidates(job, jobSettings.current(op), availability(), sendsImages = images.isNotEmpty())
        var failure: Exception? = null
        for (source in sources) {
            val started = clock()
            try {
                val reply =
                    when (source) {
                        AiSource.PRO -> pro.complete(op, CloudTextRequest(instructions, text, images, maxOutputTokens)).text
                        AiSource.ON_DEVICE -> local.generate(instructions, onDeviceText(text, images.size), PhotoSheet.combine(images))
                        else -> {
                            val setup = keys.setup.first()
                            val key = keys.key(setup.vendor) ?: throw NoAiSourceException(job)
                            cloud.generate(setup.vendor, key, setup.model, CloudTextRequest(instructions, text, images, maxOutputTokens)).text
                        }
                    }
                record(op, source, started, true, "${images.size} photos, ${text.length} chars", reply.take(SNIPPET))
                return reply
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Automatic moves on only when this source never did the work (Pro's cap reached, a key
                // refused, no connection), so a job is never run twice; the first error is what's shown.
                record(op, source, started, false, "${images.size} photos, ${text.length} chars", e.message?.take(SNIPPET))
                if (failure == null) failure = e
                if (!shouldFallBack(e)) break
            }
        }
        throw failure ?: NoAiSourceException(job)
    }

    /**
     * A transcriber for one job: Pro, the person's OpenAI key, or the app's speech model on the
     * phone. Automatic tries them in that order, moving on only when a source certainly didn't run.
     */
    fun transcriber(op: String): AudioTranscriber =
        AudioTranscriber { audio, prompt ->
            val job = profile.job(op)
            val sources =
                transcribeSources(
                    job = job,
                    picked = jobSettings.current(op),
                    hasPro = availability().hasPro,
                    hasOpenAiKey = keys.key(CloudLlmVendor.OPENAI) != null,
                    phoneReady = speech?.ready() == true,
                    phoneAvailable = speech != null,
                )
            val openAiKey = keys.key(CloudLlmVendor.OPENAI)
            var failure: Exception? = null
            for (source in sources) {
                val started = clock()
                try {
                    val text =
                        when (source) {
                            AiSource.PRO -> pro.transcribe(op, audio, prompt)
                            AiSource.ON_DEVICE -> requireNotNull(speech).transcribe(audio)
                            else -> OpenAiTranscription.transcribe(http, requireNotNull(openAiKey), audio, prompt)
                        }
                    record(op, source, started, true, "${audio.length() / 1024} KB audio", text.take(SNIPPET))
                    return@AudioTranscriber text
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    record(op, source, started, false, "${audio.length() / 1024} KB audio", e.message?.take(SNIPPET))
                    if (failure == null) failure = e
                    if (!shouldFallBack(e)) break
                }
            }
            throw requireNotNull(failure)
        }

    private fun record(
        op: String,
        source: AiSource,
        started: Long,
        success: Boolean,
        request: String,
        response: String?,
    ) {
        runCatching {
            log.record(
                DebugLogEntry(
                    timestampMs = started,
                    type = DebugLogEntryType.AI_CALL,
                    op = "${profile.appId}.$op",
                    endpoint = source.label,
                    requestSummary = request,
                    success = success,
                    responseSnippet = response,
                    durationMs = clock() - started,
                ),
            )
        }
    }

    companion object {
        private const val SNIPPET = 200
        private val FALL_BACK_CODES = setOf(401, 402, 403, 429)
        private const val SERVER_ERROR = 500

        /** The sources a transcription may use, in order, or why there are none. */
        fun transcribeSources(
            job: AiJob,
            picked: AiSource,
            hasPro: Boolean,
            hasOpenAiKey: Boolean,
            phoneReady: Boolean,
            phoneAvailable: Boolean,
        ): List<AiSource> {
            val what = job.label.lowercase()
            return when (picked) {
                AiSource.PRO -> if (hasPro) listOf(AiSource.PRO) else throw NoAiSourceException("${job.label} is set to Pro, and Pro isn't active. See AI settings.")
                AiSource.OWN_KEY -> if (hasOpenAiKey) listOf(AiSource.OWN_KEY) else throw NoAiSourceException("To $what with your key, add an OpenAI key in AI settings.")
                AiSource.ON_DEVICE ->
                    when {
                        phoneReady -> listOf(AiSource.ON_DEVICE)
                        phoneAvailable -> throw NoAiSourceException("To $what on this phone, download a transcription model in settings.")
                        else -> throw NoAiSourceException("This app can't $what on the phone. Add an OpenAI key in AI settings.")
                    }
                AiSource.AUTO ->
                    listOfNotNull(
                        AiSource.PRO.takeIf { hasPro },
                        AiSource.OWN_KEY.takeIf { hasOpenAiKey },
                        AiSource.ON_DEVICE.takeIf { phoneReady },
                    ).ifEmpty {
                        throw NoAiSourceException(
                            if (phoneAvailable) {
                                "To $what, download a transcription model in settings, add an OpenAI key, or get Pro."
                            } else {
                                "To $what, get Pro or add an OpenAI key in AI settings."
                            },
                        )
                    }
            }
        }

        /** The prompt for the on-device model, which gets several photos as one sheet ([PhotoSheet]). */
        fun onDeviceText(
            text: String,
            photos: Int,
        ): String =
            if (photos <= 1) {
                text
            } else {
                "The picture is a grid of ${minOf(photos, PhotoSheet.MAX_PHOTOS)} photos; read them together.\n\n$text"
            }

        /**
         * Whether Automatic may try the next source after [e]: only when this source certainly didn't
         * do the work, so nothing is charged or uploaded twice. A refused key, Pro's cap (402/429),
         * a server error or no connection moves on; a timeout (the work may have finished) or a
         * problem with the request itself (400, a declined reply) stops.
         */
        fun shouldFallBack(e: Throwable): Boolean =
            when (e) {
                is NoAiSourceException, is NoOnDeviceModelException -> true
                is CloudTextException -> e.httpCode?.let { it in FALL_BACK_CODES || it >= SERVER_ERROR } ?: false
                is java.net.SocketTimeoutException -> false
                is java.net.UnknownHostException, is java.net.ConnectException, is java.net.NoRouteToHostException -> true
                is java.io.IOException -> false
                // The phone model failing (out of memory, a runtime error) charged nothing.
                else -> true
            }

        /**
         * The source a job runs on. A picked source is used as picked, and fails with a clear
         * message when it can't run. Automatic takes Pro, then the person's key, then the phone.
         */
        fun resolve(
            job: AiJob,
            picked: AiSource,
            available: AiAvailability,
            sendsImages: Boolean = job.usesImages,
        ): AiSource = candidates(job, picked, available, sendsImages).first()

        /**
         * The sources to try, in order. A picked source is the only one; Automatic lists every
         * source that can run the job, so a failure (Pro's monthly cap, say) moves on to the next.
         * Whether photos are sent is decided per call, so a job that sometimes sends none (a read
         * of scanned names) can still run on a text-only phone model.
         */
        fun candidates(
            job: AiJob,
            picked: AiSource,
            available: AiAvailability,
            sendsImages: Boolean = job.usesImages,
        ): List<AiSource> {
            val onDeviceOk = job.onDevice && (if (sendsImages) available.onDeviceReadsPhotos else available.onDeviceReady)
            return when (picked) {
                AiSource.PRO -> if (available.hasPro) listOf(AiSource.PRO) else throw NoAiSourceException("${job.label} is set to Pro, and Pro isn't active. See AI settings.")
                AiSource.OWN_KEY -> if (available.hasOwnKey) listOf(AiSource.OWN_KEY) else throw NoAiSourceException("${job.label} is set to your key. Add one in AI settings.")
                AiSource.ON_DEVICE ->
                    if (onDeviceOk) listOf(AiSource.ON_DEVICE) else throw NoAiSourceException("${job.label} is set to on this phone. Download a model that can do it in AI settings.")
                AiSource.AUTO ->
                    listOfNotNull(
                        AiSource.PRO.takeIf { available.hasPro },
                        AiSource.OWN_KEY.takeIf { available.hasOwnKey },
                        AiSource.ON_DEVICE.takeIf { onDeviceOk },
                    ).ifEmpty { throw NoAiSourceException(job) }
            }
        }
    }
}
