package com.twobits.pricedrop.data.model

/**
 * Where an offer stands as one of an item's sources (Dec 30 plan, "track items, not pages").
 * A store search's own offers have no state: each check replaces them.
 */
object SourceState {
    /** You ticked it: each check reads its page. */
    const val PINNED = "pinned"

    /** Research saw it: shown under Sources, not checked, until you pin or dismiss it. */
    const val FOUND = "found"

    /** You dismissed it: hidden, and never offered again for this item. */
    const val DISMISSED = "dismissed"
}

/** What an offer sells: new for now; used listings come with the used-prices phase. */
const val CONDITION_NEW = "new"
