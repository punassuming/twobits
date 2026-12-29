package com.twobits.webresearch

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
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
import kotlin.coroutines.resume

/**
 * One page the hidden browser loaded: what the page's script gave back, what the page's listing
 * data says, and what the load ran into.
 */
data class LoadedPage(
    val url: String,
    val data: ListingPageData?,
    val httpStatus: Int?,
    /** The bot-check phrase the page shows instead of its content, if any. */
    val botCheck: String?,
    /** A few words for Debug info: load time, HTTP status, what the page held. */
    val diagnosis: String,
) {
    /** The site says the page is gone (HTTP 404 or 410). */
    val gone: Boolean get() = httpStatus == HTTP_NOT_FOUND || httpStatus == HTTP_GONE

    /** How the page stands in the research tray. */
    val trayState: Pair<ResearchTabState, String?> get() = trayStateForRead(httpStatus, data, botCheck)

    private companion object {
        const val HTTP_NOT_FOUND = 404
        const val HTTP_GONE = 410
    }
}

/**
 * Loads a page in a hidden WebView on the phone and reads its listing data, the way the phone's
 * browser would, from the user's own connection. Cloud readers are blocked by most marketplaces
 * (8 of 13 pages on Shelf Snap's Dec 24 run); this isn't. It only reads: no clicks, typing or
 * sign-in, and nothing gets past a bot check or block page.
 *
 * Limits that keep it polite and within a phone's means: at most [maxLivePages] pages at once,
 * [SAME_HOST_GAP_MS] between pages on one site, [PAGE_TIMEOUT_MS] a page, and every WebView is
 * destroyed once read. Pages leave their own site only by redirect within it.
 */
class HiddenPageLoader(
    private val context: Context,
    /**
     * The browser profile the loader uses, so a sign-in in the visible browser doesn't carry over;
     * null for the default profile, which shares the visible browser's sign-ins.
     */
    private val profileName: String?,
    maxLivePages: Int = MAX_LIVE_PAGES,
) {
    private val live = Semaphore(maxLivePages)
    private val hostLock = Mutex()
    private val lastVisit = mutableMapOf<String, Long>()

    /**
     * Loads [pageUrl] and reads it; null when it isn't a web address the loader can open.
     * [onOpen] runs when the page's turn comes and it starts to load.
     */
    suspend fun load(
        pageUrl: String,
        onOpen: () -> Unit = {},
    ): LoadedPage? {
        val host = hostOf(pageUrl) ?: return null
        return live.withPermit {
            waitForHost(host)
            onOpen()
            val started = System.currentTimeMillis()
            val record = PageLoadRecord()
            val json = withTimeoutOrNull(PAGE_TIMEOUT_MS) { withContext(Dispatchers.Main) { load(pageUrl, record) } }
            val data = json?.let { parseListingPage(it) }
            val botCheck = data?.text?.lowercase()?.let { page -> BOT_CHECK_PHRASES.firstOrNull { it in page } }
            LoadedPage(
                url = pageUrl,
                data = data,
                httpStatus = record.httpStatus,
                botCheck = botCheck,
                diagnosis = record.describe(json, System.currentTimeMillis() - started),
            )
        }
    }

    /** What one page load ran into, written from the WebView's callbacks on the main thread. */
    private class PageLoadRecord {
        var httpStatus: Int? = null
        var loadError: String? = null
        val stoppedNavigations = mutableListOf<String>()
        var stoppedAppOpen = false
        var finishedLoading = false
        var gaveUp = false
        var browserShutDown = false

        fun describe(
            json: String?,
            elapsedMs: Long,
        ): String {
            val parts = mutableListOf<String>()
            parts += String.format(Locale.US, "%.1f s", elapsedMs / MILLIS_PER_SECOND)
            httpStatus?.let { parts += "HTTP $it" }
            if (browserShutDown) parts += "Android shut down the hidden browser to free memory"
            loadError?.let { parts += "load error: $it" }
            // Facebook listings try to open the Facebook app (fb://marketplace_product_details).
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
        record: PageLoadRecord,
    ): String? =
        suspendCancellableCoroutine { cont ->
            val main = Handler(Looper.getMainLooper())
            val view = WebView(context)
            useProfile(view)
            var done = false

            fun finish(result: String?) {
                if (done) return
                done = true
                main.removeCallbacksAndMessages(null)
                runCatching { view.stopLoading() }
                view.destroy()
                if (cont.isActive) cont.resume(result)
            }

            // Many listing pages never finish loading (ads, trackers): on Rich's Dec 28 run 18 of 22
            // pages ran to the time limit though most had their price after a few seconds. The
            // page is looked at every second from early on, and the read ends once it shows a
            // price, so a priced page costs seconds, not the whole limit.
            fun pollForPrice() {
                if (done) return
                view.evaluateJavascript(LISTING_EXTRACT_SCRIPT) { json ->
                    val data = runCatching { parseListingPage(json.orEmpty()) }.getOrNull()
                    if (data?.price != null && !data.title.isNullOrBlank()) {
                        finish(json)
                    } else {
                        main.postDelayed({ pollForPrice() }, POLL_STEP_MS)
                    }
                }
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
                        // Stay on the page's own site: no app links, sign-in hand-offs to other
                        // domains or other schemes.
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
                        if (!request.isForMainFrame) return
                        record.httpStatus = errorResponse.statusCode
                        // The site says the page is gone: its text is all there is to read, so
                        // take it once it has had a moment to show, rather than wait out the limit.
                        if (errorResponse.statusCode == HTTP_NOT_FOUND || errorResponse.statusCode == HTTP_GONE) {
                            main.postDelayed({
                                if (!done) view.evaluateJavascript(LISTING_EXTRACT_SCRIPT) { finish(it) }
                            }, GONE_SETTLE_MS)
                        }
                    }

                    override fun onReceivedError(
                        v: WebView,
                        request: WebResourceRequest,
                        error: WebResourceError,
                    ) {
                        if (request.isForMainFrame) record.loadError = error.description?.toString()?.take(MAX_ERROR_CHARS)
                    }

                    // Android may shut down the browser's page process to free memory, and every
                    // hidden page goes with it. Left unhandled, that closes the app; handled, the
                    // read just ends with nothing, like a page that didn't load.
                    override fun onRenderProcessGone(
                        v: WebView,
                        detail: RenderProcessGoneDetail,
                    ): Boolean {
                        record.browserShutDown = true
                        finish(null)
                        return true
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
                runCatching { view.evaluateJavascript(LISTING_EXTRACT_SCRIPT) { finish(it) } }.onFailure { finish(null) }
            }, PAGE_TIMEOUT_MS - GIVE_UP_MARGIN_MS)
            runCatching { view.loadUrl(pageUrl) }.onFailure {
                Log.w(TAG, "WebView load failed: ${it.javaClass.simpleName}")
                finish(null)
            }
            main.postDelayed({ pollForPrice() }, FIRST_POLL_MS)
        }

    /** Puts the hidden browser in a profile of its own where the device supports it. */
    private fun useProfile(view: WebView) {
        val profileName = profileName ?: return
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) return
        runCatching {
            ProfileStore.getInstance().getOrCreateProfile(profileName)
            WebViewCompat.setProfile(view, profileName)
        }.onFailure { Log.w(TAG, "Reader profile not set: ${it.javaClass.simpleName}") }
    }

    private companion object {
        const val TAG = "HiddenPageLoader"

        // Five at once on Rich's word (Dec 29), now that a read ends once the price shows and a
        // page process that Android shuts down no longer closes the app.
        const val MAX_LIVE_PAGES = 5
        const val SAME_HOST_GAP_MS = 1_500L
        const val PAGE_TIMEOUT_MS = 15_000L
        const val GIVE_UP_MARGIN_MS = 1_000L
        const val FIRST_SETTLE_MS = 1_200L
        const val SETTLE_STEP_MS = 1_000L
        const val SETTLE_ATTEMPTS = 4
        const val FIRST_POLL_MS = 1_500L
        const val POLL_STEP_MS = 1_000L
        const val GONE_SETTLE_MS = 800L
        const val HTTP_NOT_FOUND = 404
        const val HTTP_GONE = 410
        const val WIDTH_PX = 1080
        const val HEIGHT_PX = 2400
        const val MAX_ERROR_CHARS = 60
        const val MILLIS_PER_SECOND = 1_000.0
    }
}

private fun hostOf(url: String): String? = runCatching { URI(url).host?.lowercase() }.getOrNull()

/** The site a host belongs to, as its last two labels: m.ebay.com and www.ebay.com are one site. */
fun siteOf(url: String): String? =
    hostOf(url)
        ?.split('.')
        ?.takeLast(2)
        ?.joinToString(".")

/** Words a bot check or block page shows instead of the listing (eBay's reads "Pardon Our Interruption"). */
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

/**
 * How a page the hidden browser read stands in the tray: gone when the site said 404 or 410,
 * waiting for you when nothing came back or the page is a bot check or sign-in wall, else read
 * with or without a price.
 */
fun trayStateForRead(
    httpStatus: Int?,
    data: ListingPageData?,
    botCheck: String?,
): Pair<ResearchTabState, String?> =
    when {
        httpStatus == 404 || httpStatus == 410 -> ResearchTabState.GONE to "the site says it's gone (HTTP $httpStatus)"
        data == null -> ResearchTabState.NEEDS_YOU to "the page didn't load in time"
        data.price != null -> ResearchTabState.PRICED to null
        botCheck != null -> ResearchTabState.NEEDS_YOU to "shows a bot check"
        // Facebook shows a "Log in" button on a listing it shows in full (Rich's Dec 26 run): a
        // page that shows the listing's title is the listing, not a sign-in wall.
        SIGN_IN_WORDS.any { it in data.text.lowercase() } && data.text.length < SIGN_IN_PAGE_CHARS && !showsListingTitle(data.text, data.title) ->
            ResearchTabState.NEEDS_YOU to "asks you to sign in"
        httpStatus != null && httpStatus >= HTTP_ERROR -> ResearchTabState.NEEDS_YOU to "the site answered HTTP $httpStatus"
        else -> ResearchTabState.NO_PRICE to "no listing price on the page"
    }

private val SIGN_IN_WORDS = listOf("log in", "sign in", "log into", "create new account")
private const val SIGN_IN_PAGE_CHARS = 2_000
private const val HTTP_ERROR = 400
