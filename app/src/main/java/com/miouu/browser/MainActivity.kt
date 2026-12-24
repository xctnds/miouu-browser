package com.miouu.browser

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.os.SystemClock
import android.webkit.CookieManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.miouu.browser.customtab.CustomTabActivity
import com.miouu.browser.data.BrowserStorage
import com.miouu.browser.download.BrowserDownloadController
import com.miouu.browser.ui.BrowserApp
import com.miouu.browser.ui.FaviconCapturedEvent
import com.miouu.browser.ui.HistoryRecordEvent
import com.miouu.browser.ui.theme.BrowserTheme
import com.miouu.browser.util.UrlUtils
import com.miouu.browser.web.BrowserTabManager
import com.miouu.browser.web.BrowserViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch

/**
 * 轻量级记录 [MainActivity] 前台状态，用于区分「浏览器内点击剪贴板/系统菜单打开链接」与「外部应用打开链接」。
 */
internal object BrowserForegroundState {
    private const val RECENT_PAUSE_WINDOW_MS = 3_000L

    @Volatile
    private var startedCount = 0

    @Volatile
    private var resumedCount = 0

    @Volatile
    private var lastPauseElapsedMs = 0L

    fun onMainStarted() {
        startedCount++
    }

    fun onMainStopped() {
        startedCount = (startedCount - 1).coerceAtLeast(0)
    }

    fun onMainResumed() {
        resumedCount++
    }

    fun onMainPaused() {
        resumedCount = (resumedCount - 1).coerceAtLeast(0)
        lastPauseElapsedMs = SystemClock.elapsedRealtime()
    }

    fun isMainInForeground(): Boolean {
        if (resumedCount > 0) return true
        if (startedCount > 0) {
            val elapsed = SystemClock.elapsedRealtime() - lastPauseElapsedMs
            return elapsed in 0..RECENT_PAUSE_WINDOW_MS
        }
        return false
    }
}

class MainActivity : ComponentActivity() {

    private lateinit var storage: BrowserStorage
    private lateinit var browserViewModel: BrowserViewModel
    private lateinit var tabManager: BrowserTabManager
    private lateinit var downloadController: BrowserDownloadController
    private val toastEvents = MutableSharedFlow<String>(extraBufferCapacity = 8)
    private val faviconEvents = MutableSharedFlow<FaviconCapturedEvent>(extraBufferCapacity = 16)
    private val historyEvents = MutableSharedFlow<HistoryRecordEvent>(extraBufferCapacity = 32)
    private val openDownloadsChannel = Channel<Unit>(Channel.CONFLATED)
    private val openDownloadsEvents = openDownloadsChannel.receiveAsFlow()

    private val hostDelegate = BrowserActivityHostDelegate(
        activity = this,
        onMessage = { message -> toastEvents.tryEmit(message) },
        onNotificationPermissionGranted = {
            if (::downloadController.isInitialized) {
                downloadController.onNotificationPermissionGranted()
            }
        },
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
        )
        window.isNavigationBarContrastEnforced = false

        runCatching { CookieManager.getInstance().setAcceptCookie(true) }

        storage = BrowserStorage(applicationContext)
        downloadController = BrowserDownloadController.getInstance(applicationContext)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                downloadController.notificationPermissionRequests.collect {
                    hostDelegate.requestNotificationPermissionIfNeeded()
                }
            }
        }
        browserViewModel = ViewModelProvider(
            this,
            BrowserViewModel.factory(application),
        )[BrowserViewModel::class.java]
        tabManager = browserViewModel.tabManager
        tabManager.attachHost(
            activityContext = this,
            onMessage = { message -> toastEvents.tryEmit(message) },
            onFaviconCaptured = { sourceBookmarkId, pageUrl, iconPath, isIncognito ->
                faviconEvents.tryEmit(
                    FaviconCapturedEvent(
                        sourceBookmarkId = sourceBookmarkId,
                        pageUrl = pageUrl,
                        iconPath = iconPath,
                        isIncognito = isIncognito,
                    )
                )
            },
            onHistoryRecorded = { title, pageUrl, iconPath ->
                historyEvents.tryEmit(
                    HistoryRecordEvent(
                        title = title,
                        url = pageUrl,
                        iconPath = iconPath,
                    )
                )
            },
            onFileChooserRequest = hostDelegate::launchFileChooser,
            onRequestLocalNetworkPermission = hostDelegate::requestLocalNetworkPermission,
            onFullscreenChanged = { isFullscreen, webView ->
                if (isFullscreen) {
                    hostDelegate.enterFullscreenWindow(webView)
                } else {
                    hostDelegate.exitFullscreenWindow()
                }
            },
        )

        handleIncomingIntent(intent)

        setContent {
            BrowserTheme {
                BrowserApp(
                    tabManager = tabManager,
                    storage = storage,
                    downloadController = downloadController,
                    toastEvents = toastEvents,
                    faviconEvents = faviconEvents,
                    historyEvents = historyEvents,
                    openDownloadsEvents = openDownloadsEvents,
                    onExitApp = {
                        browserViewModel.exitAndClearCache()
                        finishAndRemoveTask()
                    },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        when (intent?.action) {
            BrowserDownloadController.ACTION_OPEN_DOWNLOAD_MANAGER -> {
                if (tabManager.isInFullscreen) {
                    tabManager.exitFullscreen()
                }
                openDownloadsChannel.trySend(Unit)
            }

            Intent.ACTION_VIEW -> {
                val url = intent.dataString?.trim().orEmpty()
                if (UrlUtils.isHttpOrHttpsUrl(url)) {
                    if (tabManager.isInFullscreen) {
                        tabManager.exitFullscreen()
                    }
                    val forceNewTab = intent.getBooleanExtra(CustomTabActivity.EXTRA_FORCE_NEW_TAB, false)
                    val preserveCurrentMode =
                        intent.getBooleanExtra(CustomTabActivity.EXTRA_PRESERVE_CURRENT_MODE, false)
                    val current = tabManager.activeTab
                    if (!forceNewTab && current.isHomePage && !current.isIncognito) {
                        tabManager.loadUrl(current, url)
                    } else {
                        tabManager.createNewTab(
                            initialUrl = url,
                            switchToNew = true,
                            // 外部链接默认普通模式；浏览器内部转发保留当前普通/无痕模式
                            incognito = if (preserveCurrentMode) current.isIncognito else false,
                        )
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        BrowserForegroundState.onMainStarted()
    }

    override fun onResume() {
        super.onResume()
        BrowserForegroundState.onMainResumed()
        tabManager.onHostResume()
        hostDelegate.syncFullscreenSystemBarsIfNeeded()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            hostDelegate.syncFullscreenSystemBarsIfNeeded()
        }
    }

    override fun onPause() {
        BrowserForegroundState.onMainPaused()
        tabManager.onHostPause()
        super.onPause()
    }

    override fun onStop() {
        BrowserForegroundState.onMainStopped()
        tabManager.onHostStop()
        super.onStop()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (::tabManager.isInitialized) {
            tabManager.onTrimMemory(level)
        }
    }

    override fun onDestroy() {
        hostDelegate.onDestroy()
        if (::tabManager.isInitialized) {
            tabManager.detachHost()
        }
        if (isFinishing && !isChangingConfigurations && ::browserViewModel.isInitialized) {
            browserViewModel.exitAndClearCache()
        }
        super.onDestroy()
    }
}
