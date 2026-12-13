package com.miouu.browser.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.miouu.browser.data.BookmarkSyncClient
import com.miouu.browser.data.BookmarkSyncResult
import com.miouu.browser.data.BrowserStorage
import com.miouu.browser.model.BookmarkSyncConfig
import com.miouu.browser.model.BottomBarStyle
import com.miouu.browser.ui.browser.AddressBar
import com.miouu.browser.ui.browser.BookmarkEditorDialog
import com.miouu.browser.ui.browser.BrowserMenuSheet
import com.miouu.browser.ui.browser.FloatingCapsuleBar
import com.miouu.browser.ui.browser.HistoryScreen
import com.miouu.browser.ui.browser.SettingsScreen
import com.miouu.browser.ui.browser.TabManagerOverlay
import com.miouu.browser.ui.browser.TraditionalBottomBar
import com.miouu.browser.ui.home.HomeScreen
import com.miouu.browser.ui.theme.BrowserColors
import com.miouu.browser.util.UrlUtils
import com.miouu.browser.web.BrowserTabManager
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch

data class FaviconCapturedEvent(
    val sourceBookmarkId: String?,
    val pageUrl: String,
    val iconPath: String,
    val isIncognito: Boolean = false,
)

data class HistoryRecordEvent(
    val title: String,
    val url: String,
    val iconPath: String? = null,
)

private data class QuickBookmarkDraft(
    val existingBookmarkId: String?,
    val initialTitle: String,
    val initialUrl: String,
    val pageFaviconPath: String?,
)

private class AddressBarSnapshot(
    var title: String = "",
    var url: String = "",
    var isBookmarked: Boolean = false,
    var isDesktopMode: Boolean = false,
    var isIncognito: Boolean = false,
)

@Composable
fun BrowserApp(
    tabManager: BrowserTabManager,
    storage: BrowserStorage,
    toastEvents: SharedFlow<String>,
    faviconEvents: SharedFlow<FaviconCapturedEvent>,
    historyEvents: SharedFlow<HistoryRecordEvent>,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val hostView = LocalView.current
    var activeToast by remember { mutableStateOf<Toast?>(null) }

    var searchEngine by remember { mutableStateOf(storage.getSelectedSearchEngine()) }
    var bookmarks by remember { mutableStateOf(storage.getBookmarks()) }
    var history by remember { mutableStateOf(storage.getHistory()) }
    var capsuleTransparency by remember { mutableFloatStateOf(storage.getCapsuleTransparency()) }
    var autoHideCapsuleOnScroll by remember { mutableStateOf(storage.isAutoHideCapsuleOnScroll()) }
    var bottomBarStyle by remember { mutableStateOf(storage.getBottomBarStyle()) }
    var syncConfig by remember { mutableStateOf(storage.getBookmarkSyncConfig()) }
    var isSyncingBookmarks by remember { mutableStateOf(false) }
    var autoSyncJob by remember { mutableStateOf<Job?>(null) }
    val coroutineScope = rememberCoroutineScope()
    var isEditingAddress by remember { mutableStateOf(false) }
    var showMenuSheet by remember { mutableStateOf(false) }
    var showTabManager by remember { mutableStateOf(false) }
    var showHistory by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var quickBookmarkDraft by remember { mutableStateOf<QuickBookmarkDraft?>(null) }

    val activeTab = tabManager.activeTab
    val density = LocalDensity.current
    val isImeVisible = WindowInsets.ime.getBottom(density) > 0
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val capsuleBottomPadding = (navBarBottom + 12.dp) * (2f / 3f)
    // Compensate for the 8.dp vertical halo padding inside FloatingCapsuleBar so visual position matches
    val capsuleContainerBottomPadding = (capsuleBottomPadding - 8.dp).coerceAtLeast(0.dp)

    fun clearAllInputFocus() {
        isEditingAddress = false
        focusManager.clearFocus(force = true)
        hostView.clearFocus()
        keyboardController?.hide()
    }

    // Only clear Home search bar focus when returning from background; keep webpage behavior default.
    DisposableEffect(lifecycleOwner) {
        var wentToBackgroundOnHome = false
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> {
                    if (tabManager.activeTab.isHomePage) {
                        wentToBackgroundOnHome = true
                        focusManager.clearFocus(force = true)
                        hostView.clearFocus()
                        keyboardController?.hide()
                    } else {
                        wentToBackgroundOnHome = false
                    }
                }

                Lifecycle.Event.ON_RESUME -> {
                    if (wentToBackgroundOnHome && tabManager.activeTab.isHomePage) {
                        wentToBackgroundOnHome = false
                        focusManager.clearFocus(force = true)
                        hostView.clearFocus()
                        keyboardController?.hide()
                    } else {
                        wentToBackgroundOnHome = false
                    }
                }

                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    fun showToast(message: String) {
        activeToast?.cancel()
        activeToast = Toast.makeText(
            context.applicationContext,
            message,
            Toast.LENGTH_SHORT,
        ).also { it.show() }
    }

    val matchedBookmark = if (!activeTab.isHomePage && activeTab.url.isNotBlank()) {
        bookmarks.firstOrNull { UrlUtils.isSamePageOrHost(it.url, activeTab.url) }
    } else {
        null
    }

    fun openQuickBookmarkEditor() {
        val currentUrl = activeTab.url
        if (activeTab.isHomePage || currentUrl.isBlank()) return
        quickBookmarkDraft = if (matchedBookmark != null) {
            QuickBookmarkDraft(
                existingBookmarkId = matchedBookmark.id,
                initialTitle = matchedBookmark.title,
                initialUrl = matchedBookmark.url,
                pageFaviconPath = activeTab.faviconPath,
            )
        } else {
            QuickBookmarkDraft(
                existingBookmarkId = null,
                initialTitle = activeTab.addressBarTitle,
                initialUrl = currentUrl,
                pageFaviconPath = activeTab.faviconPath,
            )
        }
    }

    fun pushBookmarksToCloud(silent: Boolean) {
        val currentConfig = syncConfig
        if (!currentConfig.isConfigured) {
            if (!silent) showToast("请先配置同步地址和密钥")
            return
        }
        if (!silent && isSyncingBookmarks) return

        val job = coroutineScope.launch {
            if (!silent) isSyncingBookmarks = true
            try {
                val latestBookmarks = storage.getBookmarks()
                val now = System.currentTimeMillis()
                val updatedAt = storage.getBookmarksUpdatedAt().takeIf { it > 0L } ?: now
                when (val result = BookmarkSyncClient.pushBookmarks(currentConfig, latestBookmarks, updatedAt)) {
                    is BookmarkSyncResult.Pushed -> {
                        storage.setBookmarksUpdatedAt(updatedAt)
                        syncConfig = storage.updateLastSyncedAt(result.syncedAt)
                        if (!silent) {
                            showToast("已上传 ${result.count} 条书签到云端")
                        }
                    }

                    is BookmarkSyncResult.Error -> {
                        if (!silent) {
                            showToast(result.message)
                        }
                    }

                    else -> Unit
                }
            } finally {
                if (!silent) isSyncingBookmarks = false
            }
        }
        if (silent) {
            autoSyncJob?.cancel()
            autoSyncJob = job
        }
    }

    fun pullBookmarksFromCloud() {
        val currentConfig = syncConfig
        if (!currentConfig.isConfigured) {
            showToast("请先配置同步地址和密钥")
            return
        }
        if (isSyncingBookmarks) return

        coroutineScope.launch {
            isSyncingBookmarks = true
            try {
                when (val result = BookmarkSyncClient.pullBookmarks(currentConfig)) {
                    is BookmarkSyncResult.Pulled -> {
                        val payload = result.payload
                        if (payload.updatedAt == 0L && payload.bookmarks.isEmpty()) {
                            showToast("云端暂无书签数据")
                        } else {
                            bookmarks = storage.replaceBookmarksFromCloud(
                                remoteBookmarks = payload.bookmarks,
                                remoteUpdatedAt = payload.updatedAt,
                            )
                            syncConfig = storage.updateLastSyncedAt(result.syncedAt)
                            showToast("已从云端恢复 ${bookmarks.size} 条书签")
                        }
                    }

                    is BookmarkSyncResult.Error -> {
                        showToast(result.message)
                    }

                    else -> Unit
                }
            } finally {
                isSyncingBookmarks = false
            }
        }
    }

    fun triggerAutoPushIfEnabled() {
        if (syncConfig.isConfigured && syncConfig.autoSync) {
            pushBookmarksToCloud(silent = true)
        }
    }

    LaunchedEffect(Unit) {
        val initialConfig = syncConfig
        if (initialConfig.isConfigured && initialConfig.autoSync) {
            when (
                val result = BookmarkSyncClient.smartSync(
                    config = initialConfig,
                    localBookmarks = storage.getBookmarks(),
                    localUpdatedAt = storage.getBookmarksUpdatedAt(),
                )
            ) {
                is BookmarkSyncResult.Pulled -> {
                    if (result.payload.updatedAt > 0L) {
                        bookmarks = storage.replaceBookmarksFromCloud(
                            remoteBookmarks = result.payload.bookmarks,
                            remoteUpdatedAt = result.payload.updatedAt,
                        )
                        syncConfig = storage.updateLastSyncedAt(result.syncedAt)
                        showToast("已自动同步云端书签")
                    }
                }

                is BookmarkSyncResult.Pushed -> {
                    syncConfig = storage.updateLastSyncedAt(result.syncedAt)
                }

                is BookmarkSyncResult.UpToDate -> {
                    syncConfig = storage.updateLastSyncedAt(result.syncedAt)
                }

                is BookmarkSyncResult.Error -> Unit
            }
        }
    }

    LaunchedEffect(toastEvents) {
        toastEvents.collect { msg ->
            showToast(msg)
        }
    }

    LaunchedEffect(faviconEvents) {
        faviconEvents.collect { event ->
            val updated = storage.updateBookmarkIcon(
                sourceBookmarkId = event.sourceBookmarkId,
                pageUrl = event.pageUrl,
                iconPath = event.iconPath,
            )
            if (updated != null) {
                bookmarks = updated
            }
            if (!event.isIncognito) {
                val updatedHistory = storage.updateHistoryIcon(
                    pageUrl = event.pageUrl,
                    iconPath = event.iconPath,
                )
                if (updatedHistory != null) {
                    history = updatedHistory
                }
            }
        }
    }

    LaunchedEffect(historyEvents) {
        historyEvents.collect { event ->
            history = storage.addHistoryEntry(
                title = event.title,
                url = event.url,
                iconPath = event.iconPath,
            )
        }
    }

    LaunchedEffect(activeTab.id, activeTab.isHomePage) {
        isEditingAddress = false
    }

    val shouldInterceptBack =
        showMenuSheet ||
            showHistory ||
            showSettings ||
            showTabManager ||
            isEditingAddress ||
            !activeTab.isHomePage

    BackHandler(enabled = shouldInterceptBack) {
        when {
            showMenuSheet -> showMenuSheet = false
            showHistory -> showHistory = false
            showSettings -> showSettings = false
            showTabManager -> showTabManager = false
            isEditingAddress -> isEditingAddress = false
            activeTab.canGoBack -> tabManager.goBack(activeTab)
            !activeTab.isHomePage -> tabManager.navigateHome(activeTab)
        }
    }

    val hiddenByScroll =
        autoHideCapsuleOnScroll && !activeTab.isHomePage && tabManager.isCapsuleHiddenByScroll
    val showTraditionalBar =
        bottomBarStyle == BottomBarStyle.TRADITIONAL &&
            !isEditingAddress &&
            !isImeVisible &&
            !hiddenByScroll
    val showFloatingCapsule =
        bottomBarStyle == BottomBarStyle.FLOATING &&
            !showTabManager &&
            !showHistory &&
            !showSettings &&
            !isEditingAddress &&
            !isImeVisible &&
            !hiddenByScroll

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(BrowserColors.Background)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Restrained fade + subtle scale transition between Home, Webpage, and Tabs
            AnimatedContent(
                targetState = activeTab.id to activeTab.isHomePage,
                transitionSpec = {
                    (fadeIn(tween(200, easing = FastOutSlowInEasing)) +
                        scaleIn(initialScale = 0.985f, animationSpec = tween(200, easing = FastOutSlowInEasing)))
                        .togetherWith(fadeOut(tween(140, easing = FastOutSlowInEasing)))
                },
                label = "page_transition",
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) { (tabId, isHomePage) ->
                val tab = tabManager.tabs.firstOrNull { it.id == tabId } ?: activeTab
                if (isHomePage) {
                    HomeScreen(
                        searchEngine = searchEngine,
                        bookmarks = bookmarks,
                        isIncognito = tab.isIncognito,
                        onSelectSearchEngine = { engine ->
                            searchEngine = engine
                            storage.saveSelectedSearchEngine(engine)
                        },
                        onSubmitQuery = { input ->
                            val targetUrl = UrlUtils.resolveInputToUrl(input, searchEngine)
                            if (targetUrl.isNotBlank()) {
                                tabManager.loadUrl(tab, targetUrl)
                            }
                        },
                        onOpenBookmark = { bookmark ->
                            tabManager.openBookmark(tab, bookmark)
                        },
                        onAddBookmark = { title, rawUrl ->
                            bookmarks = storage.addBookmark(title, rawUrl)
                            showToast("已添加书签")
                            triggerAutoPushIfEnabled()
                        },
                        onUpdateBookmark = { bookmarkId, title, rawUrl ->
                            bookmarks = storage.updateBookmark(bookmarkId, title, rawUrl)
                            showToast("已更新书签")
                            triggerAutoPushIfEnabled()
                        },
                        onDeleteBookmark = { bookmark ->
                            bookmarks = storage.removeBookmark(bookmark.id)
                            showToast("已删除书签")
                            triggerAutoPushIfEnabled()
                        },
                        isTraditionalBottomBar = bottomBarStyle == BottomBarStyle.TRADITIONAL,
                    )
                } else {
                    val isLiveWebTab = tab.id == tabId && !tab.isHomePage
                    val barSnapshot = remember { AddressBarSnapshot() }
                    if (isLiveWebTab) {
                        val liveTitle = tab.addressBarTitle
                        if (liveTitle.isNotBlank() || tab.url.isBlank()) {
                            barSnapshot.title = liveTitle
                        }
                        barSnapshot.url = tab.url
                        barSnapshot.isBookmarked = tab.url.isNotBlank() &&
                            bookmarks.any { UrlUtils.isSamePageOrHost(it.url, tab.url) }
                        barSnapshot.isDesktopMode = tab.isDesktopMode
                        barSnapshot.isIncognito = tab.isIncognito
                    }

                    Column(modifier = Modifier.fillMaxSize()) {
                        AddressBar(
                            displayTitle = barSnapshot.title,
                            currentUrl = barSnapshot.url,
                            progress = if (isLiveWebTab) tab.progress else 0,
                            isLoading = if (isLiveWebTab) tab.isLoading else false,
                            isIncognito = barSnapshot.isIncognito,
                            isDesktopMode = barSnapshot.isDesktopMode,
                            isBookmarked = barSnapshot.isBookmarked,
                            isEditing = isEditingAddress && isLiveWebTab && tab.id == activeTab.id,
                            onStartEditing = { isEditingAddress = true },
                            onStopEditing = { isEditingAddress = false },
                            onToggleBookmark = ::openQuickBookmarkEditor,
                            onSubmit = { input ->
                                val targetUrl = UrlUtils.resolveInputToUrl(input, searchEngine)
                                if (targetUrl.isNotBlank()) {
                                    tabManager.loadUrl(tab, targetUrl)
                                }
                            },
                        )

                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .imePadding()
                        ) {
                            val pageVersion = tab.activePageVersion
                            AndroidView(
                                factory = { ctx ->
                                    FrameLayout(ctx).apply {
                                        layoutParams = ViewGroup.LayoutParams(
                                            ViewGroup.LayoutParams.MATCH_PARENT,
                                            ViewGroup.LayoutParams.MATCH_PARENT,
                                        )
                                        setBackgroundColor(android.graphics.Color.WHITE)
                                    }
                                },
                                update = { container ->
                                    // Trigger container sync whenever the active entry in tab.pageStack changes.
                                    pageVersion.let {
                                        tabManager.syncTabWebViewsToContainer(
                                            tab = tab,
                                            container = container,
                                            isActiveTab = tab.id == activeTab.id,
                                        )
                                    }
                                },
                                onRelease = { container ->
                                    container.removeAllViews()
                                },
                                modifier = Modifier.fillMaxSize(),
                            )

                            androidx.compose.animation.AnimatedVisibility(
                                visible = isEditingAddress && tab.id == activeTab.id,
                                enter = fadeIn(tween(150)),
                                exit = fadeOut(tween(120)),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(Color.Black.copy(alpha = 0.08f))
                                        .clickable(
                                            interactionSource = remember { MutableInteractionSource() },
                                            indication = null,
                                        ) { isEditingAddress = false }
                                )
                            }
                        }
                    }
                }
            }

            AnimatedVisibility(
                visible = showTraditionalBar,
                enter = expandVertically(
                    animationSpec = tween(220, easing = FastOutSlowInEasing),
                    expandFrom = Alignment.Top,
                ) + fadeIn(tween(180, easing = FastOutSlowInEasing)),
                exit = shrinkVertically(
                    animationSpec = tween(200, easing = FastOutSlowInEasing),
                    shrinkTowards = Alignment.Top,
                ) + fadeOut(tween(150, easing = FastOutSlowInEasing)),
            ) {
                TraditionalBottomBar(
                    canGoBack = activeTab.canGoBack,
                    canGoForward = activeTab.canGoForward,
                    canRefresh = !activeTab.isHomePage,
                    isLoading = activeTab.isLoading,
                    tabCount = tabManager.currentModeTabCount,
                    onBackClick = { tabManager.goBack(activeTab) },
                    onForwardClick = { tabManager.goForward(activeTab) },
                    onMenuClick = { showMenuSheet = true },
                    onTabsClick = {
                        tabManager.captureActiveTabThumbnail()
                        showTabManager = true
                    },
                    onRefreshClick = { tabManager.reloadOrStop(activeTab) },
                )
            }
        }

        AnimatedVisibility(
            visible = showFloatingCapsule,
            enter = slideInVertically(
                animationSpec = tween(220, easing = FastOutSlowInEasing),
                initialOffsetY = { it + 48 },
            ) + fadeIn(tween(180, easing = FastOutSlowInEasing)),
            exit = slideOutVertically(
                animationSpec = tween(200, easing = FastOutSlowInEasing),
                targetOffsetY = { it + 48 },
            ) + fadeOut(tween(150, easing = FastOutSlowInEasing)),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = capsuleContainerBottomPadding),
        ) {
            FloatingCapsuleBar(
                canGoBack = activeTab.canGoBack,
                canGoForward = activeTab.canGoForward,
                canRefresh = !activeTab.isHomePage,
                isLoading = activeTab.isLoading,
                tabCount = tabManager.currentModeTabCount,
                transparency = capsuleTransparency,
                onBackClick = { tabManager.goBack(activeTab) },
                onForwardClick = { tabManager.goForward(activeTab) },
                onMenuClick = { showMenuSheet = true },
                onTabsClick = {
                    tabManager.captureActiveTabThumbnail()
                    showTabManager = true
                },
                onRefreshClick = { tabManager.reloadOrStop(activeTab) },
            )
        }

        AnimatedVisibility(
            visible = showTabManager,
            enter = fadeIn(tween(200, easing = FastOutSlowInEasing)) +
                scaleIn(initialScale = 0.96f, animationSpec = tween(200, easing = FastOutSlowInEasing)),
            exit = fadeOut(tween(160, easing = FastOutSlowInEasing)) +
                scaleOut(targetScale = 0.97f, animationSpec = tween(160, easing = FastOutSlowInEasing)),
            modifier = Modifier.fillMaxSize(),
        ) {
            TabManagerOverlay(
                tabs = tabManager.tabs,
                activeTabId = tabManager.activeTabId,
                activeTabIsIncognito = activeTab.isIncognito,
                onSelectTab = { tabId -> tabManager.switchToTab(tabId) },
                onCloseTab = { tabId ->
                    val closingHomeTab = tabManager.tabs.firstOrNull { it.id == tabId }?.isHomePage == true
                    tabManager.closeTab(tabId)
                    if (closingHomeTab) {
                        if (!tabManager.activeTab.isHomePage) {
                            val existingHome = tabManager.tabs.lastOrNull {
                                it.isHomePage && it.isIncognito == tabManager.activeTab.isIncognito
                            }
                            if (existingHome != null) {
                                tabManager.switchToTab(existingHome.id)
                            } else {
                                tabManager.navigateHome(
                                    tab = tabManager.activeTab,
                                    preserveWebViewForForward = true,
                                )
                            }
                        }
                        showTabManager = false
                    }
                },
                onNewTab = { incognito -> tabManager.createNewTab(switchToNew = true, incognito = incognito) },
                onCloseAll = { incognito -> tabManager.closeAllTabs(incognito) },
                onDismiss = { showTabManager = false },
            )
        }

        AnimatedVisibility(
            visible = showHistory,
            enter = fadeIn(tween(180, easing = FastOutSlowInEasing)),
            exit = fadeOut(tween(140, easing = FastOutSlowInEasing)),
            modifier = Modifier.fillMaxSize(),
        ) {
            HistoryScreen(
                history = history,
                onOpenUrl = { url -> tabManager.loadUrl(activeTab, url) },
                onDeleteItem = { item ->
                    history = storage.removeHistoryItem(item.id)
                },
                onClearAll = {
                    history = storage.clearHistory()
                    tabManager.clearWebViewNavigationHistory()
                    showToast("已清除历史记录")
                },
                onDismiss = { showHistory = false },
            )
        }

        AnimatedVisibility(
            visible = showSettings,
            enter = fadeIn(tween(180, easing = FastOutSlowInEasing)),
            exit = fadeOut(tween(140, easing = FastOutSlowInEasing)),
            modifier = Modifier.fillMaxSize(),
        ) {
            SettingsScreen(
                bottomBarStyle = bottomBarStyle,
                autoHideCapsuleOnScroll = autoHideCapsuleOnScroll,
                capsuleTransparency = capsuleTransparency,
                historyCount = history.size,
                bookmarkCount = bookmarks.size,
                syncConfig = syncConfig,
                isSyncingBookmarks = isSyncingBookmarks,
                onBottomBarStyleChange = { style ->
                    bottomBarStyle = style
                    storage.saveBottomBarStyle(style)
                    tabManager.resetCapsuleScrollVisibility()
                },
                onToggleAutoHideCapsule = { enabled ->
                    autoHideCapsuleOnScroll = enabled
                    storage.saveAutoHideCapsuleOnScroll(enabled)
                    if (!enabled) {
                        tabManager.resetCapsuleScrollVisibility()
                    }
                },
                onCapsuleTransparencyChange = { value ->
                    capsuleTransparency = value
                    storage.saveCapsuleTransparency(value)
                },
                onSaveSyncConfig = { endpoint, token ->
                    syncConfig = storage.saveBookmarkSyncConfig(
                        syncConfig.copy(
                            endpointUrl = endpoint,
                            token = token,
                        )
                    )
                    showToast("已保存云同步配置")
                },
                onClearSyncConfig = {
                    autoSyncJob?.cancel()
                    syncConfig = storage.saveBookmarkSyncConfig(BookmarkSyncConfig())
                    showToast("已清除云同步配置")
                },
                onToggleAutoSync = { enabled ->
                    syncConfig = storage.saveBookmarkSyncConfig(syncConfig.copy(autoSync = enabled))
                },
                onPushBookmarks = { pushBookmarksToCloud(silent = false) },
                onPullBookmarks = { pullBookmarksFromCloud() },
                onClearHistory = {
                    history = storage.clearHistory()
                    tabManager.clearWebViewNavigationHistory()
                    showToast("已清除历史记录")
                },
                onClearLoginCredentials = {
                    tabManager.clearLoginCredentials()
                },
                onClearCacheOnly = {
                    tabManager.clearWebCacheOnly()
                },
                onClearAllData = {
                    history = storage.clearHistory()
                    tabManager.clearAllBrowsingData()
                },
                onDismiss = { showSettings = false },
            )
        }
    }

    if (showMenuSheet) {
        val currentUrl = activeTab.url

        BrowserMenuSheet(
            isOnWebPage = !activeTab.isHomePage && currentUrl.isNotBlank(),
            isBookmarked = matchedBookmark != null,
            isDesktopMode = activeTab.isDesktopMode,
            isIncognito = activeTab.isIncognito,
            historyCount = history.size,
            onDismiss = { showMenuSheet = false },
            onToggleBookmark = ::openQuickBookmarkEditor,
            onCopyLink = {
                if (currentUrl.isNotBlank()) {
                    val clipboard =
                        context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("url", currentUrl))
                    showToast("已复制链接")
                }
            },
            onShareLink = {
                if (currentUrl.isNotBlank()) {
                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_SUBJECT, activeTab.addressBarTitle)
                        putExtra(Intent.EXTRA_TEXT, currentUrl)
                    }
                    runCatching {
                        context.startActivity(Intent.createChooser(shareIntent, "分享链接"))
                    }.onFailure {
                        showToast("无法调起系统分享")
                    }
                }
            },
            onGoHome = { tabManager.navigateHome(activeTab) },
            onOpenHistory = {
                clearAllInputFocus()
                showHistory = true
            },
            onOpenSettings = {
                clearAllInputFocus()
                showSettings = true
            },
            onToggleDesktopMode = { tabManager.toggleDesktopMode(activeTab) },
            onToggleIncognito = { tabManager.toggleIncognitoMode() },
        )
    }

    quickBookmarkDraft?.let { draft ->
        val isEditingExisting = draft.existingBookmarkId != null
        BookmarkEditorDialog(
            dialogTitle = if (isEditingExisting) "编辑书签" else "添加书签",
            initialTitle = draft.initialTitle,
            initialUrl = draft.initialUrl,
            deleteLabel = if (isEditingExisting) "取消收藏" else null,
            onDelete = if (draft.existingBookmarkId != null) {
                {
                    bookmarks = storage.removeBookmark(draft.existingBookmarkId)
                    showToast("已取消收藏")
                    quickBookmarkDraft = null
                    triggerAutoPushIfEnabled()
                }
            } else {
                null
            },
            onDismiss = { quickBookmarkDraft = null },
            onConfirm = { title, rawUrl ->
                if (draft.existingBookmarkId != null) {
                    bookmarks = storage.updateBookmark(draft.existingBookmarkId, title, rawUrl)
                    showToast("已更新书签")
                } else {
                    val sameHost = UrlUtils.extractNormalizedHost(draft.initialUrl) ==
                        UrlUtils.extractNormalizedHost(UrlUtils.normalizeBookmarkUrl(rawUrl))
                    bookmarks = storage.addBookmark(
                        title = title,
                        rawUrl = rawUrl,
                        iconPath = if (sameHost) draft.pageFaviconPath else null,
                    )
                    showToast("已添加到书签")
                }
                quickBookmarkDraft = null
                triggerAutoPushIfEnabled()
            },
        )
    }
}
