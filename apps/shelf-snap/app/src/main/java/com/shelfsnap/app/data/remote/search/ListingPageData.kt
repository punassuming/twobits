package com.shelfsnap.app.data.remote.search

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.util.Locale

/*
 * What the in-app browser pulls out of a listing page, and the reader text built from it.
 *
 * Most listing pages describe their item for search engines in structured data: a schema.org
 * Product or Offer in a JSON-LD script, and Open Graph or product meta tags. That data carries the
 * price as a number, so it can be read without guessing from the page's words. Which of these
 * Mercari, OfferUp and Facebook pages carry when opened in a phone's WebView isn't checked yet;
 * the phone run with the in-app browser answers it.
 */

/** A listing as its page describes it. Any field the page doesn't give is null. */
data class ListingPageData(
    val title: String? = null,
    val price: Double? = null,
    val currency: String? = null,
    val condition: String? = null,
    /** "sold" or "available" when the page says so. */
    val availability: String? = null,
    val text: String = "",
)

/**
 * A few words on what a page held, for Debug info: its title, how much listing data it carried
 * and the price it gave, e.g. `"Sony RMF-TX520U" · 2 JSON-LD, 1 product · price $18.00 · 1,830 chars`.
 */
fun describeListingPage(json: String): String {
    val root =
        runCatching {
            val parsed = JsonParser.parseString(json)
            if (parsed.isJsonPrimitive) JsonParser.parseString(parsed.asString).asJsonObject else parsed.asJsonObject
        }.getOrNull() ?: return "the page gave nothing back"
    root.get("error").stringOrNull()?.let { return "the page's script failed" }
    val scripts = runCatching { root.getAsJsonArray("jsonld").size() }.getOrDefault(0)
    val products = runCatching { root.getAsJsonArray("jsonld").mapNotNull { it.stringOrNull() }.sumOf { products(it).size } }.getOrDefault(0)
    val data = parseListingPage(json)
    val title =
        root
            .get("title")
            .stringOrNull()
            .orEmpty()
            .trim()
            .take(DIAG_TITLE_CHARS)
    val textChars =
        root
            .get("text")
            .stringOrNull()
            .orEmpty()
            .trim()
            .length
    val price =
        data.price?.let {
            val shown = String.format(Locale.US, "%.2f", it)
            if (data.currency == null || data.currency.equals("USD", ignoreCase = true)) "price \$$shown" else "price $shown ${data.currency}"
        } ?: "no listing price"
    // With no price, what follows the title in the page text, so a phone run shows where a price
    // that's on the page sits (Facebook pages showed none on Dec 25).
    val underTitle =
        if (data.price == null) {
            linesUnderTitle(root.get("text").stringOrNull().orEmpty(), data.title)
                ?.joinToString(" / ")
                ?.take(DIAG_UNDER_TITLE_CHARS)
                ?.let { "under the title: \"$it\"" }
                ?: "the title isn't a line in the page text"
        } else {
            null
        }
    return listOfNotNull(
        title.takeIf { it.isNotBlank() }?.let { "\"$it\"" },
        "$scripts JSON-LD, $products product${if (products == 1) "" else "s"}",
        price,
        underTitle,
        "$textChars chars",
    ).joinToString(" · ")
}

private const val DIAG_TITLE_CHARS = 60
private const val DIAG_UNDER_TITLE_CHARS = 80

/**
 * Reads the JSON that [LISTING_EXTRACT_SCRIPT] returns from a page: `title`, `jsonld` (each JSON-LD
 * script's text), `meta` (meta tags by property or name) and `text` (the page's visible text).
 * Never throws; a page with none of it gives an empty [ListingPageData].
 */
fun parseListingPage(json: String): ListingPageData =
    // A page's own data can take any shape; one odd page never fails the research run.
    runCatching { parseListingPageOrThrow(json) }.getOrElse { ListingPageData() }

private fun parseListingPageOrThrow(json: String): ListingPageData {
    val root = runCatching { JsonParser.parseString(json) }.getOrNull()
    val obj =
        when {
            root == null -> return ListingPageData()
            // evaluateJavascript hands back a JSON string literal holding the JSON.
            root.isJsonPrimitive -> runCatching { JsonParser.parseString(root.asString).asJsonObject }.getOrNull()
            root.isJsonObject -> root.asJsonObject
            else -> null
        } ?: return ListingPageData()
    val meta =
        obj
            .getAsJsonObject("meta")
            ?.entrySet()
            ?.associate { it.key.lowercase() to it.value.stringOrNull().orEmpty() }
            .orEmpty()
    val offers =
        obj
            .getAsJsonArray("jsonld")
            .orEmpty()
            .mapNotNull { it.stringOrNull() }
            .flatMap { script -> runCatching { products(script) }.getOrDefault(emptyList()) }
    // The first Product is the listing itself; later ones are usually "you may also like"
    // items, so their prices are never borrowed for this listing.
    val product = offers.firstOrNull()
    // twitter:data1 holds any fact ("128 GB"); it counts only when its label says price and
    // its value is a dollar amount.
    val twitterPrice =
        meta["twitter:data1"]
            ?.takeIf { meta["twitter:label1"].orEmpty().contains("price", ignoreCase = true) && it.trim().startsWith("$") }
            ?.let(::priceNumber)
    val metaPrice =
        listOf("product:price:amount", "og:price:amount", "itemprop:price")
            .firstNotNullOfOrNull { key -> meta[key]?.let(::priceNumber) } ?: twitterPrice
    val title = product?.title ?: meta["og:title"]?.takeIf { it.isNotBlank() } ?: obj.get("title").stringOrNull()
    val text = obj.get("text").stringOrNull().orEmpty()
    // A page whose own offers disagree on price gets no price from its meta tags either.
    val structuredPrice = product?.price ?: metaPrice.takeUnless { product?.ambiguousPrice == true }
    // No structured price and no offers at all: the dollar line under the listing's title.
    val textPrice = if (structuredPrice == null && offers.isEmpty()) priceUnderTitle(text, title) else null
    return ListingPageData(
        title = title,
        price = structuredPrice ?: textPrice,
        currency =
            if (structuredPrice == null && textPrice != null) {
                "USD"
            } else {
                product?.currency ?: meta["product:price:currency"] ?: meta["og:price:currency"] ?: meta["itemprop:pricecurrency"]?.ifBlank { null }
            },
        condition = product?.condition,
        availability = product?.availability,
        text = text,
    )
}

/**
 * The price a listing page shows on the line right under its title, for pages with no structured
 * listing data. Facebook Marketplace pages carry no JSON-LD or price meta tags, so the hidden
 * reader logged "no listing price" for them on Dec 25, though the page shows the price under the
 * title when you open it (Rich's 1.34.11 run).
 *
 * Strict on purpose, so a "you may also like" price is never taken: the line must be a dollar
 * amount and nothing else, and sit right under the listing's title (or one line lower), or right
 * above Facebook's "Listed … in …" line. A price cut shows the new price and the struck old one on
 * one line ("$8$10" on Rich's Dec 26 run); the first counts when the second is higher.
 */
internal fun priceUnderTitle(
    text: String,
    title: String?,
): Double? =
    linesUnderTitle(text, title)
        ?.firstNotNullOfOrNull(::listingPriceLine)
        ?: priceAboveListedLine(text)

/** The price a line shows when it is only a price, or a price cut with the old price after it. */
private fun listingPriceLine(line: String): Double? {
    LONE_DOLLAR_LINE.matchEntire(line)?.let { return amount(it.groupValues[1]) }
    val cut = PRICE_CUT_LINE.matchEntire(line) ?: return null
    val now = amount(cut.groupValues[1]) ?: return null
    val was = amount(cut.groupValues[2]) ?: return null
    return now.takeIf { was > now }
}

private fun amount(digits: String): Double? = digits.replace(",", "").toDoubleOrNull()?.takeIf { it > 0.0 }

/**
 * Facebook Marketplace shows the price right above "Listed last Sunday in Gulfport, MS". The
 * first such pair on the page is the listing's own; a related listing never has that line.
 */
private fun priceAboveListedLine(text: String): Double? {
    val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
    val at = lines.indexOfFirst { LISTED_LINE.containsMatchIn(it) }
    if (at < 1) return null
    return listingPriceLine(lines[at - 1])
}

/** True when the page text shows the listing's title on a line of its own: the listing is there. */
internal fun showsListingTitle(
    text: String,
    title: String?,
): Boolean = linesUnderTitle(text, title) != null

/**
 * The [LINES_UNDER_TITLE] non-blank lines after the line that is the listing's title, or null.
 * The page's title often says more than the heading on the page ("Sony remote - Home Audio &
 * Video Systems - Gulfport, Mississippi | Facebook Marketplace"), so the heading only has to be
 * the start of it.
 */
private fun linesUnderTitle(
    text: String,
    title: String?,
): List<String>? {
    val name = title?.let(::listingName)?.takeIf { it.length >= MIN_TITLE_CHARS } ?: return null
    val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
    val at =
        lines.indexOfFirst { line ->
            line.equals(name, ignoreCase = true) || (line.length >= MIN_TITLE_CHARS && name.startsWith("$line - ", ignoreCase = true))
        }
    if (at < 0) return null
    return lines.drop(at + 1).take(LINES_UNDER_TITLE)
}

/** The listing's own name from a page title: "Marketplace - Sony remote | Facebook" -> "Sony remote". */
private fun listingName(title: String): String =
    title
        .substringBefore(" | ")
        .removePrefix("Marketplace - ")
        .removePrefix("Marketplace – ")
        .trim()

private const val DOLLARS = """\$(\d{1,3}(?:,\d{3})*(?:\.\d{2})?|\d+(?:\.\d{2})?)"""
private val LONE_DOLLAR_LINE = Regex(DOLLARS)
private val PRICE_CUT_LINE = Regex(DOLLARS + """\s*(?:·\s*)?""" + DOLLARS)
private val LISTED_LINE = Regex("""^Listed\b.*\bin\b""", RegexOption.IGNORE_CASE)
private const val LINES_UNDER_TITLE = 2
private const val MIN_TITLE_CHARS = 8

/**
 * The page as reader text: the structured facts first, in lines the rest of research already reads
 * ("Price: $18.00", "Condition: Used"), then the page's own text, cut to [maxChars].
 */
fun ListingPageData.toReaderText(maxChars: Int): String {
    val usd = currency == null || currency.equals("USD", ignoreCase = true)
    val head =
        listOfNotNull(
            title?.let { "Title: $it" },
            price?.takeIf { usd }?.let { "Price: $${String.format(Locale.US, "%.2f", it)} $PAGE_DATA_MARK" },
            price?.takeIf { !usd }?.let { "Price: ${String.format(Locale.US, "%.2f", it)} $currency $PAGE_DATA_MARK" },
            condition?.let { "Condition: $it" },
            availability?.let { "Status: $it" },
        )
    return (head + text.trim()).filter { it.isNotBlank() }.joinToString("\n").take(maxChars)
}

/** The price a page's structured data gave, from reader text built by [toReaderText]; US dollars only. */
fun pageDataPrice(readerText: String): Double? =
    PAGE_DATA_PRICE
        .find(readerText)
        ?.groupValues
        ?.get(1)
        ?.toDoubleOrNull()
        ?.takeIf { it > 0.0 }

private const val PAGE_DATA_MARK = "(from the page's listing data)"
private val PAGE_DATA_PRICE = Regex("""Price: \$(\d+(?:\.\d{1,2})?) \(from the page's listing data\)""")

private data class ProductOffer(
    val title: String?,
    val price: Double?,
    val currency: String?,
    val condition: String?,
    val availability: String?,
    /** The listing's own offers gave prices that disagree (several offers, a range): no price. */
    val ambiguousPrice: Boolean = false,
)

/** Every Product (or bare Offer) in one JSON-LD script, including inside `@graph` and arrays. */
private fun products(script: String): List<ProductOffer> {
    val root = runCatching { JsonParser.parseString(script) }.getOrNull() ?: return emptyList()
    val found = mutableListOf<ProductOffer>()

    fun visit(
        element: JsonElement?,
        depth: Int,
    ) {
        if (element == null || depth > MAX_JSONLD_DEPTH) return
        when {
            element.isJsonArray -> element.asJsonArray.forEach { visit(it, depth + 1) }
            element.isJsonObject -> {
                val obj = element.asJsonObject
                val types = typesOf(obj)
                when {
                    "product" in types || "individualproduct" in types || "vehicle" in types -> found.add(productOf(obj))
                    "offer" in types && obj.has("price") -> found.add(offerOnly(obj))
                    else -> {
                        visit(obj.get("@graph"), depth + 1)
                        visit(obj.get("mainEntity"), depth + 1)
                        visit(obj.get("itemOffered"), depth + 1)
                    }
                }
            }
        }
    }
    visit(root, 0)
    return found
}

private fun productOf(obj: JsonObject): ProductOffer {
    val offers = obj.get("offers")?.takeUnless { it.isJsonNull }
    val offer = firstOffer(offers)
    val specs = offer?.get("priceSpecification")
    val ambiguous =
        offer?.has(AMBIGUOUS_PRICE) == true ||
            // An AggregateOffer whose low and high differ.
            (offer == null && offers != null && offers.isJsonObject) ||
            (offer != null && priceOf(offer) == null && specs != null && specs.isJsonArray && specs.asJsonArray.size() > 1)
    return ProductOffer(
        ambiguousPrice = ambiguous,
        title = obj.get("name").stringOrNull()?.takeIf { it.isNotBlank() },
        price = offer?.let { priceOf(it) }?.first,
        currency = offer?.let { priceOf(it) }?.second,
        condition = conditionWord(obj.get("itemCondition").stringOrNull() ?: offer?.get("itemCondition").stringOrNull()),
        availability = availabilityWord(offer?.get("availability").stringOrNull()),
    )
}

private fun offerOnly(obj: JsonObject): ProductOffer =
    ProductOffer(
        title = obj.get("name").stringOrNull(),
        price = priceOf(obj)?.first,
        currency = priceOf(obj)?.second,
        condition = conditionWord(obj.get("itemCondition").stringOrNull()),
        availability = availabilityWord(obj.get("availability").stringOrNull()),
    )

/** `offers` can be one Offer, a list, or an AggregateOffer with a single price. */
private fun firstOffer(element: JsonElement?): JsonObject? =
    when {
        element == null -> null
        element.isJsonArray -> {
            // Several offers at different prices (sizes, bundles) give no one listing price.
            val offers = element.asJsonArray.mapNotNull { firstOffer(it) }
            val prices = offers.mapNotNull { priceOf(it)?.first }.distinct()
            when {
                prices.size > 1 ->
                    offers.firstOrNull()?.deepCopy()?.apply {
                        NO_PRICE_KEYS.forEach { remove(it) }
                        addProperty(AMBIGUOUS_PRICE, true)
                    }
                else -> offers.firstOrNull { priceOf(it) != null } ?: offers.firstOrNull()
            }
        }
        element.isJsonObject -> {
            val obj = element.asJsonObject
            if ("aggregateoffer" in typesOf(obj)) {
                // A range of prices isn't this listing's price, unless low and high agree.
                obj.takeIf { priceNumber(it.get("lowPrice").stringOrNull()) == priceNumber(it.get("highPrice").stringOrNull()) }
            } else {
                obj
            }
        }
        else -> null
    }

/** The offer's price and the currency given with it (on the offer or its price specification). */
private fun priceOf(offer: JsonObject): Pair<Double, String?>? {
    val offerCurrency = offer.get("priceCurrency").stringOrNull()
    val direct = priceNumber(offer.get("price").stringOrNull()) ?: priceNumber(offer.get("lowPrice").stringOrNull())
    if (direct != null) return direct to offerCurrency
    val (specPrice, specCurrency) = specPrice(offer.get("priceSpecification")) ?: return null
    return specPrice to (specCurrency ?: offerCurrency)
}

private val NO_PRICE_KEYS = listOf("price", "lowPrice", "highPrice", "priceSpecification")

/** Marks an offer whose prices disagreed, so no other source on the page stands in for them. */
private const val AMBIGUOUS_PRICE = "__ambiguousPrice"

/** `priceSpecification` can be one object, a list of them, or null. */
private fun specPrice(element: JsonElement?): Pair<Double, String?>? =
    when {
        element == null -> null
        element.isJsonArray -> {
            // Several specifications at different prices give no one listing price.
            val specs = element.asJsonArray.mapNotNull { specPrice(it) }
            specs.firstOrNull()?.takeIf { specs.map { it.first }.distinct().size == 1 }
        }
        element.isJsonObject -> {
            val spec = element.asJsonObject
            priceNumber(spec.get("price").stringOrNull())?.let { it to spec.get("priceCurrency").stringOrNull() }
        }
        else -> null
    }

private fun typesOf(obj: JsonObject): Set<String> {
    val type = obj.get("@type") ?: return emptySet()
    val names = if (type.isJsonArray) type.asJsonArray.mapNotNull { it.stringOrNull() } else listOfNotNull(type.stringOrNull())
    return names.map { it.substringAfterLast('/').lowercase() }.toSet()
}

private fun conditionWord(value: String?): String? =
    when (value?.substringAfterLast('/')?.lowercase()) {
        null, "" -> null
        "newcondition" -> "New"
        "usedcondition" -> "Used"
        "refurbishedcondition" -> "Refurbished"
        "damagedcondition" -> "Damaged"
        else -> value.takeIf { it.length <= MAX_CONDITION_CHARS }
    }

private fun availabilityWord(value: String?): String? =
    when (value?.substringAfterLast('/')?.lowercase()) {
        // Not a confirmed sale: the word "sold" in page text can make a listing count as one.
        "soldout", "outofstock", "discontinued" -> "no longer available"
        "instock", "limitedavailability", "instoreonly", "onlineonly" -> "available"
        else -> null
    }

/** "18", "18.00", "$1,299.99", "USD 18" → the number; zero or nothing → null. */
private fun priceNumber(value: String?): Double? =
    value
        ?.replace(",", "")
        ?.let { PRICE_NUMBER.find(it)?.value }
        ?.toDoubleOrNull()
        ?.takeIf { it > 0.0 }

private fun JsonElement?.stringOrNull(): String? =
    when {
        this == null || isJsonNull -> null
        isJsonPrimitive -> asString
        else -> null
    }

private fun JsonArray?.orEmpty(): List<JsonElement> = this?.toList().orEmpty()

private val PRICE_NUMBER = Regex("""\d+(?:\.\d+)?""")
private const val MAX_JSONLD_DEPTH = 6
private const val MAX_CONDITION_CHARS = 40

/**
 * Runs in the page: gathers what [parseListingPage] reads. Only reads the page; it never clicks,
 * types or sends anything.
 */
const val LISTING_EXTRACT_SCRIPT = """
(function () {
  try {
    var ld = [];
    document.querySelectorAll('script[type="application/ld+json"]').forEach(function (s) { ld.push(s.textContent || ''); });
    var meta = {};
    document.querySelectorAll('meta[property], meta[name]').forEach(function (m) {
      var k = m.getAttribute('property') || m.getAttribute('name');
      if (k && !(k in meta)) meta[k] = m.getAttribute('content') || '';
    });
    // schema.org microdata, which some listing pages use instead of JSON-LD: only the first
    // Product's own price, never one inside a related product nested in it.
    var prod = document.querySelector('[itemscope][itemtype*="schema.org/Product"]');
    if (prod && !('product:price:amount' in meta)) {
      var own = function (el) { return el.closest('[itemscope][itemtype*="schema.org/Product"]') === prod; };
      var prices = Array.prototype.filter.call(prod.querySelectorAll('[itemprop="price"]'), own);
      var values = prices.map(function (el) { return (el.getAttribute('content') || el.textContent || '').replace(/[^0-9.]/g, ''); });
      var agree = values.every(function (x) { return x !== '' && parseFloat(x) === parseFloat(values[0]); });
      // Offers at different prices give no one listing price.
      var mp = agree ? prices[0] : null;
      if (mp) {
        var v = mp.getAttribute('content') || mp.textContent || '';
        if (v) meta['itemprop:price'] = v.trim().slice(0, 40);
        var scope = mp.closest('[itemscope]') || prod;
        var mc = Array.prototype.filter.call(scope.querySelectorAll('[itemprop="priceCurrency"]'), own)[0];
        if (mc) meta['itemprop:pricecurrency'] = (mc.getAttribute('content') || mc.textContent || '').trim().slice(0, 8);
      }
    }
    var text = (document.body && document.body.innerText) || '';
    return JSON.stringify({ title: document.title || '', url: location.href, jsonld: ld.slice(0, 12), meta: meta, text: text.slice(0, 6000) });
  } catch (e) { return JSON.stringify({ error: String(e) }); }
})();
"""
