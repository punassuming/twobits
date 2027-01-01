package com.twobits.hoardr.pro

import com.twobits.appkit.AiJob
import com.twobits.appkit.AppProfile
import com.twobits.appkit.ProCopy
import com.twobits.core.pro.AppPlan
import com.twobits.core.pro.ManagedFeaturePolicy
import com.twobits.core.pro.ProPricing
import com.twobits.core.pro.UsageCounterPolicy

/** Hoardr's AI jobs, by the operation names the TwoBits worker uses (`hoardr.<op>`). */
object HoardrJobs {
    const val ITEM_READ = "item-read"
    const val TYPE_AGENT = "type-agent"
    const val VALUE = "value-agent"
    const val ITEM_CHAT = "item-chat"

    val all =
        listOf(
            AiJob(ITEM_READ, "Read photos", "Names each item in a photo and fills in its fields, condition and a first value.", usesImages = true),
            AiJob(VALUE, "Look up values", "Reads sold listings on the web to price an item, with the listings it used."),
            AiJob(TYPE_AGENT, "Draft item types", "Turns a description of what you collect into an item type for you to check."),
            AiJob(ITEM_CHAT, "Item chat", "Writes what you tell it about an item into the item's fields, with undo."),
        )
}

/**
 * Client-side mirror of Hoardr's managed-Pro limits. Kept in step with the worker's USAGE_LIMITS
 * and AGENT_RUNS for `hoardr.*`; the worker remains the source of truth.
 */
object HoardrPlan {
    const val PHOTO_READS = 200
    const val VALUE_RUNS = 60
    const val TYPE_DRAFTS = 40
    const val CHAT_MESSAGES = 150

    /**
     * The worker counts model calls. A value lookup is a research run of up to 7 calls and a chat
     * message up to 4, so the monthly counts are those runs times their calls.
     */
    const val CALLS_PER_LOOKUP = 7
    const val CALLS_PER_MESSAGE = 4

    val plan =
        AppPlan(
            appId = "hoardr",
            proEntitlementId = "hoardr_pro",
            monthlySpendCapUsd = 2.00,
            pricing =
                ProPricing(
                    monthlyPrice = "\$3.99",
                    annualPerMonthPrice = "\$2.99",
                    annualTotalPrice = "\$35.88",
                    annualSavingsPercent = 25,
                ),
            features =
                listOf(
                    ManagedFeaturePolicy(
                        opKey = "hoardr.item-read",
                        label = "Photo reads",
                        usageCounter = UsageCounterPolicy(PHOTO_READS, "photos"),
                        defaultManagedModel = "gpt-6.1-terra",
                    ),
                    ManagedFeaturePolicy(
                        opKey = "hoardr.value-agent",
                        label = "Value lookups",
                        usageCounter = UsageCounterPolicy(VALUE_RUNS * CALLS_PER_LOOKUP, "AI calls"),
                        defaultManagedModel = "gpt-6-luna",
                    ),
                    ManagedFeaturePolicy(
                        opKey = "hoardr.type-agent",
                        label = "Item type drafts",
                        usageCounter = UsageCounterPolicy(TYPE_DRAFTS, "drafts"),
                        defaultManagedModel = "gpt-6-luna",
                    ),
                    ManagedFeaturePolicy(
                        opKey = "hoardr.item-chat",
                        label = "Item chat messages",
                        usageCounter = UsageCounterPolicy(CHAT_MESSAGES * CALLS_PER_MESSAGE, "AI calls"),
                        defaultManagedModel = "gpt-6-luna",
                    ),
                ),
        )

    val profile =
        AppProfile(
            appId = "hoardr",
            appName = "Hoardr",
            plan = plan,
            jobs = HoardrJobs.all,
            proCopy =
                ProCopy(
                    tryItFeatures = listOf("Every item type and view", "Barcode and shelf scans", "Your own key or on-device AI"),
                    proFeatures =
                        listOf(
                            "AI with no key to set up",
                            "$PHOTO_READS photo reads a month",
                            "About $VALUE_RUNS value lookups from sold listings",
                            "$TYPE_DRAFTS item type drafts",
                        ),
                    whyPro =
                        listOf(
                            "Works the moment you install: no accounts or API keys.",
                            "Values come from sold listings the app reads, with the sources shown.",
                            "Your collection stays on your phone. Only what a job needs is sent to the AI: the photos, or an item's details and the listings being compared.",
                        ),
                    infraNote = "Powered by the TwoBits shared API, with managed OpenAI. Separate from the other TwoBits apps' Pro.",
                    spendCapNote = "Pro has a monthly usage cap. When it's reached, Pro AI pauses until next month; your key or the on-device model still work.",
                ),
            onboarding =
                listOf(
                    "Everything you own, organized" to "Snap one thing from a few sides, or a whole shelf. Hoardr names each item and fills in its details.",
                    "Values with sources" to "Estimates come from sold listings Hoardr reads, and you can see which ones.",
                    "Your way of sorting" to "Each item type has its own fields and view. Describe what you collect and Hoardr drafts a type for you to check.",
                    "Pick your AI" to "Use Hoardr Pro, your own OpenAI, Anthropic or Google key, or a free model that runs on this phone. Set it up in Settings.",
                ),
            crashCause = "on-device AI",
        )
}
