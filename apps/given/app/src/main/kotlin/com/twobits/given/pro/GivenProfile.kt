package com.twobits.given.pro

import com.twobits.appkit.AiJob
import com.twobits.appkit.AppProfile
import com.twobits.appkit.ProCopy
import com.twobits.core.pro.AppPlan
import com.twobits.core.pro.ManagedFeaturePolicy
import com.twobits.core.pro.ProPricing
import com.twobits.core.pro.UsageCounterPolicy

/** Given's AI jobs, by the operation names the TwoBits worker uses (`given.<op>`). */
object GivenJobs {
    const val ITEM_READ = "item-read"
    const val RECEIPT_READ = "receipt-read"
    const val ITEM_CHAT = "item-chat"
    const val SELL_VALUE = "sell-value"

    val all =
        listOf(
            AiJob(ITEM_READ, "Read donations", "Names what's in a photo of your donations, or a scanned list, with thrift-store values.", usesImages = true),
            AiJob(RECEIPT_READ, "Read receipts", "Reads the charity, date and items off a donation receipt for you to check.", usesImages = true),
            AiJob(ITEM_CHAT, "Item chat", "Writes what you tell it about a donated item into its name, kind, condition and value, with undo."),
            AiJob(SELL_VALUE, "Check what it sells for", "While decluttering, reads sold listings on the web to show what an item resells for, with the listings it used."),
        )
}

/**
 * Client-side mirror of Given's managed-Pro limits. Kept in step with the worker's USAGE_LIMITS for
 * `given.*`; the worker remains the source of truth. Prices are placeholders until the Play listing.
 */
object GivenPlan {
    const val PHOTO_READS = 150
    const val RECEIPT_READS = 60
    const val CHAT_MESSAGES = 100
    const val SELL_CHECKS = 40

    /** The worker counts model calls: a chat message is up to 4, a resale check up to 7. */
    const val CALLS_PER_MESSAGE = 4
    const val CALLS_PER_CHECK = 7

    val plan =
        AppPlan(
            appId = "given",
            proEntitlementId = "given_pro",
            monthlySpendCapUsd = 1.50,
            pricing =
                ProPricing(
                    monthlyPrice = "\$2.99",
                    annualPerMonthPrice = "\$1.99",
                    annualTotalPrice = "\$23.88",
                    annualSavingsPercent = 33,
                ),
            features =
                listOf(
                    ManagedFeaturePolicy(
                        opKey = "given.item-read",
                        label = "Donation reads",
                        usageCounter = UsageCounterPolicy(PHOTO_READS, "photos"),
                        defaultManagedModel = "gpt-6.1-terra",
                    ),
                    ManagedFeaturePolicy(
                        opKey = "given.receipt-read",
                        label = "Receipt reads",
                        usageCounter = UsageCounterPolicy(RECEIPT_READS, "receipts"),
                        defaultManagedModel = "gpt-6.1-terra",
                    ),
                    ManagedFeaturePolicy(
                        opKey = "given.item-chat",
                        label = "Item chat messages",
                        usageCounter = UsageCounterPolicy(CHAT_MESSAGES * CALLS_PER_MESSAGE, "AI calls"),
                        defaultManagedModel = "gpt-6-luna",
                    ),
                    ManagedFeaturePolicy(
                        opKey = "given.sell-value",
                        label = "Resale checks",
                        usageCounter = UsageCounterPolicy(SELL_CHECKS * CALLS_PER_CHECK, "AI calls"),
                        defaultManagedModel = "gpt-6-luna",
                    ),
                ),
        )

    val profile =
        AppProfile(
            appId = "given",
            appName = "Given",
            plan = plan,
            jobs = GivenJobs.all,
            proCopy =
                ProCopy(
                    tryItFeatures = listOf("Every drop-off and cash gift", "Barcode scans and the year-end report", "Your own key or on-device AI"),
                    proFeatures =
                        listOf(
                            "AI with no key to set up",
                            "$PHOTO_READS donation photo reads a month",
                            "$RECEIPT_READS receipt reads a month",
                        ),
                    whyPro =
                        listOf(
                            "Works the moment you install: no accounts or API keys.",
                            "Values use thrift-store prices, the ones IRS Publication 561 points to.",
                            "Your gifts stay on your phone. Only the photos, receipts and scanned item names being read are sent to the AI.",
                        ),
                    infraNote = "Powered by the TwoBits shared API, with managed OpenAI. Separate from the other TwoBits apps' Pro.",
                    spendCapNote = "Pro has a monthly usage cap. When it's reached, Pro AI pauses until next month; your key or the on-device model still work.",
                ),
            onboarding =
                listOf(
                    "Every gift, ready for tax time" to "Log each drop-off and cash gift as you give, and Given builds your year-end itemized report.",
                    "Snap a bag, or scan barcodes" to "Photograph what you're giving, or scan books and discs, and Given lists each item at a thrift-store value.",
                    "Receipts that match" to "Scan the charity's receipt and Given checks its name and date against the drop-off.",
                    "Pick your AI" to "Use Given Pro, your own OpenAI, Anthropic or Google key, or a free model that runs on this phone. Set it up in Settings.",
                ),
            crashCause = "on-device AI",
        )
}
