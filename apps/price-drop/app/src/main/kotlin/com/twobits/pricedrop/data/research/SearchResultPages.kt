package com.twobits.pricedrop.data.research

import com.twobits.agent.research.stripTrackingParams
import com.twobits.pricedrop.data.model.WatchedProduct
import com.twobits.webresearch.ListingPageData
import java.net.URI
import java.net.URLDecoder

/**
 * The store's own page behind [raw]: a Google redirect (`google.com/url?url=…`, `/aclk?…adurl=…`)
 * unwrapped to the address it leads to, without the tracking tags searches and ads add, so one
 * page found by two searches counts once (Rich, Dec 31: walmart.com listed twice). Any other part
 * of the address is kept.
 */
fun storePageUrl(raw: String): String = stripTrackingParams(unwrapRedirect(raw))

private fun unwrapRedirect(raw: String): String {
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
    if (madeForProduct(pageTitle, product)) return false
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

/** Whether a read page is the tracked item, and if not, why, in a few words for the tray. */
data class PageVerdict(
    val isProduct: Boolean,
    val reason: String? = null,
)

/**
 * Whether a page is [product], judged by what each is (Rich, Dec 31: no list of accessory words,
 * since you may track an accessory yourself).
 *
 * The page's own codes settle it first: a barcode or maker's part number that matches the item's
 * is the item, and one that differs is another product or version. Without codes to compare, a
 * page "for" the item ("Case for Sony WH-1000XM6") is something made for it, unless the item is
 * itself made for something; then the title check as before.
 */
fun pageVerdict(
    title: String?,
    data: ListingPageData?,
    product: WatchedProduct,
): PageVerdict {
    val myBarcodes = listOf(product.gtin, product.upc, product.ean).map(::barcode).filter { it.length >= MIN_BARCODE_DIGITS }.toSet()
    val myParts = partNumbersOf(product)
    val pageBarcode = data?.gtin?.let(::barcode)?.takeIf { it.length >= MIN_BARCODE_DIGITS }
    val pageParts = listOfNotNull(data?.mpn, data?.model).map { alnum(it) }.filter { it.length >= MIN_PART_CHARS }
    val pageSku = data?.sku?.let { alnum(it) }?.takeIf { it.length >= MIN_PART_CHARS }

    fun partMatches(
        a: String,
        b: String,
    ) = a.contains(b) || b.contains(a)
    // A barcode is the most exact code: one that differs rules the page out even when the model
    // matches, since a colour or size of one model has its own barcode (Codex on #275).
    return when {
        pageBarcode != null && pageBarcode in myBarcodes -> PageVerdict(true, "same barcode")
        pageBarcode != null && myBarcodes.isNotEmpty() -> PageVerdict(false, "its barcode isn't this item's: another product or version")
        pageParts.any { page -> myParts.any { partMatches(page, it) } } -> PageVerdict(true, "same part number")
        pageSku != null && myParts.any { partMatches(pageSku, it) } -> PageVerdict(true, "same part number")
        pageParts.isNotEmpty() && myParts.isNotEmpty() -> PageVerdict(false, "its part number (${data?.mpn ?: data?.model}) isn't this item's")
        madeForProduct(title?.trim().orEmpty(), product) -> PageVerdict(false, "made for this item, not the item itself")
        titleIsAboutProduct(title, product) -> PageVerdict(true)
        else -> PageVerdict(false, "another product")
    }
}

/**
 * True when [title] names something made for [product] rather than the product: the item's words
 * come after "for", "compatible with", "fits" or "works with", and not before. An item that is
 * itself made for something ("Case for …") is compared as it is, so tracking an accessory works.
 */
internal fun madeForProduct(
    title: String,
    product: WatchedProduct,
): Boolean {
    if (RELATION.containsMatchIn(" ${product.title} ")) return false
    val padded = " $title "
    val relation = RELATION.find(padded) ?: return false
    val before = padded.substring(0, relation.range.first)
    val after = padded.substring(relation.range.last + 1)
    val parts = partNumbersOf(product)
    val wanted = wordsOf(product.title)

    fun mentions(text: String): Int {
        val have = wordsOf(text).toSet()
        val joined = alnum(text)
        return wanted.count { it in have } + parts.count { joined.contains(it) } * 2
    }
    return mentions(after) >= 2 && mentions(before) < 2
}

private fun partNumbersOf(product: WatchedProduct): List<String> =
    (listOf(product.model, product.manufacturerPartNumber) + product.equivalentPartNumbers.split(','))
        .map { alnum(it) }
        .filter { it.length >= MIN_PART_CHARS }

private fun barcode(code: String?): String = code.orEmpty().filter(Char::isDigit).trimStart('0')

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
private const val MIN_PART_CHARS = 4
private const val MIN_BARCODE_DIGITS = 7
private val RELATION = Regex("""\s(?:for|compatible with|fits|works with)\s""", RegexOption.IGNORE_CASE)
private const val MIN_WORD_CHARS = 3
private const val YEAR_DIGITS = 4
private const val FIRST_YEAR = 1990
private const val LAST_YEAR = 2099
private val ORDINAL = Regex("""(\d+)(st|nd|rd|th)""")
