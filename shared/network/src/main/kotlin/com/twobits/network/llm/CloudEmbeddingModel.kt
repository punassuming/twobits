package com.twobits.network.llm

/**
 * A hosted embedding model the user can pick for their own key. Prices are USD per million input
 * tokens, from each vendor's pricing page in Dec 2026, for display only. Anthropic offers no
 * embedding model, so it has no entry here.
 */
enum class CloudEmbeddingModel(
    val vendor: CloudLlmVendor,
    val apiName: String,
    val title: String,
    val supportingText: String,
    val costPerMillionUsd: Double,
    /**
     * Both vendors can shorten their vectors. 768 numbers keep the files on the phone small and
     * the comparison quick, and both vendors list it as a size that keeps quality.
     */
    val dimensions: Int = DEFAULT_DIMENSIONS,
    /**
     * Gemini Embedding 2 reads its task from prompts in the text itself ("task: search result |
     * query: …"), the same prompts the on-device EmbeddingGemma uses. OpenAI's models take the
     * text as it is.
     */
    val usesTaskPrompts: Boolean,
    /**
     * Stands in for the library's middle score when a library is too small for its own to say
     * much; a match must beat it by [matchMargin]. Each model spreads its scores differently, so
     * each has its own. These are estimates until they're checked against the real models with a
     * key: OpenAI's scores unrelated texts near 0.1 to 0.3, Gemini's sit higher.
     */
    val matchBaseline: Float,
    /** How far above the library's middle score a match must be. Also an estimate, per model. */
    val matchMargin: Float,
) {
    OPENAI_SMALL(
        vendor = CloudLlmVendor.OPENAI,
        apiName = "text-embedding-3-small",
        title = "OpenAI text-embedding-3-small",
        supportingText = "Quick and inexpensive",
        costPerMillionUsd = 0.02,
        usesTaskPrompts = false,
        matchBaseline = 0.25f,
        matchMargin = 0.10f,
    ),
    OPENAI_LARGE(
        vendor = CloudLlmVendor.OPENAI,
        apiName = "text-embedding-3-large",
        title = "OpenAI text-embedding-3-large",
        supportingText = "Closer matches, costs more",
        costPerMillionUsd = 0.13,
        usesTaskPrompts = false,
        matchBaseline = 0.25f,
        matchMargin = 0.10f,
    ),
    GEMINI_2(
        vendor = CloudLlmVendor.GEMINI,
        apiName = "gemini-embedding-2",
        title = "Gemini Embedding 2",
        supportingText = "Free on Google's free tier, where Google may use what you send to improve its products",
        costPerMillionUsd = 0.20,
        usesTaskPrompts = true,
        matchBaseline = 0.55f,
        matchMargin = 0.08f,
    ),
    ;

    val costLabel: String get() = "\$${"%.2f".format(costPerMillionUsd)} / 1M tokens"

    companion object {
        const val DEFAULT_DIMENSIONS = 768

        val default: CloudEmbeddingModel = OPENAI_SMALL

        /** The model Pro uses through the TwoBits Worker, which speaks to OpenAI only. */
        val pro: CloudEmbeddingModel = OPENAI_SMALL

        fun fromApiName(apiName: String?): CloudEmbeddingModel = entries.firstOrNull { it.apiName == apiName } ?: default

        fun forVendor(vendor: CloudLlmVendor): List<CloudEmbeddingModel> = entries.filter { it.vendor == vendor }
    }
}
