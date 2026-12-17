package dev.scrybe.core.model

enum class OpenAiProfileSuggestionModel(
    val apiName: String,
    val title: String,
    val supportingText: String,
) {
    GPT_6_LUNA(
        apiName = "gpt-6-luna",
        title = "GPT-6 Luna",
        supportingText = "Best default for profile drafting. Fast and inexpensive.",
    ),
    GPT_6_1_TERRA(
        apiName = "gpt-6.1-terra",
        title = "GPT-6.1 Terra",
        supportingText = "Clearer writing for detailed or multi-stage profile drafts.",
    ),
    GPT_6_2_SOL(
        apiName = "gpt-6.2-sol",
        title = "GPT-6.2 Sol",
        supportingText = "Highest quality for demanding profile generation tasks.",
    ),
    GPT_5_4_MINI(
        apiName = "gpt-5.4-mini",
        title = "GPT-5.4 mini",
        supportingText = "Compact GPT-5.4 variant, high quality at lower cost for profile drafts.",
    ),
    ;

    companion object {
        val default: OpenAiProfileSuggestionModel = GPT_6_LUNA

        fun fromApiName(value: String?): OpenAiProfileSuggestionModel = entries.firstOrNull { it.apiName.equals(value, ignoreCase = true) } ?: default
    }
}
