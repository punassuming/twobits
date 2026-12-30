package com.shelfsnap.app.data.remote.search

import android.util.Log
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.delay
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/*
 * Google's encrypted result links, and the providers' own ways to resolve them.
 *
 * Since mid-2026 Google serves organic result links as `https://www.google.com/goto?url=CAES…`.
 * The token holds the address encrypted, so it can't be read on the device. Serper and SearchApi
 * resolve the top three organic results themselves; the rest come back as goto links (Serper) or
 * with a `link_token` (SearchApi). Each provider has a free resolve endpoint, and Google releases a
 * link about 30 seconds after the search, so the first try can answer "not ready yet" with a
 * retry-after. The Dec 22 Sony remote run saw only 1 to 3 of 8 results per search as listings
 * because of this.
 *
 * Sources checked on 2026-12-23: Serper's status page incident on /goto links (Oct 30, 2026),
 * SearchApi's Google Resolve API docs, SearchApi's blog post on what the goto token holds.
 */

/** What one resolve call said: addresses by request index, and when to ask again. */
internal data class ResolveReply(
    val addresses: Map<Int, String>,
    val retryAfterSeconds: Int? = null,
)

/**
 * Resolves the redirect links in [links] (by index) with [resolveOnce], asking a second time when
 * the provider says some aren't ready and the wait is short. Never throws: a link it can't
 * resolve stays as it was, and [listingScopeKey] can still place it.
 */
internal suspend fun resolveRedirectLinks(
    links: Map<Int, String>,
    maxWaitMs: Long = MAX_RESOLVE_WAIT_MS,
    resolveOnce: suspend (List<Pair<Int, String>>) -> ResolveReply,
): Map<Int, String> {
    if (links.isEmpty()) return emptyMap()
    val found = mutableMapOf<Int, String>()
    var pending = links.toList()
    repeat(RESOLVE_ATTEMPTS) { attempt ->
        val reply = runCatching { resolveOnce(pending) }.getOrElse { ResolveReply(emptyMap()) }
        reply.addresses.forEach { (index, address) ->
            if (address.isListingAddress()) found[index] = stripTrackingParams(address)
        }
        pending = pending.filter { it.first !in found }
        val waitMs = (reply.retryAfterSeconds ?: return found) * MILLIS_PER_SECOND
        if (pending.isEmpty() || attempt == RESOLVE_ATTEMPTS - 1 || waitMs > maxWaitMs) return found
        delay(waitMs.coerceAtLeast(MIN_RETRY_MS))
    }
    return found
}

/** Serper: `POST /resolve` with the organic links; the reply keeps the order it was sent. */
internal fun serperResolveOnce(
    client: OkHttpClient,
    apiKey: String,
    links: List<Pair<Int, String>>,
): ResolveReply {
    val body =
        JsonObject()
            .apply {
                add("organic", JsonArray().apply { links.forEach { (_, link) -> add(JsonObject().apply { addProperty("link", link) }) } })
            }.toString()
            .toRequestBody("application/json".toMediaType())
    val request =
        Request
            .Builder()
            .url("https://google.serper.dev/resolve")
            .addHeader("X-API-KEY", apiKey.trim())
            .addHeader("Content-Type", "application/json")
            .post(body)
            .build()
    return client.newCall(request).execute().use { response ->
        if (!response.isSuccessful) {
            Log.w(TAG, "Serper resolve failed: HTTP ${response.code}")
            return ResolveReply(emptyMap())
        }
        parseSerperResolveReply(response.body?.string().orEmpty(), links.map { it.first })
    }
}

/**
 * Reads Serper's resolve reply. Its exact shape isn't published openly, so this accepts the shapes
 * seen in open-source clients: an array under `organic` (or `links`, `results`, or the top level),
 * one entry per link sent, in order, each with the address under `resolved`, `url` or `link`; and
 * `retryAfter` when Google hasn't released some yet. A reply whose length doesn't match what was
 * sent is ignored rather than matched by position.
 */
internal fun parseSerperResolveReply(
    json: String,
    indices: List<Int>,
): ResolveReply =
    runCatching {
        val root = JsonParser.parseString(json)
        val obj = root.takeIf { it.isJsonObject }?.asJsonObject
        val entries =
            when {
                root.isJsonArray -> root.asJsonArray
                else -> listOf("organic", "links", "results").firstNotNullOfOrNull { obj?.getAsJsonArray(it) }
            } ?: JsonArray()
        val retry = obj?.let { o -> listOf("retryAfter", "retry_after").firstNotNullOfOrNull { o.intOrNull(it) } }
        if (entries.size() != indices.size) return ResolveReply(emptyMap(), retry)
        val addresses =
            indices
                .zip(entries.toList())
                .mapNotNull { (index, entry) -> entry.addressIn(listOf("resolved", "resolvedLink", "url", "link"))?.let { index to it } }
                .toMap()
        ResolveReply(addresses, retry)
    }.getOrElse { ResolveReply(emptyMap()) }

/** SearchApi: the Google Resolve API takes each result's `link_token` and returns `link`. */
internal fun searchApiResolveOnce(
    client: OkHttpClient,
    apiKey: String,
    tokens: List<Pair<Int, String>>,
): ResolveReply {
    val merged = mutableMapOf<Int, String>()
    var retry: Int? = null
    tokens.chunked(SEARCHAPI_RESOLVE_BATCH).forEach { batch ->
        val body =
            JsonObject()
                .apply {
                    addProperty("engine", "google_resolve")
                    add(
                        "results",
                        JsonArray().apply {
                            batch.forEach { (index, token) ->
                                add(
                                    JsonObject().apply {
                                        addProperty("link_token", token)
                                        addProperty("id", index.toString())
                                    },
                                )
                            }
                        },
                    )
                }.toString()
                .toRequestBody("application/json".toMediaType())
        val request =
            Request
                .Builder()
                .url("https://www.searchapi.io/api/v1/search?engine=google_resolve")
                .addHeader("Authorization", "Bearer ${apiKey.trim()}")
                .addHeader("Accept", "application/json")
                .post(body)
                .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                Log.w(TAG, "SearchApi resolve failed: HTTP ${response.code}")
                return@use
            }
            val reply = parseSearchApiResolveReply(response.body?.string().orEmpty())
            merged.putAll(reply.addresses)
            reply.retryAfterSeconds?.let { retry = maxOf(retry ?: 0, it) }
        }
    }
    return ResolveReply(merged, retry)
}

/**
 * Reads the Google Resolve API's reply: a row per token with our `id`; a row without `link_token`
 * is resolved and its `link` is the address; a row with `link_token` and `error` never will be; one
 * with `link_token` alone isn't ready, and `retry_after` says when to ask again.
 */
internal fun parseSearchApiResolveReply(json: String): ResolveReply =
    runCatching {
        val root = JsonParser.parseString(json).asJsonObject
        val rows = root.getAsJsonArray("results") ?: JsonArray()
        val addresses =
            rows
                .mapNotNull { it.takeIf(JsonElement::isJsonObject)?.asJsonObject }
                .filter { !it.has("link_token") }
                .mapNotNull { row ->
                    val index =
                        row
                            .get("id")
                            ?.takeIf { it.isJsonPrimitive }
                            ?.asString
                            ?.toIntOrNull() ?: return@mapNotNull null
                    row.addressIn(listOf("link"))?.let { index to it }
                }.toMap()
        ResolveReply(addresses, root.intOrNull("retry_after"))
    }.getOrElse { ResolveReply(emptyMap()) }

private fun JsonElement.addressIn(fields: List<String>): String? {
    if (isJsonPrimitive) return asString.takeIf { it.isListingAddress() }
    val obj = takeIf { it.isJsonObject }?.asJsonObject ?: return null
    return fields.firstNotNullOfOrNull { field ->
        obj
            .get(field)
            ?.takeIf { it.isJsonPrimitive }
            ?.asString
            ?.takeIf { it.isListingAddress() }
    }
}

private fun JsonObject.intOrNull(field: String): Int? = get(field)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asInt

/** A plain web address, not another redirect. */
private fun String.isListingAddress(): Boolean = (startsWith("https://") || startsWith("http://")) && !isSearchRedirect(this)

private const val TAG = "RedirectResolver"
private const val RESOLVE_ATTEMPTS = 2

/** Longest wait for a second try. Google's ~30 s release is longer, so slow links stay unresolved. */
private const val MAX_RESOLVE_WAIT_MS = 8_000L
private const val MIN_RETRY_MS = 500L
private const val MILLIS_PER_SECOND = 1_000L
private const val SEARCHAPI_RESOLVE_BATCH = 10
