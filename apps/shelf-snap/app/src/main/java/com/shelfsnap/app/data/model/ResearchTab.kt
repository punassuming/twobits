package com.shelfsnap.app.data.model

/** Where one page in the research tray stands. */
enum class ResearchTabState {
    /** The in-app browser is loading it now. */
    READING,

    /** Read, and its own listing data gave a price. */
    PRICED,

    /** Read, but the page showed no listing price. */
    NO_PRICE,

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
)
