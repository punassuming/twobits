package com.twobits.items

/**
 * The condition of a used item, on one scale for the photo-and-item apps. IRS Publication 561
 * counts donated clothing and household goods only in good used condition or better, so [POOR]
 * items are worth $0 as a gift.
 */
enum class ItemCondition(
    val wireId: String,
    val label: String,
) {
    NEW("new", "New"),
    LIKE_NEW("like_new", "Like new"),
    GOOD("good", "Good"),
    FAIR("fair", "Fair"),
    POOR("poor", "Worn"),
    ;

    /** True at good used condition or better, the IRS bar for clothing and household goods. */
    val goodUsedOrBetter: Boolean get() = this == NEW || this == LIKE_NEW || this == GOOD

    companion object {
        fun fromWireId(id: String?): ItemCondition? {
            val clean =
                id
                    ?.trim()
                    ?.lowercase()
                    ?.replace(' ', '_')
                    ?.replace('-', '_') ?: return null
            return entries.firstOrNull { it.wireId == clean || it.label.lowercase().replace(' ', '_') == clean }
                ?: when (clean) {
                    "excellent", "mint" -> LIKE_NEW
                    "very_good", "used" -> GOOD
                    "acceptable" -> FAIR
                    "worn", "damaged", "for_parts" -> POOR
                    else -> null
                }
        }
    }
}
