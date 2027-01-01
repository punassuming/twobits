package com.twobits.appkit.barcode

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder

/** What a barcode says an item is. */
data class BarcodeItem(
    val code: String,
    val title: String,
    /** Artist, author or brand. */
    val by: String = "",
    val year: String = "",
    /** "CD", "Vinyl", "DVD", a category… */
    val format: String = "",
    /** Where the answer came from: "MusicBrainz", "Open Library", "UPCitemdb". */
    val source: String,
)

/**
 * Looks a barcode up in free public catalogues: MusicBrainz for music, Open Library for books
 * (ISBN), then UPCitemdb's free tier for everything else. None needs a key. A code none of them
 * knows returns null, and the app asks for a photo instead.
 */
class BarcodeLookup(
    private val client: OkHttpClient,
    private val userAgent: String,
) {
    suspend fun lookUp(
        code: String,
        music: Boolean = false,
    ): BarcodeItem? {
        val digits = code.filter { it.isDigit() }
        if (digits.length < MIN_DIGITS) return null
        val tries =
            buildList {
                if (music) add(::musicBrainz)
                if (isIsbn(digits)) add(::openLibrary)
                add(::upcItemDb)
                if (!music) add(::musicBrainz)
            }
        for (attempt in tries) {
            runCatching { attempt(digits) }.getOrNull()?.let { return it }
        }
        return null
    }

    private suspend fun get(url: String): JsonObject? =
        withContext(Dispatchers.IO) {
            val request =
                Request
                    .Builder()
                    .url(url)
                    .header("User-Agent", userAgent)
                    .header("Accept", "application/json")
                    .build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@withContext null
                runCatching { JSON.parseToJsonElement(response.body?.string().orEmpty()).jsonObject }.getOrNull()
            }
        }

    private suspend fun musicBrainz(code: String): BarcodeItem? = parseMusicBrainz(code, get("https://musicbrainz.org/ws/2/release/?query=barcode:$code&fmt=json&limit=1"))

    private suspend fun openLibrary(code: String): BarcodeItem? = parseOpenLibrary(code, get("https://openlibrary.org/api/books?bibkeys=ISBN:$code&format=json&jscmd=data"))

    private suspend fun upcItemDb(code: String): BarcodeItem? = parseUpcItemDb(code, get("https://api.upcitemdb.com/prod/trial/lookup?upc=${URLEncoder.encode(code, Charsets.UTF_8.name())}"))

    companion object {
        private const val MIN_DIGITS = 8
        private val JSON = Json { ignoreUnknownKeys = true }

        fun isIsbn(code: String): Boolean = code.length == 13 && (code.startsWith("978") || code.startsWith("979"))

        internal fun parseMusicBrainz(
            code: String,
            root: JsonObject?,
        ): BarcodeItem? {
            val release = (root?.get("releases") as? JsonArray)?.firstOrNull() as? JsonObject ?: return null
            val title = release.text("title") ?: return null
            val artist =
                (release["artist-credit"] as? JsonArray)
                    ?.mapNotNull { (it as? JsonObject)?.text("name") }
                    ?.joinToString(", ")
                    .orEmpty()
            val format =
                (release["media"] as? JsonArray)
                    ?.firstNotNullOfOrNull { (it as? JsonObject)?.text("format") }
                    ?.let { if (it.contains("Vinyl", ignoreCase = true)) "Vinyl" else it }
                    .orEmpty()
            return BarcodeItem(code, title, artist, release.text("date").orEmpty().take(4), format, "MusicBrainz")
        }

        internal fun parseOpenLibrary(
            code: String,
            root: JsonObject?,
        ): BarcodeItem? {
            val book = root?.get("ISBN:$code") as? JsonObject ?: return null
            val title = book.text("title") ?: return null
            val authors = (book["authors"] as? JsonArray)?.mapNotNull { (it as? JsonObject)?.text("name") }?.joinToString(", ").orEmpty()
            val year = book.text("publish_date")?.let { Regex("""\d{4}""").find(it)?.value }.orEmpty()
            return BarcodeItem(code, title, authors, year, "Book", "Open Library")
        }

        internal fun parseUpcItemDb(
            code: String,
            root: JsonObject?,
        ): BarcodeItem? {
            val item = (root?.get("items") as? JsonArray)?.firstOrNull() as? JsonObject ?: return null
            val title = item.text("title") ?: return null
            return BarcodeItem(
                code,
                title,
                item.text("brand").orEmpty(),
                "",
                item
                    .text("category")
                    ?.substringAfterLast('>')
                    ?.trim()
                    .orEmpty(),
                "UPCitemdb",
            )
        }

        private fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
    }
}
