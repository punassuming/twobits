package com.twobits.webresearch

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.util.Locale
import kotlin.math.abs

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
    /** Where [price] came from, for Debug info: [PriceSource]'s words. Null with no price. */
    val priceFrom: String? = null,
    /**
     * The page's links that carry words, first [MAX_PAGE_LINKS], each once: what a store's own
     * search page lists, so PriceDrop can open the product pages it shows (Dec 30 plan).
     */
    val links: List<PageLink> = emptyList(),
    /**
     * The item's own codes from the page's listing data (Rich, Dec 31: tell the item from an
     * accessory by what it is, not by words): its barcode (GTIN, UPC or EAN), the maker's part
     * number and model, and the store's own item number.
     */
    val gtin: String? = null,
    val mpn: String? = null,
    val model: String? = null,
    val sku: String? = null,
    /**
     * What kind of product the page says it is: its listing data's category, or the last step of
     * its breadcrumb trail ("Headphones", "Headphone Cases"), to tell an item from an accessory.
     */
    val category: String? = null,
)

/** A link on a page: where it goes and the words it shows. */
data class PageLink(
    val url: String,
    val text: String,
)

/** The most links a page read keeps. */
const val MAX_PAGE_LINKS = 300

/** Where a page's price was read from, in the words Debug info and the research export show. */
object PriceSource {
    const val LISTING_DATA = "the page's listing data"
    const val META_TAGS = "the page's price tags"
    const val SHOWN = "the price shown on the page"
    const val UNDER_TITLE = "the line under the title"
}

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
            val amount = if (data.currency == null || data.currency.equals("USD", ignoreCase = true)) "price \$$shown" else "price $shown ${data.currency}"
            data.priceFrom?.let { "$amount from $it" } ?: amount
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
    val metaUsed = product?.price == null && product?.ambiguousPrice != true && metaPrice != null
    val structuredPrice = product?.price ?: metaPrice.takeUnless { product?.ambiguousPrice == true }
    // No price in the page's data: the price the page shows, the largest dollar amount near its
    // heading. Best Buy's AirPods Pro 3 page showed $199.99 with no price in its data, so the
    // reader said "no price on the page" (Rich's Dec 30 run).
    // Where the listing's own offers disagree (a range, several offers), a shown price counts only
    // when it is one of their prices, so prominent text can't stand in for a range (Codex on #269).
    val shownPrice =
        if (structuredPrice == null) {
            shownPrice(obj)?.takeIf { shown ->
                product?.ambiguousPrice != true || product.offerPrices.any { abs(it - shown) < PRICE_MATCH_TOLERANCE }
            }
        } else {
            null
        }
    // No structured price and no offers at all: the dollar line under the listing's title.
    val textPrice = if (structuredPrice == null && shownPrice == null && offers.isEmpty()) priceUnderTitle(text, title) else null
    val pagePrice = shownPrice ?: textPrice
    return ListingPageData(
        title = title,
        price = structuredPrice ?: pagePrice,
        // A price read from the page's text is in the page's own currency when the page names one
        // (Codex on #269), and taken as US dollars only when it names none.
        currency =
            (product?.currency ?: meta["product:price:currency"] ?: meta["og:price:currency"] ?: meta["itemprop:pricecurrency"])
                ?.ifBlank { null }
                ?: if (structuredPrice == null && pagePrice != null) "USD" else null,
        condition = product?.condition,
        availability = product?.availability,
        text = text,
        priceFrom =
            when {
                structuredPrice != null && metaUsed -> PriceSource.META_TAGS
                structuredPrice != null -> PriceSource.LISTING_DATA
                shownPrice != null -> PriceSource.SHOWN
                textPrice != null -> PriceSource.UNDER_TITLE
                else -> null
            },
        links = pageLinks(obj.getAsJsonArray("links")),
        category =
            product?.category ?: obj
                .getAsJsonArray("jsonld")
                .orEmpty()
                .mapNotNull { it.stringOrNull() }
                .firstNotNullOfOrNull { breadcrumbCategory(it, title) },
        gtin = product?.gtin,
        mpn = product?.mpn,
        model = product?.model,
        sku = product?.sku,
    )
}

/** The links the page script gathered, each address once, at most [MAX_PAGE_LINKS]. */
private fun pageLinks(array: JsonArray?): List<PageLink> =
    array
        .orEmpty()
        .mapNotNull { element ->
            val link = element.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
            val url =
                link
                    .get("href")
                    .stringOrNull()
                    ?.trim()
                    ?.takeIf { it.startsWith("http") } ?: return@mapNotNull null
            PageLink(
                url,
                link
                    .get("text")
                    .stringOrNull()
                    .orEmpty()
                    .trim(),
            )
        }.distinctBy { it.url }
        .take(MAX_PAGE_LINKS)

/** The price [LISTING_EXTRACT_SCRIPT] found shown on the page, in dollars, or null. */
private fun shownPrice(obj: JsonObject): Double? =
    obj
        .get("shown")
        ?.takeIf { it.isJsonObject }
        ?.asJsonObject
        ?.get("price")
        .stringOrNull()
        ?.let(::priceNumber)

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
fun priceUnderTitle(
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
fun showsListingTitle(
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
    /** Every price the listing's own offers give, a range's ends included. */
    val offerPrices: List<Double> = emptyList(),
    val gtin: String? = null,
    val mpn: String? = null,
    val model: String? = null,
    val sku: String? = null,
    val category: String? = null,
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
        offerPrices = offerPricesOf(offers, 0),
        title = obj.get("name").stringOrNull()?.takeIf { it.isNotBlank() },
        price = offer?.let { priceOf(it) }?.first,
        currency = offer?.let { priceOf(it) }?.second,
        condition = conditionWord(obj.get("itemCondition").stringOrNull() ?: offer?.get("itemCondition").stringOrNull()),
        availability = availabilityWord(offer?.get("availability").stringOrNull()),
        gtin = GTIN_KEYS.firstNotNullOfOrNull { key -> codeOf(obj.get(key)) ?: offer?.let { codeOf(it.get(key)) } },
        mpn = codeOf(obj.get("mpn")) ?: offer?.let { codeOf(it.get("mpn")) },
        model = codeOf(obj.get("model")),
        sku = codeOf(obj.get("sku")) ?: offer?.let { codeOf(it.get("sku")) },
        category =
            codeOf(obj.get("category"))
                ?.substringAfterLast('>')
                ?.substringAfterLast('/')
                ?.trim()
                ?.ifBlank { null },
    )
}

/**
 * The last step of a page's breadcrumb trail before the product itself, from a BreadcrumbList in
 * [script], or null. [title] is the product's name, which a trail often ends with.
 */
private fun breadcrumbCategory(
    script: String,
    title: String?,
): String? {
    val root = runCatching { JsonParser.parseString(script) }.getOrNull() ?: return null
    val lists = mutableListOf<JsonObject>()

    fun visit(
        element: JsonElement?,
        depth: Int,
    ) {
        if (element == null || depth > MAX_JSONLD_DEPTH) return
        when {
            element.isJsonArray -> element.asJsonArray.forEach { visit(it, depth + 1) }
            element.isJsonObject -> {
                val obj = element.asJsonObject
                if ("breadcrumblist" in typesOf(obj)) lists += obj else visit(obj.get("@graph"), depth + 1)
            }
        }
    }
    visit(root, 0)
    val names =
        lists.firstOrNull()?.getAsJsonArray("itemListElement").orEmpty().mapNotNull { step ->
            val item = step.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
            (
                item.get("name").stringOrNull() ?: item
                    .get("item")
                    ?.takeIf { it.isJsonObject }
                    ?.asJsonObject
                    ?.get("name")
                    .stringOrNull()
            )?.trim()?.ifBlank { null }
        }
    return names.lastOrNull { name -> title == null || !title.trim().equals(name, ignoreCase = true) }
}

private val GTIN_KEYS = listOf("gtin", "gtin13", "gtin12", "gtin14", "gtin8", "upc", "ean")

/** A code given as text or a number, or as an object with a name (schema.org's `model` can be either). */
private fun codeOf(element: JsonElement?): String? {
    val value =
        when {
            element == null || element.isJsonNull -> null
            element.isJsonObject -> element.asJsonObject.get("name").stringOrNull()
            element.isJsonArray -> element.asJsonArray.firstOrNull()?.stringOrNull()
            else -> element.stringOrNull()
        }
    return value?.trim()?.takeIf { it.isNotEmpty() && it.length <= MAX_CODE_CHARS }
}

/** Longer than this, a "code" is a description, not a code. */
private const val MAX_CODE_CHARS = 40

private fun offerOnly(obj: JsonObject): ProductOffer =
    ProductOffer(
        title = obj.get("name").stringOrNull(),
        price = priceOf(obj)?.first,
        currency = priceOf(obj)?.second,
        condition = conditionWord(obj.get("itemCondition").stringOrNull()),
        availability = availabilityWord(obj.get("availability").stringOrNull()),
    )

/** Every price in `offers`: each offer's, an AggregateOffer's low and high, and its own offers'. */
private fun offerPricesOf(
    element: JsonElement?,
    depth: Int,
): List<Double> =
    when {
        element == null || depth > MAX_JSONLD_DEPTH -> emptyList()
        element.isJsonArray -> element.asJsonArray.flatMap { offerPricesOf(it, depth + 1) }
        element.isJsonObject -> {
            val obj = element.asJsonObject
            listOfNotNull(
                priceOf(obj)?.first,
                priceNumber(obj.get("highPrice").stringOrNull()),
            ) + offerPricesOf(obj.get("offers"), depth + 1)
        }
        else -> emptyList()
    }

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
private const val PRICE_MATCH_TOLERANCE = 0.005
private const val MAX_CONDITION_CHARS = 40

/**
 * Runs in the page: gathers what [parseListingPage] reads. Only reads the page; it never clicks,
 * types or sends anything.
 */
const val LISTING_EXTRACT_SCRIPT = """
(function () {
  // The price the page shows a shopper: the largest dollar amount near the page's heading. A
  // price split over elements ("$", "199", superscript "99") is read as one; struck-out prices,
  // hidden text and amounts far from the heading are left out. Never throws.
  function shownPrice() {
    try {
      var body = document.body;
      if (!body) return null;
      var laidOut = body.getBoundingClientRect().height > 0;
      var h1 = document.querySelector('h1');
      var h1Top = h1 && laidOut ? h1.getBoundingClientRect().top : null;
      var fontOf = function (el) { return parseFloat(getComputedStyle(el).fontSize) || 0; };
      // Opacity and clipping aren't inherited, so every container up to the body is looked at.
      var hidden = function (el) {
        for (var a = el; a && a !== body; a = a.parentElement) {
          var style = getComputedStyle(a);
          if (style.visibility === 'hidden' || style.opacity === '0' || style.display === 'none') return true;
          if ((style.clip && style.clip !== 'auto') || (style.clipPath && style.clipPath !== 'none')) return true;
        }
        if (laidOut) {
          if (el.getClientRects().length === 0) return true;
          var rect = el.getBoundingClientRect();
          if (rect.width <= 2 || rect.height <= 2) return true;
        }
        return false;
      };
      var struck = function (el) {
        for (var a = el, i = 0; a && i < 5; a = a.parentElement, i++) {
          var tag = a.tagName;
          if (tag === 'S' || tag === 'DEL' || tag === 'STRIKE') return true;
          var style = getComputedStyle(a);
          if ((style.textDecorationLine || style.textDecoration || '').indexOf('line-through') >= 0) return true;
        }
        return false;
      };
      // The page's text runs in order, so a price split over elements ("$", "199", "99") is put
      // back together however the page wraps it.
      var runs = [];
      var walker = document.createTreeWalker(body, NodeFilter.SHOW_TEXT);
      var node;
      while ((node = walker.nextNode()) && runs.length < 20000) {
        var t = (node.nodeValue || '').trim();
        var holder = node.parentElement;
        if (!t || !holder) continue;
        var tag = holder.tagName;
        if (tag === 'SCRIPT' || tag === 'STYLE' || tag === 'NOSCRIPT' || tag === 'OPTION' || tag === 'TEMPLATE') continue;
        runs.push({ t: t, el: holder });
      }
      // Cents in a run of their own count only when they are set as the price's cents: raised
      // (sup, vertical-align) or alone with the price in a small container, never a review count
      // or a quantity that happens to follow it (Codex on #269).
      var centsOf = function (parts, at) {
        if (at >= runs.length) return null;
        var c = runs[at].t.match(cents);
        if (!c) return null;
        var el = runs[at].el;
        var align = getComputedStyle(el).verticalAlign || '';
        if (el.tagName === 'SUP' || align === 'super' || align === 'top' || align === 'text-top') return c[1];
        var want = parts.join('').replace(/\s/g, '') + runs[at].t;
        for (var a = runs[at - 1].el, k = 0; a && a !== body && k < 3; a = a.parentElement, k++) {
          if (!a.contains(el)) continue;
          var have = (a.textContent || '').replace(/\s/g, '');
          return have === want ? c[1] : null;
        }
        return null;
      };
      var whole = /^\$\s*(\d{1,3}(?:,\d{3})+|\d+)(?:\.(\d{2}))?$/;
      var dollars = /^(\d{1,3}(?:,\d{3})+|\d+)(?:\.(\d{2}))?$/;
      var cents = /^\.?(\d{2})$/;
      var best = null;
      for (var i = 0; i < runs.length; i++) {
        var whole0 = runs[i].t.match(whole);
        var main = null;
        var value = null;
        if (whole0) {
          main = runs[i].el;
          value = whole0[1] + (whole0[2] ? '.' + whole0[2] : '');
          // "$199" with its cents after it, as a superscript.
          var c1 = whole0[2] ? null : centsOf([runs[i].t], i + 1);
          if (c1) value += '.' + c1;
        } else if (runs[i].t === '$' && i + 1 < runs.length) {
          var d = runs[i + 1].t.match(dollars);
          if (!d) continue;
          main = runs[i + 1].el;
          value = d[1] + (d[2] ? '.' + d[2] : '');
          var c2 = d[2] ? null : centsOf([runs[i].t, runs[i + 1].t], i + 2);
          if (c2) value += '.' + c2;
        } else {
          continue;
        }
        var font = fontOf(main);
        if (font < 14 || hidden(main) || struck(main)) continue;
        var top = laidOut ? main.getBoundingClientRect().top : null;
        if (top !== null && h1Top !== null && (top < h1Top - 400 || top > h1Top + 2000)) continue;
        var near = top !== null && h1Top !== null ? Math.abs(top - h1Top) : i;
        if (!best || font > best.font || (font === best.font && near < best.near)) {
          best = { price: value.replace(/,/g, ''), font: font, near: near };
        }
      }
      return best ? { price: best.price, font: best.font } : null;
    } catch (e) { return null; }
  }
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
    // Links with words, each address once: a store's search page lists its products this way.
    // A product often has two links, its picture and its name; the longer words are kept.
    // Links in the page's menus, header, footer and side rails go after the rest, so a page whose
    // menus and filters come first doesn't use up the limit before its results.
    var links = [];
    var chrome = [];
    var byHref = {};
    var chromeParts = 'header, nav, footer, aside, [role="navigation"], [role="banner"], [role="contentinfo"], [role="complementary"], [role="menu"], [role="menubar"]';
    var anchors = document.querySelectorAll('a[href]');
    var scan = Math.min(anchors.length, 5000);
    for (var j = 0; j < scan; j++) {
      var a = anchors[j];
      var href = a.href || '';
      if (href.indexOf('http') !== 0) continue;
      var label = (a.innerText || a.textContent || a.getAttribute('aria-label') || a.getAttribute('title') || '').replace(/\s+/g, ' ').trim();
      if (!label) {
        var img = a.querySelector('img[alt]');
        if (img) label = (img.getAttribute('alt') || '').replace(/\s+/g, ' ').trim();
      }
      if (label.length < 8) continue;
      var have = byHref[href];
      if (have) {
        if (label.length > have.text.length) have.text = label.slice(0, 160);
        continue;
      }
      var inChrome = false;
      try { inChrome = !!(a.closest && a.closest(chromeParts)); } catch (e) {}
      var bucket = inChrome ? chrome : links;
      if (links.length + chrome.length >= 1500) continue;
      byHref[href] = { href: href, text: label.slice(0, 160) };
      bucket.push(byHref[href]);
    }
    links = links.concat(chrome).slice(0, 300);
    return JSON.stringify({ title: document.title || '', url: location.href, jsonld: ld.slice(0, 12), meta: meta, text: text.slice(0, 6000), shown: shownPrice(), links: links });
  } catch (e) { return JSON.stringify({ error: String(e) }); }
})();
"""
