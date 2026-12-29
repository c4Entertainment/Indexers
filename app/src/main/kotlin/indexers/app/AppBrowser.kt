package indexers.app

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.View
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import indexers.SiteBrowser
import org.json.JSONArray
import org.json.JSONTokener
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/** Android's own browser: shown in [CheckActivity] for a check, unseen for the pages after it. They share their cookies. */
internal class AppBrowser(
    private val context: Context,
) : SiteBrowser {
    private val main = Handler(Looper.getMainLooper())

    /** So many pages at a time. */
    private val room = Semaphore(2)

    override fun show(
        url: String,
        passed: () -> Unit,
    ) {
        CheckActivity.passed = passed
        context.startActivity(Intent(context, CheckActivity::class.java).putExtra(CheckActivity.URL, url).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    override fun page(
        url: String,
        timeoutMillis: Long,
    ): SiteBrowser.Page? {
        val until = System.nanoTime() + timeoutMillis * 1_000_000
        if (!room.tryAcquire(timeoutMillis, TimeUnit.MILLISECONDS)) throw TimeoutException()
        val came = CompletableFuture<SiteBrowser.Page?>()
        var view: WebView? = null
        var opening: Opening? = null
        try {
            main.post {
                runCatching {
                    view =
                        WebView(context).apply {
                            measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY))
                            layout(0, 0, 1080, 1920)
                            // Its words are all that is read.
                            settings.blockNetworkImage = true
                            opening = opensSites { page -> came.complete(page) }
                            loadUrl(url)
                        }
                }.onFailure { came.completeExceptionally(it) }
            }
            return try {
                came.get(until - System.nanoTime(), TimeUnit.NANOSECONDS)
            } catch (late: TimeoutException) {
                if (opening?.isCheck == true) null else throw late
            }
        } finally {
            main.post {
                opening?.end()
                view?.stopLoading()
                view?.destroy()
            }
            room.release()
        }
    }
}

/** A site being opened in a view: looked at until it is there, not until all its adverts are. */
internal class Opening(
    private val view: WebView,
    private val came: (SiteBrowser.Page) -> Unit,
) : Runnable {
    private val main = Handler(Looper.getMainLooper())
    private var over = false

    /** Whether the check is what is shown. */
    @Volatile
    var isCheck = false
        private set

    fun begin() = main.postDelayed(this, LOOK_MILLIS)

    fun end() {
        over = true
        main.removeCallbacks(this)
    }

    override fun run() {
        if (over) return
        view.evaluateJavascript("document.readyState == 'loading' ? null : [location.href, document.documentElement.outerHTML]") { said ->
            if (over) return@evaluateJavascript
            val read = runCatching { JSONTokener(said).nextValue() as? JSONArray }.getOrNull()
            val url = read?.getString(0).orEmpty()
            val html = read?.getString(1).orEmpty()
            isCheck = SiteBrowser.isCheck(html)
            if (url.startsWith("http") && !isCheck && html.length > BLANK) {
                end()
                CookieManager.getInstance().flush()
                came(SiteBrowser.Page(url, html))
            } else {
                begin()
            }
        }
    }

    private companion object {
        const val LOOK_MILLIS = 250L

        /** `<html><head></head><body></body></html>`: nothing yet. */
        const val BLANK = 60
    }
}

/** Sets this view up for a site that may have a check before it; [came] with its page once that is what is shown. */
@SuppressLint("SetJavaScriptEnabled")
internal fun WebView.opensSites(came: (SiteBrowser.Page) -> Unit): Opening {
    settings.javaScriptEnabled = true
    settings.domStorageEnabled = true
    // As the device's browser says it: Cloudflare turns away what calls itself a part of an app.
    settings.userAgentString = WebSettings.getDefaultUserAgent(context).replace("; wv", "").replace(Regex(" Version/[0-9.]+"), "")
    val cookies = CookieManager.getInstance()
    cookies.setAcceptCookie(true)
    // The check is in a frame of Cloudflare's own.
    cookies.setAcceptThirdPartyCookies(this, true)
    webViewClient =
        object : WebViewClient() {
            // The site alone: what its adverts open is not followed.
            override fun shouldOverrideUrlLoading(
                view: WebView,
                request: WebResourceRequest,
            ): Boolean {
                val from = view.url ?: return false
                return request.isForMainFrame && (request.url.scheme !in setOf("http", "https") || !sameSite(request.url.host, Uri.parse(from).host))
            }
        }
    return Opening(this, came).also { it.begin() }
}

private fun sameSite(
    one: String?,
    other: String?,
) = one != null && other != null && one.removePrefix("www.").equals(other.removePrefix("www."), ignoreCase = true)
