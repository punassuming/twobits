package com.twobits.webresearch

/** Where one page in the research tray stands. */
enum class ResearchTabState {
    /** The in-app browser is loading it now. */
    READING,

    /** Read, and its own listing data gave a price. */
    PRICED,

    /** Read, but the page showed no listing price. */
    NO_PRICE,

    /**
     * After the run: read with a price, but the research neither used it nor set it aside, e.g. a
     * 49-inch TV that a search for a TV remote turned up (Rich's Dec 25 evening run).
     */
    NOT_USED,

    /** A sign-in wall, a bot check, or a page that didn't load: open it yourself. */
    NEEDS_YOU,

    /** The site says the listing is gone (sold or removed). */
    GONE,

    /** After the run: a listing the price is built from. */
    USED,

    /** After the run: a listing set aside as not this item, or not a live listing. */
    SET_ASIDE,

    /** After the run: a page you added with "Use this page". */
    ADDED,
}

/**
 * One page in the research tray: a listing Deep research opened in the in-app browser, or one
 * you added. During a run it shows what the browser is doing; afterwards, how the page counted.
 */
data class ResearchTab(
    val url: String,
    /** Display name of the marketplace, e.g. "Mercari". */
    val marketplace: String,
    val title: String = "",
    val state: ResearchTabState,
    val price: Double? = null,
    /** A short reason or detail, e.g. why it was set aside or what stopped the page. */
    val note: String? = null,
    /** After the run: the listing has a price the research found, so a tap can count it. */
    val canAdd: Boolean = false,
    /** A listing counted as another model because the item has no model saved. */
    val otherModel: Boolean = false,
    /** What kind of product the page says it is, from its listing data or breadcrumbs. */
    val category: String? = null,
    /**
     * What the page sells: "new", "used", "refurbished" or "open box". Null when the app doesn't
     * sort by condition; the tray then shows one Found group.
     */
    val condition: String? = null,
)

/** True when [condition] is anything but new: used, refurbished or open box. */
fun isSecondHand(condition: String?): Boolean = condition != null && condition.isNotBlank() && !condition.equals("new", ignoreCase = true)
