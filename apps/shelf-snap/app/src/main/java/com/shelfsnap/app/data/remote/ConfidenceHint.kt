package com.shelfsnap.app.data.remote

import com.shelfsnap.app.data.model.MarketResearch

/** What would raise a research's confidence, shown under it. */
sealed interface ConfidenceHint {
    /** No model is saved, so the comps span several models: picking one narrows them. */
    data object PickModel : ConfidenceHint

    /** Only asking prices were found, which caps confidence at [ceiling]. */
    data class NoSoldPrices(
        val ceiling: Int,
    ) : ConfidenceHint
}

/**
 * The one thing most likely to raise [research]'s confidence, or null when it's already high or
 * nothing the seller can do would change it. Rich's Dec 27 run showed 37% with nothing saying why.
 */
internal fun confidenceHint(
    research: MarketResearch,
    itemHasModel: Boolean,
): ConfidenceHint? {
    if (research.comps.isEmpty() || research.confidencePercent >= HIGH_CONFIDENCE) return null
    val info = research.deepResearch
    // Only when "Which one is yours?" shows, which takes two models or more (Codex on #263).
    if (!itemHasModel &&
        info != null &&
        info.fallbackReason == null &&
        research.comps.any { it.otherModel == true } &&
        candidateModels(info, research.comps.map { it.title }).size >= MIN_PICKER_MODELS
    ) {
        return ConfidenceHint.PickModel
    }
    if (research.comps.none { it.sold }) return ConfidenceHint.NoSoldPrices(confidenceCeiling(research.comps))
    return null
}

private const val HIGH_CONFIDENCE = 70

/** The fewest models "Which one is yours?" shows. */
internal const val MIN_PICKER_MODELS = 2
