package com.twobits.pricedrop.data.research

import android.content.Context
import com.twobits.webresearch.HiddenPageLoader
import com.twobits.webresearch.LoadedPage
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Reads a store or listing page on the phone, in the hidden browser Shelf Snap's Deep research
 * uses, so any page whose price you can see in a browser can be watched (Rich, Dec 26).
 */
interface PagePriceReader {
    /** Loads [url] and reads it; null when it isn't a web address the reader can open. */
    suspend fun read(
        url: String,
        onOpen: () -> Unit = {},
    ): LoadedPage?
}

/**
 * [PagePriceReader] on a hidden WebView in the app's default browser profile, the one the research
 * browser uses: a site you sign in to there stays signed in for each check of a watched page
 * (Codex on #260). Shelf Snap keeps its reader apart instead, since it reads many sites at once.
 */
@Singleton
class WebViewPagePriceReader
    @Inject
    constructor(
        @ApplicationContext context: Context,
    ) : PagePriceReader {
        private val loader = HiddenPageLoader(context, profileName = null)

        override suspend fun read(
            url: String,
            onOpen: () -> Unit,
        ): LoadedPage? = loader.load(url, onOpen)
    }

/** A price a page showed in US dollars, or null. */
fun LoadedPage.usdPrice(): Double? {
    // A page the site says is gone can keep a price in its data; it isn't a current price (Codex on #260).
    if (gone) return null
    val data = data ?: return null
    val price = data.price?.takeIf { it > 0.0 } ?: return null
    return price.takeIf { data.currency == null || data.currency.equals("USD", ignoreCase = true) }
}

/** The `source` of a watch that follows one page: its price is read from that page. */
const val PAGE_SOURCE = "page"

/**
 * The `source` of an offer a research run read from a store's own page (Dec 30): shown under Other
 * sellers with when it was seen, kept through checks, and replaced when research reads that page again.
 */
const val RESEARCH_SOURCE = "research"
