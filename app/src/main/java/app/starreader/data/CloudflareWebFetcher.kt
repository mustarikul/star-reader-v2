package app.starreader.data

import android.annotation.SuppressLint
import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONTokener
import org.jsoup.HttpStatusException
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import java.io.IOException
import java.util.Locale
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.resume

/**
 * Fetches HTML for Cloudflare-protected sites (such as New Age).
 *
 * Fast path: tries Jsoup directly with any cached `cf_clearance` cookies and matching User-Agent.
 * Fallback: resolves the Cloudflare JS challenge once using an offscreen Android WebView, saves
 * the resulting cookies for subsequent fast Jsoup requests, and returns the rendered DOM.
 */
internal object CloudflareWebFetcher {
    private val contextRef = AtomicReference<Context?>(null)
    private val webViewMutex = Mutex()
    @Volatile
    private var cachedUserAgent: String? = null

    private const val CHALLENGE_TIMEOUT_MS = 15_000L
    private const val POLL_INTERVAL_MS = 450L

    fun init(context: Context) {
        contextRef.compareAndSet(null, context.applicationContext)
    }

    private fun isChallenge(html: String, title: String = ""): Boolean {
        val lowerTitle = title.lowercase(Locale.ENGLISH)
        if (lowerTitle.contains("just a moment") || lowerTitle.contains("attention required")) {
            return true
        }
        val head = if (html.length > 16_000) html.substring(0, 16_000) else html
        val lower = head.lowercase(Locale.ENGLISH)
        return lower.contains("<title>just a moment") ||
            lower.contains("challenges.cloudflare.com") ||
            lower.contains("__cf_chl_") ||
            lower.contains("cf-browser-verification")
    }

    private fun defaultUserAgent(ctx: Context): String {
        cachedUserAgent?.let { return it }
        return try {
            WebSettings.getDefaultUserAgent(ctx).also { cachedUserAgent = it }
        } catch (_: Exception) {
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"
        }
    }

    private fun cookiesFor(url: String): String? = try {
        CookieManager.getInstance().getCookie(url)
    } catch (_: Exception) {
        null
    }

    private fun siteLabel(url: String): String = when {
        url.contains("newagebd.net", ignoreCase = true) -> "New Age"
        url.contains("tbsnews.net", ignoreCase = true) -> "The Business Standard"
        else -> try {
            java.net.URI(url).host ?: "this site"
        } catch (_: Exception) {
            "this site"
        }
    }

    suspend fun fetchDocument(url: String): Document {
        val ctx = contextRef.get()
        // Fast path: reuse cached Cloudflare clearance cookies directly over HTTP.
        val fastDoc = withContext(Dispatchers.IO) {
            try {
                val ua = ctx?.let { defaultUserAgent(it) }
                    ?: "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 " +
                    "(KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"
                val conn = Jsoup.connect(url)
                    .userAgent(ua)
                    .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                    .header("Accept-Language", "en-US,en;q=0.9")
                    .timeout(15_000)
                    .followRedirects(true)
                    .maxBodySize(0)
                val cookies = cookiesFor(url)
                if (!cookies.isNullOrBlank()) {
                    conn.header("Cookie", cookies)
                }
                val doc = conn.get()
                if (!isChallenge(doc.html(), doc.title())) doc else null
            } catch (e: HttpStatusException) {
                if (e.statusCode == 403 || e.statusCode == 503 || e.statusCode == 429) null
                else throw e
            } catch (_: Exception) {
                null
            }
        }
        if (fastDoc != null) return fastDoc

        val label = siteLabel(url)
        val appCtx = ctx ?: throw IOException("Couldn't initialize browser verification for $label.")
        return webViewMutex.withLock {
            // Re-check fast path in case a concurrent call just refreshed cf_clearance cookies.
            val retryDoc = withContext(Dispatchers.IO) {
                val cookies = cookiesFor(url)
                if (cookies.isNullOrBlank() || !cookies.contains("cf_clearance")) return@withContext null
                try {
                    val ua = defaultUserAgent(appCtx)
                    val doc = Jsoup.connect(url)
                        .userAgent(ua)
                        .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                        .header("Accept-Language", "en-US,en;q=0.9")
                        .header("Cookie", cookies)
                        .timeout(15_000)
                        .followRedirects(true)
                        .maxBodySize(0)
                        .get()
                    if (!isChallenge(doc.html(), doc.title())) doc else null
                } catch (_: Exception) {
                    null
                }
            }
            if (retryDoc != null) return@withLock retryDoc

            fetchViaWebView(appCtx, url)
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun fetchViaWebView(context: Context, url: String): Document =
        withContext(Dispatchers.Main) {
            val webView = WebView(context)
            var lastError: String? = null
            var pageLoaded = false

            try {
                val cookieManager = CookieManager.getInstance()
                cookieManager.setAcceptCookie(true)
                cookieManager.setAcceptThirdPartyCookies(webView, true)

                webView.settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = true
                    databaseEnabled = false
                    loadsImagesAutomatically = false
                    blockNetworkImage = true
                    useWideViewPort = true
                    loadWithOverviewMode = true
                    cacheMode = WebSettings.LOAD_DEFAULT
                    cachedUserAgent = userAgentString
                }

                webView.webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView?, finishedUrl: String?) {
                        pageLoaded = true
                    }

                    override fun onReceivedError(
                        view: WebView?,
                        request: WebResourceRequest?,
                        error: WebResourceError?,
                    ) {
                        if (request?.isForMainFrame == true) {
                            lastError = error?.description?.toString()
                        }
                    }
                }

                webView.loadUrl(url)

                val deadline = System.currentTimeMillis() + CHALLENGE_TIMEOUT_MS
                val probeJs = """
                    (function() {
                      var t = (document.title || '').toLowerCase();
                      var h = document.documentElement ? document.documentElement.outerHTML : '';
                      if (t.indexOf('just a moment') !== -1 || t.indexOf('attention required') !== -1) return '__CF_WAIT__';
                      if (h.indexOf('challenges.cloudflare.com') !== -1 || h.indexOf('__cf_chl_') !== -1) return '__CF_WAIT__';
                      if (h.length < 1800) return '__CF_WAIT__';
                      return h;
                    })();
                """.trimIndent()

                val label = siteLabel(url)
                while (System.currentTimeMillis() < deadline) {
                    delay(POLL_INTERVAL_MS)
                    if (!pageLoaded && lastError != null) {
                        throw IOException("Couldn't reach $label ($lastError).")
                    }
                    val raw = suspendEval(webView, probeJs)
                    val decoded = decodeJsString(raw)
                    if (!decoded.isNullOrBlank() && decoded != "__CF_WAIT__" && !isChallenge(decoded)) {
                        try {
                            cookieManager.flush()
                        } catch (_: Exception) {
                        }
                        return@withContext Jsoup.parse(decoded, url)
                    }
                }

                throw IOException("$label verification timed out. Please try again.")
            } finally {
                try {
                    webView.stopLoading()
                    webView.loadUrl("about:blank")
                    webView.destroy()
                } catch (_: Exception) {
                }
            }
        }

    private suspend fun suspendEval(webView: WebView, script: String): String? =
        kotlinx.coroutines.suspendCancellableCoroutine { cont ->
            try {
                webView.evaluateJavascript(script) { value ->
                    if (cont.isActive) cont.resume(value)
                }
            } catch (_: Exception) {
                if (cont.isActive) cont.resume(null)
            }
        }

    private fun decodeJsString(raw: String?): String? {
        if (raw.isNullOrBlank() || raw == "null") return null
        return try {
            JSONTokener(raw).nextValue() as? String
        } catch (_: Exception) {
            raw
        }
    }
}
