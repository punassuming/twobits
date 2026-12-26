package com.shelfsnap.app.data.remote.search

import com.shelfsnap.app.data.model.Platform
import com.twobits.webresearch.ResearchTab
import com.twobits.webresearch.ResearchTabState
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
