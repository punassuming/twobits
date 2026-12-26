package com.shelfsnap.app.data.remote.search

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.net.URI
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume

/**
 * Reads a listing page in a hidden WebView on the phone, the "In-app browser" page reader.
 *
 * Cloud readers like Jina are blocked by eBay, Mercari and OfferUp (8 of 13 pages on the Dec 24
 * Sony remote run). This loads the page the way the phone's browser would, from the user's own
 * connection, then reads its structured listing data and visible text ([LISTING_EXTRACT_SCRIPT]).
 * It only reads: no clicks, typing or sign-in.
 *
 * Limits that keep it polite and within a phone's means: at most [MAX_LIVE_PAGES] pages at once,
 * [SAME_HOST_GAP_MS] between pages on one site, [PAGE_TIMEOUT_MS] a page, and every WebView is
 * destroyed once read. Pages leave their own domain only by redirect within it.
 *
 * eBay pages are never opened here (eBay's API licence question is still open with eBay); they go
 * to Jina as before when the user has a Jina key, else they aren't read.
 */
@Singleton
class WebViewPageReader
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val jina: JinaReaderService,
        private val tray: ResearchTabTracker,
    ) : PageReaderService {
        private val live = Semaphore(MAX_LIVE_PAGES)
        private val hostLock = Mutex()
        private val lastVisit = mutableMapOf<String, Long>()
        private val diagnoses = ConcurrentHashMap<String, String>()

        override fun lastDiagnosis(pageUrl: String): String? = diagnoses[pageUrl]

        override suspend fun read(
            pageUrl: String,
            apiKey: String,
            maxChars: Int,
        ): String? {
            val host = hostOf(pageUrl) ?: return null.also { diagnoses[pageUrl] = "not a web address it can open" }
            if (isSearchOnlyMarketplace(pageUrl)) return null.also { diagnoses[pageUrl] = "not opened: this marketplace is priced from search results only" }
            if (marketplaceHostKey(pageUrl) == "ebay") {
                val jinaKey = apiKey.takeIf { it.isNotBlank() && it != IN_APP_READER_KEY }
                if (jinaKey == null) {
                    diagnoses[pageUrl] = "eBay pages aren't opened in the in-app browser, and no Jina key is saved"
                    return null
                }
                val text = jina.read(pageUrl, jinaKey, maxChars)
                diagnoses[pageUrl] =
                    "eBay pages aren't opened in the in-app browser; sent to Jina, which " +
                    (text?.let { "returned ${it.trim().length} chars" } ?: "returned nothing")
                return text
            }
            return live.withPermit {
                waitForHost(host)
                tray.opening(pageUrl)
                val started = System.currentTimeMillis()
                val load = PageLoad()
                val json = withTimeoutOrNull(PAGE_TIMEOUT_MS) { withContext(Dispatchers.Main) { load(pageUrl, load) } }
                diagnoses[pageUrl] = load.describe(json, System.currentTimeMillis() - started)
                val data = json?.let { parseListingPage(it) }
                val botCheck = data?.text?.lowercase()?.let { page -> BOT_CHECK_PHRASES.firstOrNull { it in page } }
                val (state, note) = trayStateForRead(load.httpStatus, data, botCheck)
                tray.finished(pageUrl, data?.title.orEmpty(), state, data?.price, note)
                val text = data?.toReaderText(maxChars)?.takeIf { it.isNotBlank() }
                // A listing the site says is gone (Mercari answers HTTP 410 "Not Available") isn't
                // a live listing, though the page has text: say so in words the listing check knows.
                if (load.httpStatus in GONE_STATUSES) goneListingText(load.httpStatus ?: 0) else text
            }
        }

        /** What one page load ran into, written from the WebView's callbacks on the main thread. */
        private class PageLoad {
            var httpStatus: Int? = null
            var loadError: String? = null
            val stoppedNavigations = mutableListOf<String>()
            var stoppedAppOpen = false
            var finishedLoading = false
            var gaveUp = false

            fun describe(
                json: String?,
                elapsedMs: Long,
            ): String {
                val parts = mutableListOf<String>()
                parts += String.format(Locale.US, "%.1f s", elapsedMs / MILLIS_PER_SECOND)
                httpStatus?.let { parts += "HTTP $it" }
                loadError?.let { parts += "load error: $it" }
                // Facebook listings try to open the Facebook app (fb://marketplace_product_details),
                // which read as "stopped a move to marketplace_product_details" on Dec 25.
                if (stoppedAppOpen) parts += "kept it from opening an app"
                if (stoppedNavigations.isNotEmpty()) parts += "stopped a move to ${stoppedNavigations.distinct().take(2).joinToString(", ")}"
                when {
                    json == null -> parts += if (finishedLoading) "the page gave nothing back" else "timed out before the page loaded"
                    else -> {
                        if (gaveUp) parts += "page still loading at the time limit"
                        parts += describeListingPage(json)
                        val text = parseListingPage(json).text.lowercase()
                        BOT_CHECK_PHRASES.firstOrNull { it in text }?.let { parts += "looks like a bot check (\"$it\")" }
                    }
                }
                return parts.joinToString(" · ")
            }
        }

        /** Keeps [SAME_HOST_GAP_MS] between two page loads on one site. */
        private suspend fun waitForHost(host: String) {
            val wait =
                hostLock.withLock {
                    val now = System.currentTimeMillis()
                    val next = maxOf(now, (lastVisit[host] ?: 0L) + SAME_HOST_GAP_MS)
                    lastVisit[host] = next
                    next - now
                }
            if (wait > 0) delay(wait)
        }

        @SuppressLint("SetJavaScriptEnabled")
        private suspend fun load(
            pageUrl: String,
            record: PageLoad,
        ): String? =
            suspendCancellableCoroutine { cont ->
                val main = Handler(Looper.getMainLooper())
                val view = WebView(context)
                useReaderProfile(view)
                var done = false

                fun finish(result: String?) {
                    if (done) return
                    done = true
                    main.removeCallbacksAndMessages(null)
                    view.stopLoading()
                    view.destroy()
                    if (cont.isActive) cont.resume(result)
                }

                fun extract(attemptsLeft: Int) {
                    if (done) return
                    view.evaluateJavascript(LISTING_EXTRACT_SCRIPT) { json ->
                        // Pages that build themselves with script may not have their data yet:
                        // look again a few times before taking what's there.
                        val data = runCatching { parseListingPage(json.orEmpty()) }.getOrNull()
                        if (data?.price == null && attemptsLeft > 0) {
                            main.postDelayed({ extract(attemptsLeft - 1) }, SETTLE_STEP_MS)
                        } else {
                            finish(json)
                        }
                    }
                }

                view.settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = true
                    allowFileAccess = false
                    allowContentAccess = false
                    mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    setGeolocationEnabled(false)
                    javaScriptCanOpenWindowsAutomatically = false
                    setSupportMultipleWindows(false)
                    blockNetworkImage = true
                    mediaPlaybackRequiresUserGesture = true
                }
                // Laid out at phone size, so pages that check their size render their listing.
                view.measure(View.MeasureSpec.makeMeasureSpec(WIDTH_PX, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(HEIGHT_PX, View.MeasureSpec.EXACTLY))
                view.layout(0, 0, WIDTH_PX, HEIGHT_PX)
                val site = siteOf(pageUrl)
                view.webViewClient =
                    object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(
                            v: WebView,
                            request: WebResourceRequest,
                        ): Boolean {
                            // Stay on the listing's own site: no app links, sign-in hand-offs to
                            // other domains or other schemes.
                            val target = request.url
                            val appLink = target.scheme != "https" && target.scheme != "http"
                            val stop = target.scheme != "https" || siteOf(target.toString()) != site
                            when {
                                !stop -> Unit
                                appLink -> record.stoppedAppOpen = true
                                else -> record.stoppedNavigations += (target.host ?: "another site")
                            }
                            return stop
                        }

                        override fun onReceivedHttpError(
                            v: WebView,
                            request: WebResourceRequest,
                            errorResponse: WebResourceResponse,
                        ) {
                            if (request.isForMainFrame) record.httpStatus = errorResponse.statusCode
                        }

                        override fun onReceivedError(
                            v: WebView,
                            request: WebResourceRequest,
                            error: WebResourceError,
                        ) {
                            if (request.isForMainFrame) record.loadError = error.description?.toString()?.take(MAX_ERROR_CHARS)
                        }

                        override fun onPageFinished(
                            v: WebView,
                            url: String,
                        ) {
                            if (record.finishedLoading) return
                            record.finishedLoading = true
                            main.postDelayed({ extract(SETTLE_ATTEMPTS) }, FIRST_SETTLE_MS)
                        }
                    }
                cont.invokeOnCancellation { main.post { finish(null) } }
                main.postDelayed({
                    record.gaveUp = true
                    extractOrGiveUp(view, ::finish)
                }, PAGE_TIMEOUT_MS - GIVE_UP_MARGIN_MS)
                runCatching { view.loadUrl(pageUrl) }.onFailure {
                    Log.w(TAG, "WebView load failed: ${it.javaClass.simpleName}")
                    finish(null)
                }
            }

        /**
         * Puts the hidden reader in a browser profile of its own, where the device supports it, so
         * a site you sign in to in the research tray's browser doesn't sign the reader in too.
         */
        private fun useReaderProfile(view: WebView) {
            if (!WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) return
            runCatching {
                ProfileStore.getInstance().getOrCreateProfile(READER_PROFILE)
                WebViewCompat.setProfile(view, READER_PROFILE)
            }.onFailure { Log.w(TAG, "Reader profile not set: ${it.javaClass.simpleName}") }
        }

        /** At the time limit, takes whatever the page has rather than nothing. */
        private fun extractOrGiveUp(
            view: WebView,
            finish: (String?) -> Unit,
        ) {
            runCatching { view.evaluateJavascript(LISTING_EXTRACT_SCRIPT) { finish(it) } }.onFailure { finish(null) }
        }

        private companion object {
            const val TAG = "WebViewPageReader"
            const val READER_PROFILE = "shelfsnap-research-reader"
            const val MAX_LIVE_PAGES = 3
            const val SAME_HOST_GAP_MS = 1_500L
            const val PAGE_TIMEOUT_MS = 15_000L
            const val GIVE_UP_MARGIN_MS = 1_000L
            const val FIRST_SETTLE_MS = 1_200L
            const val SETTLE_STEP_MS = 1_000L
            const val SETTLE_ATTEMPTS = 4
            const val WIDTH_PX = 1080
            const val HEIGHT_PX = 2400
            const val MAX_ERROR_CHARS = 60
            val GONE_STATUSES = setOf(404, 410)
            const val MILLIS_PER_SECOND = 1_000.0
            val BOT_CHECK_PHRASES =
                listOf(
                    "verify you are human",
                    "verify you're human",
                    "pardon our interruption",
                    "are you a robot",
                    "just a moment",
                    "access denied",
                    "enable javascript and cookies",
                    "captcha",
                )
        }
    }

/**
 * The reader text for a listing the site says is gone. It starts with [GONE_LISTING_MARK], which the
 * listing check sets aside as a dead listing rather than as a blocked page.
 */
internal fun goneListingText(status: Int): String = "$GONE_LISTING_MARK the site answered HTTP $status (page not found), so it was sold or removed."

/** Starts the reader text of a listing the site says is gone. */
const val GONE_LISTING_MARK = "This listing is gone:"

/** Stands in for a reader key when the in-app browser is the reader: it needs none. */
const val IN_APP_READER_KEY = "in-app-browser"

private fun hostOf(url: String): String? = runCatching { URI(url).host?.lowercase() }.getOrNull()

/** The site a host belongs to, as its last two labels: m.ebay.com and www.ebay.com are one site. */
internal fun siteOf(url: String): String? =
    hostOf(url)
        ?.split('.')
        ?.takeLast(2)
        ?.joinToString(".")
