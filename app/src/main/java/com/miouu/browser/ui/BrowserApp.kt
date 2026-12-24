package com.miouu.browser.ui

import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.miouu.browser.data.BookmarkSyncClient
import com.miouu.browser.data.BookmarkSyncResult
import com.miouu.browser.data.BrowserStorage
import com.miouu.browser.data.rememberAddressSuggestions
import com.miouu.browser.download.BrowserDownloadController
import com.miouu.browser.model.BookmarkSyncConfig
import com.miouu.browser.model.BottomBarStyle
import com.miouu.browser.model.BrowserDownloadRecord
import com.miouu.browser.ui.browser.AddressBar
import com.miouu.browser.ui.browser.BrowserMenuSheet
import com.miouu.browser.ui.browser.FloatingCapsuleBar
import com.miouu.browser.ui.browser.TabManagerOverlay
import com.miouu.browser.ui.browser.TraditionalBottomBar
import com.miouu.browser.ui.components.AddressSuggestionList
import com.miouu.browser.ui.components.BookmarkEditorDialog
import com.miouu.browser.ui.components.DownloadFeedbackHost
import com.miouu.browser.ui.components.ImagePreviewDialog
import com.miouu.browser.ui.components.PullToRefreshIndicator
import com.miouu.browser.ui.components.WebContextMenuDialog
import com.miouu.browser.ui.home.HomeScreen
import com.miouu.browser.ui.screens.DownloadsScreen
import com.miouu.browser.ui.screens.HistoryScreen
import com.miouu.browser.ui.screens.SettingsScreen
import com.miouu.browser.ui.theme.BrowserColors
import com.miouu.browser.util.UrlUtils
import com.miouu.browser.web.BrowserTabManager
import com.miouu.browser.web.TranslateResult
import com.miouu.browser.web.WebContextMenuHelper
import com.miouu.browser.web.WebContextMenuRequest
import com.miouu.browser.web.WebPageTranslator
import com.miouu.browser.web.WebViewNavigationHelper
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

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

private sealed interface BrowserOverlay {
    data object None : BrowserOverlay
    data object TabManager : BrowserOverlay
    data object History : BrowserOverlay
    data object Downloads : BrowserOverlay
    data object Settings : BrowserOverlay
}

private class MutableRef<T>(var value: T)

private class AddressBarSnapshot(
    var title: String = "",
    var url: String = "",
    var isDesktopMode: Boolean = false,
    var isIncognito: Boolean = false,
)

@Composable
fun BrowserApp(
    tabManager: BrowserTabManager,
    storage: BrowserStorage,
    downloadController: BrowserDownloadController,
    toastEvents: SharedFlow<String>,
    faviconEvents: SharedFlow<FaviconCapturedEvent>,
    historyEvents: SharedFlow<HistoryRecordEvent>,
    openDownloadsEvents: Flow<Unit> = emptyFlow(),
    onExitApp: () -> Unit = {},
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val hostView = LocalView.current
    val activeToastRef = remember { MutableRef<Toast?>(null) }

    var searchEngine by remember { mutableStateOf(storage.getSelectedSearchEngine()) }
    var bookmarks by remember { mutableStateOf(storage.getBookmarks()) }
    var history by remember { mutableStateOf(storage.getHistory()) }
    var capsuleTransparency by remember { mutableFloatStateOf(storage.getCapsuleTransparency()) }
    var autoHideCapsuleOnScroll by remember { mutableStateOf(storage.isAutoHideCapsuleOnScroll()) }
    var bottomBarStyle by remember { mutableStateOf(storage.getBottomBarStyle()) }
    var translationProvider by remember { mutableStateOf(storage.getTranslationProvider()) }
    var syncConfig by remember { mutableStateOf(storage.getBookmarkSyncConfig()) }
    var isSyncingBookmarks by remember { mutableStateOf(false) }
    val autoSyncJobRef = remember { MutableRef<Job?>(null) }
    val syncMutex = remember { Mutex() }
    val coroutineScope = rememberCoroutineScope()

    var isEditingAddress by remember { mutableStateOf(false) }
    var showMenuSheet by remember { mutableStateOf(false) }
    var activeOverlay by remember { mutableStateOf<BrowserOverlay>(BrowserOverlay.None) }
    val downloads by downloadController.downloads.collectAsState()
    var pendingInstallRecord by remember { mutableStateOf<BrowserDownloadRecord?>(null) }
    var quickBookmarkDraft by remember { mutableStateOf<QuickBookmarkDraft?>(null) }
    var previewImageRequest by remember { mutableStateOf<WebContextMenuRequest?>(null) }
    var snapNextPageTransition by remember { mutableStateOf(false) }
    val contextMenuRequest = tabManager.pendingContextMenuRequest

    val activeTab = tabManager.activeTab
    val density = LocalDensity.current
    val isImeVisible = WindowInsets.ime.getBottom(density) > 0
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val capsuleBottomPadding = (navBarBottom + 12.dp) * (2f / 3f)
    val capsuleContainerBottomPadding = (capsuleBottomPadding - 8.dp).coerceAtLeast(0.dp)

    fun clearAllInputFocus() {
        isEditingAddress = false
        focusManager.clearFocus(force = true)
        hostView.clearFocus()
        keyboardController?.hide()
    }

    // 仅在主页退到后台再返回时清除搜索栏焦点，保持网页行为默认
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

    val mainHandler = remember { Handler(Looper.getMainLooper()) }

    fun showToast(message: String) {
        val showAction = {
            activeToastRef.value?.cancel()
            activeToastRef.value = Toast.makeText(
                context.applicationContext,
                message,
                Toast.LENGTH_SHORT,
            ).also { it.show() }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            showAction()
        } else {
            mainHandler.post(showAction)
        }
    }

    val installPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) {
        val pending = pendingInstallRecord
        pendingInstallRecord = null
        if (pending != null && context.packageManager.canRequestPackageInstalls()) {
            downloadController.openDownloadedFile(
                context = context,
                record = pending,
                onMessage = ::showToast,
            )
        }
    }

    val matchedBookmark = if (!activeTab.isHomePage && activeTab.url.isNotBlank()) {
        bookmarks.firstOrNull { UrlUtils.isSamePage(it.url, activeTab.url) }
    } else {
        null
    }

    val latestTranslationProvider by rememberUpdatedState(translationProvider)
    val translationJobs = remember { mutableMapOf<String, Job>() }

    fun cancelTranslateTab(
        targetTab: com.miouu.browser.web.BrowserTab,
        restoreDom: Boolean = false,
    ) {
        translationJobs.remove(targetTab.id)?.cancel()
        targetTab.isTranslating = false
        targetTab.isTranslated = false
        if (restoreDom) {
            val webView = targetTab.webView
            if (!targetTab.isHomePage && webView != null) {
                coroutineScope.launch {
                    WebPageTranslator.restorePage(webView)
                }
            }
        }
    }

    fun startTranslateTab(targetTab: com.miouu.browser.web.BrowserTab, startEpoch: Int) {
        val targetEntry = targetTab.activeEntry ?: return
        val targetWebView = targetTab.webView ?: return
        if (targetTab.isHomePage || targetTab.isTranslating || targetTab.navigationEpoch != startEpoch) return

        translationJobs.remove(targetTab.id)?.cancel()
        val selectedProvider = latestTranslationProvider
        targetTab.isTranslating = true
        lateinit var job: Job
        job = coroutineScope.launch {
            try {
                val result = WebPageTranslator.translatePage(
                    webView = targetWebView,
                    provider = selectedProvider,
                    isStillValid = {
                        !targetTab.isHomePage &&
                            targetTab.navigationEpoch == startEpoch &&
                            targetTab.activeEntry === targetEntry &&
                            targetEntry.webView === targetWebView
                    },
                )
                if (targetTab.navigationEpoch == startEpoch && targetTab.activeEntry === targetEntry) {
                    targetTab.isTranslating = false
                    when (result) {
                        is TranslateResult.Success -> targetTab.isTranslated = true
                        TranslateResult.NothingToTranslate -> {
                            targetTab.isTranslated = false
                            targetTab.isForeignPage = false
                        }
                        else -> Unit
                    }
                }
            } finally {
                if (translationJobs[targetTab.id] === job) {
                    translationJobs.remove(targetTab.id)
                }
            }
        }
        translationJobs[targetTab.id] = job
    }

    DisposableEffect(tabManager) {
        tabManager.onAutoTranslateRequested = { tab, epoch ->
            startTranslateTab(tab, epoch)
        }
        tabManager.onCancelTranslateRequested = { tab ->
            cancelTranslateTab(tab, restoreDom = false)
        }
        onDispose {
            tabManager.onAutoTranslateRequested = null
            tabManager.onCancelTranslateRequested = null
            translationJobs.values.forEach { it.cancel() }
            translationJobs.clear()
        }
    }

    fun toggleTranslateActivePage() {
        val targetTab = activeTab
        if (targetTab.isHomePage || targetTab.activeEntry == null || targetTab.webView == null) return

        if (targetTab.isTranslating || targetTab.isTranslated) {
            tabManager.setAutoTranslateEnabled(targetTab.url, false)
            cancelTranslateTab(targetTab, restoreDom = true)
        } else {
            tabManager.setAutoTranslateEnabled(targetTab.url, true)
            startTranslateTab(targetTab, targetTab.navigationEpoch)
        }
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

        autoSyncJobRef.value?.cancel()

        val job = coroutineScope.launch {
            if (silent) {
                // 连续增删改书签时防抖，避免多个并发 PUT 乱序覆盖云端
                delay(800L)
            }
            syncMutex.withLock {
                if (!silent) isSyncingBookmarks = true
                try {
                    val latestConfig = syncConfig
                    if (!latestConfig.isConfigured) return@withLock
                    val latestBookmarks = storage.getBookmarks()
                    val now = System.currentTimeMillis()
                    val updatedAt = storage.getBookmarksUpdatedAt().takeIf { it > 0L } ?: now
                    when (val result = BookmarkSyncClient.pushBookmarks(latestConfig, latestBookmarks, updatedAt)) {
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
        }
        if (silent) {
            autoSyncJobRef.value = job
        }
    }

    fun pullBookmarksFromCloud() {
        val currentConfig = syncConfig
        if (!currentConfig.isConfigured) {
            showToast("请先配置同步地址和密钥")
            return
        }
        if (isSyncingBookmarks) return

        autoSyncJobRef.value?.cancel()
        coroutineScope.launch {
            syncMutex.withLock {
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
    }

    fun triggerAutoPushIfEnabled() {
        if (syncConfig.isConfigured && syncConfig.autoSync) {
            pushBookmarksToCloud(silent = true)
        }
    }

    LaunchedEffect(Unit) {
        val initialConfig = syncConfig
        if (initialConfig.isConfigured && initialConfig.autoSync) {
            syncMutex.withLock {
                val snapshotUpdatedAt = storage.getBookmarksUpdatedAt()
                val snapshotBookmarks = storage.getBookmarks()
                when (
                    val result = BookmarkSyncClient.smartSync(
                        config = initialConfig,
                        localBookmarks = snapshotBookmarks,
                        localUpdatedAt = snapshotUpdatedAt,
                    )
                ) {
                    is BookmarkSyncResult.Pulled -> {
                        val payload = result.payload
                        val hasCloudData = payload.updatedAt > 0L || payload.bookmarks.isNotEmpty()
                        // 仅当拉取期间本地未被用户修改时才覆盖，避免丢失刚做的编辑
                        if (hasCloudData && storage.getBookmarksUpdatedAt() == snapshotUpdatedAt) {
                            bookmarks = storage.replaceBookmarksFromCloud(
                                remoteBookmarks = payload.bookmarks,
                                remoteUpdatedAt = payload.updatedAt,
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
    }

    LaunchedEffect(toastEvents) {
        toastEvents.collect { msg ->
            showToast(msg)
        }
    }

    LaunchedEffect(downloadController) {
        downloadController.toastMessages.collect { msg ->
            showToast(msg)
        }
    }

    LaunchedEffect(openDownloadsEvents) {
        openDownloadsEvents.collect {
            tabManager.exitFullscreen()
            clearAllInputFocus()
            showMenuSheet = false
            activeOverlay = BrowserOverlay.Downloads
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

    val fullscreenView = tabManager.fullscreenView
    val isInFullscreen = fullscreenView != null

    LaunchedEffect(isInFullscreen) {
        if (isInFullscreen) {
            clearAllInputFocus()
            isEditingAddress = false
            showMenuSheet = false
            activeOverlay = BrowserOverlay.None
        }
    }

    val hasActiveOverlay = activeOverlay != BrowserOverlay.None
    val shouldInterceptBack =
        isInFullscreen ||
            showMenuSheet ||
            hasActiveOverlay ||
            isEditingAddress ||
            !activeTab.isHomePage

    BackHandler(enabled = shouldInterceptBack) {
        when {
            isInFullscreen -> tabManager.exitFullscreen()
            showMenuSheet -> showMenuSheet = false
            hasActiveOverlay -> activeOverlay = BrowserOverlay.None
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
            !hasActiveOverlay &&
            !isEditingAddress &&
            !isImeVisible &&
            !hiddenByScroll

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(BrowserColors.Background)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            LaunchedEffect(activeTab.id, activeTab.isHomePage) {
                if (snapNextPageTransition) {
                    androidx.compose.runtime.withFrameNanos { }
                    snapNextPageTransition = false
                }
            }

            AnimatedContent(
                targetState = activeTab.id to activeTab.isHomePage,
                transitionSpec = {
                    if (snapNextPageTransition) {
                        EnterTransition.None togetherWith ExitTransition.None
                    } else {
                        (fadeIn(tween(200, easing = FastOutSlowInEasing)) +
                            scaleIn(initialScale = 0.985f, animationSpec = tween(200, easing = FastOutSlowInEasing)))
                            .togetherWith(fadeOut(tween(140, easing = FastOutSlowInEasing)))
                    }
                },
                label = "page_transition",
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) { (tabId, isHomePage) ->
                val matchedTab = tabManager.tabs.firstOrNull { it.id == tabId }
                val tab = matchedTab ?: activeTab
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
                        onReorderBookmarks = { orderedIds ->
                            val previousIds = bookmarks.map { it.id }
                            val updated = storage.reorderBookmarks(orderedIds)
                            bookmarks = updated
                            if (updated.map { it.id } != previousIds) {
                                triggerAutoPushIfEnabled()
                            }
                        },
                        history = history,
                        isTraditionalBottomBar = bottomBarStyle == BottomBarStyle.TRADITIONAL,
                    )
                } else {
                    val isLiveWebTab = matchedTab != null && !matchedTab.isHomePage
                    val isEditingThisBar = isEditingAddress && isLiveWebTab && matchedTab.id == activeTab.id
                    val barSnapshot = remember { AddressBarSnapshot() }
                    var addressEditValue by remember(tab.id) { mutableStateOf(TextFieldValue("")) }
                    var hasEditedAddressInput by remember(tab.id) { mutableStateOf(false) }

                    LaunchedEffect(isEditingThisBar) {
                        if (!isEditingThisBar) {
                            hasEditedAddressInput = false
                        }
                    }

                    val addressSuggestions = rememberAddressSuggestions(
                        query = addressEditValue.text,
                        searchEngine = searchEngine,
                        bookmarks = bookmarks,
                        history = history,
                        enabled = isEditingThisBar && hasEditedAddressInput,
                    )

                    if (isLiveWebTab) {
                        val liveTitle = tab.addressBarTitle
                        if (liveTitle.isNotBlank() || tab.url.isBlank()) {
                            barSnapshot.title = liveTitle
                        }
                        barSnapshot.url = tab.url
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
                            isEditing = isEditingThisBar,
                            editValue = addressEditValue,
                            onEditValueChange = { newValue ->
                                if (isEditingThisBar && newValue.text != addressEditValue.text) {
                                    hasEditedAddressInput = true
                                }
                                addressEditValue = newValue
                            },
                            onStartEditing = {
                                hasEditedAddressInput = false
                                isEditingAddress = true
                            },
                            onStopEditing = {
                                hasEditedAddressInput = false
                                isEditingAddress = false
                            },
                            onRefreshClick = { tabManager.reloadOrStop(tab) },
                            onSubmit = { input ->
                                val targetUrl = UrlUtils.resolveInputToUrl(input, searchEngine)
                                if (targetUrl.isNotBlank()) {
                                    tabManager.loadUrl(tab, targetUrl)
                                }
                            },
                            showTranslateIndicator = isLiveWebTab &&
                                (tab.isForeignPage || tab.isTranslated || tab.isTranslating),
                            isTranslated = isLiveWebTab && tab.isTranslated,
                            isTranslating = isLiveWebTab && tab.isTranslating,
                            onTranslateClick = ::toggleTranslateActivePage,
                        )

                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .clipToBounds()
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
                                    pageVersion.let {
                                        if (isLiveWebTab && matchedTab.id == activeTab.id) {
                                            tabManager.syncTabWebViewsToContainer(
                                                tab = matchedTab,
                                                container = container,
                                                isActiveTab = true,
                                            )
                                        }
                                    }
                                },
                                onRelease = { container ->
                                    container.removeAllViews()
                                },
                                modifier = Modifier.fillMaxSize(),
                            )

                            if (isLiveWebTab && tab.id == activeTab.id) {
                                PullToRefreshIndicator(
                                    pullDistancePx = tabManager.pullRefreshDistancePx,
                                    thresholdPx = tabManager.pullRefreshThresholdPx,
                                    isDragging = tabManager.isPullRefreshDragging,
                                    triggerEpoch = tabManager.pullRefreshTriggerEpoch,
                                    modifier = Modifier.align(Alignment.TopCenter),
                                )
                            }

                            androidx.compose.animation.AnimatedVisibility(
                                visible = isEditingThisBar,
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
                                        ) {
                                            hasEditedAddressInput = false
                                            isEditingAddress = false
                                        }
                                ) {
                                    if (addressSuggestions.isNotEmpty()) {
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.TopCenter)
                                                .fillMaxWidth()
                                                .clickable(
                                                    interactionSource = remember { MutableInteractionSource() },
                                                    indication = null,
                                                ) {},
                                        ) {
                                            AddressSuggestionList(
                                                suggestions = addressSuggestions,
                                                query = addressEditValue.text,
                                                isCardStyle = false,
                                                onSuggestionClick = { suggestion ->
                                                    hasEditedAddressInput = false
                                                    isEditingAddress = false
                                                    val targetUrl = UrlUtils.resolveInputToUrl(
                                                        suggestion.submitValue,
                                                        searchEngine,
                                                    )
                                                    if (targetUrl.isNotBlank()) {
                                                        tabManager.loadUrl(tab, targetUrl)
                                                    }
                                                },
                                                onFillClick = { fillText ->
                                                    addressEditValue = TextFieldValue(
                                                        text = fillText,
                                                        selection = TextRange(fillText.length),
                                                    )
                                                    hasEditedAddressInput = true
                                                },
                                            )
                                        }
                                    }
                                }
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
                    tabCount = tabManager.currentModeTabCount,
                    onBackClick = { tabManager.goBack(activeTab) },
                    onForwardClick = { tabManager.goForward(activeTab) },
                    onNewTabClick = {
                        clearAllInputFocus()
                        tabManager.createNewTab(
                            switchToNew = true,
                            incognito = activeTab.isIncognito,
                        )
                    },
                    onTabsClick = {
                        tabManager.captureActiveTabThumbnail()
                        activeOverlay = BrowserOverlay.TabManager
                    },
                    onMenuClick = { showMenuSheet = true },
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
                tabCount = tabManager.currentModeTabCount,
                transparency = capsuleTransparency,
                onBackClick = { tabManager.goBack(activeTab) },
                onForwardClick = { tabManager.goForward(activeTab) },
                onNewTabClick = {
                    clearAllInputFocus()
                    tabManager.createNewTab(
                        switchToNew = true,
                        incognito = activeTab.isIncognito,
                    )
                },
                onTabsClick = {
                    tabManager.captureActiveTabThumbnail()
                    activeOverlay = BrowserOverlay.TabManager
                },
                onMenuClick = { showMenuSheet = true },
            )
        }

        AnimatedVisibility(
            visible = activeOverlay == BrowserOverlay.TabManager,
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
                onSelectTab = { tabId ->
                    if (tabId != tabManager.activeTabId) {
                        snapNextPageTransition = true
                    }
                    tabManager.switchToTab(tabId)
                },
                onCloseTab = { tabId ->
                    val closingTab = tabManager.tabs.firstOrNull { it.id == tabId }
                    val closingHomeTab = closingTab?.isHomePage == true
                    val closingIncognito = closingTab?.isIncognito == true
                    // 必须在 closeTab 前统计，避免删除最后一个标签页时 ensureFallbackTab() 自动补建主页导致误判
                    val isLastHomeInMode = closingHomeTab &&
                        tabManager.tabs.count { it.isHomePage && it.isIncognito == closingIncognito } == 1
                    tabManager.closeTab(tabId)
                    if (isLastHomeInMode) {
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
                        snapNextPageTransition = true
                        activeOverlay = BrowserOverlay.None
                    }
                },
                onNewTab = { incognito ->
                    snapNextPageTransition = true
                    tabManager.createNewTab(switchToNew = true, incognito = incognito)
                },
                onCloseAll = { incognito -> tabManager.closeAllTabs(incognito) },
                onDismiss = { activeOverlay = BrowserOverlay.None },
            )
        }

        AnimatedVisibility(
            visible = activeOverlay == BrowserOverlay.History,
            enter = fadeIn(tween(180, easing = FastOutSlowInEasing)),
            exit = fadeOut(tween(140, easing = FastOutSlowInEasing)),
            modifier = Modifier.fillMaxSize(),
        ) {
            HistoryScreen(
                history = history,
                onOpenUrl = { url ->
                    activeOverlay = BrowserOverlay.None
                    tabManager.loadUrl(activeTab, url)
                },
                onDeleteItem = { item ->
                    history = storage.removeHistoryItem(item.id)
                },
                onClearAll = {
                    history = storage.clearHistory()
                    tabManager.clearWebViewNavigationHistory()
                    showToast("已清除历史记录")
                },
                onDismiss = { activeOverlay = BrowserOverlay.None },
            )
        }

        AnimatedVisibility(
            visible = activeOverlay == BrowserOverlay.Downloads,
            enter = fadeIn(tween(180, easing = FastOutSlowInEasing)),
            exit = fadeOut(tween(140, easing = FastOutSlowInEasing)),
            modifier = Modifier.fillMaxSize(),
        ) {
            DownloadsScreen(
                downloads = downloads,
                onOpenFile = { record ->
                    downloadController.openDownloadedFile(
                        context = context,
                        record = record,
                        onMessage = ::showToast,
                        onRequestInstallPermission = { settingsIntent ->
                            pendingInstallRecord = record
                            runCatching {
                                installPermissionLauncher.launch(settingsIntent)
                            }.onFailure {
                                pendingInstallRecord = null
                                showToast("无法打开安装未知应用权限设置，请在系统设置中手动开启")
                            }
                        },
                    )
                },
                getPauseWarningMessage = { record ->
                    downloadController.getPauseWarningMessage(record)
                },
                onPauseDownload = { record ->
                    downloadController.pauseDownload(record.recordId)
                },
                onResumeDownload = { record ->
                    downloadController.resumeDownload(record.recordId)
                },
                onCancelDownload = { record ->
                    downloadController.cancelDownload(record.recordId)
                },
                onRedownload = { record ->
                    downloadController.redownload(record.recordId)
                },
                onRenameDownload = { record, newName ->
                    downloadController.renameRecord(record.recordId, newName)
                },
                onDeleteDownload = { record ->
                    downloadController.deleteRecord(record.recordId)
                },
                onDismiss = { activeOverlay = BrowserOverlay.None },
            )
        }

        AnimatedVisibility(
            visible = activeOverlay == BrowserOverlay.Settings,
            enter = fadeIn(tween(180, easing = FastOutSlowInEasing)),
            exit = fadeOut(tween(140, easing = FastOutSlowInEasing)),
            modifier = Modifier.fillMaxSize(),
        ) {
            SettingsScreen(
                bottomBarStyle = bottomBarStyle,
                autoHideCapsuleOnScroll = autoHideCapsuleOnScroll,
                capsuleTransparency = capsuleTransparency,
                translationProvider = translationProvider,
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
                },
                onCapsuleTransparencyChangeFinished = {
                    storage.saveCapsuleTransparency(capsuleTransparency)
                },
                onTranslationProviderChange = { provider ->
                    translationProvider = provider
                    storage.saveTranslationProvider(provider)
                    showToast("已切换翻译接口为 ${provider.displayName}")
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
                    autoSyncJobRef.value?.cancel()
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
                onDismiss = { activeOverlay = BrowserOverlay.None },
            )
        }

        val downloadToastBottomPadding = if (showFloatingCapsule || showTraditionalBar) {
            navBarBottom + 78.dp
        } else {
            navBarBottom + 24.dp
        }

        DownloadFeedbackHost(
            downloadController = downloadController,
            onOpenDownloads = {
                clearAllInputFocus()
                showMenuSheet = false
                activeOverlay = BrowserOverlay.Downloads
            },
            bannerEnabled = activeOverlay != BrowserOverlay.Downloads,
            bannerModifier = Modifier
                .align(Alignment.BottomCenter)
                .imePadding()
                .padding(bottom = downloadToastBottomPadding),
        )

        if (fullscreenView != null) {
            AndroidView(
                factory = { ctx ->
                    FrameLayout(ctx).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT,
                        )
                        setBackgroundColor(android.graphics.Color.BLACK)
                        keepScreenOn = true
                        isClickable = true
                        isFocusable = true
                        isFocusableInTouchMode = true
                    }
                },
                update = { container ->
                    if (fullscreenView.parent !== container) {
                        (fullscreenView.parent as? ViewGroup)?.removeView(fullscreenView)
                        container.removeAllViews()
                        container.addView(
                            fullscreenView,
                            FrameLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT,
                            ),
                        )
                    }
                    fullscreenView.requestFocus()
                },
                onRelease = { container ->
                    container.removeAllViews()
                },
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black),
            )
        }
    }

    if (showMenuSheet) {
        val currentUrl = activeTab.url

        BrowserMenuSheet(
            isOnWebPage = !activeTab.isHomePage && currentUrl.isNotBlank(),
            isBookmarked = matchedBookmark != null,
            isDesktopMode = activeTab.isDesktopMode,
            isTranslated = activeTab.isTranslated,
            isTranslating = activeTab.isTranslating,
            onDismiss = { showMenuSheet = false },
            onGoHome = { tabManager.navigateHome(activeTab) },
            onOpenHistory = {
                clearAllInputFocus()
                activeOverlay = BrowserOverlay.History
            },
            onOpenDownloads = {
                clearAllInputFocus()
                activeOverlay = BrowserOverlay.Downloads
            },
            onOpenSettings = {
                clearAllInputFocus()
                activeOverlay = BrowserOverlay.Settings
            },
            onToggleBookmark = ::openQuickBookmarkEditor,
            onToggleDesktopMode = { tabManager.toggleDesktopMode(activeTab) },
            onTranslatePage = ::toggleTranslateActivePage,
            onExitApp = onExitApp,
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

    contextMenuRequest?.let { req ->
        WebContextMenuDialog(
            request = req,
            isCustomTab = false,
            onDismiss = { tabManager.dismissContextMenu() },
            onOpenLinkInNewTab = { url ->
                tabManager.createNewTab(
                    initialUrl = url,
                    switchToNew = true,
                    incognito = activeTab.isIncognito,
                )
            },
            onOpenLinkInBackgroundTab = { url ->
                tabManager.createNewTab(
                    initialUrl = url,
                    switchToNew = false,
                    incognito = activeTab.isIncognito,
                )
                showToast("已在后台新标签页打开")
            },
            onCopyLink = { url ->
                WebContextMenuHelper.copyUrlToClipboard(
                    context = context,
                    url = url,
                    onMessage = ::showToast,
                )
            },
            onShareLink = { url, title ->
                WebContextMenuHelper.shareUrl(
                    context = context,
                    url = url,
                    title = title,
                    onMessage = ::showToast,
                )
            },
            onPreviewImage = { target ->
                previewImageRequest = target
            },
            onSaveImage = { imageUrl, ua ->
                WebViewNavigationHelper.startDownload(
                    context = context,
                    url = imageUrl,
                    userAgent = ua,
                    contentDisposition = null,
                    mimetype = WebContextMenuHelper.guessImageMimeType(imageUrl),
                    onMessage = ::showToast,
                )
            },
            onOpenImageInNewTab = { imageUrl ->
                tabManager.createNewTab(
                    initialUrl = imageUrl,
                    switchToNew = true,
                    incognito = activeTab.isIncognito,
                )
            },
            onCopyImageUrl = { imageUrl ->
                WebContextMenuHelper.copyUrlToClipboard(
                    context = context,
                    url = imageUrl,
                    label = "Image URL",
                    successMessage = "已复制图片链接",
                    onMessage = ::showToast,
                )
            },
            onShareImageUrl = { imageUrl ->
                WebContextMenuHelper.shareUrl(
                    context = context,
                    url = imageUrl,
                    onMessage = ::showToast,
                )
            },
        )
    }

    previewImageRequest?.let { req ->
        ImagePreviewDialog(
            request = req,
            onDismiss = { previewImageRequest = null },
            onSaveImage = { imageUrl, ua ->
                WebViewNavigationHelper.startDownload(
                    context = context,
                    url = imageUrl,
                    userAgent = ua,
                    contentDisposition = null,
                    mimetype = WebContextMenuHelper.guessImageMimeType(imageUrl),
                    onMessage = ::showToast,
                )
            },
            onCopyUrl = { imageUrl ->
                WebContextMenuHelper.copyUrlToClipboard(
                    context = context,
                    url = imageUrl,
                    label = "Image URL",
                    successMessage = "已复制图片链接",
                    onMessage = ::showToast,
                )
            },
        )
    }
}
