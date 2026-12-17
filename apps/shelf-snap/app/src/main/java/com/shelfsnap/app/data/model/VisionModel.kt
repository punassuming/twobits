package com.shelfsnap.app.data.model

/** OpenAI shut down gpt-5 and gpt-5-mini on 11 Dec 2026; a saved choice of either falls back to [default]. */
enum class VisionModel(
    val apiName: String,
    val displayName: String,
    val supportingText: String,
    val costLabel: String,
) {
    GPT_6_1_TERRA(
        apiName = "gpt-6.1-terra",
        displayName = "GPT-6.1 Terra",
        supportingText = "Best accuracy",
        costLabel = "$1.00 / $5.00",
    ),
    GPT_6_LUNA(
        apiName = "gpt-6-luna",
        displayName = "GPT-6 Luna",
        supportingText = "Fastest and cheapest",
        costLabel = "$0.10 / $0.50",
    ),
    GPT_5_4_MINI(
        apiName = "gpt-5.4-mini",
        displayName = "GPT-5.4 mini",
        supportingText = "Previous mini, strong vision",
        costLabel = "$0.75 / $4.50",
    ),
    GPT_5_4(
        apiName = "gpt-5.4",
        displayName = "GPT-5.4",
        supportingText = "Previous flagship vision",
        costLabel = "$2.50 / $15.00",
    ),
    ;

    companion object {
        val default: VisionModel = GPT_6_1_TERRA

        fun fromApiName(value: String?): VisionModel = entries.firstOrNull { it.apiName.equals(value, ignoreCase = true) } ?: default
    }
}
