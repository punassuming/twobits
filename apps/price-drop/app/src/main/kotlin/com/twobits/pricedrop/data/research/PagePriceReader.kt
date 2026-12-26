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

/** [PagePriceReader] on a hidden WebView, in a browser profile of PriceDrop's own. */
@Singleton
class WebViewPagePriceReader
    @Inject
    constructor(
        @ApplicationContext context: Context,
    ) : PagePriceReader {
        private val loader = HiddenPageLoader(context, PROFILE)

        override suspend fun read(
            url: String,
            onOpen: () -> Unit,
        ): LoadedPage? = loader.load(url, onOpen)

        private companion object {
            const val PROFILE = "pricedrop-research-reader"
        }
    }

/** A price a page showed in US dollars, or null. */
fun LoadedPage.usdPrice(): Double? {
    val data = data ?: return null
    val price = data.price?.takeIf { it > 0.0 } ?: return null
    return price.takeIf { data.currency == null || data.currency.equals("USD", ignoreCase = true) }
}

/** The `source` of a watch that follows one page: its price is read from that page. */
const val PAGE_SOURCE = "page"
