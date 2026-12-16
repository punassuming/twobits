package dev.scrybe.core.model

/**
 * Available OpenAI models for running transform profiles. Each entry carries a
 * display title and a supporting text describing the trade-off (quality vs
 * speed/cost). Cost estimates are approximate USD-per-million-tokens values
 * published by OpenAI; they are intended for UI display only.
 *
 * OpenAI shut down gpt-5, gpt-5-mini and gpt-5-nano on 11 Dec 2026 and shuts down gpt-4.1-mini
 * and gpt-4.1-nano on 14 Jan 2027 and gpt-5.1 on 1 Apr 2027, so none of them is offered. A saved
 * choice of one of them falls back to [default] through [fromApiName].
 */
enum class OpenAiTransformModel(
    val apiName: String,
    val title: String,
    val supportingText: String,
    val inputCostPerMillionUsd: Double,
    val outputCostPerMillionUsd: Double,
) {
    GPT_6_LUNA(
        apiName = "gpt-6-luna",
        title = "GPT-6 Luna",
        supportingText = "Balanced default for transformations. Fast and inexpensive.",
        inputCostPerMillionUsd = 0.10,
        outputCostPerMillionUsd = 0.50,
    ),
    GPT_6_1_TERRA(
        apiName = "gpt-6.1-terra",
        title = "GPT-6.1 Terra",
        supportingText = "Stronger writing for longer or more structured transforms.",
        inputCostPerMillionUsd = 1.00,
        outputCostPerMillionUsd = 5.00,
    ),
    GPT_6_2_SOL(
        apiName = "gpt-6.2-sol",
        title = "GPT-6.2 Sol",
        supportingText = "Highest quality for complex multi-step transforms.",
        inputCostPerMillionUsd = 2.00,
        outputCostPerMillionUsd = 10.00,
    ),
    GPT_5_4_MINI(
        apiName = "gpt-5.4-mini",
        title = "GPT-5.4 mini",
        supportingText = "Compact GPT-5.4 variant with very large context.",
        inputCostPerMillionUsd = 0.75,
        outputCostPerMillionUsd = 4.50,
    ),
    GPT_5_4(
        apiName = "gpt-5.4",
        title = "GPT-5.4",
        supportingText = "Previous flagship model.",
        inputCostPerMillionUsd = 2.50,
        outputCostPerMillionUsd = 15.00,
    ),
    ;

    /** Formatted blended cost string for display (e.g. "$0.25 / $2.00 per 1M tokens"). */
    val costSummary: String
        get() = "$%.2f / $%.2f per 1M tokens".format(inputCostPerMillionUsd, outputCostPerMillionUsd)

    companion object {
        val default: OpenAiTransformModel = GPT_6_LUNA

        fun fromApiName(value: String?): OpenAiTransformModel = entries.firstOrNull { it.apiName.equals(value, ignoreCase = true) } ?: default
    }
}
