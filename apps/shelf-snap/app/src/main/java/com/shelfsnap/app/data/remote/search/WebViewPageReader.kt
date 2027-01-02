package com.shelfsnap.app.data.remote.search

import android.content.Context
import com.twobits.webresearch.HiddenPageLoader
import com.twobits.webresearch.LISTING_EXTRACT_SCRIPT
import com.twobits.webresearch.PageLink
import com.twobits.webresearch.toReaderText
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Reads a listing page in a hidden WebView on the phone, the "In-app browser" page reader.
 *
 * Cloud readers like Jina are blocked by eBay, Mercari and OfferUp (8 of 13 pages on the Dec 24
 * Sony remote run). This loads the page the way the phone's browser would, from the user's own
 * connection, then reads its structured listing data and visible text ([LISTING_EXTRACT_SCRIPT]).
 * It only reads: no clicks, typing or sign-in.
 *
 * Limits that keep it polite and within a phone's means: at most [MAX_LIVE_PAGES] pages at once,
 * [SAME_HOST_GAP_MS] between pages on one site, [PAGE_TIMEOUT_MS] a page, and every WebView is
 * destroyed once read. Pages leave their own domain only by redirect within it.
 *
 * eBay pages are read here like any other marketplace's, on Rich's word after hearing the terms
 * risk (Dec 26): a page that loads in the phone's browser is used. Nothing gets past a bot check
 * or block page; one shows in the tray as needing you.
 */
@Singleton
class WebViewPageReader
    @Inject
    constructor(
        @ApplicationContext context: Context,
        private val tray: ResearchTabTracker,
    ) : PageReaderService {
        private val loader = HiddenPageLoader(context, READER_PROFILE)
        private val diagnoses = ConcurrentHashMap<String, String>()

        override fun lastDiagnosis(pageUrl: String): String? = diagnoses[pageUrl]

        override suspend fun read(
            pageUrl: String,
            apiKey: String,
            maxChars: Int,
        ): String? {
            val page =
                loader.load(pageUrl) { tray.opening(pageUrl) }
                    ?: return null.also { diagnoses[pageUrl] = "not a web address it can open" }
            diagnoses[pageUrl] = page.diagnosis
            val (state, note) = page.trayState
            tray.finished(pageUrl, page.data?.title.orEmpty(), state, page.data?.price, note)
            val text = page.data?.toReaderText(maxChars)?.takeIf { it.isNotBlank() }
            // A listing the site says is gone (Mercari answers HTTP 410 "Not Available") isn't
            // a live listing, though the page has text: say so in words the listing check knows.
            return if (page.gone) goneListingText(page.httpStatus ?: 0) else text
        }

        /**
         * Opens a marketplace's own search page and returns its links with their words, or null
         * when the page didn't open, showed a check or an error, or showed nothing readable.
         */
        suspend fun searchPageLinks(pageUrl: String): List<PageLink>? {
            val page =
                loader.load(pageUrl) { tray.opening(pageUrl) }
                    ?: return null.also { diagnoses[pageUrl] = "not a web address it can open" }
            diagnoses[pageUrl] = page.diagnosis
            val (state, note) = page.trayState
            tray.finished(pageUrl, page.data?.title.orEmpty(), state, null, note)
            if (page.botCheck != null || (page.httpStatus ?: 0) >= HTTP_ERROR) return null
            return page.data?.links
        }

        private companion object {
            const val READER_PROFILE = "shelfsnap-research-reader"
            const val HTTP_ERROR = 400
        }
    }

/**
 * The reader text for a listing the site says is gone. It starts with [GONE_LISTING_MARK], which the
 * listing check sets aside as a dead listing rather than as a blocked page.
 */
internal fun goneListingText(status: Int): String = "$GONE_LISTING_MARK the site answered HTTP $status (page not found), so it was sold or removed."

/** Starts the reader text of a listing the site says is gone. */
const val GONE_LISTING_MARK = "This listing is gone:"

/** Stands in for a reader key when the in-app browser is the reader: it needs none. */
const val IN_APP_READER_KEY = "in-app-browser"
