package com.twobits.pricedrop.data.research

import android.content.Context
import com.twobits.debuglog.DebugLogEntry
import com.twobits.debuglog.DebugLogEntryType
import com.twobits.debuglog.DebugLogStore
import com.twobits.pricedrop.data.model.WatchedProduct
import com.twobits.webresearch.LoadedPage
import com.twobits.webresearch.ResearchTab
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.URI
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Keeps each product's last research run (Rich, Dec 30): the whole run as a JSON file to share
 * from the research tray, and a line for each page read and for the run in Debug info's log, so a
 * shared debug log shows what research did too.
 */
@Singleton
class ResearchRunStore
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val debugLog: DebugLogStore,
    ) {
        private val dir: File get() = File(context.filesDir, DIR)

        /** A new run log for [product]. */
        fun start(
            kind: String,
            product: WatchedProduct,
        ): ResearchRunLog = ResearchRunLog(kind, product)

        /** Notes one page read in the run's log and in Debug info's log. */
        suspend fun pageRead(
            log: ResearchRunLog,
            url: String,
            startMs: Long,
            endMs: Long,
            page: LoadedPage?,
            tab: ResearchTab,
        ) {
            log.page(url, startMs, endMs, page, tab)
            record(
                DebugLogEntry(
                    timestampMs = endMs,
                    type = DebugLogEntryType.SERVICE_CALL,
                    op = "research-page",
                    endpoint = hostOf(url),
                    requestSummary = url.take(MAX_URL_CHARS),
                    success = tab.price != null,
                    httpStatus = page?.httpStatus,
                    responseSnippet = "${tab.state.name}${tab.note?.let { " ($it)" }.orEmpty()} · ${page?.diagnosis ?: "the page didn't open"}".take(MAX_SNIPPET_CHARS),
                    durationMs = endMs - startMs,
                ),
            )
        }

        /** Saves [log] as the product's last run, and notes the run in Debug info's log. */
        suspend fun save(
            productId: Long,
            log: ResearchRunLog,
            message: String,
        ) {
            withContext(Dispatchers.IO) {
                runCatching {
                    dir.mkdirs()
                    File(dir, fileName(productId)).writeText(log.toJson())
                }
            }
            record(
                DebugLogEntry(
                    timestampMs = System.currentTimeMillis(),
                    type = DebugLogEntryType.SERVICE_CALL,
                    op = "research-run",
                    endpoint = log.kind,
                    requestSummary = log.summary(),
                    success = true,
                    responseSnippet = message.take(MAX_SNIPPET_CHARS),
                    durationMs = System.currentTimeMillis() - log.startedAt,
                ),
            )
        }

        /** True when a research run is saved for [productId]. */
        fun hasRun(productId: Long): Boolean = File(dir, fileName(productId)).exists()

        /** The product's last run copied to [cacheDir] for sharing; null when there's none. */
        suspend fun exportFile(
            productId: Long,
            cacheDir: File,
        ): File? =
            withContext(Dispatchers.IO) {
                runCatching {
                    val saved = File(dir, fileName(productId)).takeIf { it.exists() } ?: return@runCatching null
                    File(cacheDir, "pricedrop-research-$productId.json").also { saved.copyTo(it, overwrite = true) }
                }.getOrNull()
            }

        private suspend fun record(entry: DebugLogEntry) {
            // The log rewrites its file on every line, so off the main thread.
            withContext(Dispatchers.IO) { runCatching { debugLog.record(entry) } }
        }

        private companion object {
            const val DIR = "research-runs"
            const val MAX_URL_CHARS = 300
            const val MAX_SNIPPET_CHARS = 500

            fun fileName(productId: Long) = "product-$productId.json"

            fun hostOf(url: String): String? = runCatching { URI(url).host?.removePrefix("www.") }.getOrNull()
        }
    }
