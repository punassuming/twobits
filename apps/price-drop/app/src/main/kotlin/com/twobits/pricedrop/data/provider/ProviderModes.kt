package com.twobits.pricedrop.data.provider

import com.twobits.core.pro.ExecutionMode

/**
 * The mode a provider runs in, from what is stored and whether a key is saved.
 *
 * Settings has no control for a provider's own mode: you save a key and switch the provider on
 * for a feature. Routing still asks for BYOK, and a provider with no stored mode read as OFF, so
 * a saved SearchAPI.io key was never used and search said no service was set up (Rich, Dec 29).
 * So a saved key means BYOK for every provider whose mode nothing in the app sets.
 *
 * Rainforest is the exception: its mode is Price checking's source in AI configuration, where Off
 * and Pro are real choices, so a stored mode wins and only an unset one follows the key.
 */
internal fun effectiveProviderMode(
    provider: PriceDropProvider,
    stored: String?,
    hasKey: Boolean,
): ExecutionMode {
    val storedMode = stored?.let { ExecutionMode.fromStorageKey(it) }
    if (provider == PriceDropProvider.RAINFOREST) {
        return storedMode ?: if (hasKey) ExecutionMode.BYOK else ExecutionMode.OFF
    }
    return when {
        hasKey -> ExecutionMode.BYOK
        storedMode == ExecutionMode.PRO -> ExecutionMode.PRO
        else -> ExecutionMode.OFF
    }
}

/** The features a provider's switch turns on when its key is saved: every feature that lists it. */
internal fun featuresServedBy(provider: PriceDropProvider): List<AiFeature> = if (provider == PriceDropProvider.RAINFOREST) emptyList() else AiFeature.entries.filter { provider in it.providers }
