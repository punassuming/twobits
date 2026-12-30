package com.twobits.pricedrop.data.research

import com.twobits.pricedrop.data.model.WatchedProduct
import java.net.URI
import java.net.URLDecoder

/**
 * The store's own page behind [raw]: a Google redirect (`google.com/url?url=…`, `/aclk?…adurl=…`)
 * unwrapped to the address it leads to; any other address unchanged.
 */
fun storePageUrl(raw: String): String {
    val uri = runCatching { URI(raw.trim()) }.getOrNull() ?: return raw.trim()
    if (!isSearchEngineHost(uri.host)) return raw.trim()
    val query = uri.rawQuery ?: return raw.trim()
    val params =
        query.split('&').mapNotNull { part ->
            val key = part.substringBefore('=', "")
            val value = part.substringAfter('=', "")
            if (key.isEmpty() || value.isEmpty()) null else key to runCatching { URLDecoder.decode(value, Charsets.UTF_8.name()) }.getOrNull()
        }
    return REDIRECT_PARAMS
        .firstNotNullOfOrNull { name -> params.firstOrNull { it.first == name }?.second?.takeIf { it.startsWith("http") } }
        ?.takeUnless { isSearchEnginePage(it) }
        ?: raw.trim()
}

/**
 * A search engine's own page (Google Shopping, a Google search, a redirect that couldn't be
 * unwrapped): it lists stores but shows no store's price, so it isn't a page to read or watch.
 * Rich's Dec 29 AirPods run read 10 such pages as if they were listings.
 */
fun isSearchEnginePage(url: String): Boolean = isSearchEngineHost(runCatching { URI(url.trim()).host }.getOrNull())

private fun isSearchEngineHost(host: String?): Boolean {
    val h = host?.lowercase()?.removePrefix("www.") ?: return false
    return SEARCH_ENGINE_HOSTS.any { h == it || h.endsWith(".$it") } || GOOGLE_HOST.matches(h)
}

/**
 * True when a page's title is about [product]: it names the product's model, part number or an
 * approved equivalent, or shares at least
 * two of its title's words ("Apple AirPods Pro 3" for "Airpod Pro Gen 3", not "RIDGID Pro Gear
 * System"), and no number that differs from the product's ("AirPods Pro 2" for a Pro 3). A
 * title with nothing to compare, or a product with fewer than two words, passes.
 */
fun titleIsAboutProduct(
    title: String?,
    product: WatchedProduct,
): Boolean {
    val pageTitle = title?.trim().orEmpty()
    if (pageTitle.isEmpty()) return true
    // The product's model, part number or an approved equivalent in the title settles it (Codex on #267).
    val identifiers = (listOf(product.model, product.manufacturerPartNumber) + product.equivalentPartNumbers.split(',')).map { alnum(it) }
    if (identifiers.any { it.length >= MIN_MODEL_CHARS && alnum(pageTitle).contains(it) }) return true
    val wanted = wordsOf(product.title)
    if (wanted.size < 2) return true
    val have = wordsOf(pageTitle).toSet()
    // A different number in the title is another generation or size: "AirPods Pro 2" for a Pro 3.
    // "3rd" counts as 3; a year like 2025 says nothing about the generation (Codex on #267).
    val wantedNumbers = wanted.filter { it.all(Char::isDigit) && !isYear(it) }.toSet()
    val pageNumbers = have.filter { it.all(Char::isDigit) && !isYear(it) }.toSet()
    if (wantedNumbers.isNotEmpty() && pageNumbers.isNotEmpty() && wantedNumbers.none { it in pageNumbers }) return false
    // A model-like word counts when the page has it with other punctuation: "WH-1000XM5" in a
    // title that writes "WH1000XM5" (Codex on #267).
    val pageAlnum = alnum(pageTitle)
    return wanted.count { word -> word in have || (word.any(Char::isDigit) && word.any(Char::isLetter) && pageAlnum.contains(word)) } >= 2
}

/** Lower-case words of three or more letters or digits, with a plural's final s dropped. */
internal fun wordsOf(text: String): List<String> =
    text
        .lowercase()
        .split(Regex("[^a-z0-9]+"))
        .map { ORDINAL.matchEntire(it)?.groupValues?.get(1) ?: it }
        .filter { it.length >= MIN_WORD_CHARS || it.any(Char::isDigit) }
        .filter { it !in STOP_WORDS }
        .map { if (it.length > MIN_WORD_CHARS && it.endsWith('s') && !it.endsWith("ss")) it.dropLast(1) else it }
        .distinct()

private fun isYear(number: String): Boolean = number.length == YEAR_DIGITS && number.toInt() in FIRST_YEAR..LAST_YEAR

private fun alnum(text: String): String = text.lowercase().replace(Regex("[^a-z0-9]"), "")

private val REDIRECT_PARAMS = listOf("url", "q", "adurl", "u")
private val SEARCH_ENGINE_HOSTS = listOf("bing.com", "duckduckgo.com", "search.yahoo.com", "googleadservices.com", "doubleclick.net")
private val GOOGLE_HOST = Regex("""(.+\.)?google\.[a-z.]+""")
private val STOP_WORDS = setOf("the", "and", "for", "with", "new", "gen", "generation", "pack", "inch", "black", "white", "edition")
private const val MIN_MODEL_CHARS = 3
private const val MIN_WORD_CHARS = 3
private const val YEAR_DIGITS = 4
private const val FIRST_YEAR = 1990
private const val LAST_YEAR = 2099
private val ORDINAL = Regex("""(\d+)(st|nd|rd|th)""")
