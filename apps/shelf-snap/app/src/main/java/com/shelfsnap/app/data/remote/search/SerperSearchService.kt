package com.shelfsnap.app.data.remote.search

import android.util.Log
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * [WebSearchService] backed by Serper.dev — a materially cheaper Google-results scraper than
 * SearchAPI.io ($0.30–1.00/1k vs. SearchAPI's ~$0.004/call at a much higher monthly minimum).
 * The query string is passed straight through to Google, so `site:` operators work the same way
 * they do for SearchAPI's `google` engine. Unlike SearchAPI, Serper has no dedicated eBay engine,
 * so eBay-targeted queries here are plain-Google quality, not structured sold-listing quality.
 *
 * @see <a href="https://serper.dev">Serper.dev</a>
 */
@Singleton
class SerperSearchService
    @Inject
    constructor() : WebSearchService {
        override val provider = SearchProvider.SERPER

        private val client =
            OkHttpClient
                .Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(20, TimeUnit.SECONDS)
                // Hard ceiling on the whole call — see JinaAiSearchService for why readTimeout
                // alone isn't enough (it only caps the gap between reads, not total duration).
                .callTimeout(20, TimeUnit.SECONDS)
                .build()

        override suspend fun search(
            query: String,
            apiKey: String,
            limit: Int,
        ): List<WebSearchResult> =
            withContext(Dispatchers.IO) {
                if (apiKey.isBlank()) {
                    throw IOException("Serper.dev requires an API key — add one in Settings")
                }

                val body =
                    JsonObject()
                        .apply {
                            addProperty("q", query)
                            addProperty("num", limit.coerceIn(1, 20))
                        }.toString()
                        .toRequestBody("application/json".toMediaType())

                val request =
                    Request
                        .Builder()
                        .url("https://google.serper.dev/search")
                        .addHeader("X-API-KEY", apiKey.trim())
                        .addHeader("Content-Type", "application/json")
                        .post(body)
                        .build()

                val results =
                    client.newCall(request).execute().use { response ->
                        if (!response.isSuccessful) {
                            Log.w(TAG, "Serper search failed: HTTP ${response.code}")
                            throw IOException("Serper search failed: HTTP ${response.code}")
                        }
                        parseSerperResults(response.body?.string().orEmpty(), limit)
                    }
                // Results past the top three can come back as Google's encrypted /goto links;
                // Serper's free /resolve endpoint turns them into the listings' own addresses.
                val redirects = results.withIndex().filter { isSearchRedirect(it.value.url) }.associate { it.index to it.value.url }
                val resolved = resolveRedirectLinks(redirects) { links -> serperResolveOnce(client, apiKey, links) }
                results.mapIndexed { index, result -> resolved[index]?.let { result.copy(url = it) } ?: result }
            }

        override suspend fun resolveLater(
            links: List<String>,
            apiKey: String,
        ): Map<String, String> =
            withContext(Dispatchers.IO) {
                if (links.isEmpty() || apiKey.isBlank()) return@withContext emptyMap()
                val indexed = links.distinct().withIndex().associate { it.index to it.value }
                val found = resolveRedirectLinks(indexed, maxWaitMs = LATE_RESOLVE_WAIT_MS) { batch -> serperResolveOnce(client, apiKey, batch) }
                found.mapKeys { (index, _) -> indexed.getValue(index) }
            }

        private companion object {
            const val TAG = "SerperSearchService"

            /**
             * Google releases result links about 30 s after a search. The Dec 25 phone run's
             * searches took 12 s, so a 12 s cap gave up before the release and Craigslist's links
             * stayed unresolved; 25 s reaches it.
             */
            const val LATE_RESOLVE_WAIT_MS = 25_000L
        }
    }

/** Serper's `organic` results as [WebSearchResult]s, with redirect links unwrapped. */
internal fun parseSerperResults(
    json: String,
    limit: Int,
): List<WebSearchResult> =
    runCatching {
        val results =
            JsonParser.parseString(json).asJsonObject.getAsJsonArray("organic")
                ?: return emptyList()
        results.take(limit).mapNotNull { el ->
            val obj = el.asJsonObject
            val title = obj.get("title")?.asString ?: return@mapNotNull null
            val resultUrl = obj.get("link")?.asString?.let(::unwrapSearchRedirect) ?: return@mapNotNull null
            val snippet = obj.get("snippet")?.asString ?: ""
            WebSearchResult(title = title, url = resultUrl, snippet = snippet)
        }
    }.getOrElse {
        Log.w("SerperSearchService", "Failed to parse Serper response: ${it.javaClass.simpleName}")
        emptyList()
    }
