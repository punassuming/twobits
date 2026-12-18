package com.twobits.core.pro

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Locale

class ProPricingTest {
    private val fallback =
        ProPricing(
            monthlyPrice = "\$3.99",
            annualPerMonthPrice = "\$2.99",
            annualTotalPrice = "\$35.88",
            annualSavingsPercent = 25,
        )

    @Test
    fun `labels lead with the billed amounts`() {
        assertEquals("\$3.99/mo", fallback.monthlyLabel)
        assertEquals("\$35.88/yr", fallback.annualLabel)
        assertEquals("About \$2.99/mo · save 25%", fallback.annualNote)
        assertEquals("Upgrade to Pro · \$3.99/mo or \$35.88/yr", fallback.upgradeLabel)
    }

    @Test
    fun `zero saving is not shown`() {
        assertEquals("About \$2.99/mo", fallback.copy(annualSavingsPercent = 0).annualNote)
    }

    @Test
    fun `store prices are used verbatim and per month is derived`() {
        val pricing =
            ProPricing.fromStore(
                monthlyFormatted = "€4,49",
                monthlyMicros = 4_490_000,
                annualFormatted = "€39,99",
                annualMicros = 39_990_000,
                currencyCode = "EUR",
                locale = Locale.GERMANY,
            )!!
        assertEquals("€4,49", pricing.monthlyPrice)
        assertEquals("€39,99", pricing.annualTotalPrice)
        // 39.99 / 12 = 3.3325 -> "3,33 €" in German formatting.
        assertEquals(true, pricing.annualPerMonthPrice.contains("3,33"))
        // 1 - 39.99 / 53.88 = 25.8% -> 26
        assertEquals(26, pricing.annualSavingsPercent)
    }

    @Test
    fun `us store prices match the plan fallback`() {
        val pricing =
            ProPricing.fromStore("\$3.99", 3_990_000, "\$35.88", 35_880_000, "USD", Locale.US)!!
        assertEquals(fallback, pricing)
    }

    @Test
    fun `missing plan falls back`() {
        assertNull(ProPricing.fromStore(null, null, "\$35.88", 35_880_000, "USD", Locale.US))
        assertNull(ProPricing.fromStore("\$3.99", 3_990_000, "", 35_880_000, "USD", Locale.US))
        assertNull(ProPricing.fromStore("\$3.99", 0, "\$35.88", 35_880_000, "USD", Locale.US))
    }

    @Test
    fun `an annual plan dearer than twelve months shows no saving`() {
        val pricing = ProPricing.fromStore("\$1.00", 1_000_000, "\$15.00", 15_000_000, "USD", Locale.US)!!
        assertEquals(0, pricing.annualSavingsPercent)
    }
}
