package com.twobits.appkit.ai

import com.twobits.appkit.AiJob
import com.twobits.appkit.AppProfile
import com.twobits.debuglog.DebugLogEntry
import com.twobits.debuglog.DebugLogEntryType
import com.twobits.debuglog.DebugLogStore
import com.twobits.items.AiSettingsStore
import com.twobits.items.TextModel
import com.twobits.network.llm.CloudLlmVendor
import com.twobits.network.llm.CloudTextClient
import com.twobits.network.llm.CloudTextRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import okhttp3.OkHttpClient
import java.io.File

/** No source can run a job: no Pro, no key, no downloaded model. */
class NoAiSourceException(
    job: AiJob,
) : IllegalStateException(
        "To ${job.label.lowercase()}, get Pro, add an AI key, or download an on-device model" +
            (if (job.onDevice) "" else " (this job can't run on the phone)") + ". See AI settings.",
    )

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
    private val hasPro: () -> Boolean,
    private val log: DebugLogStore,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    /** A text model for one job, for code that takes the items module's [TextModel]. */
    fun model(op: String): TextModel = TextModel { instructions, text, images, maxTokens -> complete(op, instructions, text, images, maxTokens) }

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
        val source = resolve(job, jobSettings.current(op), availability())
        val started = clock()
        return try {
            val reply =
                when (source) {
                    AiSource.PRO -> pro.complete(op, CloudTextRequest(instructions, text, images, maxOutputTokens)).text
                    AiSource.ON_DEVICE -> local.generate(instructions, text, images.firstOrNull())
                    else -> {
                        val setup = keys.setup.first()
                        val key = keys.key(setup.vendor) ?: throw NoAiSourceException(job)
                        cloud.generate(setup.vendor, key, setup.model, CloudTextRequest(instructions, text, images, maxOutputTokens)).text
                    }
                }
            record(op, source, started, true, "${images.size} photos, ${text.length} chars", reply.take(SNIPPET))
            reply
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            record(op, source, started, false, "${images.size} photos, ${text.length} chars", e.message?.take(SNIPPET))
            throw e
        }
    }

    /** A transcriber for one job: Pro, or the person's OpenAI key. The on-device model can't transcribe. */
    fun transcriber(op: String): AudioTranscriber =
        AudioTranscriber { audio, prompt ->
            val job = profile.job(op)
            val picked = jobSettings.current(op)
            val available = availability()
            val openAiKey = keys.key(CloudLlmVendor.OPENAI)
            val source =
                when {
                    picked == AiSource.PRO || (picked == AiSource.AUTO && available.hasPro) -> AiSource.PRO
                    openAiKey != null -> AiSource.OWN_KEY
                    else -> throw IllegalStateException("To ${job.label.lowercase()}, get Pro or add an OpenAI key in AI settings.")
                }
            val started = clock()
            try {
                val text =
                    if (source == AiSource.PRO) {
                        pro.transcribe(op, audio, prompt)
                    } else {
                        OpenAiTranscription.transcribe(http, requireNotNull(openAiKey), audio, prompt)
                    }
                record(op, source, started, true, "${audio.length() / 1024} KB audio", text.take(SNIPPET))
                text
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                record(op, source, started, false, "${audio.length() / 1024} KB audio", e.message?.take(SNIPPET))
                throw e
            }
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

        /**
         * The source a job runs on. A picked source is used as picked, and fails with a clear
         * message when it can't run. Automatic takes Pro, then the person's key, then the phone.
         */
        fun resolve(
            job: AiJob,
            picked: AiSource,
            available: AiAvailability,
        ): AiSource {
            val onDeviceOk = job.onDevice && (if (job.usesImages) available.onDeviceReadsPhotos else available.onDeviceReady)
            return when (picked) {
                AiSource.PRO -> if (available.hasPro) AiSource.PRO else throw IllegalStateException("${job.label} is set to Pro, and Pro isn't active.")
                AiSource.OWN_KEY -> if (available.hasOwnKey) AiSource.OWN_KEY else throw IllegalStateException("${job.label} is set to your key. Add one in AI settings.")
                AiSource.ON_DEVICE ->
                    if (onDeviceOk) AiSource.ON_DEVICE else throw IllegalStateException("${job.label} is set to on this phone. Download a model that can do it in AI settings.")
                AiSource.AUTO ->
                    when {
                        available.hasPro -> AiSource.PRO
                        available.hasOwnKey -> AiSource.OWN_KEY
                        onDeviceOk -> AiSource.ON_DEVICE
                        else -> throw NoAiSourceException(job)
                    }
            }
        }
    }
}
