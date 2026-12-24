package com.miouu.browser.web

import android.annotation.SuppressLint
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.MutableContextWrapper
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.WebViewDatabase
import android.widget.FrameLayout
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.webkit.Navigation
import androidx.webkit.NavigationListener
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.miouu.browser.model.Bookmark
import com.miouu.browser.util.FaviconFetcher
import com.miouu.browser.util.LocalNetworkPermissionHelper
import com.miouu.browser.util.UrlUtils
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import kotlin.math.abs

@Stable
class BrowserTabManager(
    applicationContext: Context,
) {
    private val appContext = applicationContext.applicationContext
    private val webViewContext = MutableContextWrapper(appContext)

    private var onMessage: (String) -> Unit = {}
    private var onFaviconCaptured: (sourceBookmarkId: String?, pageUrl: String, iconPath: String, isIncognito: Boolean) -> Unit =
        { _, _, _, _ -> }
    private var onHistoryRecorded: (title: String, pageUrl: String, iconPath: String?) -> Unit =
        { _, _, _ -> }
    private var onFileChooserRequest: (ValueCallback<Array<Uri>>, Array<String>, Boolean) -> Unit =
        { cb, _, _ -> cb.onReceiveValue(null) }
    private var onRequestLocalNetworkPermission: (((Boolean) -> Unit) -> Unit)? = null
    private var onFullscreenChanged: (isFullscreen: Boolean, webView: WebView?) -> Unit =
        { _, _ -> }

    private val _tabs = mutableStateListOf<BrowserTab>()
    val tabs: List<BrowserTab> get() = _tabs

    var activeTabId by mutableStateOf("")
        private set

    var isCapsuleHiddenByScroll by mutableStateOf(false)
        private set

    var pullRefreshDistancePx by mutableFloatStateOf(0f)
        private set

    var isPullRefreshDragging by mutableStateOf(false)
        private set

    var pullRefreshTriggerEpoch by mutableIntStateOf(0)
        private set

    var fullscreenView by mutableStateOf<View?>(null)
        private set

    var pendingContextMenuRequest by mutableStateOf<WebContextMenuRequest?>(null)
        private set

    var onAutoTranslateRequested: ((tab: BrowserTab, requestEpoch: Int) -> Unit)? = null
    var onCancelTranslateRequested: ((tab: BrowserTab) -> Unit)? = null
    var onSearchSelectedText: ((query: String, incognito: Boolean) -> Unit)? = null
    private val autoTranslateHosts = mutableSetOf<String>()

    fun dismissContextMenu() {
        pendingContextMenuRequest = null
    }

    fun isAutoTranslateEnabled(url: String?): Boolean {
        val host = UrlUtils.extractNormalizedHost(url.orEmpty())
        return host.isNotBlank() && autoTranslateHosts.contains(host)
    }

    fun setAutoTranslateEnabled(url: String?, enabled: Boolean) {
        val host = UrlUtils.extractNormalizedHost(url.orEmpty())
        if (host.isBlank()) return
        if (enabled) {
            autoTranslateHosts.add(host)
        } else {
            autoTranslateHosts.remove(host)
        }
    }

    val isInFullscreen: Boolean
        get() = fullscreenView != null

    private var fullscreenCallback: WebChromeClient.CustomViewCallback? = null
    private var fullscreenOwnerTabId: String? = null
    private var fullscreenOwnerEntry: TabPageEntry? = null

    val pullRefreshThresholdPx: Float = 72f * appContext.resources.displayMetrics.density

    private var isDestroyed = false
    private var isHostResumed = false
    private var hasLoadedAnyWebPage = false
    private val fallbackTab = BrowserTab(initialHomePage = true, initialIncognito = false)

    val activeTab: BrowserTab
        get() = _tabs.firstOrNull { it.id == activeTabId } ?: _tabs.firstOrNull() ?: fallbackTab

    val currentModeTabCount: Int
        get() {
            val isIncognito = activeTab.isIncognito
            return _tabs.count { it.isIncognito == isIncognito }.coerceAtLeast(1)
        }

    private var defaultMobileUserAgent: String? = null
    private val ioExecutor = Executors.newFixedThreadPool(2)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val hostFaviconCache = ConcurrentHashMap<String, String>()
    private val faviconExtractor = WebViewFaviconExtractor(
        context = appContext,
        ioExecutor = ioExecutor,
        mainHandler = mainHandler,
        onIconSaved = ::commitCapturedFavicon,
    )
    private val scrollToggleThresholdPx =
        (18f * appContext.resources.displayMetrics.density).toInt().coerceAtLeast(24)
    private var scrollDeltaAccumulator = 0

    init {
        val initialTab = BrowserTab(initialHomePage = true, initialIncognito = false)
        _tabs.add(initialTab)
        activeTabId = initialTab.id
        // 后台异步预热磁盘图标索引，避免主线程导航回调执行目录扫描
        runCatching {
            ioExecutor.execute {
                val diskIndex = FaviconFetcher.buildCachedIconIndex(appContext)
                diskIndex.forEach { (hash, path) ->
                    hostFaviconCache.putIfAbsent(hash, path)
                }
            }
        }
    }

    /**
     * 绑定当前 Activity 宿主与事件回调，使 WebView 实例持久化托管于 ViewModel，
     * 并在配置变更或重建时无缝衔接而不销毁页面。
     */
    fun attachHost(
        activityContext: Context,
        onMessage: (String) -> Unit,
        onFaviconCaptured: (sourceBookmarkId: String?, pageUrl: String, iconPath: String, isIncognito: Boolean) -> Unit,
        onHistoryRecorded: (title: String, pageUrl: String, iconPath: String?) -> Unit,
        onFileChooserRequest: (ValueCallback<Array<Uri>>, Array<String>, Boolean) -> Unit,
        onRequestLocalNetworkPermission: (((Boolean) -> Unit) -> Unit)? = null,
        onFullscreenChanged: (isFullscreen: Boolean, webView: WebView?) -> Unit = { _, _ -> },
    ) {
        webViewContext.baseContext = activityContext
        this.onMessage = onMessage
        this.onFaviconCaptured = onFaviconCaptured
        this.onHistoryRecorded = onHistoryRecorded
        this.onFileChooserRequest = onFileChooserRequest
        this.onRequestLocalNetworkPermission = onRequestLocalNetworkPermission
        this.onFullscreenChanged = onFullscreenChanged
    }

    /**
     * 解除宿主 Activity 引用避免内存泄漏，但保留所有标签页与 WebView 实例。
     */
    fun detachHost() {
        exitFullscreen(notifyWebView = true)
        isHostResumed = false
        webViewContext.baseContext = appContext
        onMessage = {}
        onFaviconCaptured = { _, _, _, _ -> }
        onHistoryRecorded = { _, _, _ -> }
        onFileChooserRequest = { cb, _, _ -> cb.onReceiveValue(null) }
        onRequestLocalNetworkPermission = null
        onFullscreenChanged = { _, _ -> }
    }

    private fun enterFullscreen(
        tab: BrowserTab,
        entry: TabPageEntry,
        view: View?,
        callback: WebChromeClient.CustomViewCallback?,
    ) {
        if (isDestroyed ||
            view == null ||
            tab.id != activeTabId ||
            tab.activeEntry !== entry ||
            tab.isHomePage ||
            entry.webView == null
        ) {
            runCatching { callback?.onCustomViewHidden() }
            return
        }
        val currentView = fullscreenView
        if (currentView != null) {
            if (currentView === view) {
                fullscreenCallback = callback
                return
            }
            if (fullscreenOwnerEntry === entry) {
                runCatching { callback?.onCustomViewHidden() }
                return
            }
            exitFullscreen(notifyWebView = true)
        }
        resetPullRefresh()
        fullscreenOwnerTabId = tab.id
        fullscreenOwnerEntry = entry
        fullscreenCallback = callback
        fullscreenView = view
        onFullscreenChanged(true, entry.webView)
    }

    fun exitFullscreen(notifyWebView: Boolean = true) {
        val view = fullscreenView
        val callback = fullscreenCallback
        if (view == null && callback == null) return
        // 先清空状态再通知 WebView，防止 Chromium 同步回调 onHideCustomView() 引发重入
        fullscreenView = null
        fullscreenCallback = null
        fullscreenOwnerTabId = null
        fullscreenOwnerEntry = null
        (view?.parent as? ViewGroup)?.removeView(view)
        if (notifyWebView) {
            runCatching { callback?.onCustomViewHidden() }
        }
        onFullscreenChanged(false, null)
    }

    private fun exitFullscreenIfOwnedBy(
        tab: BrowserTab? = null,
        entry: TabPageEntry? = null,
        notifyWebView: Boolean = true,
    ) {
        if (fullscreenView == null && fullscreenCallback == null) return
        val matchesTab = tab != null && fullscreenOwnerTabId == tab.id
        val matchesEntry = entry != null && fullscreenOwnerEntry === entry
        if (matchesTab || matchesEntry) {
            exitFullscreen(notifyWebView = notifyWebView)
        }
    }

    private fun lookupCachedFaviconForUrl(url: String): String? {
        val host = UrlUtils.extractNormalizedHost(url)
        if (host.isBlank()) return null
        hostFaviconCache[host]?.let { cached ->
            if (File(cached).exists()) return cached
            hostFaviconCache.remove(host)
        }
        return FaviconFetcher.lookupCachedIcon(hostFaviconCache, url)
    }

    private fun updateEntryLastUrl(entry: TabPageEntry, candidateUrl: String?) {
        val trimmed = candidateUrl?.trim().orEmpty()
        if (trimmed.isNotEmpty() && !trimmed.equals("about:blank", ignoreCase = true)) {
            entry.lastUrl = trimmed
            hasLoadedAnyWebPage = true
        }
    }

    private fun saveEntryState(entry: TabPageEntry) {
        val wv = entry.webView ?: return
        val liveUrl = wv.url
            ?.takeIf { it.isNotBlank() && !it.equals("about:blank", ignoreCase = true) }
        if (!liveUrl.isNullOrBlank()) {
            entry.url = liveUrl
            updateEntryLastUrl(entry, liveUrl)
        }
        val bundle = Bundle()
        val list = runCatching { wv.saveState(bundle) }.getOrNull()
        if (list != null && list.size > 0 && !bundle.isEmpty) {
            entry.savedState = bundle
        }
    }

    fun resetCapsuleScrollVisibility() {
        scrollDeltaAccumulator = 0
        isCapsuleHiddenByScroll = false
        resetPullRefresh()
    }

    private fun resetPullRefresh() {
        isPullRefreshDragging = false
        pullRefreshDistancePx = 0f
    }

    private fun handlePullRefreshMove(tab: BrowserTab, distancePx: Float) {
        if (tab.id != activeTabId || tab.isHomePage) return
        if (!isPullRefreshDragging) {
            isPullRefreshDragging = true
            scrollDeltaAccumulator = 0
            if (isCapsuleHiddenByScroll) {
                isCapsuleHiddenByScroll = false
            }
        }
        pullRefreshDistancePx = distancePx.coerceAtLeast(0f)
    }

    private fun handlePullRefreshRelease(tab: BrowserTab, distancePx: Float) {
        val shouldReload =
            tab.id == activeTabId && !tab.isHomePage && distancePx >= pullRefreshThresholdPx
        isPullRefreshDragging = false
        pullRefreshDistancePx = 0f
        scrollDeltaAccumulator = 0
        if (shouldReload) {
            pullRefreshTriggerEpoch++
            reload(tab)
        }
    }

    private fun handlePullRefreshCancel(tab: BrowserTab) {
        if (tab.id != activeTabId) return
        resetPullRefresh()
    }

    private fun flushCookiesIfNeeded(tab: BrowserTab? = null) {
        if (tab?.isIncognito == true) return
        // 当 tab == null（宿主 pause/stop/destroy）时始终刷盘，确保之前普通标签的 Cookie 不会因当前停留在无痕标签而丢失
        runCatching { CookieManager.getInstance().flush() }
    }

    private fun handleWebViewTouchGesture(tab: BrowserTab, deltaY: Float) {
        if (tab.id != activeTabId || tab.isHomePage || isPullRefreshDragging) return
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
        if (tab.id != activeTabId || tab.isHomePage || isPullRefreshDragging) return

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
        incognito: Boolean = activeTab.isIncognito,
    ): BrowserTab {
        if (switchToNew) {
            resetCapsuleScrollVisibility()
        }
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
        exitFullscreen(notifyWebView = true)
        captureActiveTabThumbnail()
        resetCapsuleScrollVisibility()
        _tabs.firstOrNull { it.id == activeTabId }?.let { pauseTabWebViews(it) }
        activateTab(target)
    }

    fun closeTab(tabId: String) {
        val index = _tabs.indexOfFirst { it.id == tabId }
        if (index < 0) return

        val removed = _tabs.removeAt(index)
        exitFullscreenIfOwnedBy(tab = removed, notifyWebView = true)
        flushCookiesIfNeeded(removed)
        destroyTabPages(removed)
        resetCapsuleScrollVisibility()

        if (_tabs.isEmpty()) {
            ensureFallbackTab()
        } else if (activeTabId == tabId) {
            val sameModeTabs = _tabs.filter { it.isIncognito == removed.isIncognito }
            val nextTab = if (sameModeTabs.isNotEmpty()) {
                sameModeTabs.last()
            } else {
                val nextIndex = (index - 1).coerceAtLeast(0).coerceAtMost(_tabs.lastIndex)
                _tabs[nextIndex]
            }
            activateTab(nextTab)
        }
    }

    fun closeAllTabs(incognito: Boolean? = null) {
        val targets = if (incognito == null) {
            _tabs.toList()
        } else {
            _tabs.filter { it.isIncognito == incognito }
        }
        if (targets.isEmpty()) return

        targets.forEach { tab ->
            exitFullscreenIfOwnedBy(tab = tab, notifyWebView = true)
            flushCookiesIfNeeded(tab)
            destroyTabPages(tab)
            _tabs.remove(tab)
        }
        resetCapsuleScrollVisibility()

        if (_tabs.isEmpty()) {
            ensureFallbackTab()
        } else if (_tabs.none { it.id == activeTabId }) {
            activateTab(_tabs.last())
        }
    }

    private fun ensureFallbackTab() {
        val freshTab = BrowserTab(initialHomePage = true, initialIncognito = false)
        _tabs.add(freshTab)
        activeTabId = freshTab.id
    }

    private fun activateTab(target: BrowserTab) {
        activeTabId = target.id
        if (!target.isHomePage) {
            val entry = target.activeEntry
            if (entry != null) {
                if (entry.webView == null || entry.needsRestore) {
                    restoreEntryWebView(target, entry)
                } else {
                    entry.webView?.let { syncCookiePolicy(target, it) }
                    resumeEntryWebView(entry, forceRedraw = true)
                    target.activePageVersion++
                }
            } else {
                target.activePageVersion++
            }
            syncNavigationFlags(target)
        }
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
        val permissionRequester = onRequestLocalNetworkPermission
        if (permissionRequester != null &&
            UrlUtils.isLocalNetworkUrl(url) &&
            LocalNetworkPermissionHelper.needsLocalNetworkPermission(webViewContext)
        ) {
            permissionRequester { _ ->
                if (_tabs.any { it.id == tab.id }) {
                    proceedLoadUrlInternal(
                        tab = tab,
                        url = url,
                        clearSourceBookmark = clearSourceBookmark,
                        initialTitle = initialTitle,
                    )
                }
            }
            return
        }
        proceedLoadUrlInternal(
            tab = tab,
            url = url,
            clearSourceBookmark = clearSourceBookmark,
            initialTitle = initialTitle,
        )
    }

    private fun proceedLoadUrlInternal(
        tab: BrowserTab,
        url: String,
        clearSourceBookmark: Boolean,
        initialTitle: String?,
    ) {
        if (url.isBlank()) return
        val isActive = tab.id == activeTabId
        if (isActive) {
            exitFullscreenIfOwnedBy(tab = tab, notifyWebView = true)
            resetCapsuleScrollVisibility()
        }

        val wasHomePage = tab.isHomePage
        if (wasHomePage) {
            tab.navigationEpoch++
            flushCookiesIfNeeded(tab)
            destroyTabPages(tab)

            if (clearSourceBookmark) {
                tab.sourceBookmarkId = null
            }
            tab.title = initialTitle?.takeIf { it.isNotBlank() } ?: UrlUtils.extractDisplayHost(url)
            tab.faviconPath = if (clearSourceBookmark) {
                lookupCachedFaviconForUrl(url)
            } else {
                tab.faviconPath ?: lookupCachedFaviconForUrl(url)
            }
            tab.thumbnail = null

            val entry = ensureActiveEntry(tab).apply {
                this.url = url
                updateEntryLastUrl(this, url)
                this.title = tab.title
                this.faviconPath = tab.faviconPath
                this.progress = 10
                this.isLoading = true
                this.hasCommittedContent = false
                this.savedState = null
                this.needsRestore = false
                this.renderCrashCount = 0
                this.internalBackSteps = 0
                this.isInternalHistoryNavigating = false
            }
            val webView = getOrCreateWebView(tab)
            tab.isHomePage = false
            tab.url = url
            tab.isLoading = true
            tab.progress = 10
            tab.activePageVersion++
            if (isActive && isHostResumed) {
                syncCookiePolicy(tab, webView)
                resumeEntryWebView(entry, forceRedraw = true)
            } else {
                pauseEntryWebView(entry, saveState = false)
            }
            syncNavigationFlags(tab)
            webView.loadUrl(url)
            return
        }

        val currentActiveEntry = tab.activeEntry
        if (currentActiveEntry != null &&
            currentActiveEntry.hasCommittedContent &&
            UrlUtils.isHttpOrHttpsUrl(url) &&
            !UrlUtils.isSameDocumentIgnoringFragment(currentActiveEntry.url, url)
        ) {
            pushStackedPage(
                tab = tab,
                urlString = url,
                referer = null,
                clearSourceBookmark = clearSourceBookmark,
                initialTitle = initialTitle,
            )
            return
        }

        val previousHost = UrlUtils.extractNormalizedHost(tab.url)
        val nextHost = UrlUtils.extractNormalizedHost(url)

        tab.navigationEpoch++
        if (clearSourceBookmark) {
            tab.sourceBookmarkId = null
        }
        if (previousHost != nextHost) {
            tab.title = initialTitle?.takeIf { it.isNotBlank() } ?: UrlUtils.extractDisplayHost(url)
            tab.faviconPath = if (clearSourceBookmark) {
                lookupCachedFaviconForUrl(url)
            } else {
                tab.faviconPath ?: lookupCachedFaviconForUrl(url)
            }
            tab.thumbnail = null
        }

        val entry = ensureActiveEntry(tab)
        truncateForwardEntries(tab)
        entry.url = url
        updateEntryLastUrl(entry, url)
        entry.title = tab.title
        entry.faviconPath = tab.faviconPath
        entry.progress = 10
        entry.isLoading = true
        entry.hasCommittedContent = false
        entry.savedState = null
        entry.needsRestore = false
        entry.renderCrashCount = 0
        entry.internalBackSteps = 0
        entry.isInternalHistoryNavigating = false

        val webView = getOrCreateWebView(tab)
        tab.isHomePage = false
        tab.url = url
        tab.isLoading = true
        tab.progress = 10
        tab.activePageVersion++
        if (isActive && isHostResumed) {
            syncCookiePolicy(tab, webView)
            resumeEntryWebView(entry, forceRedraw = true)
        } else {
            pauseEntryWebView(entry, saveState = false)
        }
        syncNavigationFlags(tab)
        webView.loadUrl(url)
    }

    fun navigateHome(
        tab: BrowserTab = activeTab,
        preserveWebViewForForward: Boolean = true,
    ) {
        exitFullscreenIfOwnedBy(tab = tab, notifyWebView = true)
        if (tab.id == activeTabId) resetCapsuleScrollVisibility()
        tab.navigationEpoch++
        onCancelTranslateRequested?.invoke(tab)
        tab.isForeignPage = false
        tab.isTranslated = false
        tab.isTranslating = false
        flushCookiesIfNeeded(tab)

        val currentEntry = tab.activeEntry
        if (preserveWebViewForForward && tab.pageStack.isNotEmpty() && !tab.isHomePage) {
            captureThumbnail(tab)
            currentEntry?.let { entry ->
                if (tab.url.isNotBlank()) {
                    entry.url = tab.url
                    updateEntryLastUrl(entry, tab.url)
                }
                if (tab.title.isNotBlank()) entry.title = tab.title
                if (tab.faviconPath != null) entry.faviconPath = tab.faviconPath
                if (tab.thumbnail != null) entry.thumbnail = tab.thumbnail
                entry.webView?.stopLoading()
            }
            pauseTabWebViews(tab)
            tab.isHomePage = true
            tab.url = ""
            tab.title = ""
            tab.progress = 0
            tab.isLoading = false
            tab.faviconPath = null
            tab.sourceBookmarkId = null
            tab.thumbnail = null
            tab.activePageVersion++
            syncNavigationFlags(tab)
        } else {
            destroyTabPages(tab)
            tab.isHomePage = true
            tab.url = ""
            tab.title = ""
            tab.progress = 0
            tab.isLoading = false
            tab.faviconPath = null
            tab.sourceBookmarkId = null
            tab.thumbnail = null
            syncNavigationFlags(tab)
        }
    }

    fun goBack(tab: BrowserTab = activeTab): Boolean {
        if (tab.isHomePage) return false
        exitFullscreenIfOwnedBy(tab = tab, notifyWebView = true)
        val entry = tab.activeEntry
        val webView = entry?.webView
        if (webView != null && webView.canGoBack()) {
            if (tab.id == activeTabId) resetCapsuleScrollVisibility()
            val epoch = ++tab.navigationEpoch
            tab.sourceBookmarkId = null
            entry.internalBackSteps++
            entry.isInternalHistoryNavigating = true
            webView.goBack()
            syncAfterHistoryNavigation(tab, entry, webView, epoch)
            return true
        }
        if (tab.currentPageIndex > 0) {
            switchToPageEntry(tab, tab.currentPageIndex - 1, isNavigatingBack = true)
            return true
        }
        navigateHome(tab, preserveWebViewForForward = true)
        return true
    }

    fun goForward(tab: BrowserTab = activeTab): Boolean {
        exitFullscreenIfOwnedBy(tab = tab, notifyWebView = true)
        if (tab.isHomePage) {
            if (tab.pageStack.isEmpty()) return false
            tab.currentPageIndex = tab.currentPageIndex.coerceIn(0, tab.pageStack.lastIndex)
            val entry = tab.activeEntry ?: return false
            if (tab.id == activeTabId) resetCapsuleScrollVisibility()
            tab.navigationEpoch++
            tab.isHomePage = false
            val existingWebView = entry.webView?.takeIf { !entry.needsRestore }
            if (existingWebView != null) {
                val restoredUrl = existingWebView.url
                    ?.takeIf { it.isNotBlank() && !it.equals("about:blank", ignoreCase = true) }
                    ?: entry.lastUrl.ifBlank { entry.url }
                if (restoredUrl.isNotBlank()) {
                    entry.url = restoredUrl
                    updateEntryLastUrl(entry, restoredUrl)
                }
                tab.url = restoredUrl
                tab.title = entry.title.ifBlank {
                    existingWebView.title?.takeIf { !it.equals("about:blank", ignoreCase = true) }.orEmpty()
                }
                tab.faviconPath = entry.faviconPath ?: lookupCachedFaviconForUrl(restoredUrl)
                tab.thumbnail = entry.thumbnail
                tab.isLoading = entry.isLoading
                tab.progress = if (entry.isLoading) entry.progress else 100
                if (tab.id == activeTabId && isHostResumed) {
                    syncCookiePolicy(tab, existingWebView)
                    resumeEntryWebView(entry, forceRedraw = true)
                }
                tab.activePageVersion++
                syncNavigationFlags(tab)
            } else {
                switchToPageEntry(tab, tab.currentPageIndex, isNavigatingBack = false)
            }
            return true
        }

        val entry = tab.activeEntry ?: return false
        val webView = entry.webView
        if (entry.internalBackSteps > 0 && webView != null && webView.canGoForward()) {
            if (tab.id == activeTabId) resetCapsuleScrollVisibility()
            val epoch = ++tab.navigationEpoch
            tab.sourceBookmarkId = null
            entry.internalBackSteps = (entry.internalBackSteps - 1).coerceAtLeast(0)
            entry.isInternalHistoryNavigating = true
            webView.goForward()
            syncAfterHistoryNavigation(tab, entry, webView, epoch)
            return true
        }
        if (tab.currentPageIndex < tab.pageStack.lastIndex) {
            switchToPageEntry(tab, tab.currentPageIndex + 1, isNavigatingBack = false)
            return true
        }
        if (webView != null && webView.canGoForward()) {
            if (tab.id == activeTabId) resetCapsuleScrollVisibility()
            val epoch = ++tab.navigationEpoch
            tab.sourceBookmarkId = null
            entry.isInternalHistoryNavigating = true
            webView.goForward()
            syncAfterHistoryNavigation(tab, entry, webView, epoch)
            return true
        }
        return false
    }

    private fun syncAfterHistoryNavigation(
        tab: BrowserTab,
        entry: TabPageEntry,
        webView: WebView,
        epoch: Int,
    ) {
        syncNavigationFlags(tab)
        webView.post {
            if (tab.activeEntry === entry &&
                entry.webView === webView &&
                tab.navigationEpoch == epoch &&
                !tab.isHomePage
            ) {
                entry.isInternalHistoryNavigating = false
                syncRestoredPageState(
                    tab = tab,
                    entry = entry,
                    webView = webView,
                    markComplete = !entry.isLoading,
                )
            }
        }
    }

    private fun syncRestoredPageState(
        tab: BrowserTab,
        entry: TabPageEntry,
        webView: WebView,
        markComplete: Boolean,
    ) {
        if (entry.webView !== webView) return
        val currentUrl = webView.url
            ?.takeIf { it.isNotBlank() && !it.equals("about:blank", ignoreCase = true) }
        if (!currentUrl.isNullOrBlank()) {
            val oldHost = UrlUtils.extractNormalizedHost(entry.url)
            val newHost = UrlUtils.extractNormalizedHost(currentUrl)
            entry.url = currentUrl
            updateEntryLastUrl(entry, currentUrl)
            if (oldHost != newHost || entry.faviconPath == null) {
                entry.faviconPath = lookupCachedFaviconForUrl(currentUrl)
            }
        }
        webView.title
            ?.takeIf { it.isNotBlank() && !it.equals("about:blank", ignoreCase = true) }
            ?.let { entry.title = it }
        if (markComplete) {
            entry.isLoading = false
            entry.progress = 100
        }
        if (tab.activeEntry === entry && !tab.isHomePage) {
            tab.url = entry.url
            if (entry.title.isNotBlank()) {
                tab.title = entry.title
            }
            tab.faviconPath = entry.faviconPath
            tab.isLoading = entry.isLoading
            tab.progress = entry.progress
            syncNavigationFlags(tab)
        }
    }

    private fun reload(tab: BrowserTab = activeTab) {
        val entry = tab.activeEntry ?: return
        if (tab.isHomePage) return
        entry.renderCrashCount = 0
        val webView = entry.webView
        if (webView == null || entry.needsRestore) {
            restoreEntryWebView(tab, entry, forceLoadUrl = true)
            return
        }
        val targetUrl = entry.lastUrl.ifBlank { entry.url }.ifBlank { tab.url }
        val permissionRequester = onRequestLocalNetworkPermission
        if (permissionRequester != null &&
            targetUrl.isNotBlank() &&
            UrlUtils.isLocalNetworkUrl(targetUrl) &&
            LocalNetworkPermissionHelper.needsLocalNetworkPermission(webViewContext)
        ) {
            permissionRequester { _ ->
                if (tab.activeEntry === entry && entry.webView === webView && !tab.isHomePage) {
                    performReload(tab, entry, webView, targetUrl)
                }
            }
            return
        }
        performReload(tab, entry, webView, targetUrl)
    }

    fun reloadOrStop(tab: BrowserTab = activeTab) {
        val entry = tab.activeEntry ?: return
        if (tab.isHomePage) return
        val webView = entry.webView
        if (tab.isLoading && webView != null && !entry.needsRestore) {
            webView.stopLoading()
            entry.isLoading = false
            entry.isReloading = false
            tab.isLoading = false
        } else {
            reload(tab)
        }
    }

    private fun performReload(
        tab: BrowserTab,
        entry: TabPageEntry,
        webView: WebView,
        targetUrl: String,
    ) {
        exitFullscreenIfOwnedBy(entry = entry, notifyWebView = true)
        tab.navigationEpoch++
        onCancelTranslateRequested?.invoke(tab)
        setAutoTranslateEnabled(targetUrl, false)
        setAutoTranslateEnabled(tab.url, false)
        tab.isForeignPage = false
        tab.isTranslated = false
        tab.isTranslating = false
        entry.renderCrashCount = 0
        resumeEntryWebView(entry, forceRedraw = true)
        entry.isReloading = true
        entry.isLoading = true
        entry.progress = 10
        tab.isLoading = true
        tab.progress = 10
        val currentWebViewUrl = webView.url.orEmpty()
        if (currentWebViewUrl.isBlank() || currentWebViewUrl.equals("about:blank", ignoreCase = true)) {
            if (targetUrl.isNotBlank()) {
                webView.loadUrl(targetUrl)
            }
        } else {
            webView.reload()
        }
    }

    fun toggleDesktopMode(tab: BrowserTab = activeTab) {
        exitFullscreenIfOwnedBy(tab = tab, notifyWebView = true)
        tab.isDesktopMode = !tab.isDesktopMode
        val activeEntry = tab.activeEntry
        tab.pageStack.forEach { entry ->
            if (entry !== activeEntry && entry.webView != null) {
                hibernateEntryWebView(tab, entry)
            }
        }
        val webView = activeEntry?.webView
        if (webView != null && !tab.isHomePage && !activeEntry.needsRestore) {
            applyTabSettings(tab, webView)
            webView.reload()
        } else if (activeEntry != null && !tab.isHomePage) {
            restoreEntryWebView(tab, activeEntry, forceLoadUrl = true)
        }
        tab.activePageVersion++
        onMessage(if (tab.isDesktopMode) "已切换为桌面版网页" else "已切换为移动版网页")
    }

    fun clearWebCacheOnly() {
        clearWebCachesInternal()
        onMessage("已清除网页缓存")
    }

    fun clearLoginCredentials() {
        clearCredentialsInternal()
        onMessage("已清除登录凭证与站点数据")
    }

    fun clearWebViewNavigationHistory() {
        clearTabNavigationStacksInternal(clearCacheAndForm = false)
    }

    fun clearAllBrowsingData() {
        clearCredentialsInternal()
        clearTabNavigationStacksInternal(clearCacheAndForm = true)
        onMessage("已清除全部浏览数据")
    }

    private fun clearWebCachesInternal() {
        val firstLiveWebView = _tabs.asSequence()
            .flatMap { it.pageStack.asSequence() }
            .mapNotNull { it.webView }
            .firstOrNull()
        WebViewConfigHelper.clearWebViewHttpCache(appContext, firstLiveWebView)
    }

    private fun clearCredentialsInternal() {
        val cookieManager = CookieManager.getInstance()
        cookieManager.removeAllCookies(null)
        cookieManager.flush()
        WebStorage.getInstance().deleteAllData()
        runCatching {
            val db = WebViewDatabase.getInstance(appContext)
            db.clearHttpAuthUsernamePassword()
            @Suppress("DEPRECATION")
            db.clearFormData()
        }
        _tabs.forEach { tab ->
            tab.pageStack.forEach { entry ->
                entry.webView?.clearFormData()
            }
        }
    }

    private fun clearTabNavigationStacksInternal(clearCacheAndForm: Boolean) {
        if (clearCacheAndForm) {
            clearWebCachesInternal()
        }
        _tabs.forEach { tab ->
            if (tab.isHomePage) {
                destroyTabPages(tab)
            } else {
                val activeEntry = tab.activeEntry
                tab.pageStack.toList().forEach { entry ->
                    if (entry !== activeEntry) {
                        destroySingleEntryWebView(tab, entry)
                        tab.pageStack.remove(entry)
                    }
                }
                tab.currentPageIndex = if (tab.pageStack.isEmpty()) -1 else 0
                activeEntry?.let { entry ->
                    entry.savedState = null
                    entry.internalBackSteps = 0
                    entry.isInternalHistoryNavigating = false
                    entry.webView?.apply {
                        if (clearCacheAndForm) {
                            clearFormData()
                        }
                        clearHistory()
                    }
                }
                tab.activePageVersion++
            }
            syncNavigationFlags(tab)
        }
    }

    private fun ensureActiveEntry(tab: BrowserTab): TabPageEntry {
        tab.activeEntry?.let { return it }
        val entry = TabPageEntry(
            webView = null,
            url = tab.url,
            lastUrl = tab.url,
            title = tab.title,
            faviconPath = tab.faviconPath,
            progress = tab.progress,
            isLoading = tab.isLoading,
        )
        tab.pageStack.add(entry)
        tab.currentPageIndex = tab.pageStack.lastIndex
        return entry
    }

    private fun getOrCreateWebView(tab: BrowserTab): WebView {
        val entry = ensureActiveEntry(tab)
        entry.webView?.takeIf { !entry.needsRestore }?.let { return it }
        if (entry.needsRestore) {
            return restoreEntryWebView(tab, entry)
        }
        val webView = createConfiguredWebView(tab, entry)
        entry.webView = webView
        trimLiveWebViews(protectedTab = tab, protectedEntry = entry)
        return webView
    }

    private fun hibernateEntryWebView(tab: BrowserTab, entry: TabPageEntry) {
        val wv = entry.webView ?: return
        saveEntryState(entry)
        WebViewConfigHelper.safeDestroyWebView(wv, isRenderProcessGone = false)
        entry.webView = null
        entry.needsRestore = true
        entry.isWebViewPaused = false
        entry.isAudioMuted = false
        entry.isLoading = false
        entry.pausedAtMs = 0L
        if (tab.activeEntry === entry) {
            tab.activePageVersion++
        }
    }

    private fun restoreEntryWebView(
        tab: BrowserTab,
        entry: TabPageEntry,
        forceLoadUrl: Boolean = false,
    ): WebView {
        entry.webView?.let { old ->
            WebViewConfigHelper.safeDestroyWebView(old, isRenderProcessGone = false)
            entry.webView = null
        }

        val recreated = createConfiguredWebView(tab, entry)
        entry.webView = recreated
        entry.needsRestore = false
        entry.isWebViewPaused = false
        entry.isAudioMuted = false
        entry.internalBackSteps = 0
        entry.isInternalHistoryNavigating = false
        entry.isReloading = false
        entry.hasCommittedContent = false

        val recoveryUrl = entry.lastUrl.ifBlank { entry.url }.ifBlank { tab.url }
        if (recoveryUrl.isNotBlank()) {
            entry.url = recoveryUrl
            updateEntryLastUrl(entry, recoveryUrl)
        }

        val savedSnapshot = entry.savedState
        val restored = if (!forceLoadUrl && savedSnapshot != null && !savedSnapshot.isEmpty) {
            val restoredList = runCatching {
                recreated.restoreState(Bundle(savedSnapshot))
            }.getOrNull()
            restoredList != null && restoredList.size > 0
        } else {
            false
        }

        entry.isLoading = true
        entry.progress = 10
        tab.isHomePage = false
        if (recoveryUrl.isNotBlank()) {
            tab.url = recoveryUrl
        }
        if (entry.title.isNotBlank()) {
            tab.title = entry.title
        } else if (recoveryUrl.isNotBlank()) {
            tab.title = UrlUtils.extractDisplayHost(recoveryUrl)
        }
        tab.faviconPath = entry.faviconPath ?: lookupCachedFaviconForUrl(recoveryUrl)
        tab.thumbnail = entry.thumbnail
        tab.isLoading = true
        tab.progress = 10

        val shouldBeActive = tab.id == activeTabId && tab.activeEntry === entry && isHostResumed
        if (shouldBeActive) {
            syncCookiePolicy(tab, recreated)
            resumeEntryWebView(entry, forceRedraw = true)
        } else {
            pauseEntryWebView(entry, saveState = false)
        }

        if (!restored && recoveryUrl.isNotBlank()) {
            val permissionRequester = onRequestLocalNetworkPermission
            if (permissionRequester != null &&
                UrlUtils.isLocalNetworkUrl(recoveryUrl) &&
                LocalNetworkPermissionHelper.needsLocalNetworkPermission(webViewContext)
            ) {
                permissionRequester { _ ->
                    if (entry.webView === recreated && !tab.isHomePage) {
                        recreated.loadUrl(recoveryUrl)
                    }
                }
            } else {
                recreated.loadUrl(recoveryUrl)
            }
        }

        tab.activePageVersion++
        syncNavigationFlags(tab)
        trimLiveWebViews(protectedTab = tab, protectedEntry = entry)
        return recreated
    }

    fun syncTabWebViewsToContainer(
        tab: BrowserTab,
        container: FrameLayout,
        isActiveTab: Boolean,
    ) {
        if (tab.isHomePage) {
            container.removeAllViews()
            return
        }
        if (!isActiveTab) {
            return
        }

        val entry = ensureActiveEntry(tab)
        var activeWebView = if (entry.webView == null || entry.needsRestore) {
            restoreEntryWebView(tab, entry)
        } else {
            entry.webView!!
        }

        val recoveryUrl = entry.lastUrl.ifBlank { entry.url }
        if (activeWebView.url.isNullOrBlank() && !entry.isLoading && recoveryUrl.isNotBlank()) {
            activeWebView = restoreEntryWebView(tab, entry, forceLoadUrl = true)
        }

        val liveViews = tab.pageStack.asSequence().mapNotNull { it.webView }.toSet()
        for (i in container.childCount - 1 downTo 0) {
            val child = container.getChildAt(i)
            if (child !in liveViews) {
                container.removeViewAt(i)
            }
        }

        val wasReparented = activeWebView.parent !== container
        if (wasReparented) {
            (activeWebView.parent as? ViewGroup)?.removeView(activeWebView)
            container.addView(
                activeWebView,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                ),
            )
        }

        val wasHidden = activeWebView.visibility != View.VISIBLE
        for (i in 0 until container.childCount) {
            val child = container.getChildAt(i)
            child.visibility = if (child === activeWebView) View.VISIBLE else View.GONE
        }
        activeWebView.bringToFront()

        if (isHostResumed) {
            syncCookiePolicy(tab, activeWebView)
            resumeEntryWebView(entry, forceRedraw = wasHidden || wasReparented)
        }
        if (wasHidden || wasReparented) {
            if (!isInFullscreen) {
                activeWebView.requestFocus()
            }
            activeWebView.postInvalidateOnAnimation()
        }
    }

    fun captureActiveTabThumbnail() {
        captureThumbnail(activeTab)
    }

    private fun captureThumbnail(tab: BrowserTab) {
        val webView = tab.webView ?: return
        if (tab.isHomePage) return
        val imageBitmap = WebViewNavigationHelper.captureThumbnail(webView) ?: return
        tab.thumbnail = imageBitmap
        tab.activeEntry?.thumbnail = imageBitmap
    }

    fun onHostResume() {
        isHostResumed = true
        val current = activeTab
        if (current.isHomePage) return
        val entry = current.activeEntry ?: return
        val wv = entry.webView
        if (wv == null || entry.needsRestore) {
            restoreEntryWebView(current, entry)
            return
        }
        syncCookiePolicy(current, wv)
        resumeEntryWebView(entry, forceRedraw = true)
        val recoveryUrl = entry.lastUrl.ifBlank { entry.url }
        if (wv.url.isNullOrBlank() && !entry.isLoading && recoveryUrl.isNotBlank()) {
            restoreEntryWebView(current, entry, forceLoadUrl = true)
            return
        }
        if (wv.parent == null) {
            current.activePageVersion++
        }
    }

    fun onHostPause() {
        isHostResumed = false
        flushCookiesIfNeeded()
        _tabs.forEach { tab ->
            tab.pageStack.forEach { entry ->
                pauseEntryWebView(entry = entry, saveState = true)
            }
        }
    }

    fun onHostStop() {
        flushCookiesIfNeeded()
    }

    fun onTrimMemory(level: Int) {
        val currentActive = _tabs.firstOrNull { it.id == activeTabId }
        if (level < ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) {
            return
        }

        // 先保存状态再回收历史栈页面，保留各标签当前活跃页
        _tabs.forEach { tab ->
            var hibernatedAny = false
            tab.pageStack.forEach { entry ->
                if (entry !== tab.activeEntry && entry.webView != null) {
                    hibernateEntryWebView(tab, entry)
                    hibernatedAny = true
                }
            }
            if (hibernatedAny) {
                tab.activePageVersion++
            }
        }

        // 仅在系统极度内存压力下才休眠后台标签的当前活跃页（保留当前前台标签）
        if (level >= TRIM_MEMORY_COMPLETE_LEVEL) {
            _tabs.forEach { tab ->
                if (tab !== currentActive) {
                    val activeEntry = tab.activeEntry
                    if (activeEntry?.webView != null) {
                        hibernateEntryWebView(tab, activeEntry)
                    }
                }
            }
        }
    }

    fun destroyAll(clearCacheOnExit: Boolean = false) {
        if (isDestroyed) return
        isDestroyed = true
        exitFullscreen(notifyWebView = false)
        isHostResumed = false
        flushCookiesIfNeeded()
        if (clearCacheOnExit && hasLoadedAnyWebPage) {
            clearWebCachesInternal()
        }
        mainHandler.removeCallbacksAndMessages(null)
        ioExecutor.shutdownNow()
        _tabs.forEach { destroyTabPages(it) }
        _tabs.clear()
        detachHost()
    }

    private fun isEntryCacheExpired(
        entry: TabPageEntry,
        nowMs: Long = System.currentTimeMillis(),
    ): Boolean = entry.pausedAtMs > 0L && (nowMs - entry.pausedAtMs) > STACKED_PAGE_TTL_MS

    private fun pauseEntryWebView(
        entry: TabPageEntry,
        saveState: Boolean = true,
    ) {
        val wv = entry.webView ?: return
        if (saveState && entry.hasCommittedContent) {
            saveEntryState(entry)
        }
        if (entry.pausedAtMs == 0L) {
            entry.pausedAtMs = System.currentTimeMillis()
        }
        if (!entry.isWebViewPaused) {
            runCatching { wv.onPause() }
            entry.isWebViewPaused = true
        }
        if (WebViewFeature.isFeatureSupported(WebViewFeature.MUTE_AUDIO) && !entry.isAudioMuted) {
            runCatching {
                WebViewCompat.setAudioMuted(wv, true)
                entry.isAudioMuted = true
            }
        }
        // 不设 waivedWhenNotVisible = true，避免切后台即被系统 LMK 立即杀掉渲染进程
        runCatching {
            wv.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_BOUND, false)
        }
    }

    private fun resumeEntryWebView(
        entry: TabPageEntry,
        forceRedraw: Boolean = false,
    ) {
        val wv = entry.webView ?: return
        entry.pausedAtMs = 0L
        entry.lastAccessTimeMs = System.currentTimeMillis()
        runCatching {
            wv.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false)
        }
        if (entry.isAudioMuted && WebViewFeature.isFeatureSupported(WebViewFeature.MUTE_AUDIO)) {
            runCatching {
                WebViewCompat.setAudioMuted(wv, false)
                entry.isAudioMuted = false
            }
        }
        runCatching { wv.resumeTimers() }
        if (entry.isWebViewPaused) {
            runCatching { wv.onResume() }
            entry.isWebViewPaused = false
        }
        if (forceRedraw) {
            wv.visibility = View.VISIBLE
            wv.requestLayout()
            wv.invalidate()
            wv.postInvalidateOnAnimation()
            wv.post {
                if (!isDestroyed && entry.webView === wv && isHostResumed) {
                    wv.invalidate()
                    wv.postInvalidateOnAnimation()
                }
            }
        }
    }

    private fun pauseTabWebViews(tab: BrowserTab) {
        tab.pageStack.forEach {
            pauseEntryWebView(it, saveState = true)
        }
    }

    private fun truncateForwardEntries(tab: BrowserTab) {
        while (tab.pageStack.lastIndex > tab.currentPageIndex) {
            val removed = tab.pageStack.removeAt(tab.pageStack.lastIndex)
            destroySingleEntryWebView(tab, removed)
        }
    }

    private fun trimLiveWebViews(protectedTab: BrowserTab, protectedEntry: TabPageEntry?) {
        val nowMs = System.currentTimeMillis()
        _tabs.forEach { tab ->
            tab.pageStack.forEach { entry ->
                if (entry.webView != null &&
                    entry !== protectedEntry &&
                    entry !== tab.activeEntry &&
                    isEntryCacheExpired(entry, nowMs)
                ) {
                    hibernateEntryWebView(tab, entry)
                }
            }
        }

        while (protectedTab.pageStack.count { it.webView != null } > MAX_LIVE_WEBVIEWS_PER_TAB) {
            val victim = protectedTab.pageStack.withIndex()
                .filter { (_, entry) ->
                    entry.webView != null &&
                        entry !== protectedEntry &&
                        entry !== protectedTab.activeEntry
                }
                .maxWithOrNull(
                    compareBy<IndexedValue<TabPageEntry>> {
                        abs(it.index - protectedTab.currentPageIndex)
                    }.thenByDescending { it.value.lastAccessTimeMs },
                )
                ?.value ?: break
            hibernateEntryWebView(protectedTab, victim)
        }

        val currentActiveTab = _tabs.firstOrNull { it.id == activeTabId }
        while (_tabs.sumOf { t -> t.pageStack.count { it.webView != null } } > MAX_TOTAL_LIVE_WEBVIEWS) {
            data class Candidate(
                val tab: BrowserTab,
                val index: Int,
                val entry: TabPageEntry,
                val tier: Int,
                val distance: Int,
            )

            val candidate = _tabs.asSequence().flatMap { tab ->
                tab.pageStack.asSequence().mapIndexedNotNull { idx, entry ->
                    val isActiveTabActiveEntry =
                        tab === currentActiveTab && entry === tab.activeEntry
                    if (entry.webView == null || entry === protectedEntry || isActiveTabActiveEntry) {
                        null
                    } else {
                        val tier = when {
                            tab !== currentActiveTab && entry !== tab.activeEntry -> 0
                            tab === currentActiveTab -> 1
                            else -> 2
                        }
                        Candidate(
                            tab = tab,
                            index = idx,
                            entry = entry,
                            tier = tier,
                            distance = abs(idx - tab.currentPageIndex),
                        )
                    }
                }
            }.minWithOrNull(
                compareBy<Candidate> { it.tier }
                    .thenByDescending { it.distance }
                    .thenBy { it.entry.lastAccessTimeMs },
            ) ?: break

            hibernateEntryWebView(candidate.tab, candidate.entry)
        }
    }

    private fun shouldPushStackedPage(
        tab: BrowserTab,
        entry: TabPageEntry,
        view: WebView?,
        request: WebResourceRequest,
        urlString: String,
    ): Boolean {
        if (view == null) return false
        if (tab.activeEntry !== entry || entry.webView !== view || tab.isHomePage) return false
        if (!request.isForMainFrame || request.isRedirect || !request.hasGesture()) return false
        if (!request.method.equals("GET", ignoreCase = true)) return false
        if (!UrlUtils.isHttpOrHttpsUrl(urlString)) return false
        if (!entry.hasCommittedContent) return false

        val currentUrl = view.url?.takeIf { UrlUtils.isHttpOrHttpsUrl(it) }
            ?: entry.url.takeIf { UrlUtils.isHttpOrHttpsUrl(it) }
            ?: return false
        return !UrlUtils.isSameDocumentIgnoringFragment(currentUrl, urlString)
    }

    private fun pushStackedPage(
        tab: BrowserTab,
        urlString: String,
        referer: String?,
        clearSourceBookmark: Boolean,
        initialTitle: String?,
    ) {
        if (tab.id == activeTabId) resetCapsuleScrollVisibility()
        exitFullscreenIfOwnedBy(tab = tab, notifyWebView = true)
        tab.navigationEpoch++

        val currentEntry = tab.activeEntry
        currentEntry?.let {
            it.internalBackSteps = 0
            it.isInternalHistoryNavigating = false
            pauseEntryWebView(it, saveState = true)
        }

        truncateForwardEntries(tab)

        if (clearSourceBookmark) {
            tab.sourceBookmarkId = null
        }

        val resolvedTitle = initialTitle?.takeIf { it.isNotBlank() }
            ?: UrlUtils.extractDisplayHost(urlString)
        val resolvedFavicon = if (clearSourceBookmark) {
            lookupCachedFaviconForUrl(urlString)
        } else {
            tab.faviconPath ?: lookupCachedFaviconForUrl(urlString)
        }

        val newEntry = TabPageEntry(
            webView = null,
            url = urlString,
            lastUrl = urlString,
            title = resolvedTitle,
            faviconPath = resolvedFavicon,
            progress = 10,
            isLoading = true,
            hasCommittedContent = false,
            lastAccessTimeMs = System.currentTimeMillis(),
        )
        hasLoadedAnyWebPage = true
        tab.pageStack.add(newEntry)
        tab.currentPageIndex = tab.pageStack.lastIndex

        val newWebView = createConfiguredWebView(tab, newEntry)
        newEntry.webView = newWebView

        tab.isHomePage = false
        tab.url = urlString
        tab.title = resolvedTitle
        tab.faviconPath = resolvedFavicon
        tab.isLoading = true
        tab.progress = 10
        tab.thumbnail = null
        tab.activePageVersion++

        if (tab.id == activeTabId && isHostResumed) {
            syncCookiePolicy(tab, newWebView)
            resumeEntryWebView(newEntry, forceRedraw = true)
        } else {
            pauseEntryWebView(newEntry, saveState = false)
        }
        syncNavigationFlags(tab)
        trimLiveWebViews(protectedTab = tab, protectedEntry = newEntry)

        if (!referer.isNullOrBlank()) {
            newWebView.loadUrl(urlString, mapOf("Referer" to referer))
        } else {
            newWebView.loadUrl(urlString)
        }
    }

    private fun switchToPageEntry(
        tab: BrowserTab,
        targetIndex: Int,
        isNavigatingBack: Boolean,
    ) {
        if (targetIndex !in tab.pageStack.indices) return
        exitFullscreenIfOwnedBy(tab = tab, notifyWebView = true)
        val oldEntry = tab.activeEntry
        if (oldEntry != null && oldEntry !== tab.pageStack[targetIndex]) {
            oldEntry.thumbnail = tab.thumbnail
            if (isNavigatingBack && !oldEntry.hasCommittedContent) {
                oldEntry.webView?.stopLoading()
                destroySingleEntryWebView(tab, oldEntry)
            } else {
                pauseEntryWebView(oldEntry, saveState = true)
            }
        }

        tab.currentPageIndex = targetIndex
        val targetEntry = tab.pageStack[targetIndex]

        if (tab.id == activeTabId) resetCapsuleScrollVisibility()
        tab.navigationEpoch++
        tab.sourceBookmarkId = null

        val liveWebView = targetEntry.webView?.takeIf { !targetEntry.needsRestore }
        if (liveWebView != null) {
            tab.isHomePage = false
            val restoredUrl = liveWebView.url
                ?.takeIf { it.isNotBlank() && !it.equals("about:blank", ignoreCase = true) }
                ?: targetEntry.lastUrl.ifBlank { targetEntry.url }
            if (restoredUrl.isNotBlank()) {
                targetEntry.url = restoredUrl
                updateEntryLastUrl(targetEntry, restoredUrl)
                if (targetEntry.faviconPath == null) {
                    targetEntry.faviconPath = lookupCachedFaviconForUrl(restoredUrl)
                }
            }
            liveWebView.title
                ?.takeIf { it.isNotBlank() && !it.equals("about:blank", ignoreCase = true) }
                ?.let { targetEntry.title = it }

            tab.url = targetEntry.url
            tab.title = targetEntry.title
            tab.faviconPath = targetEntry.faviconPath ?: lookupCachedFaviconForUrl(targetEntry.url)
            tab.thumbnail = targetEntry.thumbnail
            tab.isLoading = targetEntry.isLoading
            tab.progress = if (targetEntry.isLoading) targetEntry.progress else 100
            if (tab.id == activeTabId && isHostResumed) {
                syncCookiePolicy(tab, liveWebView)
                resumeEntryWebView(targetEntry, forceRedraw = true)
            }
            tab.activePageVersion++
            syncNavigationFlags(tab)
        } else {
            restoreEntryWebView(tab, targetEntry)
        }
    }

    private fun popUncommittedEntryIfNeeded(tab: BrowserTab, entry: TabPageEntry) {
        if (entry.hasCommittedContent) return
        if (tab.activeEntry !== entry || tab.currentPageIndex <= 0) return

        val removedIndex = tab.currentPageIndex
        destroySingleEntryWebView(tab, entry)
        tab.pageStack.removeAt(removedIndex)
        tab.currentPageIndex = (removedIndex - 1).coerceIn(0, tab.pageStack.lastIndex)

        val restoredEntry = tab.activeEntry ?: return
        tab.navigationEpoch++
        tab.isHomePage = false
        tab.url = restoredEntry.url
        tab.title = restoredEntry.title
        tab.faviconPath = restoredEntry.faviconPath ?: lookupCachedFaviconForUrl(restoredEntry.url)
        tab.isLoading = restoredEntry.isLoading
        tab.progress = if (restoredEntry.isLoading) restoredEntry.progress else 100
        if (tab.id == activeTabId && isHostResumed) {
            if (restoredEntry.webView == null || restoredEntry.needsRestore) {
                restoreEntryWebView(tab, restoredEntry)
                return
            }
            restoredEntry.webView?.let { syncCookiePolicy(tab, it) }
            resumeEntryWebView(restoredEntry, forceRedraw = true)
        }
        tab.activePageVersion++
        syncNavigationFlags(tab)
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createConfiguredWebView(tab: BrowserTab, entry: TabPageEntry): WebView {
        return ObservableWebView(webViewContext).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
            setBackgroundColor(android.graphics.Color.WHITE)
            isVerticalScrollBarEnabled = true
            isHorizontalScrollBarEnabled = false
            overScrollMode = WebView.OVER_SCROLL_IF_CONTENT_SCROLLS

            onVerticalScrollChanged = { scrollY, deltaY ->
                if (tab.activeEntry === entry) {
                    handleWebViewScroll(tab, scrollY, deltaY)
                }
            }
            onVerticalTouchGesture = { deltaY ->
                if (tab.activeEntry === entry) {
                    handleWebViewTouchGesture(tab, deltaY)
                }
            }
            onPullRefreshMove = { distancePx ->
                if (tab.activeEntry === entry) {
                    handlePullRefreshMove(tab, distancePx)
                }
            }
            onPullRefreshRelease = { distancePx ->
                if (tab.activeEntry === entry) {
                    handlePullRefreshRelease(tab, distancePx)
                }
            }
            onPullRefreshCancel = {
                if (tab.activeEntry === entry) {
                    handlePullRefreshCancel(tab)
                }
            }
            onOpenSelectedUrl = { url ->
                if (!isDestroyed && UrlUtils.isHttpOrHttpsUrl(url)) {
                    createNewTab(
                        initialUrl = url,
                        switchToNew = true,
                        incognito = tab.isIncognito,
                    )
                }
            }
            onSearchSelectedText = { query ->
                if (!isDestroyed && query.isNotBlank()) {
                    this@BrowserTabManager.onSearchSelectedText?.invoke(query, tab.isIncognito)
                }
            }
            onSelectionMessage = { msg -> onMessage(msg) }

            // 不注入 addJavascriptInterface，保持 Chromium WebView BFCache 资格
            if (defaultMobileUserAgent == null) {
                defaultMobileUserAgent = settings.userAgentString
            }
            WebViewConfigHelper.applyCommonSettings(
                webView = this,
                isDesktopMode = tab.isDesktopMode,
                defaultUserAgent = defaultMobileUserAgent,
            )

            applyTabSettings(tab, this)

            if (WebViewFeature.isFeatureSupported(WebViewFeature.NAVIGATION_LISTENER)) {
                runCatching {
                    WebViewCompat.addNavigationListener(
                        this,
                        object : NavigationListener {
                            override fun onNavigationCompleted(navigation: Navigation) {
                                if (entry.webView !== this@apply || !navigation.didCommit()) return
                                entry.hasCommittedContent = true
                                entry.isInternalHistoryNavigating = false
                                entry.isReloading = false
                                if (!navigation.isHistory && !navigation.isRestore && !navigation.isReload) {
                                    entry.internalBackSteps = 0
                                    if (tab.activeEntry === entry) {
                                        truncateForwardEntries(tab)
                                        syncNavigationFlags(tab)
                                    }
                                } else if (navigation.isRestore || navigation.isHistory || navigation.isSameDocument) {
                                    syncRestoredPageState(
                                        tab = tab,
                                        entry = entry,
                                        webView = this@apply,
                                        markComplete = navigation.isRestore || navigation.isSameDocument,
                                    )
                                }
                            }
                        },
                    )
                }
            }

            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(
                    view: WebView?,
                    request: WebResourceRequest?,
                ): Boolean {
                    val uri = request?.url ?: return false
                    val urlString = uri.toString()
                    if (UrlUtils.isWebUrl(urlString)) {
                        if (shouldPushStackedPage(tab, entry, view, request, urlString)) {
                            val currentUrl = view?.url?.takeIf { UrlUtils.isHttpOrHttpsUrl(it) }
                                ?: entry.url.takeIf { UrlUtils.isHttpOrHttpsUrl(it) }
                                ?: ""
                            val headerReferer = request.requestHeaders?.entries
                                ?.firstOrNull { it.key.equals("referer", ignoreCase = true) }
                                ?.value
                                ?.takeIf { it.isNotBlank() }
                            val referer = headerReferer
                                ?: currentUrl.takeIf { UrlUtils.isSameOrigin(it, urlString) }
                            pushStackedPage(
                                tab = tab,
                                urlString = urlString,
                                referer = referer,
                                clearSourceBookmark = true,
                                initialTitle = null,
                            )
                            return true
                        }
                        return false
                    }
                    val handled = WebViewNavigationHelper.handleExternalScheme(
                        context = webViewContext,
                        urlString = urlString,
                        view = view,
                        onMessage = onMessage,
                    )
                    if (handled) {
                        popUncommittedEntryIfNeeded(tab, entry)
                    }
                    return handled
                }

                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                    super.onPageStarted(view, url, favicon)
                    if (entry.webView !== view) return

                    if (!entry.isInternalHistoryNavigating && !entry.isReloading) {
                        entry.internalBackSteps = 0
                        if (tab.activeEntry === entry && !tab.isHomePage) {
                            truncateForwardEntries(tab)
                        }
                    }

                    if (!url.isNullOrBlank()) {
                        val oldHost = UrlUtils.extractNormalizedHost(entry.url)
                        val newHost = UrlUtils.extractNormalizedHost(url)
                        if (oldHost.isNotBlank() && oldHost != newHost) {
                            entry.faviconPath = lookupCachedFaviconForUrl(url)
                        } else if (entry.faviconPath == null) {
                            entry.faviconPath = lookupCachedFaviconForUrl(url)
                        }
                        entry.url = url
                        updateEntryLastUrl(entry, url)
                    }
                    entry.isLoading = true

                    if (tab.activeEntry === entry && !tab.isHomePage) {
                        tab.navigationEpoch++
                        onCancelTranslateRequested?.invoke(tab)
                        tab.isForeignPage = false
                        tab.isTranslated = false
                        tab.isTranslating = false
                        if (tab.id == activeTabId) {
                            resetCapsuleScrollVisibility()
                        }
                        tab.url = entry.url
                        tab.faviconPath = entry.faviconPath
                        tab.isLoading = true
                        syncNavigationFlags(tab)
                    }
                }

                override fun onPageCommitVisible(view: WebView?, url: String?) {
                    super.onPageCommitVisible(view, url)
                    if (entry.webView !== view) return
                    entry.hasCommittedContent = true
                    entry.renderCrashCount = 0
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    if (entry.webView !== view) return

                    entry.hasCommittedContent = true
                    entry.renderCrashCount = 0
                    entry.isInternalHistoryNavigating = false
                    entry.isReloading = false
                    if (!url.isNullOrBlank()) {
                        entry.url = url
                        updateEntryLastUrl(entry, url)
                        if (entry.faviconPath == null) {
                            entry.faviconPath = lookupCachedFaviconForUrl(url)
                        }
                    }
                    view?.title?.takeIf { it.isNotBlank() }?.let { entry.title = it }
                    entry.isLoading = false
                    entry.progress = 100
                    flushCookiesIfNeeded(tab)

                    if (tab.activeEntry !== entry || tab.isHomePage || view == null) return

                    tab.url = entry.url
                    tab.faviconPath = entry.faviconPath
                    if (entry.title.isNotBlank()) {
                        tab.title = entry.title
                    }
                    tab.isLoading = false
                    tab.progress = 100
                    syncNavigationFlags(tab)

                    if (!url.isNullOrBlank()) {
                        if (!tab.isIncognito && UrlUtils.isWebUrl(url)) {
                            val matchedIcon = tab.faviconPath?.takeIf {
                                UrlUtils.extractNormalizedHost(tab.url) == UrlUtils.extractNormalizedHost(url)
                            }
                            onHistoryRecorded(tab.addressBarTitle, url, matchedIcon)
                        }
                        faviconExtractor.extractAndFetchFavicon(tab, entry, view, url, tab.navigationEpoch)
                        if (UrlUtils.isWebUrl(url)) {
                            scheduleForeignPageDetection(tab, entry, view, tab.navigationEpoch)
                        }
                    }
                    view.postDelayed(
                        {
                            if (!tab.isHomePage && tab.activeEntry === entry && entry.webView === view) {
                                captureThumbnail(tab)
                            }
                        },
                        250L,
                    )
                }

                override fun doUpdateVisitedHistory(
                    view: WebView?,
                    url: String?,
                    isReload: Boolean,
                ) {
                    super.doUpdateVisitedHistory(view, url, isReload)
                    if (entry.webView !== view) return
                    val previousUrl = entry.url
                    if (!url.isNullOrBlank()) {
                        val oldHost = UrlUtils.extractNormalizedHost(entry.url)
                        val newHost = UrlUtils.extractNormalizedHost(url)
                        entry.url = url
                        updateEntryLastUrl(entry, url)
                        if (oldHost != newHost || entry.faviconPath == null) {
                            entry.faviconPath = lookupCachedFaviconForUrl(url)
                        }
                    }
                    view?.title
                        ?.takeIf { it.isNotBlank() && !it.equals("about:blank", ignoreCase = true) }
                        ?.let { entry.title = it }
                    if (tab.activeEntry === entry && !tab.isHomePage) {
                        tab.url = entry.url
                        tab.faviconPath = entry.faviconPath
                        if (entry.title.isNotBlank()) {
                            tab.title = entry.title
                        }
                        syncNavigationFlags(tab)

                        // 处理 SPA 站内路由切换（不触发 onPageFinished）
                        val nextUrl = url?.trim().orEmpty()
                        val routeChanged = !isReload &&
                            nextUrl.isNotBlank() &&
                            nextUrl.substringBefore('#') != previousUrl.substringBefore('#')
                        if (routeChanged && UrlUtils.isWebUrl(nextUrl)) {
                            onCancelTranslateRequested?.invoke(tab)
                            tab.isTranslated = false
                            tab.isTranslating = false
                            val epoch = tab.navigationEpoch
                            view?.postDelayed(
                                {
                                    scheduleForeignPageDetection(tab, entry, view, epoch)
                                },
                                450L,
                            )
                        }
                    }
                }

                override fun onReceivedError(
                    view: WebView?,
                    request: WebResourceRequest?,
                    error: WebResourceError?,
                ) {
                    super.onReceivedError(view, request, error)
                    if (entry.webView !== view || request?.isForMainFrame != true) return
                    val failingUrl = request.url?.toString().orEmpty()
                    if (failingUrl.isBlank()) return
                    val permissionRequester = onRequestLocalNetworkPermission ?: return
                    if (entry.localNetworkPromptedEpoch == tab.navigationEpoch) return
                    if (LocalNetworkPermissionHelper.needsLocalNetworkPermission(webViewContext) &&
                        LocalNetworkPermissionHelper.isPossibleLocalNetworkError(
                            context = webViewContext,
                            url = failingUrl,
                            description = error?.description,
                        )
                    ) {
                        entry.localNetworkPromptedEpoch = tab.navigationEpoch
                        permissionRequester { granted ->
                            if (granted &&
                                entry.webView === view &&
                                tab.activeEntry === entry &&
                                !tab.isHomePage
                            ) {
                                view?.loadUrl(failingUrl)
                            }
                        }
                    }
                }

                override fun onRenderProcessGone(
                    view: WebView?,
                    detail: RenderProcessGoneDetail?,
                ): Boolean {
                    if (isDestroyed || view == null || entry.webView !== view) {
                        return true
                    }
                    exitFullscreenIfOwnedBy(entry = entry, notifyWebView = false)
                    WebViewConfigHelper.safeDestroyWebView(view, isRenderProcessGone = true)
                    entry.webView = null
                    entry.isWebViewPaused = false
                    entry.isAudioMuted = false
                    entry.isLoading = false
                    entry.needsRestore = true

                    val isForegroundActiveEntry =
                        isHostResumed &&
                            tab.id == activeTabId &&
                            tab.activeEntry === entry &&
                            !tab.isHomePage

                    if (isForegroundActiveEntry) {
                        val now = System.currentTimeMillis()
                        if (now - entry.lastRenderCrashMs > RENDER_CRASH_WINDOW_MS) {
                            entry.renderCrashCount = 0
                        }
                        entry.lastRenderCrashMs = now
                        entry.renderCrashCount++

                        val hasRecoverySource =
                            entry.lastUrl.isNotBlank() ||
                                entry.url.isNotBlank() ||
                                (entry.savedState != null && !entry.savedState!!.isEmpty)

                        if (entry.renderCrashCount <= MAX_AUTO_RENDER_RECOVERY && hasRecoverySource) {
                            restoreEntryWebView(tab, entry)
                            onMessage("页面渲染进程已重启，正在恢复页面")
                        } else {
                            tab.isLoading = false
                            tab.activePageVersion++
                            onMessage("页面进程异常，请点击刷新重试")
                        }
                    } else {
                        // 后台或非活跃标签页不立即重建，避免闪烁刷屏，切回时自动恢复
                        if (tab.activeEntry === entry) {
                            tab.isLoading = false
                            tab.activePageVersion++
                        }
                    }
                    return true
                }
            }

            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                    if (entry.webView !== view) return
                    entry.progress = newProgress
                    entry.isLoading = newProgress in 1..99
                    if (newProgress >= 35 &&
                        UrlUtils.isHttpOrHttpsUrl(view?.url ?: entry.url)
                    ) {
                        entry.hasCommittedContent = true
                    }
                    if (tab.activeEntry === entry && !tab.isHomePage) {
                        tab.progress = newProgress
                        tab.isLoading = entry.isLoading
                        syncNavigationFlags(tab)
                    }
                }

                override fun onReceivedTitle(view: WebView?, title: String?) {
                    if (entry.webView !== view) return
                    if (!title.isNullOrBlank() && !title.equals("about:blank", ignoreCase = true)) {
                        entry.title = title
                        if (tab.activeEntry === entry && !tab.isHomePage) {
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
                }

                override fun onReceivedIcon(view: WebView?, icon: Bitmap?) {
                    if (entry.webView !== view || icon == null) return
                    val currentUrl = view?.url?.takeIf { it.isNotBlank() } ?: return
                    val currentHost = UrlUtils.extractNormalizedHost(currentUrl)
                    val entryHost = UrlUtils.extractNormalizedHost(entry.url)
                    if (currentHost.isBlank() || currentHost != entryHost) return
                    faviconExtractor.saveBitmapFavicon(tab, entry, currentUrl, icon, tab.navigationEpoch)
                }

                override fun onCloseWindow(window: WebView?) {
                    val target = _tabs.firstOrNull { tabItem ->
                        tabItem.pageStack.any { it.webView === window }
                    } ?: return
                    if (target.activeEntry?.webView === window) {
                        goBack(target)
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

                override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                    enterFullscreen(tab, entry, view, callback)
                }

                override fun onHideCustomView() {
                    exitFullscreenIfOwnedBy(entry = entry, notifyWebView = false)
                }
            }

            setDownloadListener { url, userAgent, contentDisposition, mimetype, _ ->
                WebViewNavigationHelper.startDownload(
                    context = webViewContext,
                    url = url,
                    userAgent = userAgent,
                    contentDisposition = contentDisposition,
                    mimetype = mimetype,
                    onMessage = onMessage,
                )
                popUncommittedEntryIfNeeded(tab, entry)
            }

            WebContextMenuHelper.attachLongClickListener(this) { req ->
                if (!isDestroyed) {
                    pendingContextMenuRequest = req
                }
            }
        }
    }

    private fun scheduleForeignPageDetection(
        tab: BrowserTab,
        entry: TabPageEntry,
        webView: WebView,
        requestEpoch: Int,
    ) {
        fun runCheck(allowRetry: Boolean) {
            if (isDestroyed ||
                tab.isHomePage ||
                tab.activeEntry !== entry ||
                entry.webView !== webView ||
                tab.navigationEpoch != requestEpoch
            ) {
                return
            }
            WebPageTranslator.detectIsForeignPage(webView) { isForeign ->
                if (isDestroyed ||
                    tab.isHomePage ||
                    tab.activeEntry !== entry ||
                    entry.webView !== webView ||
                    tab.navigationEpoch != requestEpoch
                ) {
                    return@detectIsForeignPage
                }
                if (isForeign) {
                    tab.isForeignPage = true
                    if (isAutoTranslateEnabled(tab.url) && !tab.isTranslated && !tab.isTranslating) {
                        onAutoTranslateRequested?.invoke(tab, requestEpoch)
                    }
                } else if (allowRetry) {
                    webView.postDelayed({ runCheck(allowRetry = false) }, 800L)
                } else {
                    // 页面不需要翻译时关闭该页翻译态并隐藏指示器
                    onCancelTranslateRequested?.invoke(tab)
                    tab.isForeignPage = false
                    tab.isTranslated = false
                    tab.isTranslating = false
                }
            }
        }
        runCheck(allowRetry = true)
    }

    private fun commitCapturedFavicon(
        tab: BrowserTab,
        entry: TabPageEntry,
        bookmarkId: String?,
        pageUrl: String,
        savedPath: String,
        requestEpoch: Int,
    ) {
        if (isDestroyed || tab.isIncognito ||
            !tab.pageStack.contains(entry) ||
            UrlUtils.extractNormalizedHost(entry.url) != UrlUtils.extractNormalizedHost(pageUrl)
        ) {
            FaviconFetcher.deleteFileQuietly(savedPath)
            return
        }
        if (FaviconFetcher.shouldReplaceIcon(entry.faviconPath, savedPath)) {
            entry.faviconPath = savedPath
            if (tab.activeEntry === entry && !tab.isHomePage && tab.navigationEpoch == requestEpoch) {
                tab.faviconPath = savedPath
            }
            val host = UrlUtils.extractNormalizedHost(pageUrl)
            if (host.isNotBlank()) {
                hostFaviconCache[host] = savedPath
            }
            onFaviconCaptured(bookmarkId, pageUrl, savedPath, false)
        } else {
            FaviconFetcher.deleteFileQuietly(savedPath)
        }
    }

    private fun syncCookiePolicy(tab: BrowserTab, webView: WebView) {
        val cookieManager = CookieManager.getInstance()
        val allowCookies = !tab.isIncognito
        if (cookieManager.acceptCookie() != allowCookies) {
            cookieManager.setAcceptCookie(allowCookies)
        }
        if (cookieManager.acceptThirdPartyCookies(webView) != allowCookies) {
            cookieManager.setAcceptThirdPartyCookies(webView, allowCookies)
        }
    }

    private fun applyTabSettings(tab: BrowserTab, webView: WebView) {
        if (tab.id == activeTabId) {
            syncCookiePolicy(tab, webView)
        }

        val settings = webView.settings
        val targetUa = if (tab.isDesktopMode) {
            WebViewConfigHelper.DESKTOP_USER_AGENT
        } else {
            defaultMobileUserAgent ?: settings.userAgentString
        }
        if (settings.userAgentString != targetUa) {
            settings.userAgentString = targetUa
        }
        settings.domStorageEnabled = true
        val targetCacheMode = if (tab.isIncognito) {
            WebSettings.LOAD_NO_CACHE
        } else {
            WebSettings.LOAD_DEFAULT
        }
        if (settings.cacheMode != targetCacheMode) {
            settings.cacheMode = targetCacheMode
        }
    }

    private fun syncNavigationFlags(tab: BrowserTab) {
        tab.canGoBack = !tab.isHomePage
        tab.canGoForward = if (tab.isHomePage) {
            tab.pageStack.isNotEmpty()
        } else {
            tab.currentPageIndex < tab.pageStack.lastIndex ||
                tab.activeEntry?.webView?.canGoForward() == true
        }
    }

    private fun destroySingleEntryWebView(tab: BrowserTab, entry: TabPageEntry) {
        exitFullscreenIfOwnedBy(entry = entry, notifyWebView = true)
        entry.webView?.let { wv ->
            WebViewConfigHelper.safeDestroyWebView(wv, isRenderProcessGone = false)
        }
        entry.webView = null
        entry.savedState = null
        entry.needsRestore = false
        entry.isWebViewPaused = false
        entry.isAudioMuted = false
        entry.internalBackSteps = 0
        entry.isInternalHistoryNavigating = false
        entry.isReloading = false
        entry.pausedAtMs = 0L
        entry.renderCrashCount = 0
        if (tab.isIncognito) {
            entry.lastUrl = ""
        }
    }

    private fun destroyTabPages(tab: BrowserTab) {
        tab.pageStack.toList().forEach { entry ->
            destroySingleEntryWebView(tab, entry)
        }
        tab.pageStack.clear()
        tab.currentPageIndex = -1
        tab.thumbnail = null
        tab.activePageVersion++
    }

    companion object {
        private const val STACKED_PAGE_TTL_MS = 60 * 60 * 1000L
        private const val MAX_LIVE_WEBVIEWS_PER_TAB = 6
        private const val MAX_TOTAL_LIVE_WEBVIEWS = 16
        private const val RENDER_CRASH_WINDOW_MS = 10_000L
        private const val MAX_AUTO_RENDER_RECOVERY = 3
        // Android 14+ 已弃用 ComponentCallbacks2.TRIM_MEMORY_COMPLETE，保留阈值 80 以兼容严重内存压力场景
        private const val TRIM_MEMORY_COMPLETE_LEVEL = 80
    }
}
