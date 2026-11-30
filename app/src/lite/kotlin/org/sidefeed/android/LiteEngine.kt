package org.sidefeed.android

import android.app.Activity
import android.app.DownloadManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Message
import android.view.View
import android.webkit.CookieManager
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import org.json.JSONObject

internal fun createEngine(activity: Activity): BrowserEngine = LiteEngine(activity)

private class LiteEngine(private val activity: Activity) : BrowserEngine {
    private val script = activity.assets.open("reddit-filters.js").bufferedReader().use { it.readText() }
    override val name = "Android System WebView"
    override val adStatus = "Reddit page filters"
    override fun configure(options: BrowserOptions) = Unit
    override fun create(events: PageEvents): BrowserPage = LitePage(activity, events, script)
}

private class LitePage(
    private val activity: Activity,
    private val events: PageEvents,
    private val filterScript: String,
) : BrowserPage {
    val webView = WebView(activity)
    override val view: View get() = webView
    override val url: String get() = webView.url.orEmpty()
    override val title: String get() = webView.title.orEmpty()
    override val canBack: Boolean get() = webView.canGoBack()
    override val canForward: Boolean get() = webView.canGoForward()
    override var progress = 100
        private set
    override var failed = false
        private set
    override var desktop = false
        private set
    private val mobileUserAgent = webView.settings.userAgentString
    private var closed = false
    private var options = BrowserOptions(true, true, false, false, 100)

    init {
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            setSupportMultipleWindows(true)
            builtInZoomControls = true
            displayZoomControls = false
            useWideViewPort = true
        }
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true)
        webView.webViewClient = Navigation()
        webView.webChromeClient = Chrome()
        webView.setDownloadListener { url, agent, disposition, mime, _ -> download(url, agent, disposition, mime) }
        webView.setOnLongClickListener {
            val hit = webView.hitTestResult
            val link = hit?.extra?.let(::webUrl)
            if (link == null || hit.type == WebView.HitTestResult.EDIT_TEXT_TYPE) false else {
                events.linkMenu(this, link)
                true
            }
        }
    }

    override fun load(url: String) {
        webUrl(url)?.let(webView::loadUrl)
    }
    override fun back() = webView.goBack()
    override fun stop() = webView.stopLoading()
    override fun forward() = webView.goForward()
    override fun reload() = webView.reload()
    override fun active(visible: Boolean) {
        if (closed) return
        if (visible) webView.onResume() else {
            webView.onPause()
            CookieManager.getInstance().flush()
        }
    }
    override fun configure(options: BrowserOptions) {
        this.options = options
        webView.settings.textZoom = options.textSize
        webView.settings.mediaPlaybackRequiresUserGesture = !options.autoplay
        filters(install = true)
    }
    override fun useDesktop(enabled: Boolean) {
        if (desktop == enabled) return
        desktop = enabled
        webView.settings.loadWithOverviewMode = enabled
        webView.settings.userAgentString = if (enabled) {
            val chrome = Regex("Chrome/[0-9.]+").find(mobileUserAgent)?.value ?: return
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) $chrome Safari/537.36"
        } else mobileUserAgent
    }
    override fun close() {
        closed = true
        webView.destroy()
    }

    private fun filters(install: Boolean) {
        if (closed || !isReddit(url)) return
        val config = JSONObject()
            .put("ads", options.hideAds).put("prompts", options.hidePrompts).put("extras", options.hideExtras)
        webView.evaluateJavascript(
            (if (install) "$filterScript\n" else "") + "globalThis.sidefeedSetFilters?.($config);", null,
        )
    }

    private inner class Navigation : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val target = webUrl(request.url.toString())
            return target == null || (request.isForMainFrame && events.route(target, request.hasGesture()))
        }
        override fun onPageStarted(view: WebView, url: String, icon: Bitmap?) {
            failed = false
            progress = 5
            events.changed(this@LitePage)
        }
        override fun onPageCommitVisible(view: WebView, url: String) = filters(install = true)
        override fun onPageFinished(view: WebView, url: String) {
            filters(install = true)
            progress = 100
            events.changed(this@LitePage)
        }
        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (request.isForMainFrame) {
                failed = true
                events.changed(this@LitePage)
            }
        }
        override fun onRenderProcessGone(view: WebView, detail: android.webkit.RenderProcessGoneDetail): Boolean {
            events.closePopup(this@LitePage)
            return true
        }
    }

    private inner class Chrome : WebChromeClient() {
        override fun onProgressChanged(view: WebView, newProgress: Int) {
            progress = newProgress
            events.changed(this@LitePage)
        }
        override fun onCreateWindow(view: WebView, dialog: Boolean, userGesture: Boolean, result: Message): Boolean {
            if (!userGesture) return false
            val page = events.popup(null) as? LitePage ?: return false
            (result.obj as WebView.WebViewTransport).webView = page.webView
            result.sendToTarget()
            return true
        }
        override fun onCloseWindow(window: WebView) = events.closePopup(this@LitePage)
        override fun onShowFileChooser(
            webView: WebView, callback: ValueCallback<Array<Uri>>, params: FileChooserParams,
        ): Boolean {
            events.pickFiles(params.acceptTypes, params.mode == FileChooserParams.MODE_OPEN_MULTIPLE) {
                callback.onReceiveValue(it.takeUnless { it.isEmpty() })
            }
            return true
        }
        override fun onShowCustomView(view: View, callback: CustomViewCallback) =
            events.fullscreen(view) { callback.onCustomViewHidden() }
        override fun onHideCustomView() = events.fullscreen(null)
    }

    private fun download(raw: String?, agent: String?, disposition: String?, mime: String?) {
        val url = webUrl(raw) ?: return
        val result = runCatching {
            val file = URLUtil.guessFileName(url, disposition, mime)
                .replace(Regex("[^\\p{L}\\p{N}._ -]"), "_")
            val request = DownloadManager.Request(Uri.parse(url)).setTitle(file)
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            if (Build.VERSION.SDK_INT >= 29) {
                request.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, file)
            }
            if (agent != null) request.addRequestHeader("User-Agent", agent)
            activity.getSystemService(DownloadManager::class.java).enqueue(request)
        }
        Toast.makeText(activity, if (result.isSuccess) "Download started" else "Couldn’t start the download.",
            Toast.LENGTH_SHORT).show()
    }
}
