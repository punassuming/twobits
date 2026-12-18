package com.twobits.core.pro

import java.text.NumberFormat
import java.util.Currency
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Client-side mirror of the managed-Pro limits enforced by the TwoBits worker. These types exist
 * for display and pre-flight UX only (e.g. "9 of 100 used", greying out a feature before the
 * worker would 429). The worker (`twobits-worker/worker.js`) remains the single source of truth
 * for hard enforcement — these numbers must be kept in lockstep with it, but the app never trusts
 * them for security.
 *
 * Deliberately free of any billing/RevenueCat dependency: an [AppPlan] is keyed by the same
 * `proEntitlementId` string that `shared/billing` uses, and the app layer joins the two.
 */
data class AppPlan(
    /** App identity sent as `X-TwoBits-App` (e.g. "scrybe", "shelfsnap", "pricedrop"). */
    val appId: String,
    /** RevenueCat entitlement id; joins to `BillingConfig.proEntitlementId`. */
    val proEntitlementId: String,
    /** Human-readable monthly managed-spend cap, for display (mirrors the worker budget). */
    val monthlySpendCapUsd: Double,
    /** Display prices for the Pro subscription — the one place each app's Pro price is defined. */
    val pricing: ProPricing,
    val features: List<ManagedFeaturePolicy>,
) {
    fun feature(opKey: String): ManagedFeaturePolicy? = features.firstOrNull { it.opKey == opKey }
}

/**
 * Display prices for an app's Pro subscription. The values in each app's plan are the fallback
 * labels, shown only until Google Play's own prices load (see [fromStore]); Play, via RevenueCat,
 * remains the source of truth for what the user is actually charged and in which currency.
 *
 * Billed amounts lead: the monthly plan as a monthly price and the annual plan as its yearly
 * total. The per-month equivalent of the annual plan is only ever shown beside that total, as
 * Google Play's subscription policy asks.
 *
 * Sizing rule: the annual per-month price, net of Google Play's 15% fee, must exceed the app's
 * [AppPlan.monthlySpendCapUsd] with margin, so a Pro user maxing out managed usage is never a loss.
 */
data class ProPricing(
    /** Formatted monthly-plan price, e.g. "$3.99". */
    val monthlyPrice: String,
    /** Formatted annual-plan price expressed per month, e.g. "$2.99". Secondary to the total. */
    val annualPerMonthPrice: String,
    /** Formatted annual-plan total billed once a year, e.g. "$35.88". */
    val annualTotalPrice: String,
    /** Saving of the annual plan versus twelve monthly payments, as a whole percentage; 0 hides it. */
    val annualSavingsPercent: Int,
) {
    /** "$3.99/mo" */
    val monthlyLabel: String get() = "$monthlyPrice/mo"

    /** "$35.88/yr", the amount the annual plan bills. */
    val annualLabel: String get() = "$annualTotalPrice/yr"

    /** "$2.99/mo" */
    val annualPerMonthLabel: String get() = "$annualPerMonthPrice/mo"

    /** "About $2.99/mo · save 25%", shown under the annual total. */
    val annualNote: String
        get() =
            if (annualSavingsPercent > 0) {
                "About $annualPerMonthLabel · save $annualSavingsPercent%"
            } else {
                "About $annualPerMonthLabel"
            }

    /** Settings upgrade card label, e.g. "Upgrade to Pro · $3.99/mo or $35.88/yr". */
    val upgradeLabel: String get() = "Upgrade to Pro · $monthlyLabel or $annualLabel"

    companion object {
        private const val MICROS_PER_UNIT = 1_000_000.0
        private const val MONTHS_PER_YEAR = 12
        private const val PERCENT = 100

        /**
         * Builds display prices from the store's own products, so each country sees its own
         * currency and Play's real price. [monthlyFormatted] and [annualFormatted] are the store's
         * formatted prices, used verbatim; the micros amounts and [currencyCode] (ISO 4217) are
         * only used to work out the per-month equivalent and the saving.
         *
         * Returns null when either plan is missing, so callers fall back to the plan defaults.
         */
        @Suppress("LongParameterList")
        fun fromStore(
            monthlyFormatted: String?,
            monthlyMicros: Long?,
            annualFormatted: String?,
            annualMicros: Long?,
            currencyCode: String?,
            locale: Locale = Locale.getDefault(),
        ): ProPricing? {
            if (monthlyFormatted.isNullOrBlank() || annualFormatted.isNullOrBlank()) return null
            if (monthlyMicros == null || annualMicros == null || monthlyMicros <= 0 || annualMicros <= 0) return null
            val perMonth = annualMicros / MICROS_PER_UNIT / MONTHS_PER_YEAR
            val perMonthFormatted =
                runCatching {
                    NumberFormat
                        .getCurrencyInstance(locale)
                        .apply {
                            if (!currencyCode.isNullOrBlank()) currency = Currency.getInstance(currencyCode)
                        }.format(perMonth)
                }.getOrNull() ?: return null
            val twelveMonthly = monthlyMicros.toDouble() * MONTHS_PER_YEAR
            val savings = ((1.0 - annualMicros / twelveMonthly) * PERCENT).roundToInt().coerceAtLeast(0)
            return ProPricing(
                monthlyPrice = monthlyFormatted,
                annualPerMonthPrice = perMonthFormatted,
                annualTotalPrice = annualFormatted,
                annualSavingsPercent = savings,
            )
        }
    }
}

/**
 * Per-feature managed policy. [opKey] matches the worker's `<app>.<op>` operation key so client
 * and worker limits can be diffed.
 */
data class ManagedFeaturePolicy(
    val opKey: String,
    val label: String,
    /** Monthly call/usage allowance; null means uncounted (only the dollar cap applies). */
    val usageCounter: UsageCounterPolicy? = null,
    /** Model the worker assigns by default for this op (for display). */
    val defaultManagedModel: String? = null,
    /** Models the worker accepts for this op; empty means "worker dictates, client cannot pick". */
    val allowedModels: List<String> = emptyList(),
    /** Background-poll throttle for background features (e.g. PriceDrop tracking). */
    val backgroundPoll: BackgroundPollPolicy? = null,
    /** Per-minute rate limit, if any. */
    val rateLimit: RateLimitPolicy? = null,
)

data class UsageCounterPolicy(
    val monthlyLimit: Int,
    val unitLabel: String,
)

data class BackgroundPollPolicy(
    val minIntervalMinutes: Int,
    val maxPerDay: Int,
)

data class RateLimitPolicy(
    val maxPerMinute: Int,
)

/**
 * Canonical, in-memory vocabulary for how an AI feature executes. Persisted formats differ per app
 * and are NOT migrated — each app adapts at its store boundary. [LOCAL] is only valid for apps that
 * ship a real on-device implementation; PriceDrop's adapter never emits it.
 */
enum class ExecutionMode {
    LOCAL,
    BYOK,
    PRO,
    OFF,
    ;

    /**
     * Lowercase on-disk form (`"local"`/`"byok"`/`"pro"`/`"off"`). Exists so an app's persisted
     * storage format can match [ExecutionMode] exactly instead of keeping its own duplicate enum
     * just to get a lowercase string — see [fromStorageKey].
     */
    val storageKey: String get() = name.lowercase()

    companion object {
        /** Inverse of [storageKey]; unrecognized/null values fall back to [OFF]. */
        fun fromStorageKey(key: String?): ExecutionMode = entries.firstOrNull { it.storageKey == key } ?: OFF
    }
}
