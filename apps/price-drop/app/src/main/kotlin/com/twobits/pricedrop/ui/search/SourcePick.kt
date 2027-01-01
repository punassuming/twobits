package com.twobits.pricedrop.ui.search

import com.twobits.pricedrop.data.model.CONDITION_NEW
import com.twobits.pricedrop.data.model.WatchedProduct
import com.twobits.pricedrop.data.repository.PickedSource
import com.twobits.pricedrop.ui.product.storeKey
import com.twobits.webresearch.ResearchTab
import com.twobits.webresearch.ResearchTabState
import com.twobits.webresearch.isSecondHand

/** How many new sellers start ticked: the cheapest that showed a price (Dec 30 decision). */
internal const val DEFAULT_TICKS = 3

/**
 * One place that may sell the item, on the pick-and-pin screen: the page as the app's browser
 * read it, the price the search card gave (only a lead, since cards often show a member or bundle
 * price), and whether you ticked it.
 */
data class PickRow(
    val tab: ResearchTab,
    val leadPrice: Double? = null,
    val ticked: Boolean = false,
) {
    val url: String get() = tab.url
}

/**
 * The pick-and-pin screen after a search or a pasted link (Dec 30 plan, section 2): a row for each
 * place that sells [item], filled in while the app's browser reads the pages. [pastedUrl] is the
 * page you pasted, which stays ticked.
 */
data class SourcePick(
    val item: WatchedProduct,
    val rows: List<PickRow> = emptyList(),
    val searching: Boolean = true,
    /** True once you've ticked or unticked a row: the default ticks then stop moving. */
    val touched: Boolean = false,
    val pastedUrl: String? = null,
    val message: String? = null,
    /**
     * Stores you ticked in the search results whose page the search didn't give, by store key:
     * the cheapest priced page found for each is ticked once read (Codex on #275).
     */
    val wantedStores: Set<String> = emptySet(),
    /**
     * Pages you ticked in the search results that haven't been read yet: each is ticked once its
     * page shows this item's price, never before, so nothing unread can be tracked (Codex on #275).
     */
    val wantedUrls: Set<String> = emptySet(),
) {
    val reading: Boolean get() = searching || rows.any { it.tab.state == ResearchTabState.READING }
    val ticked: List<PickRow> get() = rows.filter { it.ticked }

    /** Rows that sell this item new, cheapest page price first; rows still reading or unpriced follow. */
    val sellers: List<PickRow>
        get() = rows.filter { it.tab.state != ResearchTabState.SET_ASIDE && !isSecondHand(it.tab.condition) }.sortedWith(sellerOrder)

    /** Used, refurbished and open box rows for this item, in a group of their own, cheapest first. */
    val usedSellers: List<PickRow>
        get() = rows.filter { it.tab.state != ResearchTabState.SET_ASIDE && isSecondHand(it.tab.condition) }.sortedWith(sellerOrder)

    /** Pages for other products, accessories or bundles, each with its reason. */
    val setAside: List<PickRow> get() = rows.filter { it.tab.state == ResearchTabState.SET_ASIDE }

    val readCount: Int get() = rows.count { it.tab.state != ResearchTabState.READING }
}

private val sellerOrder =
    compareBy<PickRow>({
        if (it.tab.price != null) {
            0
        } else if (it.tab.state == ResearchTabState.READING) {
            1
        } else {
            2
        }
    })
        .thenBy { it.tab.price ?: it.leadPrice ?: Double.MAX_VALUE }

/** Whether a row can be ticked: a page that showed this item's price, or the page you pasted. */
internal fun SourcePick.canTick(row: PickRow): Boolean = row.url == pastedUrl || (row.tab.price != null && row.tab.state != ResearchTabState.SET_ASIDE)

/**
 * The rows that start ticked: the page you pasted, or after a search the cheapest [DEFAULT_TICKS]
 * stores whose own page showed a price, one page per store.
 */
internal fun defaultTicks(pick: SourcePick): Set<String> {
    pick.pastedUrl?.let { return setOf(it) }
    // Used rows start unticked (Dec 30 plan, section 2).
    return pick.rows
        .filter { it.tab.state == ResearchTabState.PRICED && it.tab.price != null && !isSecondHand(it.tab.condition) }
        .sortedBy { it.tab.price }
        .distinctBy { it.tab.marketplace }
        .take(DEFAULT_TICKS)
        .map { it.url }
        .toSet()
}

/** [pick] with its default ticks applied, unless you've already chosen. */
internal fun withDefaultTicks(pick: SourcePick): SourcePick {
    if (pick.touched) return pick
    val ticks = defaultTicks(pick)
    return pick.copy(rows = pick.rows.map { it.copy(ticked = it.url in ticks) })
}

/** [pick] with the row at [url] ticked or unticked by you. */
internal fun toggled(
    pick: SourcePick,
    url: String,
): SourcePick =
    pick.copy(
        touched = true,
        rows = pick.rows.map { if (it.url == url && pick.canTick(it)) it.copy(ticked = !it.ticked) else it },
    )

/** [pick] with the rows for [urls] added, each once, waiting to be read. */
internal fun withPages(
    pick: SourcePick,
    urls: List<Pair<String, Double?>>,
    siteOf: (String) -> String,
): SourcePick {
    val known = pick.rows.map { it.url }.toMutableSet()
    val added =
        urls.mapNotNull { (url, lead) ->
            if (!known.add(url)) return@mapNotNull null
            PickRow(ResearchTab(url, siteOf(url), state = ResearchTabState.READING), leadPrice = lead)
        }
    return pick.copy(rows = pick.rows + added)
}

/** [pick] with the read page [tab] in its row, keeping its lead price and tick, then the default ticks. */
internal fun withRead(
    pick: SourcePick,
    tab: ResearchTab,
): SourcePick {
    val rows =
        pick.rows.map { row ->
            if (row.url != tab.url) return@map row
            val read = row.copy(tab = tab)
            // A page that turned out to be another product, or showed no price, can't stay ticked.
            read.copy(ticked = (row.ticked || row.url in pick.wantedUrls) && pick.canTick(read))
        }
    return withWantedStores(withDefaultTicks(pick.copy(rows = rows, wantedUrls = pick.wantedUrls - tab.url)))
}

/**
 * Ticks the cheapest priced page of each store you asked for that has no ticked page yet, once
 * the store search is done and none of that store's pages is still being read.
 */
internal fun withWantedStores(pick: SourcePick): SourcePick {
    if (pick.wantedStores.isEmpty() || pick.searching) return pick
    val tickedStores = pick.ticked.map { storeKey(it.tab.marketplace) }.toSet()
    val stillReading =
        pick.rows
            .filter { it.tab.state == ResearchTabState.READING }
            .map { storeKey(it.tab.marketplace) }
            .toSet()
    val toTick =
        pick.wantedStores
            .filter { it !in tickedStores && it !in stillReading }
            .mapNotNull { store ->
                pick.rows
                    .filter { storeKey(it.tab.marketplace) == store && pick.canTick(it) }
                    .minByOrNull { it.tab.price ?: Double.MAX_VALUE }
                    ?.url
            }.toSet()
    if (toTick.isEmpty()) return pick
    // Each store is ticked once; if you then untick its page, it stays unticked (Codex on #275).
    val done =
        pick.rows
            .filter { it.url in toTick }
            .map { storeKey(it.tab.marketplace) }
            .toSet()
    return pick.copy(
        rows = pick.rows.map { if (it.url in toTick) it.copy(ticked = true) else it },
        wantedStores = pick.wantedStores - done,
    )
}

/** The ticked pages to pin, each with the price its page showed (0 when none). */
internal fun pinnedSources(pick: SourcePick): List<PickedSource> = pick.ticked.map { it.picked() }

/** The other pages that showed this item's price, saved as found sources to pin later. */
internal fun foundSources(pick: SourcePick): List<PickedSource> =
    pick.rows
        .filter { !it.ticked && it.tab.state == ResearchTabState.PRICED && it.tab.price != null }
        .map { it.picked() }

private fun PickRow.picked() = PickedSource(url, tab.price ?: 0.0, tab.condition ?: CONDITION_NEW)

/** The screen's progress line: "Model MFHP4LL/A · read 14 of 18 pages". */
internal fun pickProgress(pick: SourcePick): String {
    val model = pick.item.model.ifBlank { pick.item.manufacturerPartNumber }
    val pages =
        when {
            pick.searching && pick.rows.isEmpty() -> "searching the stores…"
            pick.reading -> "read ${pick.readCount} of ${pick.rows.size} pages"
            else -> if (pick.rows.size == 1) "read 1 page" else "read ${pick.rows.size} pages"
        }
    return if (model.isBlank()) pages.replaceFirstChar { it.uppercase() } else "Model $model · $pages"
}

/** The track button's words: "Track 3 sources". */
internal fun trackLabel(count: Int): String =
    when (count) {
        0 -> "Tick a source to track"
        1 -> "Track 1 source"
        else -> "Track $count sources"
    }
