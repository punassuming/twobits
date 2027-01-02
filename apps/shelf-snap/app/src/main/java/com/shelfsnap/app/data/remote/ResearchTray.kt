package com.shelfsnap.app.data.remote

import com.shelfsnap.app.data.model.Citation
import com.shelfsnap.app.data.model.ComparedEstimate
import com.shelfsnap.app.data.model.MarketComp
import com.shelfsnap.app.data.model.MarketResearch
import com.shelfsnap.app.data.model.Platform
import com.shelfsnap.app.data.model.RejectedListing
import com.shelfsnap.app.data.model.RobustPriceStats
import com.shelfsnap.app.data.remote.agent.estimateFrom
import com.shelfsnap.app.data.remote.agent.perPlatformPrices
import com.shelfsnap.app.data.remote.search.marketplaceHostKey
import com.shelfsnap.app.data.remote.search.marketplaceKeyFromUrl
import com.shelfsnap.app.data.remote.search.marketplaceName
import com.twobits.webresearch.ListingPageData
import com.twobits.webresearch.ResearchTab
import com.twobits.webresearch.ResearchTabState

/**
 * The research tray after a run: every page Deep research opened, with how it counted. Built from
 * the saved result, so it stays with the research: a listing the price uses, one you added, one
 * set aside and why, one gone, one that waits for you (blocked or behind a sign-in), or one read
 * with or without a price.
 */
internal fun trayTabsFor(research: MarketResearch): List<ResearchTab> {
    val comps = research.comps.filter { it.sourceUrl.isNotBlank() }.associateBy { it.sourceUrl }
    val info = research.deepResearch
    val setAside = (info?.rejected.orEmpty() + info?.unusableMatches.orEmpty()).associateBy { it.url }
    val outcomes =
        research.debug
            ?.pageOutcomes
            .orEmpty()
            .associateBy { it.url }
    val tabs =
        outcomes.values.map { outcome ->
            val comp = comps[outcome.url]
            val aside = setAside[outcome.url]
            val title = comp?.title ?: aside?.title ?: titleFromDetail(outcome.detail).orEmpty()
            when {
                comp != null -> usedTab(comp, outcome.marketplace)
                // A listing you dropped stays one tap from coming back, even if its page said it
                // was gone, as a sold listing's page does (Codex on #258).
                aside?.reason == DROPPED_BY_YOU -> setAsideTab(outcome.url, outcome.marketplace, title, aside.reason, aside.price)
                outcome.reason?.contains("gone", ignoreCase = true) == true ->
                    ResearchTab(outcome.url, outcome.marketplace, title, ResearchTabState.GONE, note = outcome.reason)
                aside != null -> setAsideTab(outcome.url, outcome.marketplace, title, aside.reason, outcome.pagePrice ?: aside.price)
                outcome.unreadable -> ResearchTab(outcome.url, outcome.marketplace, title, ResearchTabState.NEEDS_YOU, note = outcome.reason)
                // The run is over, so a priced page that isn't a comp wasn't counted.
                outcome.pagePrice != null ->
                    ResearchTab(
                        outcome.url,
                        outcome.marketplace,
                        title,
                        ResearchTabState.NOT_USED,
                        outcome.pagePrice,
                        canAdd = canAdd(outcome.url, outcome.pagePrice),
                    )
                outcome.verified -> ResearchTab(outcome.url, outcome.marketplace, title, ResearchTabState.NO_PRICE)
                else -> ResearchTab(outcome.url, outcome.marketplace, title, ResearchTabState.SET_ASIDE, note = outcome.reason)
            }
        }
    // Every other listing the research found, so you can pick from all of them (Rich, Dec 26):
    // listings it priced from without opening, ones you added, and ones it set aside, including
    // one you dropped, which you can add back. Standard research keeps no set-aside list, so a
    // listing dropped there would vanish (Codex on #258): it shows only its opened pages and the
    // ones you added, as before.
    val unopenedComps =
        research.comps
            .filter { it.sourceUrl.isNotBlank() && it.sourceUrl !in outcomes && (info != null || it.addedByYou == true) }
            .map { usedTab(it, marketplaceName(it.sourceUrl)) }
    val unopenedAside =
        setAside.values
            .filter { it.url.isNotBlank() && it.url !in outcomes && it.url !in comps }
            .map { setAsideTab(it.url, marketplaceName(it.url), it.title, it.reason, it.price) }
    return tabs + unopenedComps + unopenedAside
}

private fun setAsideTab(
    url: String,
    marketplace: String,
    title: String,
    reason: String,
    price: Double?,
): ResearchTab =
    ResearchTab(
        url = url,
        marketplace = marketplace,
        title = title,
        state = ResearchTabState.SET_ASIDE,
        price = price,
        note = reason,
        canAdd = canAdd(url, price),
    )

/** True when a listing found with this price can join the price with a tap, without opening it. */
private fun canAdd(
    url: String,
    price: Double?,
): Boolean = price != null && price > 0.0 && cantUsePageReason(url, ListingPageData(price = price, currency = "USD")) == null

/**
 * [research] with a listing from the tray counted at the price the research found for it, as if
 * you opened it and tapped Use this page.
 */
internal fun MarketResearch.addingListing(tab: ResearchTab): MarketResearch? {
    val price = tab.price?.takeIf { tab.canAdd } ?: return null
    val aside = (deepResearch?.rejected.orEmpty() + deepResearch?.unusableMatches.orEmpty()).firstOrNull { it.url == tab.url }
    // Keep what the research proved about the listing, sold status and date (Codex on #258): a
    // listing you dropped comes back as it was; one set aside joins at the price the tray shows.
    val proven = aside?.asComp ?: return addingPage(tab.url, ListingPageData(title = tab.title, price = price, currency = "USD"))
    val comp = if (aside.reason == DROPPED_BY_YOU) proven else proven.copy(price = price, addedByYou = true, otherModel = null)
    val info =
        deepResearch?.copy(
            rejected = deepResearch.rejected.filterNot { it.url == tab.url },
            unusableMatches = deepResearch.unusableMatches?.filterNot { it.url == tab.url },
        )
    return copy(deepResearch = info).withComps(comps.filterNot { it.sourceUrl == tab.url } + comp)
}

private fun usedTab(
    comp: MarketComp,
    marketplace: String,
): ResearchTab =
    ResearchTab(
        url = comp.sourceUrl,
        marketplace = marketplace,
        title = comp.title,
        state = if (comp.addedByYou == true) ResearchTabState.ADDED else ResearchTabState.USED,
        price = comp.price,
        otherModel = comp.otherModel == true && comp.addedByYou != true,
    )

/** The page title the reader's detail line quotes, e.g. `2.3 s · "Sony Voice Remote" · …`. */
internal fun titleFromDetail(detail: String?): String? =
    detail
        ?.let { Regex("\"([^\"]+)\"").find(it)?.groupValues?.get(1) }
        ?.substringBefore(" | ")
        ?.trim()
        ?.takeIf { it.isNotBlank() }

/** Why a page can't be added with "Use this page", or null when it can. */
internal fun cantUsePageReason(
    url: String,
    data: ListingPageData?,
): String? {
    val key = marketplaceHostKey(url)
    return when {
        key == null || Platform.fromKey(key) == null -> "This page isn't on a marketplace Shelf Snap prices from."
        // A search, category or shop page can show another item's price (Codex on #256).
        marketplaceKeyFromUrl(url) == null -> "This isn't a single listing. Open the listing itself, then add it."
        data?.price == null -> "This page shows no listing price to add."
        data.currency != null && !data.currency.equals("USD", ignoreCase = true) -> "This listing isn't priced in US dollars."
        else -> null
    }
}

/**
 * [research] with the page you added from the tray: it joins the listings the price is built
 * from (in place of the same listing, if it was there), and leaves the set-aside lists.
 */
internal fun MarketResearch.addingPage(
    url: String,
    data: ListingPageData,
    now: Long = System.currentTimeMillis(),
): MarketResearch {
    val price = requireNotNull(data.price) { "a page with a price" }
    val existing = comps.firstOrNull { it.sourceUrl == url }
    // A page's own data never proves a sale (it says available or no longer available), so a
    // listing keeps the sold status the research proved, and a new one counts as an asking price.
    val sold = existing?.sold == true
    val comp =
        MarketComp(
            platformKey = marketplaceHostKey(url).orEmpty(),
            title = data.title?.takeIf { it.isNotBlank() } ?: existing?.title ?: marketplaceName(url),
            price = price,
            sold = sold,
            date = existing?.date ?: if (sold) "Sold" else "Active",
            sourceUrl = url,
            condition = data.condition ?: existing?.condition,
            currency = data.currency ?: "USD",
            soldAtEpoch = existing?.soldAtEpoch,
            observedAtEpoch = now,
            addedByYou = true,
        )
    val kept = comps.filterNot { it.sourceUrl == url }
    val info =
        deepResearch?.copy(
            rejected = deepResearch.rejected.filterNot { it.url == url },
            unusableMatches = deepResearch.unusableMatches?.filterNot { it.url == url },
        )
    return copy(deepResearch = info).withComps(kept + comp)
}

/** [research] without the listing at [url]: it moves to the set-aside list, as dropped by you. */
internal fun MarketResearch.droppingPage(url: String): MarketResearch {
    val dropped = comps.firstOrNull { it.sourceUrl == url } ?: return this
    val info =
        deepResearch?.copy(
            rejected =
                deepResearch.rejected.filterNot { it.url == url } +
                    RejectedListing(title = dropped.title, url = url, platformKey = dropped.platformKey, reason = DROPPED_BY_YOU, price = dropped.price, asComp = dropped),
        )
    return copy(deepResearch = info).withComps(comps.filterNot { it.sourceUrl == url })
}

/** The reason a listing you dropped from the tray shows. */
internal const val DROPPED_BY_YOU = "You dropped it from the price"

/**
 * [research] priced again from [comps] the way Deep research prices: the median of the sold comps
 * (all comps when none sold), their middle half as the range, each platform's own median, and
 * confidence from the comp count alone, since you checked these listings yourself.
 */
internal fun MarketResearch.withComps(comps: List<MarketComp>): MarketResearch {
    val pricing = RobustPriceStats.of(comps.filter { it.sold }.map { it.price }) ?: RobustPriceStats.of(comps.map { it.price })
    return copy(
        comps = comps,
        suggestedPrices = perPlatformPrices(comps),
        averageSoldPrice = pricing?.median ?: 0.0,
        lowPrice = pricing?.low ?: 0.0,
        highPrice = pricing?.high ?: 0.0,
        confidencePercent = confidenceFromComps(comps, modelConfidence = FULL_CONFIDENCE),
        citations = comps.filter { it.sourceUrl.isNotBlank() }.map { Citation(label = it.title, url = it.sourceUrl) }.take(MAX_TRAY_CITATIONS),
        soldDataUnavailable = comps.isNotEmpty() && comps.none { it.sold } && soldDataUnavailable,
        deepResearch =
            deepResearch?.copy(
                variantRange = if (comps.isEmpty()) deepResearch.variantRange else null,
                // Once a listing is added from the tray it prices the item; the similar listings
                // stay beside it, minus the one that became a match.
                compared =
                    deepResearch.compared
                        ?.let { compared ->
                            val used = comps.map { it.sourceUrl }.toSet()
                            val left = compared.listings.filter { it.url !in used }
                            val estimate = estimateFrom(left)
                            ComparedEstimate(left, estimate?.first, estimate?.second, estimate?.third)
                        }?.takeIf { it.listings.isNotEmpty() },
            ),
    )
}

private const val FULL_CONFIDENCE = 100
private const val MAX_TRAY_CITATIONS = 8
