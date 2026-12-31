package com.twobits.agent.research

/**
 * [url] without the tracking tags that search engines and ads add to a link (Google's `srsltid`,
 * `utm_*`, click ids and the like). Google gives the same listing a different `srsltid` in each
 * search, so without this one listing counted as two (Rich's Dec 29 Shelf Snap run counted a
 * Poshmark listing twice) and its page was opened twice. Every other part of the address is kept
 * as it is. Shared by every research run, so each app counts a page once.
 */
fun stripTrackingParams(url: String): String {
    val queryStart = url.indexOf('?')
    if (queryStart < 0) return url
    val fragmentStart = url.indexOf('#').let { if (it < 0) url.length else it }
    if (fragmentStart < queryStart) return url
    val parts = url.substring(queryStart + 1, fragmentStart).split('&').filter { it.isNotEmpty() }
    val kept = parts.filterNot { isTrackingParam(it.substringBefore('=')) }
    if (kept.size == parts.size) return url
    val query = if (kept.isEmpty()) "" else "?" + kept.joinToString("&")
    return url.substring(0, queryStart) + query + url.substring(fragmentStart)
}

private fun isTrackingParam(name: String): Boolean {
    val key = name.lowercase()
    return key in TRACKING_PARAMS || key.startsWith("utm_")
}

private val TRACKING_PARAMS =
    setOf(
        "srsltid",
        "gclid",
        "gclsrc",
        "gbraid",
        "wbraid",
        "dclid",
        "fbclid",
        "msclkid",
        "yclid",
        "igshid",
        "mc_cid",
        "mc_eid",
        "_gl",
        "_trkparms",
        "_trksid",
        // Store and affiliate tags that say where a click came from, not which item it is: the
        // same Walmart listing came back from two searches with different ones (Rich, Dec 31).
        "athbdg",
        "athcpid",
        "athpgid",
        "athznid",
        "athieid",
        "athstid",
        "athancid",
        "athena",
        "athasid",
        "athwpid",
        "ref",
        "ref_",
        "irclickid",
        "irgwc",
        "clickid",
        "ascsubtag",
        "affid",
        "intcmp",
        "cmpid",
        "from",
    )
