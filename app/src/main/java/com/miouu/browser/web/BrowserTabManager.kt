package com.miouu.browser.web

import android.annotation.SuppressLint
import android.content.ComponentCallbacks2
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.WebViewDatabase
import android.widget.FrameLayout
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.webkit.Navigation
import androidx.webkit.NavigationListener
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.miouu.browser.model.Bookmark
import com.miouu.browser.util.FaviconFetcher
import com.miouu.browser.util.UrlUtils
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import kotlin.math.abs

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
        context = context,
        ioExecutor = ioExecutor,
        mainHandler = mainHandler,
        onIconSaved = ::commitCapturedFavicon,
    )
    private val scrollToggleThresholdPx = (18f * context.resources.displayMetrics.density).toInt().coerceAtLeast(24)
    private var scrollDeltaAccumulator = 0

    init {
        val initialTab = BrowserTab(initialHomePage = true, initialIncognito = false)
        _tabs.add(initialTab)
        activeTabId = initialTab.id
    }

    private fun lookupCachedFaviconForUrl(url: String): String? {
        val host = UrlUtils.extractNormalizedHost(url)
        if (host.isBlank()) return null
        hostFaviconCache[host]?.let { cached ->
            if (File(cached).exists()) return cached
            hostFaviconCache.remove(host)
        }
        val diskPath = FaviconFetcher.findCachedIconPath(context, url)
        if (diskPath != null) {
            hostFaviconCache[host] = diskPath
        }
        return diskPath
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
        if (activeTabId == tabId) {
            val current = _tabs.firstOrNull { it.id == tabId }
            if (current != null) {
                globalIncognito = current.isIncognito
            }
            return
        }
        val target = _tabs.firstOrNull { it.id == tabId } ?: return
        captureActiveTabThumbnail()
        resetCapsuleScrollVisibility()
        _tabs.firstOrNull { it.id == activeTabId }?.let { pauseTabWebViews(it) }
        activeTabId = target.id
        globalIncognito = target.isIncognito
        if (!target.isHomePage) {
            target.activeEntry?.let { entry ->
                entry.webView?.let { syncCookiePolicy(target, it) }
                resumeEntryWebView(entry)
            }
            target.activePageVersion++
        }
    }

    fun closeTab(tabId: String) {
        val index = _tabs.indexOfFirst { it.id == tabId }
        if (index < 0) return

        val removed = _tabs.removeAt(index)
        flushCookiesIfNeeded(removed)
        destroyTabPages(removed)
        resetCapsuleScrollVisibility()

        if (_tabs.isEmpty()) {
            val freshTab = BrowserTab(initialHomePage = true, initialIncognito = false)
            _tabs.add(freshTab)
            activeTabId = freshTab.id
            globalIncognito = false
        } else if (activeTabId == tabId) {
            val sameModeTabs = _tabs.filter { it.isIncognito == removed.isIncognito }
            val nextTab = if (sameModeTabs.isNotEmpty()) {
                sameModeTabs.last()
            } else {
                val nextIndex = (index - 1).coerceAtLeast(0).coerceAtMost(_tabs.lastIndex)
                _tabs[nextIndex]
            }
            activeTabId = nextTab.id
            globalIncognito = nextTab.isIncognito
            if (!nextTab.isHomePage) {
                nextTab.activeEntry?.let { entry ->
                    entry.webView?.let { syncCookiePolicy(nextTab, it) }
                    resumeEntryWebView(entry)
                }
                nextTab.activePageVersion++
            }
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
            flushCookiesIfNeeded(tab)
            destroyTabPages(tab)
            _tabs.remove(tab)
        }
        resetCapsuleScrollVisibility()

        if (_tabs.isEmpty()) {
            val freshTab = BrowserTab(initialHomePage = true, initialIncognito = false)
            _tabs.add(freshTab)
            activeTabId = freshTab.id
            globalIncognito = false
        } else if (_tabs.none { it.id == activeTabId }) {
            val nextTab = _tabs.last()
            activeTabId = nextTab.id
            globalIncognito = nextTab.isIncognito
            if (!nextTab.isHomePage) {
                nextTab.activeEntry?.let { entry ->
                    entry.webView?.let { syncCookiePolicy(nextTab, it) }
                    resumeEntryWebView(entry)
                }
                nextTab.activePageVersion++
            }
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
        resetCapsuleScrollVisibility()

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
                this.title = tab.title
                this.faviconPath = tab.faviconPath
                this.progress = 10
                this.isLoading = true
                this.hasCommittedContent = false
                this.internalBackSteps = 0
                this.isInternalHistoryNavigating = false
            }
            val webView = getOrCreateWebView(tab)
            tab.isHomePage = false
            tab.url = url
            tab.isLoading = true
            tab.progress = 10
            tab.activePageVersion++
            syncCookiePolicy(tab, webView)
            resumeEntryWebView(entry)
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

        clearSuspendedWebState(tab)
        val entry = ensureActiveEntry(tab)
        truncateForwardEntries(tab)
        entry.url = url
        entry.title = tab.title
        entry.faviconPath = tab.faviconPath
        entry.progress = 10
        entry.isLoading = true
        entry.hasCommittedContent = false
        entry.internalBackSteps = 0
        entry.isInternalHistoryNavigating = false

        val webView = getOrCreateWebView(tab)
        tab.isHomePage = false
        tab.url = url
        tab.isLoading = true
        tab.progress = 10
        tab.activePageVersion++
        syncCookiePolicy(tab, webView)
        resumeEntryWebView(entry)
        syncNavigationFlags(tab)
        webView.loadUrl(url)
    }

    fun navigateHome(
        tab: BrowserTab = activeTab,
        preserveWebViewForForward: Boolean = true,
    ) {
        resetCapsuleScrollVisibility()
        tab.navigationEpoch++
        flushCookiesIfNeeded(tab)

        val currentEntry = tab.activeEntry
        if (preserveWebViewForForward && tab.pageStack.isNotEmpty() && !tab.isHomePage) {
            captureThumbnail(tab)
            currentEntry?.webView?.stopLoading()
            pauseTabWebViews(tab)
            tab.suspendedUrl = tab.url
            tab.suspendedTitle = tab.title
            tab.suspendedFaviconPath = tab.faviconPath
            tab.suspendedThumbnail = tab.thumbnail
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
        val entry = tab.activeEntry
        val webView = entry?.webView
        if (webView != null && webView.canGoBack()) {
            resetCapsuleScrollVisibility()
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
        if (tab.isHomePage) {
            if (tab.pageStack.isEmpty()) return false
            tab.currentPageIndex = tab.currentPageIndex.coerceIn(0, tab.pageStack.lastIndex)
            val entry = tab.activeEntry ?: return false
            resetCapsuleScrollVisibility()
            tab.navigationEpoch++
            tab.isHomePage = false
            if (entry.webView != null && isEntryCacheExpired(entry)) {
                destroySingleEntryWebView(tab, entry)
            }
            val existingWebView = entry.webView
            if (existingWebView != null) {
                tab.webView = existingWebView
                val restoredUrl = tab.suspendedUrl.ifBlank {
                    entry.url.ifBlank { existingWebView.url.orEmpty() }
                }
                tab.url = restoredUrl
                tab.title = tab.suspendedTitle.ifBlank {
                    entry.title.ifBlank {
                        existingWebView.title?.takeIf { !it.equals("about:blank", ignoreCase = true) }.orEmpty()
                    }
                }
                tab.faviconPath = tab.suspendedFaviconPath
                    ?: entry.faviconPath
                    ?: lookupCachedFaviconForUrl(restoredUrl)
                tab.thumbnail = tab.suspendedThumbnail ?: entry.thumbnail
                clearSuspendedWebState(tab)
                tab.isLoading = entry.isLoading
                tab.progress = if (entry.isLoading) entry.progress else 100
                syncCookiePolicy(tab, existingWebView)
                resumeEntryWebView(entry)
                tab.activePageVersion++
                syncNavigationFlags(tab)
            } else {
                clearSuspendedWebState(tab)
                switchToPageEntry(tab, tab.currentPageIndex, isNavigatingBack = false)
            }
            return true
        }

        val entry = tab.activeEntry ?: return false
        val webView = entry.webView
        if (entry.internalBackSteps > 0 && webView != null && webView.canGoForward()) {
            resetCapsuleScrollVisibility()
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
            resetCapsuleScrollVisibility()
            val epoch = ++tab.navigationEpoch
            tab.sourceBookmarkId = null
            entry.isInternalHistoryNavigating = true
            webView.goForward()
            syncAfterHistoryNavigation(tab, entry, webView, epoch)
            return true
        }
        return false
    }

    private fun clearSuspendedWebState(tab: BrowserTab) {
        tab.suspendedUrl = ""
        tab.suspendedTitle = ""
        tab.suspendedFaviconPath = null
        tab.suspendedThumbnail = null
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
        val currentUrl = webView.url?.takeIf { it.isNotBlank() && !it.equals("about:blank", ignoreCase = true) }
        if (!currentUrl.isNullOrBlank()) {
            val oldHost = UrlUtils.extractNormalizedHost(entry.url)
            val newHost = UrlUtils.extractNormalizedHost(currentUrl)
            entry.url = currentUrl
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

    fun reloadOrStop(tab: BrowserTab = activeTab) {
        val entry = tab.activeEntry ?: return
        val webView = entry.webView ?: return
        if (tab.isHomePage) return
        if (tab.isLoading) {
            webView.stopLoading()
            entry.isLoading = false
            entry.isReloading = false
            tab.isLoading = false
        } else {
            entry.isReloading = true
            entry.isLoading = true
            entry.progress = 10
            tab.isLoading = true
            tab.progress = 10
            webView.reload()
        }
    }

    fun toggleDesktopMode(tab: BrowserTab = activeTab) {
        tab.isDesktopMode = !tab.isDesktopMode
        val activeEntry = tab.activeEntry
        tab.pageStack.forEach { entry ->
            if (entry !== activeEntry && entry.webView != null) {
                destroySingleEntryWebView(tab, entry)
            }
        }
        val webView = activeEntry?.webView
        if (webView != null && !tab.isHomePage) {
            applyTabSettings(tab, webView)
            webView.reload()
        }
        tab.activePageVersion++
        onMessage(if (tab.isDesktopMode) "已切换为桌面版网页" else "已切换为移动版网页")
    }

    fun toggleIncognitoMode() {
        val targetIncognito = !activeTab.isIncognito
        globalIncognito = targetIncognito
        val existingTarget = _tabs.lastOrNull { it.isIncognito == targetIncognito }
        if (existingTarget != null) {
            switchToTab(existingTarget.id)
        } else {
            createNewTab(switchToNew = true, incognito = targetIncognito)
        }
        onMessage(if (targetIncognito) "已开启无痕浏览" else "已关闭无痕浏览")
    }

    fun clearWebCacheOnly() {
        _tabs.forEach { tab ->
            tab.pageStack.forEach { entry ->
                entry.webView?.clearCache(true)
            }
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
            tab.pageStack.forEach { entry ->
                entry.webView?.clearFormData()
            }
        }
        onMessage("已清除登录凭证与站点数据")
    }

    fun clearWebViewNavigationHistory() {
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
                    entry.internalBackSteps = 0
                    entry.isInternalHistoryNavigating = false
                    entry.webView?.clearHistory()
                }
                tab.activePageVersion++
            }
            syncNavigationFlags(tab)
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
                    entry.internalBackSteps = 0
                    entry.isInternalHistoryNavigating = false
                    entry.webView?.apply {
                        clearCache(true)
                        clearFormData()
                        clearHistory()
                    }
                }
                tab.activePageVersion++
            }
            syncNavigationFlags(tab)
        }
        onMessage("已清除全部浏览数据")
    }

    private fun ensureActiveEntry(tab: BrowserTab): TabPageEntry {
        tab.activeEntry?.let { return it }
        val entry = TabPageEntry(
            webView = null,
            url = tab.url,
            title = tab.title,
            faviconPath = tab.faviconPath,
            progress = tab.progress,
            isLoading = tab.isLoading,
        )
        tab.pageStack.add(entry)
        tab.currentPageIndex = tab.pageStack.lastIndex
        return entry
    }

    fun getOrCreateWebView(tab: BrowserTab): WebView {
        val entry = ensureActiveEntry(tab)
        entry.webView?.let { existing ->
            tab.webView = existing
            return existing
        }
        val webView = createConfiguredWebView(tab, entry)
        entry.webView = webView
        tab.webView = webView
        trimLiveWebViews(protectedTab = tab, protectedEntry = entry)
        return webView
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
        val activeWebView = getOrCreateWebView(tab)
        val liveViews = tab.pageStack.asSequence().mapNotNull { it.webView }.toSet()

        for (i in container.childCount - 1 downTo 0) {
            val child = container.getChildAt(i)
            if (child !in liveViews) {
                container.removeViewAt(i)
            }
        }

        if (activeWebView.parent !== container) {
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

        if (isActiveTab) {
            tab.activeEntry?.let { resumeEntryWebView(it) }
        }
        if (wasHidden) {
            activeWebView.requestFocus()
            activeWebView.postInvalidateOnAnimation()
        }
    }

    fun captureActiveTabThumbnail() {
        captureThumbnail(activeTab)
    }

    fun captureThumbnail(tab: BrowserTab) {
        val webView = tab.activeEntry?.webView ?: tab.webView ?: return
        if (tab.isHomePage) return
        val imageBitmap = WebViewNavigationHelper.captureThumbnail(webView) ?: return
        tab.thumbnail = imageBitmap
        tab.activeEntry?.thumbnail = imageBitmap
    }

    fun onHostResume() {
        if (!activeTab.isHomePage) {
            activeTab.activeEntry?.let { resumeEntryWebView(it) }
        }
    }

    fun onHostPause() {
        flushCookiesIfNeeded()
        _tabs.forEach { pauseTabWebViews(it) }
    }

    fun onHostStop() {
        flushCookiesIfNeeded()
    }

    fun onTrimMemory(level: Int) {
        val currentActive = _tabs.firstOrNull { it.id == activeTabId }
        val activeEntry = currentActive?.activeEntry

        if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) {
            _tabs.forEach { tab ->
                tab.pageStack.forEach { entry ->
                    if (entry !== activeEntry && entry.webView != null) {
                        destroySingleEntryWebView(tab, entry)
                    }
                }
                tab.activePageVersion++
            }
            return
        }

        if (level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) {
            val previousEntry = currentActive?.let { tab ->
                val prevIndex = tab.currentPageIndex - 1
                if (prevIndex >= 0) tab.pageStack.getOrNull(prevIndex) else null
            }
            _tabs.forEach { tab ->
                tab.pageStack.forEach { entry ->
                    if (entry !== activeEntry && entry !== previousEntry && entry.webView != null) {
                        destroySingleEntryWebView(tab, entry)
                    }
                }
                tab.activePageVersion++
            }
        }
    }

    fun destroyAll() {
        flushCookiesIfNeeded()
        ioExecutor.shutdownNow()
        _tabs.forEach { destroyTabPages(it) }
        _tabs.clear()
    }

    private fun isEntryCacheExpired(
        entry: TabPageEntry,
        nowMs: Long = System.currentTimeMillis(),
    ): Boolean = entry.pausedAtMs > 0L && (nowMs - entry.pausedAtMs) > STACKED_PAGE_TTL_MS

    private fun pauseEntryWebView(entry: TabPageEntry) {
        val wv = entry.webView ?: return
        if (entry.pausedAtMs == 0L) {
            entry.pausedAtMs = System.currentTimeMillis()
        }
        if (!entry.isWebViewPaused) {
            wv.onPause()
            entry.isWebViewPaused = true
        }
        if (WebViewFeature.isFeatureSupported(WebViewFeature.MUTE_AUDIO) && !entry.isAudioMuted) {
            runCatching {
                WebViewCompat.setAudioMuted(wv, true)
                entry.isAudioMuted = true
            }
        }
        runCatching {
            wv.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_BOUND, true)
        }
    }

    private fun resumeEntryWebView(entry: TabPageEntry) {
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
        if (entry.isWebViewPaused) {
            wv.onResume()
            entry.isWebViewPaused = false
        }
    }

    private fun pauseTabWebViews(tab: BrowserTab) {
        tab.pageStack.forEach { pauseEntryWebView(it) }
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
                    destroySingleEntryWebView(tab, entry)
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
            destroySingleEntryWebView(protectedTab, victim)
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

            destroySingleEntryWebView(candidate.tab, candidate.entry)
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
        resetCapsuleScrollVisibility()
        tab.navigationEpoch++
        clearSuspendedWebState(tab)

        val currentEntry = tab.activeEntry
        currentEntry?.let {
            it.internalBackSteps = 0
            it.isInternalHistoryNavigating = false
            pauseEntryWebView(it)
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
            title = resolvedTitle,
            faviconPath = resolvedFavicon,
            progress = 10,
            isLoading = true,
            hasCommittedContent = false,
            lastAccessTimeMs = System.currentTimeMillis(),
        )
        tab.pageStack.add(newEntry)
        tab.currentPageIndex = tab.pageStack.lastIndex

        val newWebView = createConfiguredWebView(tab, newEntry)
        newEntry.webView = newWebView
        tab.webView = newWebView

        tab.isHomePage = false
        tab.url = urlString
        tab.title = resolvedTitle
        tab.faviconPath = resolvedFavicon
        tab.isLoading = true
        tab.progress = 10
        tab.thumbnail = null
        tab.activePageVersion++

        syncCookiePolicy(tab, newWebView)
        resumeEntryWebView(newEntry)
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
        val oldEntry = tab.activeEntry
        if (oldEntry != null && oldEntry !== tab.pageStack[targetIndex]) {
            oldEntry.thumbnail = tab.thumbnail
            if (isNavigatingBack && !oldEntry.hasCommittedContent) {
                oldEntry.webView?.stopLoading()
                destroySingleEntryWebView(tab, oldEntry)
            } else {
                pauseEntryWebView(oldEntry)
            }
        }

        tab.currentPageIndex = targetIndex
        val targetEntry = tab.pageStack[targetIndex]

        resetCapsuleScrollVisibility()
        tab.navigationEpoch++
        tab.sourceBookmarkId = null
        clearSuspendedWebState(tab)

        if (targetEntry.webView != null && isEntryCacheExpired(targetEntry)) {
            destroySingleEntryWebView(tab, targetEntry)
        }

        val liveWebView = targetEntry.webView
        if (liveWebView != null) {
            tab.webView = liveWebView
            tab.isHomePage = false
            val restoredUrl = liveWebView.url
                ?.takeIf { it.isNotBlank() && !it.equals("about:blank", ignoreCase = true) }
                ?: targetEntry.url
            if (restoredUrl.isNotBlank()) {
                targetEntry.url = restoredUrl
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
            syncCookiePolicy(tab, liveWebView)
            resumeEntryWebView(targetEntry)
            tab.activePageVersion++
            syncNavigationFlags(tab)
        } else {
            val recreated = createConfiguredWebView(tab, targetEntry)
            targetEntry.webView = recreated
            targetEntry.isLoading = true
            targetEntry.progress = 10
            targetEntry.hasCommittedContent = false
            targetEntry.internalBackSteps = 0
            targetEntry.isInternalHistoryNavigating = false
            targetEntry.thumbnail = null
            tab.webView = recreated
            tab.isHomePage = false
            tab.url = targetEntry.url
            tab.title = targetEntry.title.ifBlank { UrlUtils.extractDisplayHost(targetEntry.url) }
            tab.faviconPath = targetEntry.faviconPath ?: lookupCachedFaviconForUrl(targetEntry.url)
            tab.thumbnail = null
            tab.isLoading = true
            tab.progress = 10
            tab.activePageVersion++
            syncCookiePolicy(tab, recreated)
            resumeEntryWebView(targetEntry)
            syncNavigationFlags(tab)
            trimLiveWebViews(protectedTab = tab, protectedEntry = targetEntry)
            if (targetEntry.url.isNotBlank()) {
                recreated.loadUrl(targetEntry.url)
            }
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
        tab.webView = restoredEntry.webView
        tab.url = restoredEntry.url
        tab.title = restoredEntry.title
        tab.faviconPath = restoredEntry.faviconPath ?: lookupCachedFaviconForUrl(restoredEntry.url)
        tab.isLoading = restoredEntry.isLoading
        tab.progress = if (restoredEntry.isLoading) restoredEntry.progress else 100
        restoredEntry.webView?.let { syncCookiePolicy(tab, it) }
        resumeEntryWebView(restoredEntry)
        tab.activePageVersion++
        syncNavigationFlags(tab)
    }

    @SuppressLint("WrongConstant")
    @androidx.annotation.OptIn(WebSettingsCompat.ExperimentalBackForwardCacheSettings::class)
    private fun configureBackForwardCache(settings: WebSettings) {
        runCatching {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.BACK_FORWARD_CACHE)) {
                WebSettingsCompat.setBackForwardCacheEnabled(settings, true)
            }
            if (WebViewFeature.isFeatureSupported(WebViewFeature.BACK_FORWARD_CACHE_SETTINGS_EXPERIMENTAL_V3)) {
                val bfCache = WebSettingsCompat.getBackForwardCacheSettings(settings)
                bfCache.timeoutSeconds = BFCACHE_TIMEOUT_SECONDS
                bfCache.maxPagesInCache = BFCACHE_MAX_PAGES
                if (WebViewFeature.isFeatureSupported(WebViewFeature.BACK_FORWARD_CACHE_SETTINGS_EXPERIMENTAL_V4)) {
                    bfCache.isKeepForwardEntriesEnabled = true
                }
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createConfiguredWebView(tab: BrowserTab, entry: TabPageEntry): WebView {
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
                if (tab.activeEntry === entry) {
                    handleWebViewScroll(tab, scrollY, deltaY)
                }
            }
            onVerticalTouchGesture = { deltaY ->
                if (tab.activeEntry === entry) {
                    handleWebViewTouchGesture(tab, deltaY)
                }
            }

            // Do NOT attach addJavascriptInterface here: injected JS bridges can prevent
            // Chromium WebView from keeping pages eligible for Back/Forward Cache (BFCache).
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                useWideViewPort = true
                loadWithOverviewMode = true
                builtInZoomControls = true
                displayZoomControls = false
                loadsImagesAutomatically = true
                mediaPlaybackRequiresUserGesture = false
                // Globally disable opening web pages in new tabs (single-page flow).
                setSupportMultipleWindows(false)
                javaScriptCanOpenWindowsAutomatically = true
                mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                allowContentAccess = true
                if (defaultMobileUserAgent == null) {
                    defaultMobileUserAgent = userAgentString
                }
                configureBackForwardCache(this)
            }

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
                        context = context,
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
                    }
                    entry.isLoading = true

                    if (tab.activeEntry === entry && !tab.isHomePage) {
                        tab.navigationEpoch++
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
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    if (entry.webView !== view) return

                    entry.hasCommittedContent = true
                    entry.isInternalHistoryNavigating = false
                    entry.isReloading = false
                    if (!url.isNullOrBlank()) {
                        entry.url = url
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
                    if (!url.isNullOrBlank()) {
                        val oldHost = UrlUtils.extractNormalizedHost(entry.url)
                        val newHost = UrlUtils.extractNormalizedHost(url)
                        entry.url = url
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
                    }
                }

                override fun onRenderProcessGone(
                    view: WebView?,
                    detail: RenderProcessGoneDetail?,
                ): Boolean {
                    if (entry.webView !== view) return true
                    val wasActiveVisible = tab.activeEntry === entry && !tab.isHomePage
                    destroySingleEntryWebView(tab, entry)
                    if (wasActiveVisible && entry.url.isNotBlank()) {
                        switchToPageEntry(tab, tab.currentPageIndex, isNavigatingBack = false)
                        onMessage("页面进程异常，已自动重新加载")
                    } else {
                        tab.activePageVersion++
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

                override fun onCreateWindow(
                    view: WebView?,
                    isDialog: Boolean,
                    isUserGesture: Boolean,
                    resultMsg: Message?,
                ): Boolean {
                    // Globally disabled: never spawn a new tab from a web page.
                    // If a link target is available, navigate in the current tab instead.
                    val hitResult = view?.hitTestResult
                    val targetUrl = hitResult?.extra?.takeIf { extra ->
                        (hitResult.type == WebView.HitTestResult.SRC_ANCHOR_TYPE ||
                            hitResult.type == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE) &&
                            UrlUtils.isWebUrl(extra)
                    }
                    if (!targetUrl.isNullOrBlank()) {
                        view.loadUrl(targetUrl)
                    }
                    return false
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
            }

            setDownloadListener { url, userAgent, contentDisposition, mimetype, _ ->
                WebViewNavigationHelper.startDownload(
                    context = context,
                    url = url,
                    userAgent = userAgent,
                    contentDisposition = contentDisposition,
                    mimetype = mimetype,
                    onMessage = onMessage,
                )
                popUncommittedEntryIfNeeded(tab, entry)
            }
        }
    }

    private fun commitCapturedFavicon(
        tab: BrowserTab,
        entry: TabPageEntry,
        bookmarkId: String?,
        pageUrl: String,
        savedPath: String,
        requestEpoch: Int,
    ) {
        if (!tab.pageStack.contains(entry) ||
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
            onFaviconCaptured(bookmarkId, pageUrl, savedPath, tab.isIncognito)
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
        syncCookiePolicy(tab, webView)

        val settings = webView.settings
        val targetUa = if (tab.isDesktopMode) {
            DESKTOP_USER_AGENT
        } else {
            defaultMobileUserAgent ?: settings.userAgentString
        }
        if (settings.userAgentString != targetUa) {
            settings.userAgentString = targetUa
        }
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
        entry.webView?.let { wv ->
            runCatching {
                (wv as? ObservableWebView)?.apply {
                    onVerticalScrollChanged = null
                    onVerticalTouchGesture = null
                }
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
        entry.webView = null
        entry.isWebViewPaused = false
        entry.isAudioMuted = false
        entry.internalBackSteps = 0
        entry.isInternalHistoryNavigating = false
        entry.isReloading = false
        entry.pausedAtMs = 0L
        if (tab.activeEntry === entry) {
            tab.webView = null
        }
    }

    private fun destroyTabPages(tab: BrowserTab) {
        tab.pageStack.toList().forEach { entry ->
            destroySingleEntryWebView(tab, entry)
        }
        tab.pageStack.clear()
        tab.currentPageIndex = -1
        tab.webView = null
        tab.thumbnail = null
        clearSuspendedWebState(tab)
        tab.activePageVersion++
    }

    companion object {
        private const val BFCACHE_TIMEOUT_SECONDS = 600L
        private const val BFCACHE_MAX_PAGES = 10
        private const val STACKED_PAGE_TTL_MS = 5 * 60 * 1000L
        private const val MAX_LIVE_WEBVIEWS_PER_TAB = 5
        private const val MAX_TOTAL_LIVE_WEBVIEWS = 8

        private const val DESKTOP_USER_AGENT =
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0.0.0 Safari/537.36"
    }
}
