package com.twobits.pricedrop.data.provider

import com.twobits.core.pro.ExecutionMode
import org.junit.Assert.assertEquals
import org.junit.Test

class ProviderModesTest {
    @Test
    fun `a saved key turns a search service on whatever mode is stored`() {
        assertEquals(ExecutionMode.BYOK, effectiveProviderMode(PriceDropProvider.SHOPPING, stored = null, hasKey = true))
        assertEquals(ExecutionMode.BYOK, effectiveProviderMode(PriceDropProvider.SERPER, stored = "off", hasKey = true))
        assertEquals(ExecutionMode.BYOK, effectiveProviderMode(PriceDropProvider.WEB_SEARCH, stored = "pro", hasKey = true))
    }

    @Test
    fun `with no key a service is off unless Pro was stored`() {
        assertEquals(ExecutionMode.OFF, effectiveProviderMode(PriceDropProvider.SHOPPING, stored = null, hasKey = false))
        assertEquals(ExecutionMode.OFF, effectiveProviderMode(PriceDropProvider.SERPER, stored = "byok", hasKey = false))
        assertEquals(ExecutionMode.PRO, effectiveProviderMode(PriceDropProvider.OPENAI, stored = "pro", hasKey = false))
    }

    @Test
    fun `Rainforest keeps the source chosen in AI configuration and follows the key only when none was chosen`() {
        assertEquals(ExecutionMode.OFF, effectiveProviderMode(PriceDropProvider.RAINFOREST, stored = "off", hasKey = true))
        assertEquals(ExecutionMode.PRO, effectiveProviderMode(PriceDropProvider.RAINFOREST, stored = "pro", hasKey = true))
        assertEquals(ExecutionMode.BYOK, effectiveProviderMode(PriceDropProvider.RAINFOREST, stored = null, hasKey = true))
        assertEquals(ExecutionMode.OFF, effectiveProviderMode(PriceDropProvider.RAINFOREST, stored = null, hasKey = false))
    }

    @Test
    fun `saving a key turns on every feature that uses the service`() {
        assertEquals(listOf(AiFeature.SEARCH), featuresServedBy(PriceDropProvider.SHOPPING))
        assertEquals(listOf(AiFeature.SEARCH), featuresServedBy(PriceDropProvider.SERPER))
        assertEquals(listOf(AiFeature.SEARCH, AiFeature.ASK), featuresServedBy(PriceDropProvider.WEB_SEARCH))
        assertEquals(emptyList<AiFeature>(), featuresServedBy(PriceDropProvider.RAINFOREST))
    }
}
