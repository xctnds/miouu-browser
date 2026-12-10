package com.miouu.browser.web

import android.annotation.SuppressLint
import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.WebViewDatabase
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.createBitmap
import com.miouu.browser.model.Bookmark
import com.miouu.browser.util.FaviconFetcher
import com.miouu.browser.util.UrlUtils
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executors
import kotlin.math.abs

private class ObservableWebView(context: Context) : WebView(context) {
    var onVerticalScrollChanged: ((scrollY: Int, deltaY: Int) -> Unit)? = null
    var onVerticalTouchGesture: ((deltaY: Float) -> Unit)? = null

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
    private val gestureThresholdPx =
        (20f * context.resources.displayMetrics.density).coerceAtLeast(touchSlop * 2f)
    private var activePointerId = MotionEvent.INVALID_POINTER_ID
    private var lastTouchX = 0f
    private var lastTouchY = 0f
    private var cumulativeDragX = 0f
    private var cumulativeDragY = 0f
    private var ignoreGesture = false

    override fun onScrollChanged(l: Int, t: Int, oldl: Int, oldt: Int) {
        super.onScrollChanged(l, t, oldl, oldt)
        val deltaY = t - oldt
        if (deltaY != 0) {
            onVerticalScrollChanged?.invoke(t, deltaY)
        }
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                activePointerId = ev.getPointerId(0)
                lastTouchX = ev.x
                lastTouchY = ev.y
                cumulativeDragX = 0f
                cumulativeDragY = 0f
                ignoreGesture = false
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                ignoreGesture = true
                cumulativeDragX = 0f
                cumulativeDragY = 0f
            }

            MotionEvent.ACTION_MOVE -> {
                if (!ignoreGesture && ev.pointerCount == 1) {
                    val pointerIndex = ev.findPointerIndex(activePointerId)
                    if (pointerIndex >= 0) {
                        val x = ev.getX(pointerIndex)
                        val y = ev.getY(pointerIndex)
                        val dx = x - lastTouchX
                        // Positive dy = finger swipes up (上滑页面)
                        val dy = lastTouchY - y
                        lastTouchX = x
                        lastTouchY = y

                        if ((dy > 0f && cumulativeDragY < 0f) || (dy < 0f && cumulativeDragY > 0f)) {
                            cumulativeDragX = 0f
                            cumulativeDragY = 0f
                        }
                        cumulativeDragX += dx
                        cumulativeDragY += dy

                        val absY = abs(cumulativeDragY)
                        val absX = abs(cumulativeDragX)
                        if (absY >= gestureThresholdPx && absY > absX * 1.15f) {
                            onVerticalTouchGesture?.invoke(cumulativeDragY)
                            cumulativeDragX = 0f
                            cumulativeDragY = 0f
                        }
                    }
                }
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                activePointerId = MotionEvent.INVALID_POINTER_ID
                cumulativeDragX = 0f
                cumulativeDragY = 0f
                ignoreGesture = false
            }
        }
        return super.dispatchTouchEvent(ev)
    }
}

private data class ExtractedFavicons(
    val rasterUrls: List<String>,
    val svgUrls: List<String>,
)

@Stable
class BrowserTabManager(
    private val context: Context,
    private val onMessage: (String) -> Unit,
    private val onFaviconCaptured: (sourceBookmarkId: String?, pageUrl: String, iconPath: String, isIncognito: Boolean) -> Unit,
    private val onHistoryRecorded: (title: String, pageUrl: String, iconPath: String?) -> Unit,
    private val onFileChooserRequest: (ValueCallback<Array<Uri>>, Array<String>, Boolean) -> Unit,
) {
    private val _tabs = mutableStateListOf<BrowserTab>()
    val tabs: List<BrowserTab> get() = _tabs

    var activeTabId by mutableStateOf("")
        private set

    var globalIncognito by mutableStateOf(false)
        private set

    var isCapsuleHiddenByScroll by mutableStateOf(false)
        private set

    val activeTab: BrowserTab
        get() = _tabs.firstOrNull { it.id == activeTabId } ?: _tabs.first()

    private var defaultMobileUserAgent: String? = null
    private val ioExecutor = Executors.newFixedThreadPool(2)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val scrollToggleThresholdPx = (18f * context.resources.displayMetrics.density).toInt().coerceAtLeast(24)
    private var scrollDeltaAccumulator = 0

    init {
        val initialTab = BrowserTab(initialHomePage = true, initialIncognito = false)
        _tabs.add(initialTab)
        activeTabId = initialTab.id
    }

    fun resetCapsuleScrollVisibility() {
        scrollDeltaAccumulator = 0
        isCapsuleHiddenByScroll = false
    }

    private fun flushCookiesIfNeeded(tab: BrowserTab? = null) {
        if (tab?.isIncognito == true) return
        if (tab == null && globalIncognito) return
        runCatching { CookieManager.getInstance().flush() }
    }

    private fun handleWebViewTouchGesture(tab: BrowserTab, deltaY: Float) {
        if (tab.id != activeTabId || tab.isHomePage) return
        scrollDeltaAccumulator = 0
        if (deltaY > 0f) {
            if (!isCapsuleHiddenByScroll) {
                isCapsuleHiddenByScroll = true
            }
        } else if (deltaY < 0f) {
            if (isCapsuleHiddenByScroll) {
                isCapsuleHiddenByScroll = false
            }
        }
    }

    private fun handleWebViewScroll(tab: BrowserTab, scrollY: Int, deltaY: Int) {
        if (tab.id != activeTabId || tab.isHomePage) return

        // Only reveal when scrolling downward (page moving back to top), never override an upward swipe
        if (deltaY < 0 && scrollY <= 4) {
            scrollDeltaAccumulator = 0
            if (isCapsuleHiddenByScroll) {
                isCapsuleHiddenByScroll = false
            }
            return
        }

        if ((deltaY > 0 && scrollDeltaAccumulator < 0) || (deltaY < 0 && scrollDeltaAccumulator > 0)) {
            scrollDeltaAccumulator = 0
        }
        scrollDeltaAccumulator += deltaY

        if (scrollDeltaAccumulator > scrollToggleThresholdPx && scrollY > scrollToggleThresholdPx) {
            if (!isCapsuleHiddenByScroll) {
                isCapsuleHiddenByScroll = true
            }
            scrollDeltaAccumulator = 0
        } else if (scrollDeltaAccumulator < -scrollToggleThresholdPx) {
            if (isCapsuleHiddenByScroll) {
                isCapsuleHiddenByScroll = false
            }
            scrollDeltaAccumulator = 0
        }
    }

    fun createNewTab(
        initialUrl: String? = null,
        switchToNew: Boolean = true,
        incognito: Boolean = globalIncognito,
    ): BrowserTab {
        captureActiveTabThumbnail()
        resetCapsuleScrollVisibility()
        val tab = BrowserTab(
            initialHomePage = initialUrl.isNullOrBlank(),
            initialIncognito = incognito,
        )
        _tabs.add(tab)
        if (switchToNew) {
            switchToTab(tab.id)
        }
        if (!initialUrl.isNullOrBlank()) {
            loadUrl(tab, initialUrl)
        }
        return tab
    }

    fun switchToTab(tabId: String) {
        if (activeTabId == tabId) return
        val target = _tabs.firstOrNull { it.id == tabId } ?: return
        captureActiveTabThumbnail()
        resetCapsuleScrollVisibility()
        _tabs.firstOrNull { it.id == activeTabId }?.webView?.onPause()
        activeTabId = target.id
        target.webView?.onResume()
    }

    fun closeTab(tabId: String) {
        val index = _tabs.indexOfFirst { it.id == tabId }
        if (index < 0) return

        val removed = _tabs.removeAt(index)
        flushCookiesIfNeeded(removed)
        destroyTabWebView(removed)
        resetCapsuleScrollVisibility()

        if (_tabs.isEmpty()) {
            val freshTab = BrowserTab(initialHomePage = true, initialIncognito = globalIncognito)
            _tabs.add(freshTab)
            activeTabId = freshTab.id
        } else if (activeTabId == tabId) {
            val nextIndex = (index - 1).coerceAtLeast(0).coerceAtMost(_tabs.lastIndex)
            val nextTab = _tabs[nextIndex]
            activeTabId = nextTab.id
            nextTab.webView?.onResume()
        }
    }

    fun closeAllTabs() {
        flushCookiesIfNeeded()
        _tabs.forEach { destroyTabWebView(it) }
        _tabs.clear()
        resetCapsuleScrollVisibility()
        val freshTab = BrowserTab(initialHomePage = true, initialIncognito = globalIncognito)
        _tabs.add(freshTab)
        activeTabId = freshTab.id
    }

    fun openBookmark(tab: BrowserTab = activeTab, bookmark: Bookmark) {
        tab.sourceBookmarkId = bookmark.id
        tab.faviconPath = bookmark.iconPath
        loadUrlInternal(
            tab = tab,
            url = bookmark.url,
            clearSourceBookmark = false,
            initialTitle = bookmark.title,
        )
    }

    fun loadUrl(tab: BrowserTab = activeTab, url: String) {
        loadUrlInternal(
            tab = tab,
            url = url,
            clearSourceBookmark = true,
            initialTitle = null,
        )
    }

    private fun loadUrlInternal(
        tab: BrowserTab,
        url: String,
        clearSourceBookmark: Boolean,
        initialTitle: String?,
    ) {
        if (url.isBlank()) return
        resetCapsuleScrollVisibility()

        val wasHomePage = tab.isHomePage
        val previousHost = UrlUtils.extractNormalizedHost(tab.url)
        val nextHost = UrlUtils.extractNormalizedHost(url)

        tab.navigationEpoch++

        // Guarantee a completely clean WebView when entering a site from Home
        if (wasHomePage && tab.webView != null) {
            flushCookiesIfNeeded(tab)
            destroyTabWebView(tab)
        }

        if (clearSourceBookmark) {
            tab.sourceBookmarkId = null
        }
        if (wasHomePage || previousHost != nextHost) {
            tab.title = initialTitle?.takeIf { it.isNotBlank() } ?: UrlUtils.extractDisplayHost(url)
            tab.faviconPath = if (clearSourceBookmark) null else tab.faviconPath
            tab.thumbnail = null
        }

        val webView = getOrCreateWebView(tab)
        tab.isHomePage = false
        tab.url = url
        tab.isLoading = true
        tab.progress = 10
        applyTabSettings(tab, webView)
        webView.loadUrl(url)
    }

    fun navigateHome(tab: BrowserTab = activeTab) {
        resetCapsuleScrollVisibility()
        tab.navigationEpoch++
        // Flush login cookies before destroying the WebView so sessions survive exiting the app.
        flushCookiesIfNeeded(tab)
        // Destroy the previous WebView so returning to Home and opening a new site
        // never flashes the old webpage or leaks its stale favicon/JS callbacks.
        destroyTabWebView(tab)
        tab.isHomePage = true
        tab.url = ""
        tab.title = ""
        tab.progress = 0
        tab.isLoading = false
        tab.canGoBack = false
        tab.faviconPath = null
        tab.sourceBookmarkId = null
        tab.thumbnail = null
    }

    fun goBack(tab: BrowserTab = activeTab): Boolean {
        val webView = tab.webView
        return if (!tab.isHomePage && webView != null && webView.canGoBack()) {
            resetCapsuleScrollVisibility()
            tab.navigationEpoch++
            tab.sourceBookmarkId = null
            webView.goBack()
            syncNavigationFlags(tab, webView)
            true
        } else {
            false
        }
    }

    fun reloadOrStop(tab: BrowserTab = activeTab) {
        val webView = tab.webView ?: return
        if (tab.isHomePage) return
        if (tab.isLoading) {
            webView.stopLoading()
            tab.isLoading = false
        } else {
            tab.isLoading = true
            tab.progress = 10
            webView.reload()
        }
    }

    fun toggleDesktopMode(tab: BrowserTab = activeTab) {
        tab.isDesktopMode = !tab.isDesktopMode
        val webView = tab.webView
        if (webView != null && !tab.isHomePage) {
            applyTabSettings(tab, webView)
            webView.reload()
        }
        onMessage(if (tab.isDesktopMode) "已切换为桌面版网页" else "已切换为移动版网页")
    }

    fun toggleIncognitoMode() {
        globalIncognito = !globalIncognito
        val current = activeTab
        current.isIncognito = globalIncognito
        current.webView?.let { applyTabSettings(current, it) }
        onMessage(if (globalIncognito) "已开启无痕浏览" else "已关闭无痕浏览")
    }

    fun clearWebCacheOnly() {
        _tabs.forEach { tab ->
            tab.webView?.clearCache(true)
        }
        onMessage("已清除网页缓存")
    }

    fun clearLoginCredentials() {
        val cookieManager = CookieManager.getInstance()
        cookieManager.removeSessionCookies(null)
        cookieManager.removeAllCookies(null)
        cookieManager.flush()
        WebStorage.getInstance().deleteAllData()
        runCatching {
            val db = WebViewDatabase.getInstance(context)
            db.clearHttpAuthUsernamePassword()
            @Suppress("DEPRECATION")
            db.clearFormData()
        }
        _tabs.forEach { tab ->
            tab.webView?.clearFormData()
        }
        onMessage("已清除登录凭证与站点数据")
    }

    fun clearWebViewNavigationHistory() {
        _tabs.forEach { tab ->
            tab.webView?.clearHistory()
            tab.canGoBack = false
        }
    }

    fun clearAllBrowsingData() {
        val cookieManager = CookieManager.getInstance()
        cookieManager.removeSessionCookies(null)
        cookieManager.removeAllCookies(null)
        cookieManager.flush()
        WebStorage.getInstance().deleteAllData()
        runCatching {
            val db = WebViewDatabase.getInstance(context)
            db.clearHttpAuthUsernamePassword()
            @Suppress("DEPRECATION")
            db.clearFormData()
        }
        _tabs.forEach { tab ->
            tab.webView?.apply {
                clearCache(true)
                clearFormData()
                clearHistory()
            }
            tab.canGoBack = false
        }
        onMessage("已清除全部浏览数据")
    }

    fun getOrCreateWebView(tab: BrowserTab): WebView {
        tab.webView?.let { return it }
        val webView = createConfiguredWebView(tab)
        tab.webView = webView
        return webView
    }

    fun captureActiveTabThumbnail() {
        captureThumbnail(activeTab)
    }

    fun captureThumbnail(tab: BrowserTab) {
        val webView = tab.webView ?: return
        if (tab.isHomePage || webView.width <= 0 || webView.height <= 0) return
        runCatching {
            val targetWidth = 360
            val scale = targetWidth.toFloat() / webView.width.toFloat()
            val targetHeight = (webView.height * scale).toInt().coerceIn(220, 640)
            val bitmap = createBitmap(targetWidth, targetHeight, Bitmap.Config.RGB_565)
            val canvas = Canvas(bitmap)
            canvas.drawColor(android.graphics.Color.WHITE)
            canvas.scale(scale, scale)
            canvas.translate(-webView.scrollX.toFloat(), -webView.scrollY.toFloat())
            webView.draw(canvas)
            tab.thumbnail = bitmap.asImageBitmap()
        }
    }

    fun onHostResume() {
        activeTab.webView?.onResume()
    }

    fun onHostPause() {
        flushCookiesIfNeeded()
        _tabs.forEach { it.webView?.onPause() }
    }

    fun onHostStop() {
        flushCookiesIfNeeded()
    }

    fun destroyAll() {
        flushCookiesIfNeeded()
        ioExecutor.shutdownNow()
        _tabs.forEach { destroyTabWebView(it) }
        _tabs.clear()
    }

    private inner class FaviconBridge(private val tab: BrowserTab) {
        @JavascriptInterface
        fun onRenderedIcon(requestEpoch: Int, pageUrl: String?, dataUrl: String?) {
            if (pageUrl.isNullOrBlank() || dataUrl.isNullOrBlank()) return
            if (!dataUrl.startsWith("data:image/png;base64,", ignoreCase = true)) return
            if (dataUrl.length > 512_000) return

            val bookmarkId = tab.sourceBookmarkId
            runCatching {
                ioExecutor.execute {
                    val savedPath = FaviconFetcher.saveDataUrlIcon(context, pageUrl, dataUrl)
                    if (savedPath != null) {
                        mainHandler.post {
                            commitCapturedFavicon(
                                tab = tab,
                                bookmarkId = bookmarkId,
                                pageUrl = pageUrl,
                                savedPath = savedPath,
                                requestEpoch = requestEpoch,
                            )
                        }
                    }
                }
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createConfiguredWebView(tab: BrowserTab): WebView {
        return ObservableWebView(context).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
            setBackgroundColor(android.graphics.Color.WHITE)
            isVerticalScrollBarEnabled = true
            isHorizontalScrollBarEnabled = false
            overScrollMode = WebView.OVER_SCROLL_IF_CONTENT_SCROLLS

            onVerticalScrollChanged = { scrollY, deltaY ->
                handleWebViewScroll(tab, scrollY, deltaY)
            }
            onVerticalTouchGesture = { deltaY ->
                handleWebViewTouchGesture(tab, deltaY)
            }

            addJavascriptInterface(FaviconBridge(tab), FAVICON_BRIDGE_NAME)

            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                databaseEnabled = true
                useWideViewPort = true
                loadWithOverviewMode = true
                builtInZoomControls = true
                displayZoomControls = false
                loadsImagesAutomatically = true
                mediaPlaybackRequiresUserGesture = false
                setSupportMultipleWindows(true)
                javaScriptCanOpenWindowsAutomatically = true
                mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                allowContentAccess = true
                if (defaultMobileUserAgent == null) {
                    defaultMobileUserAgent = userAgentString
                }
            }

            applyTabSettings(tab, this)

            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(
                    view: WebView?,
                    request: WebResourceRequest?,
                ): Boolean {
                    val uri = request?.url ?: return false
                    val urlString = uri.toString()
                    if (UrlUtils.isWebUrl(urlString)) {
                        return false
                    }
                    return handleExternalScheme(urlString, view)
                }

                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                    super.onPageStarted(view, url, favicon)
                    if (tab.isHomePage || tab.webView !== view) return
                    tab.navigationEpoch++
                    if (tab.id == activeTabId) {
                        resetCapsuleScrollVisibility()
                    }
                    if (!url.isNullOrBlank()) {
                        val oldHost = UrlUtils.extractNormalizedHost(tab.url)
                        val newHost = UrlUtils.extractNormalizedHost(url)
                        if (oldHost.isNotBlank() && oldHost != newHost) {
                            tab.faviconPath = null
                        }
                        tab.url = url
                    }
                    tab.isLoading = true
                    if (view != null) {
                        syncNavigationFlags(tab, view)
                    }
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    if (tab.isHomePage || tab.webView !== view) return
                    if (!url.isNullOrBlank()) {
                        tab.url = url
                    }
                    view?.title?.takeIf { it.isNotBlank() }?.let { tab.title = it }
                    tab.isLoading = false
                    tab.progress = 100
                    flushCookiesIfNeeded(tab)
                    if (view != null) {
                        syncNavigationFlags(tab, view)
                        if (!url.isNullOrBlank()) {
                            if (!tab.isIncognito && UrlUtils.isWebUrl(url)) {
                                val matchedIcon = tab.faviconPath?.takeIf {
                                    UrlUtils.extractNormalizedHost(tab.url) == UrlUtils.extractNormalizedHost(url)
                                }
                                onHistoryRecorded(tab.addressBarTitle, url, matchedIcon)
                            }
                            extractAndFetchFavicon(tab, view, url, tab.navigationEpoch)
                        }
                        view.postDelayed({
                            if (!tab.isHomePage && tab.webView === view) {
                                captureThumbnail(tab)
                            }
                        }, 250)
                    }
                }

                override fun doUpdateVisitedHistory(
                    view: WebView?,
                    url: String?,
                    isReload: Boolean,
                ) {
                    super.doUpdateVisitedHistory(view, url, isReload)
                    if (tab.isHomePage || tab.webView !== view) return
                    if (!url.isNullOrBlank()) {
                        tab.url = url
                    }
                    if (view != null) {
                        syncNavigationFlags(tab, view)
                    }
                }
            }

            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                    if (tab.isHomePage || tab.webView !== view) return
                    tab.progress = newProgress
                    tab.isLoading = newProgress in 1..99
                    if (view != null) {
                        syncNavigationFlags(tab, view)
                    }
                }

                override fun onReceivedTitle(view: WebView?, title: String?) {
                    if (tab.isHomePage || tab.webView !== view) return
                    if (!title.isNullOrBlank() && !title.equals("about:blank", ignoreCase = true)) {
                        tab.title = title
                        val currentUrl = view?.url ?: tab.url
                        if (!tab.isIncognito && !tab.isLoading && UrlUtils.isWebUrl(currentUrl)) {
                            val matchedIcon = tab.faviconPath?.takeIf {
                                UrlUtils.extractNormalizedHost(tab.url) == UrlUtils.extractNormalizedHost(currentUrl)
                            }
                            onHistoryRecorded(title, currentUrl, matchedIcon)
                        }
                    }
                }

                override fun onReceivedIcon(view: WebView?, icon: Bitmap?) {
                    if (tab.isHomePage || tab.webView !== view || icon == null) return
                    val currentUrl = view?.url?.takeIf { it.isNotBlank() } ?: return
                    val currentHost = UrlUtils.extractNormalizedHost(currentUrl)
                    val tabHost = UrlUtils.extractNormalizedHost(tab.url)
                    if (currentHost.isBlank() || currentHost != tabHost) return
                    saveBitmapFavicon(tab, currentUrl, icon, tab.navigationEpoch)
                }

                override fun onCreateWindow(
                    view: WebView?,
                    isDialog: Boolean,
                    isUserGesture: Boolean,
                    resultMsg: Message?,
                ): Boolean {
                    val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false
                    val popupTab = createNewTab(
                        initialUrl = null,
                        switchToNew = true,
                        incognito = tab.isIncognito,
                    )
                    val hitResult = view?.hitTestResult
                    val targetUrl = hitResult?.extra?.takeIf { extra ->
                        (hitResult.type == WebView.HitTestResult.SRC_ANCHOR_TYPE ||
                            hitResult.type == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE) &&
                            UrlUtils.isWebUrl(extra)
                    }
                    if (!targetUrl.isNullOrBlank()) {
                        popupTab.url = targetUrl
                        popupTab.title = UrlUtils.extractDisplayHost(targetUrl)
                    }
                    popupTab.isHomePage = false
                    popupTab.isLoading = true
                    popupTab.progress = 10
                    val popupWebView = getOrCreateWebView(popupTab)
                    transport.webView = popupWebView
                    resultMsg.sendToTarget()
                    return true
                }

                override fun onCloseWindow(window: WebView?) {
                    val target = _tabs.firstOrNull { it.webView === window }
                    if (target != null) {
                        closeTab(target.id)
                    }
                }

                override fun onShowFileChooser(
                    webView: WebView?,
                    filePathCallback: ValueCallback<Array<Uri>>?,
                    fileChooserParams: FileChooserParams?,
                ): Boolean {
                    if (filePathCallback == null) return false
                    val acceptTypes = fileChooserParams?.acceptTypes
                        ?.filter { it.isNotBlank() }
                        ?.toTypedArray()
                        ?: arrayOf("*/*")
                    val allowMultiple =
                        fileChooserParams?.mode == FileChooserParams.MODE_OPEN_MULTIPLE
                    onFileChooserRequest(filePathCallback, acceptTypes, allowMultiple)
                    return true
                }
            }

            setDownloadListener { url, userAgent, contentDisposition, mimetype, _ ->
                startDownload(url, userAgent, contentDisposition, mimetype)
            }
        }
    }

    private fun commitCapturedFavicon(
        tab: BrowserTab,
        bookmarkId: String?,
        pageUrl: String,
        savedPath: String,
        requestEpoch: Int,
    ) {
        if (tab.navigationEpoch != requestEpoch ||
            tab.isHomePage ||
            UrlUtils.extractNormalizedHost(tab.url) != UrlUtils.extractNormalizedHost(pageUrl)
        ) {
            FaviconFetcher.deleteFileQuietly(savedPath)
            return
        }
        if (FaviconFetcher.shouldReplaceIcon(tab.faviconPath, savedPath)) {
            tab.faviconPath = savedPath
            onFaviconCaptured(bookmarkId, pageUrl, savedPath, tab.isIncognito)
        } else {
            FaviconFetcher.deleteFileQuietly(savedPath)
        }
    }

    private fun saveBitmapFavicon(
        tab: BrowserTab,
        pageUrl: String,
        bitmap: Bitmap,
        requestEpoch: Int,
    ) {
        val copy = bitmap.copy(Bitmap.Config.ARGB_8888, false) ?: return
        val key = UrlUtils.extractNormalizedHost(pageUrl).ifBlank { pageUrl }
        val bookmarkId = tab.sourceBookmarkId
        runCatching {
            ioExecutor.execute {
                val savedPath = FaviconFetcher.saveBitmap(context, key, copy)
                copy.recycle()
                if (savedPath != null) {
                    mainHandler.post {
                        commitCapturedFavicon(
                            tab = tab,
                            bookmarkId = bookmarkId,
                            pageUrl = pageUrl,
                            savedPath = savedPath,
                            requestEpoch = requestEpoch,
                        )
                    }
                }
            }
        }.onFailure {
            copy.recycle()
        }
    }

    private fun extractAndFetchFavicon(
        tab: BrowserTab,
        webView: WebView,
        pageUrl: String,
        requestEpoch: Int,
    ) {
        if (!pageUrl.startsWith("http://", ignoreCase = true) &&
            !pageUrl.startsWith("https://", ignoreCase = true)
        ) {
            return
        }
        val userAgent = webView.settings.userAgentString
        val bookmarkId = tab.sourceBookmarkId
        webView.evaluateJavascript(FAVICON_EXTRACT_JS) { rawResult ->
            if (tab.navigationEpoch != requestEpoch || tab.isHomePage || tab.webView !== webView) {
                return@evaluateJavascript
            }
            val extracted = parseExtractedFavicons(rawResult)
            runCatching {
                ioExecutor.execute {
                    val savedPath = FaviconFetcher.fetchAndSaveBestIcon(
                        context = context,
                        pageUrl = pageUrl,
                        candidateUrls = extracted.rasterUrls,
                        userAgent = userAgent,
                    )
                    val rasterQuality = FaviconFetcher.parseIconQuality(savedPath)
                    mainHandler.post {
                        if (savedPath != null) {
                            commitCapturedFavicon(
                                tab = tab,
                                bookmarkId = bookmarkId,
                                pageUrl = pageUrl,
                                savedPath = savedPath,
                                requestEpoch = requestEpoch,
                            )
                        }
                        // If no crisp raster icon was found and the site provides SVG favicon(s),
                        // rasterize the SVG inside WebView's HTML5 Canvas (supports inline
                        // data:image/svg+xml and same-origin .svg icons).
                        if ((savedPath == null || rasterQuality < 64) &&
                            extracted.svgUrls.isNotEmpty() &&
                            tab.navigationEpoch == requestEpoch &&
                            !tab.isHomePage &&
                            tab.webView === webView
                        ) {
                            renderSvgFaviconsInWebView(
                                webView = webView,
                                pageUrl = pageUrl,
                                svgUrls = extracted.svgUrls,
                                requestEpoch = requestEpoch,
                            )
                        }
                    }
                }
            }
        }
    }

    private fun renderSvgFaviconsInWebView(
        webView: WebView,
        pageUrl: String,
        svgUrls: List<String>,
        requestEpoch: Int,
    ) {
        val urlsJson = JSONArray(svgUrls.take(3)).toString()
        val pageUrlJson = JSONObject.quote(pageUrl)
        val js = """
            (function(){
              var urls = $urlsJson;
              var pageUrl = $pageUrlJson;
              var epoch = $requestEpoch;
              var bridge = window.$FAVICON_BRIDGE_NAME;
              if (!bridge || !urls || !urls.length) return;
              function ensureSvgDimensions(svgText) {
                return svgText.replace(/<svg\b([^>]*)>/i, function(match, attrs) {
                  var hasW = /\bwidth\s*=/i.test(attrs);
                  var hasH = /\bheight\s*=/i.test(attrs);
                  if (hasW && hasH) return match;
                  return '<svg' + attrs + (hasW ? '' : ' width="128"') + (hasH ? '' : ' height="128"') + '>';
                });
              }
              function normalizeDataSvg(url) {
                try {
                  if (/^data:image\/svg\+xml;base64,/i.test(url)) {
                    var raw = atob(url.substring(url.indexOf(',') + 1));
                    return 'data:image/svg+xml;charset=utf-8,' + encodeURIComponent(ensureSvgDimensions(raw));
                  }
                  if (/^data:image\/svg\+xml/i.test(url)) {
                    var comma = url.indexOf(',');
                    if (comma > 0) {
                      var decoded = decodeURIComponent(url.substring(comma + 1));
                      return 'data:image/svg+xml;charset=utf-8,' + encodeURIComponent(ensureSvgDimensions(decoded));
                    }
                  }
                } catch (e) {}
                return url;
              }
              function renderFromSrc(src, onFail) {
                var img = new Image();
                img.crossOrigin = 'anonymous';
                img.onload = function() {
                  try {
                    var size = 128;
                    var canvas = document.createElement('canvas');
                    canvas.width = size;
                    canvas.height = size;
                    var ctx = canvas.getContext('2d');
                    var w = img.naturalWidth || size;
                    var h = img.naturalHeight || size;
                    var ratio = Math.min(size / w, size / h);
                    var dw = Math.max(1, Math.round(w * ratio));
                    var dh = Math.max(1, Math.round(h * ratio));
                    ctx.clearRect(0, 0, size, size);
                    ctx.drawImage(img, Math.floor((size - dw) / 2), Math.floor((size - dh) / 2), dw, dh);
                    var png = canvas.toDataURL('image/png');
                    if (png && png.indexOf('data:image/png;base64,') === 0) {
                      bridge.onRenderedIcon(epoch, pageUrl, png);
                      return;
                    }
                  } catch (e) {}
                  onFail();
                };
                img.onerror = onFail;
                img.src = src;
              }
              function tryIndex(i) {
                if (i >= urls.length) return;
                var u = urls[i];
                if (/^data:/i.test(u)) {
                  renderFromSrc(normalizeDataSvg(u), function() { tryIndex(i + 1); });
                } else {
                  fetch(u, { credentials: 'include' })
                    .then(function(resp) {
                      if (!resp.ok) throw new Error('status');
                      return resp.text();
                    })
                    .then(function(text) {
                      if (!text || text.indexOf('<svg') === -1) throw new Error('not svg');
                      var dataSrc = 'data:image/svg+xml;charset=utf-8,' + encodeURIComponent(ensureSvgDimensions(text));
                      renderFromSrc(dataSrc, function() { tryIndex(i + 1); });
                    })
                    .catch(function() {
                      renderFromSrc(u, function() { tryIndex(i + 1); });
                    });
                }
              }
              tryIndex(0);
            })();
        """.trimIndent()
        webView.evaluateJavascript(js, null)
    }

    private fun parseExtractedFavicons(rawResult: String?): ExtractedFavicons {
        if (rawResult.isNullOrBlank() || rawResult == "null") {
            return ExtractedFavicons(emptyList(), emptyList())
        }
        return runCatching {
            val unescaped = if (rawResult.startsWith("\"") && rawResult.endsWith("\"")) {
                JSONArray("[${rawResult}]").getString(0)
            } else {
                rawResult
            }
            val obj = JSONObject(unescaped)
            val rasterArray = obj.optJSONArray("raster")
            val svgArray = obj.optJSONArray("svg")
            val raster = buildList {
                if (rasterArray != null) {
                    for (i in 0 until rasterArray.length()) {
                        val item = rasterArray.optString(i).trim()
                        if (item.isNotEmpty()) add(item)
                    }
                }
            }
            val svg = buildList {
                if (svgArray != null) {
                    for (i in 0 until svgArray.length()) {
                        val item = svgArray.optString(i).trim()
                        if (item.isNotEmpty()) add(item)
                    }
                }
            }
            ExtractedFavicons(rasterUrls = raster, svgUrls = svg)
        }.getOrDefault(ExtractedFavicons(emptyList(), emptyList()))
    }

    private fun applyTabSettings(tab: BrowserTab, webView: WebView) {
        val cookieManager = CookieManager.getInstance()
        cookieManager.setAcceptCookie(!tab.isIncognito)
        cookieManager.setAcceptThirdPartyCookies(webView, !tab.isIncognito)

        webView.settings.apply {
            userAgentString = if (tab.isDesktopMode) {
                DESKTOP_USER_AGENT
            } else {
                defaultMobileUserAgent ?: userAgentString
            }
            cacheMode = if (tab.isIncognito) {
                WebSettings.LOAD_NO_CACHE
            } else {
                WebSettings.LOAD_DEFAULT
            }
        }
    }

    private fun syncNavigationFlags(tab: BrowserTab, webView: WebView) {
        tab.canGoBack = webView.canGoBack()
    }

    private fun handleExternalScheme(urlString: String, view: WebView?): Boolean {
        if (urlString.startsWith("intent://", ignoreCase = true)) {
            return runCatching {
                val intent = Intent.parseUri(urlString, Intent.URI_INTENT_SCHEME).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                val packageManager = context.packageManager
                if (intent.resolveActivity(packageManager) != null) {
                    context.startActivity(intent)
                    true
                } else {
                    val fallbackUrl = intent.getStringExtra("browser_fallback_url")
                    if (!fallbackUrl.isNullOrBlank() && UrlUtils.isWebUrl(fallbackUrl)) {
                        view?.loadUrl(fallbackUrl)
                        true
                    } else {
                        onMessage("未找到可打开此链接的应用")
                        true
                    }
                }
            }.getOrElse {
                onMessage("无法打开此外部链接")
                true
            }
        }

        return runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(urlString)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        }.getOrElse {
            onMessage("未找到可处理该链接的应用")
            true
        }
    }

    private fun startDownload(
        url: String,
        userAgent: String?,
        contentDisposition: String?,
        mimetype: String?,
    ) {
        if (!url.startsWith("http://", ignoreCase = true) &&
            !url.startsWith("https://", ignoreCase = true)
        ) {
            onMessage("暂不支持下载该类型链接")
            return
        }

        runCatching {
            val fileName = URLUtil.guessFileName(url, contentDisposition, mimetype)
            val request = DownloadManager.Request(Uri.parse(url)).apply {
                setTitle(fileName)
                setDescription("正在下载文件")
                if (!mimetype.isNullOrBlank()) {
                    setMimeType(mimetype)
                }
                val cookies = CookieManager.getInstance().getCookie(url)
                if (!cookies.isNullOrBlank()) {
                    addRequestHeader("Cookie", cookies)
                }
                if (!userAgent.isNullOrBlank()) {
                    addRequestHeader("User-Agent", userAgent)
                }
                setNotificationVisibility(
                    DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED
                )
                setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName)
            }
            val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            dm.enqueue(request)
            onMessage("已开始下载：$fileName")
        }.onFailure {
            onMessage("下载启动失败")
        }
    }

    private fun destroyTabWebView(tab: BrowserTab) {
        tab.webView?.let { wv ->
            runCatching {
                (wv as? ObservableWebView)?.apply {
                    onVerticalScrollChanged = null
                    onVerticalTouchGesture = null
                }
                wv.removeJavascriptInterface(FAVICON_BRIDGE_NAME)
                wv.stopLoading()
                if (tab.isIncognito) {
                    wv.clearCache(true)
                }
                wv.clearHistory()
                (wv.parent as? ViewGroup)?.removeView(wv)
                wv.removeAllViews()
                wv.destroy()
            }
        }
        tab.webView = null
        tab.thumbnail = null
    }

    companion object {
        private const val FAVICON_BRIDGE_NAME = "__browserFaviconBridge"

        private const val DESKTOP_USER_AGENT =
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0.0.0 Safari/537.36"

        private const val FAVICON_EXTRACT_JS =
            "(function(){" +
                "var raster=[];var svg=[];" +
                "document.querySelectorAll('link[rel]').forEach(function(el){" +
                "var rel=(el.getAttribute('rel')||'').toLowerCase();" +
                "if(rel.indexOf('icon')===-1||!el.href)return;" +
                "var href=el.href;" +
                "var type=(el.getAttribute('type')||'').toLowerCase();" +
                "var lowerHref=href.toLowerCase();" +
                "var isSvg=type.indexOf('svg')!==-1||lowerHref.indexOf('data:image/svg+xml')===0||lowerHref.split('?')[0].endsWith('.svg');" +
                "var score=rel.indexOf('apple-touch-icon')!==-1?1000:0;" +
                "var sizes=(el.getAttribute('sizes')||'').toLowerCase();" +
                "var m=sizes.match(/(\\d+)x(\\d+)/);" +
                "if(m){score+=Math.max(parseInt(m[1],10)||0,parseInt(m[2],10)||0);}" +
                "(isSvg?svg:raster).push({href:href,score:score});" +
                "});" +
                "raster.sort(function(a,b){return b.score-a.score;});" +
                "svg.sort(function(a,b){return b.score-a.score;});" +
                "var rUrls=[];raster.forEach(function(it){if(rUrls.indexOf(it.href)===-1)rUrls.push(it.href);});" +
                "var sUrls=[];svg.forEach(function(it){if(sUrls.indexOf(it.href)===-1)sUrls.push(it.href);});" +
                "return JSON.stringify({raster:rUrls,svg:sUrls});" +
                "})();"
    }
}
