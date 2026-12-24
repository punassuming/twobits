package com.shelfsnap.app.data.remote.search

/**
 * Which page-reader backend to use for opening a specific listing URL during price research.
 * Kept separate from [SearchProvider] — reading is a distinct concern from searching, and a
 * saved reader key enables reading independently of which search providers are enabled.
 */
enum class ReaderProvider(
    val key: String,
    val displayName: String,
) {
    JINA("jina", "Jina AI"),
    FIRECRAWL("firecrawl", "Firecrawl"),

    /** Opens pages in a hidden WebView on the phone; needs no key. See [WebViewPageReader]. */
    IN_APP("in-app", "In-app browser"),
    ;

    /** How Debug info and the usage totals name this reader's calls. */
    val readerLabel: String get() = if (this == IN_APP) displayName else "$displayName Reader"

    companion object {
        fun fromKey(key: String): ReaderProvider = entries.firstOrNull { it.key == key } ?: JINA
    }
}
