package com.shelfsnap.app.data.remote.search

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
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
    ) : PageReaderService {
        private val live = Semaphore(MAX_LIVE_PAGES)
        private val hostLock = Mutex()
        private val lastVisit = mutableMapOf<String, Long>()

        override suspend fun read(
            pageUrl: String,
            apiKey: String,
            maxChars: Int,
        ): String? {
            val host = hostOf(pageUrl) ?: return null
            if (marketplaceHostKey(pageUrl) == "ebay") {
                return apiKey.takeIf { it.isNotBlank() && it != IN_APP_READER_KEY }?.let { jina.read(pageUrl, it, maxChars) }
            }
            return live.withPermit {
                waitForHost(host)
                val json = withTimeoutOrNull(PAGE_TIMEOUT_MS) { withContext(Dispatchers.Main) { load(pageUrl) } }
                json?.let { parseListingPage(it).toReaderText(maxChars) }?.takeIf { it.isNotBlank() }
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
        private suspend fun load(pageUrl: String): String? =
            suspendCancellableCoroutine { cont ->
                val main = Handler(Looper.getMainLooper())
                val view = WebView(context)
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
                            return target.scheme != "https" || siteOf(target.toString()) != site
                        }

                        override fun onPageFinished(
                            v: WebView,
                            url: String,
                        ) {
                            main.postDelayed({ extract(SETTLE_ATTEMPTS) }, FIRST_SETTLE_MS)
                        }
                    }
                cont.invokeOnCancellation { main.post { finish(null) } }
                main.postDelayed({ extractOrGiveUp(view, ::finish) }, PAGE_TIMEOUT_MS - GIVE_UP_MARGIN_MS)
                runCatching { view.loadUrl(pageUrl) }.onFailure {
                    Log.w(TAG, "WebView load failed: ${it.javaClass.simpleName}")
                    finish(null)
                }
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
            const val MAX_LIVE_PAGES = 3
            const val SAME_HOST_GAP_MS = 1_500L
            const val PAGE_TIMEOUT_MS = 15_000L
            const val GIVE_UP_MARGIN_MS = 1_000L
            const val FIRST_SETTLE_MS = 1_200L
            const val SETTLE_STEP_MS = 1_000L
            const val SETTLE_ATTEMPTS = 4
            const val WIDTH_PX = 1080
            const val HEIGHT_PX = 2400
        }
    }

/** Stands in for a reader key when the in-app browser is the reader: it needs none. */
const val IN_APP_READER_KEY = "in-app-browser"

private fun hostOf(url: String): String? = runCatching { URI(url).host?.lowercase() }.getOrNull()

/** The site a host belongs to, as its last two labels: m.ebay.com and www.ebay.com are one site. */
internal fun siteOf(url: String): String? =
    hostOf(url)
        ?.split('.')
        ?.takeLast(2)
        ?.joinToString(".")
