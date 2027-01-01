package com.twobits.appkit

import com.twobits.core.pro.AppPlan

/**
 * One AI job an app does, named by the operation the TwoBits worker knows it by
 * (`<appId>.<op>` in the worker's MODEL_DEFAULTS).
 */
data class AiJob(
    val op: String,
    val label: String,
    val description: String,
    /** The job sends photos, so it needs a model that reads images. */
    val usesImages: Boolean = false,
    /** The on-device model can do this job. False for jobs it can't do well, like transcription. */
    val onDevice: Boolean = true,
)

/** What the Pro screen says about an app's Pro plan. */
data class ProCopy(
    val tryItFeatures: List<String>,
    val proFeatures: List<String>,
    val whyPro: List<String>,
    val infraNote: String,
    val spendCapNote: String,
)

/** An app, as the kit needs to know it. Each app provides one to its Hilt graph. */
data class AppProfile(
    /** Sent as X-TwoBits-App, e.g. "hoardr". */
    val appId: String,
    val appName: String,
    val plan: AppPlan,
    val jobs: List<AiJob>,
    val proCopy: ProCopy,
    /** The RevenueCat public key; a placeholder until the app's Play listing exists. */
    val revenueCatPublicKey: String = "YOUR_REVENUECAT_PUBLIC_KEY",
    /** What the onboarding pages say, one pair of title and text per page. */
    val onboarding: List<Pair<String, String>> = emptyList(),
    /** The phrase finishing "likely a crash in …" on the crash warning. */
    val crashCause: String = "on-device AI",
) {
    fun job(op: String): AiJob = jobs.firstOrNull { it.op == op } ?: error("Unknown AI job \"$op\" for $appId")
}
