package com.twobits.pricedrop.data.research

import com.twobits.pricedrop.data.model.DiscountType
import com.twobits.pricedrop.data.model.WatchedProduct
import java.net.URI
import java.net.URLEncoder

/**
 * Common coupon sites the app reads in its hidden browser, by a link it builds itself, instead of
 * a coupon service (Rich, Dec 29: "Search only for common sites and how we can pass url search to
 * them"). DealNews and Slickdeals deal posts name the item and its code; Goodshop's store page
 * lists codes for a store. CouponFollow, Coupons.com and Honey hide codes behind a click or list
 * deals only, so they aren't read. Every code found is unverified.
 */
enum class CouponSite(
    val key: String,
    val label: String,
    /** A code from a search by product is about that product; a store page's codes are store-wide. */
    val byProduct: Boolean,
    val confidence: Double,
) {
    DEALNEWS("dealnews", "DealNews", byProduct = true, confidence = 0.5),
    SLICKDEALS("slickdeals", "Slickdeals", byProduct = true, confidence = 0.5),
    GOODSHOP("goodshop", "Goodshop", byProduct = false, confidence = 0.3),
    ;

    /** The coupon's `source`: kept apart from manual codes and from search-result promotions. */
    val source: String get() = "$SITE_SOURCE_PREFIX$key"
}

/** Coupons read from a [CouponSite] have a `source` starting with this. */
const val SITE_SOURCE_PREFIX = "site:"

/** A coupon site's page to read for one product. */
data class CouponSitePage(
    val site: CouponSite,
    val url: String,
)

/** A code a coupon site's page showed, with the words around it. */
data class SiteCode(
    val site: CouponSite,
    val code: String,
    val context: String,
    val discountType: DiscountType,
    val discountValue: Double,
) {
    /** The words around the code, cut short for the coupon card; the checks read the whole line (Codex on #266). */
    val shortContext: String get() = context.take(MAX_CONTEXT_CHARS)
}

/** The pages to read for [product]: a product search on DealNews and Slickdeals, and the store's Goodshop page. */
fun couponSitePages(
    product: WatchedProduct,
    query: String = product.title,
): List<CouponSitePage> {
    val search = couponSearchTerms(product, query)
    val pages = mutableListOf<CouponSitePage>()
    if (search.isNotBlank()) {
        val q = URLEncoder.encode(search, Charsets.UTF_8.name())
        pages += CouponSitePage(CouponSite.DEALNEWS, "https://www.dealnews.com/search?q=$q")
        pages += CouponSitePage(CouponSite.SLICKDEALS, "https://slickdeals.net/newsearch.php?q=$q&searcharea=deals&searchin=first")
    }
    storeKey(product)?.let { pages += CouponSitePage(CouponSite.GOODSHOP, "https://www.goodshop.com/coupons/$it") }
    return pages
}

/** Brand and model when the product has a model, else the first words of its title. */
internal fun couponSearchTerms(
    product: WatchedProduct,
    query: String,
): String {
    val model = product.model.trim()
    if (model.isNotEmpty()) {
        val brand = product.brand.trim()
        return if (brand.isEmpty() || model.contains(brand, ignoreCase = true)) model else "$brand $model"
    }
    return query
        .ifBlank { product.title }
        .split(Regex("\\s+"))
        .filter { it.isNotBlank() }
        .take(MAX_SEARCH_WORDS)
        .joinToString(" ")
}

/**
 * The store the product is watched at, as Goodshop names its pages: the product page's domain
 * (bestbuy.com), or the seller's name as a slug (best-buy) when there is no page.
 */
fun storeKey(product: WatchedProduct): String? {
    val host =
        runCatching { URI(product.productUrl.trim()).host }
            .getOrNull()
            ?.lowercase()
            ?.removePrefix("www.")
            ?.removePrefix("m.")
            ?.removePrefix("smile.")
    if (!host.isNullOrBlank() && host.contains('.')) return host
    val seller =
        product.seller
            .lowercase()
            .replace(Regex("[^a-z0-9]+"), "-")
            .trim('-')
    return seller.ifBlank { null }
}

/**
 * The codes [text] (a page's visible text) shows: a code named in a sentence ("with code SAVE20",
 * "promo code: SAVE20"), or a code on a line of its own beside a "Show coupon code" button. Codes
 * from a product search are kept only when their line names the product; codes from a store page
 * are dropped when their line names another store. At most [MAX_CODES_PER_PAGE].
 */
fun codesOnPage(
    site: CouponSite,
    text: String,
    product: WatchedProduct,
    store: String? = storeKey(product),
): List<SiteCode> {
    val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
    val found = mutableListOf<SiteCode>()
    lines.forEachIndexed { i, line ->
        val inSentence = CODE_IN_SENTENCE.findAll(line).map { it.groupValues[1] }.filter(::looksLikeCode)
        inSentence.forEach { found += siteCode(site, it, line) }
        if (looksLikeCode(line) && lines.drop(i + 1).take(2).any { REVEAL_BUTTON.containsMatchIn(it) }) {
            val context = lines.take(i).lastOrNull { !looksLikeCode(it) && !REVEAL_BUTTON.containsMatchIn(it) }.orEmpty()
            found += siteCode(site, line, context)
        }
    }
    // Filter first: an unrelated deal listing the same code mustn't hide a matching one (Codex on #266).
    return found
        .filter { if (site.byProduct) namesProduct(it.context, product) else !namesAnotherStore(it.context, store, product) }
        .distinctBy { it.code }
        .take(MAX_CODES_PER_PAGE)
}

private fun siteCode(
    site: CouponSite,
    code: String,
    context: String,
): SiteCode {
    val percent =
        PERCENT_OFF
            .find(context)
            ?.groupValues
            ?.get(1)
            ?.toDoubleOrNull()
    val fixed =
        DOLLARS_OFF
            .find(context)
            ?.groupValues
            ?.get(1)
            ?.replace(",", "")
            ?.toDoubleOrNull()
    val (type, value) =
        when {
            percent != null && percent in 1.0..MAX_PERCENT -> DiscountType.PERCENT to percent
            fixed != null && fixed > 0 -> DiscountType.FIXED to fixed
            else -> DiscountType.UNKNOWN to 0.0
        }
    return SiteCode(site, code, context, type, value)
}

/** Capitals and digits, 4 to 20 long, with a letter, and not a plain word like FREE or SHIPPING. */
internal fun looksLikeCode(token: String): Boolean =
    token.length in MIN_CODE_CHARS..MAX_CODE_CHARS &&
        CODE_TOKEN.matches(token) &&
        token.any { it.isLetter() } &&
        token !in NOT_CODES

/** The line names the product: its model when it has one, else at least two words of its title. */
internal fun namesProduct(
    context: String,
    product: WatchedProduct,
): Boolean {
    val line = context.lowercase()
    // With a known model, only that model counts: a deal for the XM4 shares every title word
    // with the XM5 (Codex on #266). Compared without spaces and dashes, so WH1000XM5 matches.
    val model = alnum(product.model)
    if (model.length >= MIN_MODEL_CHARS) return alnum(context).contains(model)
    val words = significantWords(product.title)
    if (words.isEmpty()) return false
    val shared = words.count { Regex("\\b${Regex.escape(it)}\\b").containsMatchIn(line) }
    return shared >= minOf(2, words.size)
}

/** The line says "at" some store other than [store], like "30% off at T-Mobile" on a Best Buy page. */
internal fun namesAnotherStore(
    context: String,
    store: String?,
    product: WatchedProduct,
): Boolean {
    val match = AT_STORE.find(context) ?: return false
    val named = match.groupValues[1].lowercase().replace(Regex("[^a-z0-9]"), "")
    if (named.isEmpty()) return false
    val ours =
        listOfNotNull(store, product.seller)
            .map { it.lowercase().substringBefore('.').replace(Regex("[^a-z0-9]"), "") }
            .filter { it.isNotEmpty() }
    return ours.none { it.startsWith(named) || named.startsWith(it) }
}

private fun alnum(text: String): String = text.lowercase().replace(Regex("[^a-z0-9]"), "")

private fun significantWords(title: String): List<String> =
    title
        .lowercase()
        .split(Regex("[^a-z0-9]+"))
        .filter { it.length >= 3 && it !in TITLE_STOP_WORDS }
        .distinct()

private val CODE_IN_SENTENCE = Regex("""(?i:\b(?:promo|coupon|discount|offer)?\s*code)\s*[:"“]?\s*([A-Z0-9][A-Z0-9-]{3,19})\b""")
private val CODE_TOKEN = Regex("[A-Z0-9][A-Z0-9-]*[A-Z0-9]")
private val REVEAL_BUTTON = Regex("(?i)\\b(show|copy|get|reveal)( coupon)? code\\b")
private val PERCENT_OFF = Regex("(?i)(\\d{1,2})\\s?%\\s?off")
private val DOLLARS_OFF = Regex("(?i)\\$\\s?(\\d[\\d,]*(?:\\.\\d{2})?)\\s?off")
private val AT_STORE = Regex("""\bat\s+([A-Z][\w&.-]*)""")
private val NOT_CODES =
    setOf("CODE", "CODES", "COUPON", "PROMO", "FREE", "SHIPPING", "SALE", "DEAL", "DEALS", "OFFER", "SAVE", "WITH", "NONE", "NEEDED", "REQUIRED", "BELOW", "HERE", "EXPIRED", "VERIFIED", "ONLY", "TODAY")
private val TITLE_STOP_WORDS = setOf("the", "and", "for", "with", "new", "pack", "inch", "black", "white")

private const val MAX_SEARCH_WORDS = 6
private const val MAX_CODES_PER_PAGE = 5
private const val MAX_CONTEXT_CHARS = 140
private const val MIN_CODE_CHARS = 4
private const val MAX_CODE_CHARS = 20
private const val MIN_MODEL_CHARS = 3
private const val MAX_PERCENT = 90.0
