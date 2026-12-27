package com.example.ui.components

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.MimeTypeMap
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import com.example.model.SiteSource
import com.example.model.TabWebState
import com.example.network.AdBlockFilter
import com.example.network.DownloadEngine
import org.json.JSONObject

class DualWebViewController(
    private val context: Context,
    private val isAdBlockerEnabled: () -> Boolean,
    private val onTabStateChange: (SiteSource, (TabWebState) -> TabWebState) -> Unit,
    private val onAdBlocked: () -> Unit,
    private val onHttpDownload: (
        url: String,
        contentDisposition: String?,
        mimeType: String?,
        userAgent: String?,
        referer: String?,
    ) -> Unit,
    private val onBlobDownload: (dataUrl: String, fileName: String, mimeType: String) -> Unit,
    private val onMessage: (String) -> Unit,
    private val initialUrlForSite: (SiteSource) -> String = { it.homeUrl },
    private val onUrlChanged: (SiteSource, String) -> Unit = { _, _ -> },
) {
    val container: FrameLayout = FrameLayout(context).apply {
        setBackgroundColor(Color.parseColor("#0B0B0F"))
        layoutParams = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
        )
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val webViews = mutableMapOf<SiteSource, WebView>()
    private var activeSite: SiteSource = SiteSource.MCPEDL
    @Volatile
    private var isDestroyed: Boolean = false

    private fun getOrCreate(site: SiteSource, initialUrl: String = initialUrlForSite(site)): WebView? {
        if (isDestroyed) return null
        webViews[site]?.let { return it }
        val wv = runCatching { createConfiguredWebView(site) }.getOrElse { err ->
            onTabStateChange(site) {
                it.copy(
                    isLoading = false,
                    errorMessage = err.localizedMessage ?: "WebView could not start on this device.",
                )
            }
            return null
        }
        webViews[site] = wv
        container.addView(
            wv,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
        wv.loadUrl(initialUrl)
        return wv
    }

    private val pendingReloadSites = mutableSetOf<SiteSource>()

    fun showSite(site: SiteSource) {
        if (isDestroyed) return
        activeSite = site
        val target = getOrCreate(site) ?: return
        webViews.forEach { (key, view) ->
            if (key == site) {
                view.visibility = View.VISIBLE
                runCatching { view.onResume() }
            } else {
                view.visibility = View.GONE
            }
        }
        if (pendingReloadSites.remove(site)) {
            target.loadUrl(site.homeUrl)
        }
        syncNavState(site, target)
    }

    fun loadUrl(site: SiteSource, url: String) {
        if (isDestroyed) return
        val wv = getOrCreate(site) ?: return
        pendingReloadSites.remove(site)
        if (site != activeSite) showSite(site)
        wv.loadUrl(url)
    }

    fun goBack(site: SiteSource = activeSite): Boolean {
        if (isDestroyed) return false
        val wv = webViews[site] ?: return false
        return if (wv.canGoBack()) {
            wv.goBack()
            true
        } else {
            false
        }
    }

    fun reload(site: SiteSource = activeSite) {
        if (isDestroyed) return
        val wv = webViews[site] ?: getOrCreate(site) ?: return
        onTabStateChange(site) { it.copy(errorMessage = null) }
        val current = runCatching { wv.url }.getOrNull()
        if (current.isNullOrBlank()) {
            wv.loadUrl(site.homeUrl)
        } else {
            wv.reload()
        }
    }

    fun stopLoading(site: SiteSource = activeSite) {
        if (isDestroyed) return
        webViews[site]?.stopLoading()
    }

    fun clearCacheAndReload() {
        if (isDestroyed) return
        webViews.forEach { (site, wv) ->
            runCatching {
                wv.clearCache(true)
                wv.clearHistory()
                wv.clearFormData()
                if (site == activeSite) {
                    wv.loadUrl(site.homeUrl)
                } else {
                    pendingReloadSites.add(site)
                }
            }
        }
    }

    fun onPause() {
        if (isDestroyed) return
        webViews.forEach { (site, view) ->
            val currentUrl = runCatching { view.url }.getOrNull()
            if (currentUrl != null && (currentUrl.startsWith("https://") || currentUrl.startsWith("http://"))) {
                onUrlChanged(site, currentUrl)
            }
        }
        runCatching { webViews[activeSite]?.onPause() }
        runCatching { CookieManager.getInstance().flush() }
    }

    fun onResume() {
        if (isDestroyed) return
        runCatching { webViews[activeSite]?.onResume() }
    }

    fun destroy() {
        if (isDestroyed) return
        isDestroyed = true
        mainHandler.removeCallbacksAndMessages(null)
        webViews.values.forEach { wv ->
            runCatching {
                wv.stopLoading()
                wv.removeJavascriptInterface(BLOB_BRIDGE_NAME)
                (wv.parent as? ViewGroup)?.removeView(wv)
                wv.destroy()
            }
        }
        webViews.clear()
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createConfiguredWebView(site: SiteSource): WebView {
        val webView = WebView(context).apply {
            setBackgroundColor(Color.parseColor("#0B0B0F"))
            isVerticalScrollBarEnabled = true
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS

            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                databaseEnabled = true
                useWideViewPort = true
                loadWithOverviewMode = true
                builtInZoomControls = true
                displayZoomControls = false
                setSupportZoom(true)
                javaScriptCanOpenWindowsAutomatically = true
                setSupportMultipleWindows(true)
                allowFileAccess = false
                allowContentAccess = true
                mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                cacheMode = WebSettings.LOAD_DEFAULT
                mediaPlaybackRequiresUserGesture = true
                // Keep a clean standard mobile Chrome-compatible user agent without "; wv" token issues
                val defaultUa = userAgentString
                if (defaultUa != null && defaultUa.contains("; wv")) {
                    userAgentString = defaultUa.replace("; wv", "")
                }
            }
        }

        runCatching {
            val cookieManager = CookieManager.getInstance()
            cookieManager.setAcceptCookie(true)
            cookieManager.setAcceptThirdPartyCookies(webView, true)
        }

        webView.addJavascriptInterface(
            BlobBridge(
                onBlobSave = onBlobDownload,
                onBlobError = { err ->
                    mainHandler.post { if (!isDestroyed) onMessage(err) }
                },
            ),
            BLOB_BRIDGE_NAME,
        )

        webView.setDownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
            handleDownloadTrigger(
                webView = webView,
                url = url,
                userAgent = userAgent,
                contentDisposition = contentDisposition,
                mimeType = mimeType,
            )
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                onTabStateChange(site) {
                    it.copy(
                        progress = newProgress,
                        isLoading = newProgress in 1..99,
                    )
                }
            }

            override fun onReceivedTitle(view: WebView?, title: String?) {
                if (!title.isNullOrBlank()) {
                    onTabStateChange(site) { it.copy(title = title) }
                }
            }

            override fun onCreateWindow(
                view: WebView?,
                isDialog: Boolean,
                isUserGesture: Boolean,
                resultMsg: Message?,
            ): Boolean {
                // Drop background/scripted ad popups and destroyed states immediately
                if (isDestroyed || !isUserGesture) return false
                val parent = view ?: return false
                val hitTest = runCatching { parent.hitTestResult }.getOrNull()
                val extraUrl = hitTest?.extra
                if (!extraUrl.isNullOrBlank()) {
                    val uri = runCatching { Uri.parse(extraUrl) }.getOrNull()
                    if (isAdBlockerEnabled() && AdBlockFilter.shouldBlock(uri)) {
                        onAdBlocked()
                        return false
                    }
                    if (uri?.scheme == "http" || uri?.scheme == "https") {
                        if (DownloadEngine.isLikelyDownloadUrl(extraUrl)) {
                            onHttpDownload(
                                extraUrl,
                                null,
                                null,
                                runCatching { parent.settings.userAgentString }.getOrNull(),
                                runCatching { parent.url }.getOrNull(),
                            )
                        } else {
                            parent.loadUrl(extraUrl)
                        }
                    }
                    return false
                }
                val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false
                val tempWebView = runCatching { WebView(context) }.getOrNull() ?: return false
                var disposed = false
                fun disposeTempDeferred() {
                    if (!disposed) {
                        disposed = true
                        // Never call destroy() synchronously inside WebView callbacks (causes native Chromium crash)
                        mainHandler.post {
                            runCatching {
                                tempWebView.stopLoading()
                                tempWebView.destroy()
                            }
                        }
                    }
                }
                val timeoutRunnable = Runnable { disposeTempDeferred() }
                mainHandler.postDelayed(timeoutRunnable, 5_000L)

                tempWebView.webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(
                        popupView: WebView?,
                        request: WebResourceRequest?,
                    ): Boolean {
                        mainHandler.removeCallbacks(timeoutRunnable)
                        val targetUri = request?.url ?: run {
                            disposeTempDeferred()
                            return true
                        }
                        val targetUrl = targetUri.toString()
                        when {
                            isAdBlockerEnabled() && AdBlockFilter.shouldBlock(targetUri) -> onAdBlocked()
                            !isDestroyed && (targetUri.scheme == "http" || targetUri.scheme == "https") -> {
                                if (DownloadEngine.isLikelyDownloadUrl(targetUrl)) {
                                    onHttpDownload(
                                        targetUrl,
                                        null,
                                        null,
                                        runCatching { parent.settings.userAgentString }.getOrNull(),
                                        runCatching { parent.url }.getOrNull(),
                                    )
                                } else {
                                    parent.loadUrl(targetUrl)
                                }
                            }
                        }
                        disposeTempDeferred()
                        return true
                    }

                    override fun onRenderProcessGone(
                        view: WebView?,
                        detail: RenderProcessGoneDetail?,
                    ): Boolean {
                        mainHandler.removeCallbacks(timeoutRunnable)
                        disposeTempDeferred()
                        return true
                    }
                }
                tempWebView.setDownloadListener { url, ua, cd, mime, _ ->
                    mainHandler.removeCallbacks(timeoutRunnable)
                    if (!isDestroyed) {
                        handleDownloadTrigger(parent, url, ua, cd, mime)
                    }
                    disposeTempDeferred()
                }
                transport.webView = tempWebView
                resultMsg.sendToTarget()
                return true
            }
        }

        webView.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(
                view: WebView?,
                request: WebResourceRequest?,
            ): WebResourceResponse? {
                if (isDestroyed) return null
                val uri = request?.url ?: return null
                if (isAdBlockerEnabled() && AdBlockFilter.shouldBlock(uri)) {
                    onAdBlocked()
                    return AdBlockFilter.emptyResponse()
                }
                return null
            }

            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?,
            ): Boolean {
                if (isDestroyed) return true
                val uri = request?.url ?: return false
                val scheme = uri.scheme?.lowercase() ?: return false

                if (scheme == "http" || scheme == "https") {
                    if (isAdBlockerEnabled() && AdBlockFilter.shouldBlock(uri)) {
                        onAdBlocked()
                        return true
                    }
                    val urlString = uri.toString()
                    if (DownloadEngine.isLikelyDownloadUrl(urlString)) {
                        onHttpDownload(
                            urlString,
                            null,
                            null,
                            view?.settings?.userAgentString,
                            view?.url,
                        )
                        return true
                    }
                    return false
                }

                // Ignore non-http spam/intent ad schemes safely instead of crashing
                if (scheme == "about" || scheme == "blob" || scheme == "data") {
                    return false
                }
                return true
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                onTabStateChange(site) {
                    it.copy(
                        currentUrl = url ?: it.currentUrl,
                        isLoading = true,
                        errorMessage = null,
                        canGoBack = view?.canGoBack() ?: false,
                        canGoForward = view?.canGoForward() ?: false,
                    )
                }
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                runCatching { CookieManager.getInstance().flush() }
                if (url != null && (url.startsWith("https://") || url.startsWith("http://"))) {
                    onUrlChanged(site, url)
                }
                onTabStateChange(site) {
                    it.copy(
                        currentUrl = url ?: it.currentUrl,
                        isLoading = false,
                        progress = 100,
                        canGoBack = view?.canGoBack() ?: false,
                        canGoForward = view?.canGoForward() ?: false,
                    )
                }
            }

            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?,
            ) {
                if (request?.isForMainFrame == true) {
                    val reason = error?.description?.toString()?.takeIf { it.isNotBlank() }
                        ?: "Page failed to load"
                    onTabStateChange(site) {
                        it.copy(
                            isLoading = false,
                            errorMessage = reason,
                        )
                    }
                }
            }

            override fun onRenderProcessGone(
                view: WebView?,
                detail: RenderProcessGoneDetail?,
            ): Boolean {
                // Defer teardown & recreation off the Chromium callback stack to avoid native crashes
                val crashedUrl = runCatching { view?.url }.getOrNull() ?: site.homeUrl
                val reason = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && detail?.didCrash() == true) {
                    "Browser renderer restarted after a graphics error."
                } else {
                    "Browser renderer restarted to free memory."
                }
                webViews.remove(site)
                mainHandler.post {
                    if (view != null) {
                        runCatching {
                            view.removeJavascriptInterface(BLOB_BRIDGE_NAME)
                            (view.parent as? ViewGroup)?.removeView(view)
                            view.destroy()
                        }
                    }
                    if (!isDestroyed) {
                        onMessage(reason)
                        if (site == activeSite) {
                            val fresh = getOrCreate(site, initialUrl = crashedUrl)
                            if (fresh != null) {
                                fresh.visibility = View.VISIBLE
                                syncNavState(site, fresh)
                            }
                        }
                    }
                }
                return true
            }
        }

        return webView
    }

    private fun handleDownloadTrigger(
        webView: WebView,
        url: String,
        userAgent: String?,
        contentDisposition: String?,
        mimeType: String?,
    ) {
        when {
            url.startsWith("http://", ignoreCase = true) ||
                url.startsWith("https://", ignoreCase = true) -> {
                onHttpDownload(
                    url,
                    contentDisposition,
                    mimeType,
                    userAgent ?: webView.settings.userAgentString,
                    webView.url,
                )
            }
            url.startsWith("data:", ignoreCase = true) -> {
                val guessedName = DownloadEngine.extractBestFileName(
                    url = "https://mcforge.local/download",
                    contentDisposition = contentDisposition,
                    mimeType = mimeType,
                )
                onBlobDownload(url, guessedName, mimeType ?: "application/octet-stream")
            }
            url.startsWith("blob:", ignoreCase = true) -> {
                val extFromMime = mimeType?.substringBefore(';')?.trim()?.let {
                    MimeTypeMap.getSingleton().getExtensionFromMimeType(it)
                }?.takeIf { it.isNotBlank() } ?: "mcaddon"
                val guessedName = DownloadEngine.extractBestFileName(
                    url = "https://mcforge.local/pack.$extFromMime",
                    contentDisposition = contentDisposition,
                    mimeType = mimeType,
                )
                val safeMime = mimeType ?: "application/octet-stream"
                val jsUrl = JSONObject.quote(url)
                val jsName = JSONObject.quote(guessedName)
                val jsMime = JSONObject.quote(safeMime)
                val js = """
                    (function() {
                        fetch($jsUrl)
                          .then(function(r) { return r.blob(); })
                          .then(function(b) {
                              var reader = new FileReader();
                              reader.onloadend = function() {
                                  $BLOB_BRIDGE_NAME.saveBase64(reader.result, $jsName, b.type || $jsMime);
                              };
                              reader.readAsDataURL(b);
                          })
                          .catch(function() {
                              $BLOB_BRIDGE_NAME.onError('Could not read blob download.');
                          });
                    })();
                """.trimIndent()
                webView.evaluateJavascript(js, null)
            }
            else -> onMessage("Unsupported download link format.")
        }
    }

    private fun syncNavState(site: SiteSource, webView: WebView) {
        onTabStateChange(site) {
            it.copy(
                currentUrl = webView.url ?: site.homeUrl,
                title = webView.title ?: it.title,
                canGoBack = webView.canGoBack(),
                canGoForward = webView.canGoForward(),
            )
        }
    }

    private class BlobBridge(
        private val onBlobSave: (dataUrl: String, fileName: String, mimeType: String) -> Unit,
        private val onBlobError: (String) -> Unit,
    ) {
        @JavascriptInterface
        fun saveBase64(dataUrl: String?, fileName: String?, mimeType: String?) {
            if (!dataUrl.isNullOrBlank()) {
                onBlobSave(
                    dataUrl,
                    fileName ?: "mcforge_pack.mcaddon",
                    mimeType ?: "application/octet-stream",
                )
            }
        }

        @JavascriptInterface
        fun onError(message: String?) {
            onBlobError(message?.takeIf { it.isNotBlank() } ?: "Could not read blob download.")
        }
    }

    companion object {
        private const val BLOB_BRIDGE_NAME = "MCForgeBlobBridge"
    }
}
