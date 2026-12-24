package com.miouu.browser

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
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
                    val current = tabManager.activeTab
                    if (!forceNewTab && current.isHomePage && !current.isIncognito) {
                        tabManager.loadUrl(current, url)
                    } else {
                        tabManager.createNewTab(
                            initialUrl = url,
                            switchToNew = true,
                            // 外部链接始终在普通模式下打开，避免误入无痕标签页
                            incognito = false,
                        )
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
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
        tabManager.onHostPause()
        super.onPause()
    }

    override fun onStop() {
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
