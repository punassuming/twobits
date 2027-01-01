package com.twobits.pricedrop.data.research

import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.twobits.core.pro.ExecutionMode
import com.twobits.pricedrop.data.model.WatchedProduct
import com.twobits.pricedrop.data.provider.AiFeature
import com.twobits.pricedrop.data.provider.PriceDropProvider
import com.twobits.pricedrop.data.provider.ProviderSettingsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.URI
import java.net.URLEncoder
import javax.inject.Inject
import javax.inject.Singleton

/** One Google web result: its title, link and the few words under it. */
data class WebHit(
    val title: String,
    val url: String,
    val snippet: String = "",
)

/** A Google web search service: Serper or SearchAPI, on your own key. */
interface WebSearchService {
    val name: String

    suspend fun search(
        query: String,
        num: Int,
    ): List<WebHit>
}

/** A store page a web search found for the product, and the search that found it. */
data class StorePageHit(
    val url: String,
    val title: String,
    val store: String,
    val query: String,
)

/** One store search query as it ran: which service answered, how many results, what it kept. */
data class StoreQueryNote(
    val query: String,
    val service: String?,
    val results: Int,
    val kept: List<StorePageHit>,
    val leftOut: List<Pair<WebHit, String>>,
    val problem: String?,
)

/** What the fan-out found: store pages to read, in order, and a note for each query. */
data class StoreWebSearchResult(
    val pages: List<StorePageHit>,
    val notes: List<StoreQueryNote>,
)

/**
 * A store whose product pages research reads, and how its product pages' addresses look, so a
 * search's other pages (categories, reviews, help) are left out.
 */
internal data class StoreSite(
    val name: String,
    val domain: String,
    /** A product page's path starts with one of these, or contains it for [pathContains]. */
    val productPaths: List<String>,
    val pathContains: Boolean = false,
    /**
     * The store's own search page, with `{q}` where the search words go (Dec 30 plan: store
     * search pages in the app's browser first). These addresses haven't been opened on a phone yet.
     */
    val searchUrl: String = "",
    /** When set, a product page's path must also match it: Best Buy's categories share `/site/`. */
    val productPattern: Regex? = null,
    /** What a Google `site:` search is scoped to, when narrower than [domain]: eBay's listings only. */
    val siteScope: String = domain,
    /** A marketplace of used listings rather than a store selling new (Dec 30 plan, section 4). */
    val used: Boolean = false,
) {
    /** The store's search page for [words], or null when the store has none. */
    fun searchPageFor(words: String): String? {
        if (searchUrl.isBlank() || words.isBlank()) return null
        val encoded = URLEncoder.encode(words.trim(), Charsets.UTF_8.name())
        // A query in the path needs %20 for spaces; one after `?` takes `+`.
        val inPath = searchUrl.indexOf('?').let { it < 0 || searchUrl.indexOf("{q}") < it }
        return searchUrl.replace("{q}", if (inPath) encoded.replace("+", "%20") else encoded)
    }

    /** The path of the store's search page, which is never a product page itself. */
    val searchPath: String?
        get() = searchUrl.takeIf { it.isNotBlank() }?.let { runCatching { URI(it.substringBefore("{q}")).path }.getOrNull() }?.lowercase()
}

/**
 * The stores research searches one by one (Rich, Dec 30: "PriceDrop needs to fan out, search in
 * Google then open pages, like Shelf Snap"). New-product stores; a general query covers the rest.
 */
internal val STORE_SITES =
    listOf(
        StoreSite("Amazon", "amazon.com", listOf("/dp/", "/gp/product/"), pathContains = true, searchUrl = "https://www.amazon.com/s?k={q}"),
        StoreSite(
            "Best Buy",
            "bestbuy.com",
            listOf("/site/", "/product/"),
            searchUrl = "https://www.bestbuy.com/site/searchpage.jsp?st={q}",
            // A product page ends in its SKU and ".p"; a category under /site/ ends in ".c".
            productPattern = Regex("^/site/.+\\.p$|^/product/"),
        ),
        StoreSite("Target", "target.com", listOf("/p/"), searchUrl = "https://www.target.com/s?searchTerm={q}"),
        StoreSite("Walmart", "walmart.com", listOf("/ip/"), searchUrl = "https://www.walmart.com/search?q={q}"),
        StoreSite("Costco", "costco.com", listOf(".product."), pathContains = true, searchUrl = "https://www.costco.com/CatalogSearch?keyword={q}"),
        StoreSite("Newegg", "newegg.com", listOf("/p/"), pathContains = true, searchUrl = "https://www.newegg.com/p/pl?d={q}"),
        StoreSite("B&H Photo", "bhphotovideo.com", listOf("/c/product/"), searchUrl = "https://www.bhphotovideo.com/c/search?q={q}"),
        StoreSite("Apple", "apple.com", listOf("/shop/product/", "/shop/buy-"), searchUrl = "https://www.apple.com/us/search/{q}"),
        StoreSite("Home Depot", "homedepot.com", listOf("/p/"), searchUrl = "https://www.homedepot.com/s/{q}"),
        StoreSite("Lowe's", "lowes.com", listOf("/pd/"), searchUrl = "https://www.lowes.com/search?searchTerm={q}"),
    )

/**
 * Marketplaces for used, refurbished and open box listings of the same item, searched with a Google
 * `site:` query on their listing pages, as Shelf Snap finds them (Dec 30 plan, section 4). Their
 * prices go in their own Used group and never set the item's price.
 */
internal val USED_SITES =
    listOf(
        StoreSite("eBay", "ebay.com", listOf("/itm/"), siteScope = "ebay.com/itm", used = true),
        StoreSite("Mercari", "mercari.com", listOf("/us/item/"), siteScope = "mercari.com/us/item", used = true),
        StoreSite("Swappa", "swappa.com", listOf("/listing/view/"), siteScope = "swappa.com/listing/view", used = true),
        StoreSite("Back Market", "backmarket.com", listOf("/p/"), pathContains = true, siteScope = "backmarket.com", used = true),
        StoreSite("OfferUp", "offerup.com", listOf("/item/detail/"), siteScope = "offerup.com/item/detail", used = true),
        StoreSite("Facebook Marketplace", "facebook.com", listOf("/marketplace/item/"), siteScope = "facebook.com/marketplace/item", used = true),
    )

/**
 * Stores that turn the app's browser away most often, so they always get a Google search too,
 * whatever their own search page gives (Rich, Dec 30: decision 5 of the plan doc).
 */
internal val ALWAYS_GOOGLE_STORES = setOf("amazon.com", "walmart.com")

/**
 * The words a store search uses for [product]: its title, with its model number added when the
 * title doesn't already name it.
 */
internal fun storeSearchWords(product: WatchedProduct): String {
    val title = product.title.trim()
    val compact = title.lowercase().filter { it.isLetterOrDigit() }
    val model =
        listOf(product.model, product.manufacturerPartNumber)
            .map { it.trim() }
            .firstOrNull { it.isNotBlank() && it.lowercase().filter(Char::isLetterOrDigit) !in compact }
    val brand = product.brand.trim().takeIf { it.isNotBlank() && it.lowercase() !in title.lowercase() }
    return listOfNotNull(brand, title, model).joinToString(" ")
}

/**
 * The queries a run sends: one per store in [sites], `site:` its domain or listing path, then one
 * general query when [general].
 */
internal fun storeQueries(
    product: WatchedProduct,
    sites: List<StoreSite> = STORE_SITES,
    general: Boolean = true,
): List<Pair<StoreSite?, String>> {
    val words = storeSearchWords(product)
    if (words.isBlank()) return emptyList()
    val perSite = sites.map { it to "$words site:${it.siteScope}" }
    return if (general) perSite + (null to "$words price") else perSite
}

/** The store [url] is a product page of, or null when it's another kind of page or another site. */
internal fun storeProductPage(url: String): StoreSite? {
    val uri = runCatching { URI(url) }.getOrNull() ?: return null
    if (uri.scheme != "https" && uri.scheme != "http") return null
    val host = uri.host?.lowercase()?.removePrefix("www.") ?: return null
    val path = uri.path.orEmpty().lowercase()
    return (STORE_SITES + USED_SITES).firstOrNull { site ->
        (host == site.domain || host.endsWith(".${site.domain}")) &&
            path != site.searchPath &&
            site.productPaths.any { if (site.pathContains) it in path else path.startsWith(it) } &&
            site.productPattern?.containsMatchIn(path) != false
    }
}

/**
 * The results of one query worth reading: store product pages whose title is about [product],
 * at most [perQuery]; each other result with why it was left out.
 */
internal fun pickStorePages(
    query: String,
    hits: List<WebHit>,
    product: WatchedProduct,
    perQuery: Int,
): Pair<List<StorePageHit>, List<Pair<WebHit, String>>> {
    val kept = mutableListOf<StorePageHit>()
    val leftOut = mutableListOf<Pair<WebHit, String>>()
    hits.forEach { hit ->
        val url = storePageUrl(hit.url)
        val site = storeProductPage(url)
        val why =
            when {
                site == null -> "not a store's product page"
                !titleIsAboutProduct(hit.title, product) -> "another product"
                kept.size >= perQuery -> "over $perQuery for this search"
                kept.any { it.url == url } -> "same page"
                else -> null
            }
        if (why == null && site != null) kept += StorePageHit(url, hit.title, site.name, query) else leftOut += hit to (why ?: "")
    }
    return kept to leftOut
}

/**
 * Fans a product out over Google, like Shelf Snap's research: a search per store and a general
 * one, through every web search service with a key, the next one taking over a query when one
 * fails (a 429 from SearchAPI on Rich's Dec 30 run). Only searches: the pages are read after.
 */
@Singleton
class StoreWebSearch
    @Inject
    constructor(
        private val client: OkHttpClient,
        private val gson: Gson,
        private val settings: ProviderSettingsStore,
    ) {
        /** Test seam: the services to use, in order. */
        internal var servicesOverride: List<WebSearchService>? = null

        /** True when a web search service has a key saved. */
        suspend fun canSearch(): Boolean = services().isNotEmpty()

        /** Searches each store for [product]; at most [maxPages] pages come back, store by store. */
        internal suspend fun search(
            product: WatchedProduct,
            maxPages: Int = MAX_PAGES,
            sites: List<StoreSite> = STORE_SITES,
            general: Boolean = true,
        ): StoreWebSearchResult {
            val services = services()
            val queries = storeQueries(product, sites, general)
            if (services.isEmpty() || queries.isEmpty()) return StoreWebSearchResult(emptyList(), emptyList())
            // A service that failed is left out for the rest of the run, so a used-up quota costs one
            // query, not eleven.
            val failed = java.util.Collections.synchronizedSet(mutableSetOf<String>())
            val gate = Semaphore(MAX_PARALLEL)
            val notes =
                coroutineScope {
                    queries
                        .map { (site, query) ->
                            async {
                                gate.withPermit { runQuery(site, query, product, services, failed) }
                            }
                        }.awaitAll()
                }
            return StoreWebSearchResult(interleave(notes.map { it.kept }).distinctBy { it.url }.take(maxPages), notes)
        }

        private suspend fun runQuery(
            site: StoreSite?,
            query: String,
            product: WatchedProduct,
            services: List<WebSearchService>,
            failed: MutableSet<String>,
        ): StoreQueryNote {
            val problems = mutableListOf<String>()
            for (service in services) {
                if (service.name in failed) continue
                val hits =
                    runCatching { withTimeout(QUERY_TIMEOUT_MS) { service.search(query, RESULTS_PER_QUERY) } }
                        .onFailure {
                            failed += service.name
                            problems += "${service.name}: ${it.message ?: it.javaClass.simpleName}"
                        }.getOrNull() ?: continue
                val (kept, leftOut) = pickStorePages(query, hits, product, if (site == null) GENERAL_PER_QUERY else PER_STORE)
                return StoreQueryNote(query, service.name, hits.size, kept, leftOut, problems.joinToString("; ").ifBlank { null })
            }
            return StoreQueryNote(query, null, 0, emptyList(), emptyList(), problems.joinToString("; ").ifBlank { "no search service answered" })
        }

        /** Saved web search services, those on for search first, the rest as stand-ins. */
        private suspend fun services(): List<WebSearchService> {
            servicesOverride?.let { return it }
            val enabled = settings.getFeatureProviders(AiFeature.SEARCH)
            val keyed =
                listOf(PriceDropProvider.SERPER, PriceDropProvider.SHOPPING)
                    .filter { settings.getMode(it) == ExecutionMode.BYOK && settings.getKey(it).isNotBlank() }
                    .sortedBy { if (it.key in enabled) 0 else 1 }
            return keyed.map { if (it == PriceDropProvider.SERPER) SerperWeb() else SearchApiWeb() }
        }

        private inner class SerperWeb : WebSearchService {
            override val name = "Serper"

            override suspend fun search(
                query: String,
                num: Int,
            ): List<WebHit> =
                withContext(Dispatchers.IO) {
                    val body =
                        JsonObject().apply {
                            addProperty("q", query)
                            addProperty("gl", "us")
                            addProperty("hl", "en")
                            addProperty("num", num)
                        }
                    val request =
                        Request
                            .Builder()
                            .url("https://google.serper.dev/search")
                            .addHeader("X-API-KEY", settings.getKey(PriceDropProvider.SERPER).trim())
                            .post(body.toString().toRequestBody(JSON_MEDIA))
                            .build()
                    client.newCall(request).execute().use { response ->
                        val text = response.body?.string().orEmpty()
                        if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
                        hitsOf(gson.fromJson(text, JsonObject::class.java)?.getAsJsonArray("organic"))
                    }
                }
        }

        private inner class SearchApiWeb : WebSearchService {
            override val name = "SearchAPI"

            override suspend fun search(
                query: String,
                num: Int,
            ): List<WebHit> =
                withContext(Dispatchers.IO) {
                    val url =
                        "https://www.searchapi.io/api/v1/search"
                            .toHttpUrl()
                            .newBuilder()
                            .addQueryParameter("engine", "google")
                            .addQueryParameter("q", query)
                            .addQueryParameter("gl", "us")
                            .addQueryParameter("hl", "en")
                            .addQueryParameter("num", num.toString())
                            .addQueryParameter("api_key", settings.getKey(PriceDropProvider.SHOPPING).trim())
                            .build()
                    client
                        .newCall(
                            Request
                                .Builder()
                                .url(url)
                                .get()
                                .build(),
                        ).execute()
                        .use { response ->
                            val text = response.body?.string().orEmpty()
                            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
                            hitsOf(gson.fromJson(text, JsonObject::class.java)?.getAsJsonArray("organic_results"))
                        }
                }
        }

        private companion object {
            val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
            const val MAX_PAGES = 16
            const val MAX_PARALLEL = 4
            const val RESULTS_PER_QUERY = 8
            const val PER_STORE = 2
            const val GENERAL_PER_QUERY = 4
            const val QUERY_TIMEOUT_MS = 10_000L
        }
    }

/** Title, link and snippet of each organic result. */
internal fun hitsOf(results: JsonArray?): List<WebHit> =
    results
        ?.mapNotNull { element ->
            val obj = element.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
            val link = obj.get("link")?.takeIf { it.isJsonPrimitive }?.asString ?: return@mapNotNull null
            WebHit(
                title =
                    obj
                        .get("title")
                        ?.takeIf { it.isJsonPrimitive }
                        ?.asString
                        .orEmpty(),
                url = link,
                snippet =
                    obj
                        .get("snippet")
                        ?.takeIf { it.isJsonPrimitive }
                        ?.asString
                        .orEmpty(),
            )
        }.orEmpty()

/** Takes the first page of each store in turn, then the second, so one store can't fill the run. */
internal fun <T> interleave(lists: List<List<T>>): List<T> {
    val out = mutableListOf<T>()
    var i = 0
    while (lists.any { it.size > i }) {
        lists.forEach { list -> list.getOrNull(i)?.let(out::add) }
        i++
    }
    return out
}
