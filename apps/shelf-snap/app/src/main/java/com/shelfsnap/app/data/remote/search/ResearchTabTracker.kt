package com.shelfsnap.app.data.remote.search

import com.shelfsnap.app.data.model.Platform
import com.shelfsnap.app.data.model.ResearchTab
import com.shelfsnap.app.data.model.ResearchTabState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import javax.inject.Inject
import javax.inject.Singleton

/** The live research tray for one item's run: the pages the in-app browser has open or has read. */
data class ResearchTabSession(
    val itemId: Long,
    val tabs: List<ResearchTab> = emptyList(),
)

/**
 * Keeps the research tray's pages while a Deep research run reads them, so the Market tab can
 * show the in-app browser at work (Rich, Dec 25: "I haven't seen the browser at all"). The
 * [WebViewPageReader] reports each page as it opens and when it's read; a run started for
 * another item starts a new tray. Pages read with no run started aren't kept.
 */
@Singleton
class ResearchTabTracker
    @Inject
    constructor() {
        private val _session = MutableStateFlow<ResearchTabSession?>(null)
        val session: StateFlow<ResearchTabSession?> = _session.asStateFlow()

        /** Starts an empty tray for [itemId]'s research run. */
        fun start(itemId: Long) {
            _session.value = ResearchTabSession(itemId)
        }

        /** The browser started loading [url]. */
        fun opening(url: String) {
            put(ResearchTab(url = url, marketplace = marketplaceName(url), state = ResearchTabState.READING))
        }

        /** The browser finished with [url]. */
        fun finished(
            url: String,
            title: String,
            state: ResearchTabState,
            price: Double?,
            note: String?,
        ) {
            put(ResearchTab(url = url, marketplace = marketplaceName(url), title = title, state = state, price = price, note = note))
        }

        private fun put(tab: ResearchTab) {
            _session.update { session ->
                session ?: return@update null
                val others = session.tabs.filterNot { it.url == tab.url }
                val index = session.tabs.indexOfFirst { it.url == tab.url }
                val tabs = if (index < 0) others + tab else others.toMutableList().apply { add(index, tab) }
                session.copy(tabs = tabs)
            }
        }
    }

/** The marketplace's display name for [url], e.g. "Mercari", or its host when unknown. */
internal fun marketplaceName(url: String): String =
    marketplaceHostKey(url)?.let { Platform.fromKey(it)?.displayName }
        ?: runCatching {
            java.net
                .URI(url)
                .host
                ?.removePrefix("www.")
        }.getOrNull()
        ?: "Page"

/**
 * How a page the in-app browser read stands in the tray: gone when the site said 404 or 410,
 * waiting for you when nothing came back or the page is a bot check or sign-in wall, else read
 * with or without a price.
 */
internal fun trayStateForRead(
    httpStatus: Int?,
    data: ListingPageData?,
    botCheck: String?,
): Pair<ResearchTabState, String?> =
    when {
        httpStatus == 404 || httpStatus == 410 -> ResearchTabState.GONE to "the site says it's gone (HTTP $httpStatus)"
        data == null -> ResearchTabState.NEEDS_YOU to "the page didn't load in time"
        data.price != null -> ResearchTabState.PRICED to null
        botCheck != null -> ResearchTabState.NEEDS_YOU to "shows a bot check"
        // Facebook shows a "Log in" button on a listing it shows in full (Rich's Dec 26 run): a
        // page that shows the listing's title is the listing, not a sign-in wall.
        SIGN_IN_WORDS.any { it in data.text.lowercase() } && data.text.length < SIGN_IN_PAGE_CHARS && !showsListingTitle(data.text, data.title) ->
            ResearchTabState.NEEDS_YOU to "asks you to sign in"
        httpStatus != null && httpStatus >= HTTP_ERROR -> ResearchTabState.NEEDS_YOU to "the site answered HTTP $httpStatus"
        else -> ResearchTabState.NO_PRICE to "no listing price on the page"
    }

private val SIGN_IN_WORDS = listOf("log in", "sign in", "log into", "create new account")
private const val SIGN_IN_PAGE_CHARS = 2_000
private const val HTTP_ERROR = 400
