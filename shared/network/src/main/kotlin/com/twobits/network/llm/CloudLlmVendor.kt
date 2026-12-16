package com.twobits.network.llm

/**
 * A hosted model the user can pick for a bring-your-own-key vendor. Prices are USD per million
 * tokens, from each vendor's pricing page in Dec 2026, for display only.
 */
data class CloudLlmModelOption(
    val apiName: String,
    val title: String,
    val supportingText: String,
    val inputCostPerMillionUsd: Double,
    val outputCostPerMillionUsd: Double,
    val acceptsImages: Boolean = true,
)

/**
 * The hosted AI vendors a user can bring their own key for. Which vendor and which of its
 * models to use is a setting; a job only picks its source (Pro, on-device, or the user's key).
 *
 * Pro keeps going through the TwoBits Worker, which speaks to OpenAI only.
 */
enum class CloudLlmVendor(
    val wireId: String,
    val displayName: String,
    /** Where the user creates a key, shown beside the key field. */
    val keyConsoleHost: String,
    val models: List<CloudLlmModelOption>,
) {
    OPENAI(
        wireId = "openai",
        displayName = "OpenAI",
        keyConsoleHost = "platform.openai.com",
        models =
            listOf(
                CloudLlmModelOption("gpt-6-luna", "GPT-6 Luna", "Fast and inexpensive", 0.10, 0.50),
                CloudLlmModelOption("gpt-6.1-terra", "GPT-6.1 Terra", "Stronger writing and vision", 1.00, 5.00),
                CloudLlmModelOption("gpt-6.2-sol", "GPT-6.2 Sol", "Highest quality", 2.00, 10.00),
            ),
    ),
    ANTHROPIC(
        wireId = "anthropic",
        displayName = "Anthropic",
        keyConsoleHost = "platform.claude.com",
        models =
            listOf(
                CloudLlmModelOption("claude-haiku-5-5", "Claude Haiku 5.5", "Fast and inexpensive", 0.10, 0.50),
                CloudLlmModelOption("claude-sonnet-5-5", "Claude Sonnet 5.5", "Balanced quality and speed", 2.00, 10.00),
                CloudLlmModelOption("claude-opus-5-5", "Claude Opus 5.5", "Highest quality", 4.00, 20.00),
            ),
    ),
    GEMINI(
        wireId = "gemini",
        displayName = "Google Gemini",
        keyConsoleHost = "aistudio.google.com",
        models =
            listOf(
                CloudLlmModelOption("gemini-3.1-flash-lite", "Gemini 3.1 Flash-Lite", "Fast and inexpensive", 0.25, 1.50),
                CloudLlmModelOption("gemini-3.5-flash", "Gemini 3.5 Flash", "Balanced quality and speed", 1.50, 9.00),
                CloudLlmModelOption("gemini-3.1-pro-preview", "Gemini 3.1 Pro (preview)", "Highest quality", 2.00, 12.00),
            ),
    ),
    ;

    val defaultModel: CloudLlmModelOption get() = models.first()

    /** The saved model if this vendor still offers it, else the vendor's default. */
    fun modelOrDefault(apiName: String?): CloudLlmModelOption = models.firstOrNull { it.apiName == apiName } ?: defaultModel

    companion object {
        val default: CloudLlmVendor = OPENAI

        fun fromWireId(wireId: String?): CloudLlmVendor = entries.firstOrNull { it.wireId == wireId } ?: default
    }
}

/** A light format check before a key is saved. The vendor still has the final word. */
object CloudKeyFormat {
    private const val MIN_LENGTH = 20

    fun looksValid(
        vendor: CloudLlmVendor,
        key: String,
    ): Boolean {
        val trimmed = key.trim()
        if (trimmed.length < MIN_LENGTH || trimmed.any { it.isWhitespace() }) return false
        return when (vendor) {
            // Anthropic keys also start with "sk-", so an OpenAI key must not look like one.
            CloudLlmVendor.OPENAI -> trimmed.startsWith("sk-") && !trimmed.startsWith(ANTHROPIC_PREFIX)
            CloudLlmVendor.ANTHROPIC -> trimmed.startsWith(ANTHROPIC_PREFIX)
            CloudLlmVendor.GEMINI -> trimmed.startsWith("AIza")
        }
    }

    /** Which vendor a pasted key most likely belongs to, or null when it matches none. */
    fun guessVendor(key: String): CloudLlmVendor? = CloudLlmVendor.entries.firstOrNull { looksValid(it, key) }

    private const val ANTHROPIC_PREFIX = "sk-ant-"
}
