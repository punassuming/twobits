package com.shelfsnap.app.data.model

/**
 * OpenAI shut down gpt-5 and gpt-5-mini on 11 Dec 2026 and shuts down gpt-5.4-nano on 1 Apr 2027,
 * so none of them is offered; a saved choice of one falls back to [default].
 */
enum class ReasoningModel(
    val apiName: String,
    val displayName: String,
    val supportingText: String,
    val costLabel: String,
) {
    GPT_6_LUNA(
        apiName = "gpt-6-luna",
        displayName = "GPT-6 Luna",
        supportingText = "Fast and affordable",
        costLabel = "\$0.10 / \$0.50",
    ),
    GPT_6_1_TERRA(
        apiName = "gpt-6.1-terra",
        displayName = "GPT-6.1 Terra",
        supportingText = "More careful estimates",
        costLabel = "\$1.00 / \$5.00",
    ),
    GPT_5_4_MINI(
        apiName = "gpt-5.4-mini",
        displayName = "GPT-5.4 mini",
        supportingText = "Previous mini",
        costLabel = "\$0.75 / \$4.50",
    ),
    ;

    companion object {
        val default: ReasoningModel = GPT_6_LUNA

        fun fromApiName(value: String?): ReasoningModel = entries.firstOrNull { it.apiName.equals(value, ignoreCase = true) } ?: default
    }
}
