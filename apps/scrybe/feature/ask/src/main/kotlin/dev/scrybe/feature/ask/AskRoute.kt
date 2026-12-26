package dev.scrybe.feature.ask

import com.google.gson.JsonParser
import com.twobits.agent.ModelPrice
import com.twobits.agent.OpenAiResponsesConfig
import com.twobits.billing.SubscriptionRepository
import com.twobits.billing.SubscriptionTier
import com.twobits.network.llm.CloudLlmVendor
import dev.scrybe.core.datastore.AppPreferencesDataStore
import dev.scrybe.core.model.OpenAiTransformModel
import dev.scrybe.core.model.ProviderType
import dev.scrybe.core.transcription.ApiKeyProvider
import dev.scrybe.core.transcription.OpenAiEndpointResolver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import javax.inject.Inject

/** Where an Ask run's model calls go. */
sealed interface AskRoute {
    /** One line under the question box saying where the question goes. */
    val label: String

    /** Scrybe Pro: through the TwoBits worker, which grants a run and caps its spend. */
    data class Pro(
        val appUserId: String,
    ) : AskRoute {
        override val label = "Runs on Scrybe Pro. Your question and what Ask looks at (passages, titles, names, tasks) go to OpenAI through Scrybe."
    }

    /** The person's own OpenAI key, with the transform model picked in AI settings. */
    data class OwnKey(
        val apiKey: String,
        val model: OpenAiTransformModel,
    ) : AskRoute {
        override val label = "Runs with your OpenAI key (${model.title}). Your question and what Ask looks at (passages, titles, names, tasks) go to OpenAI."
    }

    data class Unavailable(
        override val label: String,
    ) : AskRoute
}

/** A Pro run the worker granted, or why it didn't. */
data class AskProGrant(
    val token: String?,
    val remaining: Int? = null,
    val refusal: String? = null,
)

/** Model settings for one run: the adapter's config, the price for the cost cap, and that cap. */
data class AskModelSetup(
    val config: OpenAiResponsesConfig,
    val price: ModelPrice,
    val maxCostUsd: Double,
)

/**
 * Picks Ask's model route. Ask runs on cloud models only for now: Pro, or the person's own OpenAI
 * key. Anthropic and Gemini keys, and the phone's own model, come later.
 */
class AskRouteResolver
    @Inject
    constructor(
        private val subscriptionRepository: SubscriptionRepository,
        private val apiKeyProvider: ApiKeyProvider,
        private val preferences: AppPreferencesDataStore,
        private val okHttpClient: OkHttpClient,
    ) {
        suspend fun resolve(): AskRoute {
            subscriptionRepository.ensureFresh()
            if (subscriptionRepository.subscriptionTier.first() is SubscriptionTier.Pro) {
                return AskRoute.Pro(subscriptionRepository.getAppUserId())
            }
            val key = apiKeyProvider.getApiKey(ProviderType.OPENAI)?.takeIf { it.isNotBlank() }
            if (key == null) {
                val vendor = CloudLlmVendor.fromWireId(preferences.byokVendor.first())
                return AskRoute.Unavailable(
                    if (vendor != CloudLlmVendor.OPENAI) {
                        "Ask works with Scrybe Pro or an OpenAI key for now. ${vendor.displayName} keys aren't supported yet."
                    } else {
                        "Ask needs Scrybe Pro or your own OpenAI key. You can add a key in Settings, under AI."
                    },
                )
            }
            return AskRoute.OwnKey(key, OpenAiTransformModel.fromApiName(preferences.transformModel.first()))
        }

        /** Asks the worker for one of the month's Ask runs and a token that caps its spend. */
        suspend fun startProRun(appUserId: String): AskProGrant =
            withContext(Dispatchers.IO) {
                val request =
                    Request
                        .Builder()
                        .url("${OpenAiEndpointResolver.PRO_BASE_URL}/v1/agent/run")
                        .header("Authorization", "Bearer $appUserId")
                        .header("X-TwoBits-App", APP)
                        .header("Content-Type", "application/json")
                        .post("""{"kind":"$RUN_KIND"}""".toRequestBody("application/json; charset=utf-8".toMediaType()))
                        .build()
                try {
                    okHttpClient.newCall(request).execute().use { response ->
                        parseGrant(response.code, response.body?.string().orEmpty())
                    }
                } catch (_: IOException) {
                    AskProGrant(token = null, refusal = "Ask couldn't reach Scrybe Pro. Check your connection.")
                }
            }

        companion object {
            const val APP = "scrybe"
            const val RUN_KIND = "ask"
            const val PRO_OP = "ask-agent"

            /** Matches the worker's AGENT_RUNS "scrybe.ask" cap. */
            const val PRO_RUN_CAP_USD = 0.02

            /** Own key: enough for a full run on the dearest transform model; the person pays. */
            const val OWN_KEY_RUN_CAP_USD = 0.10

            /** The worker picks the model for Pro; GPT-6 Luna is its default for this op. */
            private val PRO_MODEL = OpenAiTransformModel.GPT_6_LUNA

            fun proSetup(
                appUserId: String,
                runToken: String,
            ) = AskModelSetup(
                config =
                    OpenAiResponsesConfig(
                        model = PRO_MODEL.apiName,
                        authHeader = "Bearer $appUserId",
                        baseUrl = OpenAiEndpointResolver.PRO_BASE_URL,
                        extraHeaders = mapOf("X-TwoBits-App" to APP, "X-TwoBits-Op" to PRO_OP, "X-TwoBits-Run" to runToken),
                    ),
                price = ModelPrice(PRO_MODEL.inputCostPerMillionUsd, PRO_MODEL.outputCostPerMillionUsd),
                maxCostUsd = PRO_RUN_CAP_USD,
            )

            fun ownKeySetup(route: AskRoute.OwnKey) =
                AskModelSetup(
                    config =
                        OpenAiResponsesConfig(
                            model = route.model.apiName,
                            authHeader = "Bearer ${route.apiKey}",
                            baseUrl = OpenAiEndpointResolver.OPENAI_BASE_URL,
                        ),
                    price = ModelPrice(route.model.inputCostPerMillionUsd, route.model.outputCostPerMillionUsd),
                    maxCostUsd = OWN_KEY_RUN_CAP_USD,
                )

            internal fun parseGrant(
                code: Int,
                body: String,
            ): AskProGrant {
                val json = runCatching { JsonParser.parseString(body).asJsonObject }.getOrNull()
                if (code in 200..299) {
                    val token = json?.get("run_token")?.takeIf { it.isJsonPrimitive }?.asString
                    val remaining = json?.get("remaining")?.takeIf { it.isJsonPrimitive }?.asInt
                    return if (token.isNullOrBlank()) {
                        AskProGrant(null, refusal = "Scrybe Pro didn't start the run. Try again in a moment.")
                    } else {
                        AskProGrant(token, remaining)
                    }
                }
                val refusal =
                    when (code) {
                        403 -> "Ask on Pro needs an active Scrybe Pro subscription."
                        429 -> "You've used this month's Ask questions on Pro. They reset on the 1st."
                        else -> "Scrybe Pro couldn't start Ask (error $code). Try again later."
                    }
                return AskProGrant(null, refusal = refusal)
            }
        }
    }
