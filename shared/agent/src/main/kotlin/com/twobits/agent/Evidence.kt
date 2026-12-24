package com.twobits.agent

import com.google.gson.JsonArray
import com.google.gson.JsonObject

/** How the model judged one piece of evidence with `record_evidence`. */
enum class Verdict(
    val key: String,
) {
    MATCH("match"),
    NEAR_MATCH("near_match"),
    REJECT("reject"),
    ;

    companion object {
        fun fromKey(key: String?): Verdict? = entries.firstOrNull { it.key.equals(key?.trim(), ignoreCase = true) }
    }
}

/**
 * One listing, offer or page a tool returned, under the short [id] the model cites (`e1`, `e2`…).
 *
 * The model never sees or cites a URL it did not get from a tool: it works with ids, and code
 * turns the ids it cites back into these records. That makes "only cite real listings" a
 * guarantee instead of a prompt rule.
 */
data class Evidence(
    val id: String,
    /** Name of the tool (or `seed`) that produced this record. */
    val source: String,
    val title: String,
    val url: String,
    /** App-defined marketplace or merchant key, or null when it isn't one. */
    val platform: String? = null,
    val price: Double? = null,
    val sold: Boolean? = null,
    val date: String = "",
    val condition: String = "",
    val snippet: String = "",
    /** True once a page read confirmed this is a live listing page. */
    val pageVerified: Boolean = false,
)

/** A tool's result before it is given an id. */
data class NewEvidence(
    val source: String,
    val title: String,
    val url: String,
    val platform: String? = null,
    val price: Double? = null,
    val sold: Boolean? = null,
    val date: String = "",
    val condition: String = "",
    val snippet: String = "",
)

/** The model's judgement of one record, with its short reason ("lot of 3", "8 qt, not 6 qt"). */
data class EvidenceVerdict(
    val verdict: Verdict,
    val note: String,
    /**
     * A price the model read from the record's own text when no tool supplied one. Callers use
     * it only after [textMentionsPrice] confirms the number really appears in that text.
     */
    val statedPrice: Double? = null,
)

/**
 * Every record seen during one run, in the order seen, with the model's verdicts.
 *
 * Thread-safe: tools run in parallel and add records concurrently.
 */
class EvidenceStore {
    private val lock = Any()
    private val records = LinkedHashMap<String, Evidence>()
    private val idByUrl = HashMap<String, String>()
    private val verdicts = HashMap<String, EvidenceVerdict>()

    /** Adds [item], or returns the existing record when its URL was already seen. */
    fun add(item: NewEvidence): Evidence =
        synchronized(lock) {
            val key = item.url.trim()
            idByUrl[key]?.let { existing -> return@synchronized records.getValue(existing) }
            val id = "e${records.size + 1}"
            val record =
                Evidence(
                    id = id,
                    source = item.source,
                    title = item.title,
                    url = item.url,
                    platform = item.platform,
                    price = item.price,
                    sold = item.sold,
                    date = item.date,
                    condition = item.condition,
                    snippet = item.snippet,
                )
            records[id] = record
            if (key.isNotEmpty()) idByUrl[key] = id
            record
        }

    fun get(id: String): Evidence? = synchronized(lock) { records[id.trim()] }

    fun all(): List<Evidence> = synchronized(lock) { records.values.toList() }

    /** Replaces the record [id] with [transform] applied; returns false for an unknown id. */
    fun update(
        id: String,
        transform: (Evidence) -> Evidence,
    ): Boolean =
        synchronized(lock) {
            val current = records[id] ?: return@synchronized false
            records[id] = transform(current).copy(id = current.id, url = current.url)
            true
        }

    /**
     * Points the record [id] at [url] with [platform], for a link resolved after it was recorded
     * (a search engine's redirect). Keeps its id and verdict; returns false for an unknown id or
     * when another record already has that address.
     */
    fun relink(
        id: String,
        url: String,
        platform: String?,
    ): Boolean =
        synchronized(lock) {
            val current = records[id] ?: return@synchronized false
            val key = url.trim()
            if (key.isEmpty() || idByUrl[key]?.let { it != id } == true) return@synchronized false
            idByUrl.remove(current.url.trim())
            idByUrl[key] = id
            records[id] = current.copy(url = url, platform = platform ?: current.platform)
            true
        }

    /** Records the model's [verdict] for [id]; returns false for an id no tool returned. */
    fun setVerdict(
        id: String,
        verdict: Verdict,
        note: String,
        statedPrice: Double? = null,
    ): Boolean =
        synchronized(lock) {
            val key = id.trim()
            if (key !in records) return@synchronized false
            verdicts[key] = EvidenceVerdict(verdict, note.take(MAX_NOTE_CHARS), statedPrice?.takeIf { it.isFinite() && it > 0.0 })
            true
        }

    fun verdict(id: String): EvidenceVerdict? = synchronized(lock) { verdicts[id.trim()] }

    fun verdicts(): Map<String, EvidenceVerdict> = synchronized(lock) { verdicts.toMap() }

    /**
     * The ids in [cited] that point at real records and were not marked a reject or a near
     * match. Unknown ids (anything the model made up) are dropped silently.
     */
    fun validMatches(cited: Collection<String>): List<Evidence> =
        synchronized(lock) {
            cited
                .map { it.trim() }
                .distinct()
                .mapNotNull { id ->
                    val record = records[id] ?: return@mapNotNull null
                    val verdict = verdicts[id]?.verdict
                    record.takeIf { verdict == null || verdict == Verdict.MATCH }
                }
        }

    companion object {
        private const val MAX_NOTE_CHARS = 120
    }
}

/**
 * Compact JSON for [records] as the model sees them: id, title, price, sold, date, condition,
 * platform and a snippet cut to [snippetChars]. Keeping results small keeps a run's history
 * near 30,000 to 50,000 input tokens.
 */
fun compactEvidenceJson(
    records: List<Evidence>,
    snippetChars: Int = DEFAULT_SNIPPET_CHARS,
): JsonArray =
    JsonArray().apply {
        records.forEach { record ->
            add(
                JsonObject().apply {
                    addProperty("id", record.id)
                    addProperty("title", record.title.take(MAX_TITLE_CHARS))
                    record.platform?.let { addProperty("platform", it) }
                    record.price?.let { addProperty("price", it) }
                    record.sold?.let { addProperty("sold", it) }
                    if (record.date.isNotBlank()) addProperty("date", record.date)
                    if (record.condition.isNotBlank()) addProperty("condition", record.condition)
                    if (record.pageVerified) addProperty("page_read", true)
                    if (record.snippet.isNotBlank()) addProperty("snippet", record.snippet.take(snippetChars))
                    // The snippet is cut short for the prompt, but a read page's price is usually
                    // further down. Give the model every dollar amount code can confirm, so a
                    // match without a price field can still be priced (see textMentionsPrice).
                    if (record.price == null) {
                        val amounts = dollarAmounts(record.title + "\n" + record.snippet).distinct().take(MAX_AMOUNTS_SHOWN)
                        if (amounts.isNotEmpty()) add("dollar_amounts_in_text", JsonArray().apply { amounts.forEach { add(it) } })
                    }
                },
            )
        }
    }

/**
 * True when [text] shows [price] as a dollar amount ("$45", "$45.00", "$1,045.50"). Lets code
 * accept a price the model read from a snippet only when the snippet really says it.
 */
fun textMentionsPrice(
    text: String,
    price: Double,
): Boolean {
    if (!price.isFinite() || price <= 0.0) return false
    return DOLLAR_AMOUNT.findAll(text).any { match ->
        match.groupValues[1]
            .replace(",", "")
            .toDoubleOrNull()
            ?.let { kotlin.math.abs(it - price) < PRICE_TOLERANCE } == true
    }
}

/** Every dollar amount in [text], in order. */
fun dollarAmounts(text: String): List<Double> = DOLLAR_AMOUNT.findAll(text).mapNotNull { it.groupValues[1].replace(",", "").toDoubleOrNull() }.toList()

private val DOLLAR_AMOUNT = Regex("""(?:US\s?)?\$\s?(\d{1,3}(?:,\d{3})+(?:\.\d{1,2})?|\d+(?:\.\d{1,2})?)""")
private const val PRICE_TOLERANCE = 0.005

const val DEFAULT_SNIPPET_CHARS = 200
private const val MAX_TITLE_CHARS = 140
private const val MAX_AMOUNTS_SHOWN = 6
