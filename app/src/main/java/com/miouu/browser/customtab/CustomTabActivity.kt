package com.miouu.browser.customtab

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.browser.customtabs.CustomTabsIntent
import androidx.core.graphics.ColorUtils
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.miouu.browser.BrowserActivityHostDelegate
import com.miouu.browser.BrowserForegroundState
import com.miouu.browser.MainActivity
import com.miouu.browser.R
import com.miouu.browser.download.BrowserDownloadController
import com.miouu.browser.ui.components.DownloadFeedbackHost
import com.miouu.browser.ui.components.ImagePreviewDialog
import com.miouu.browser.ui.components.WebContextMenuDialog
import com.miouu.browser.ui.theme.BrowserColors
import com.miouu.browser.ui.theme.BrowserIcons
import com.miouu.browser.ui.theme.BrowserTheme
import com.miouu.browser.util.LocalNetworkPermissionHelper
import com.miouu.browser.util.UrlUtils
import com.miouu.browser.web.WebContextMenuHelper
import com.miouu.browser.web.WebContextMenuRequest
import com.miouu.browser.web.WebViewConfigHelper
import com.miouu.browser.web.WebViewNavigationHelper
import kotlinx.coroutines.launch

/**
 * Lightweight browser activity for Custom Tabs and external http/https VIEW intents.
 * Runs in the caller's task stack (when launched without NEW_TASK) or a separate affinity task
 * so opening a link from another app does not bring up the full browser UI unless the user
 * explicitly selects "在浏览器中打开" from the top menu.
 */
class CustomTabActivity : ComponentActivity() {

    private var webView: WebView? = null
    private var defaultUserAgent: String? = null
    private var customFullscreenView by mutableStateOf<View?>(null)
    private var customFullscreenCallback: WebChromeClient.CustomViewCallback? = null
    private var lastPromptedLocalNetworkUrl: String? = null
    private var lastKnownUrl: String = ""
    private var webViewGeneration by mutableStateOf(0)
    private var contextMenuRequest by mutableStateOf<WebContextMenuRequest?>(null)
    private var imagePreviewRequest by mutableStateOf<WebContextMenuRequest?>(null)
    private lateinit var downloadController: BrowserDownloadController

    private val hostDelegate = BrowserActivityHostDelegate(
        activity = this,
        onMessage = { showToast(it) },
        onNotificationPermissionGranted = {
            if (::downloadController.isInitialized) {
                downloadController.onNotificationPermissionGranted()
            }
        },
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val config = CustomTabConfig.fromIntent(intent)
        if (config == null) {
            finish()
            return
        }

        if (shouldRedirectToMainBrowser(intent)) {
            overrideActivityTransition(OVERRIDE_TRANSITION_OPEN, 0, 0)
            redirectToMainBrowser(config.initialUrl)
            return
        }

        val resolvedToolbarColor = config.toolbarColor?.let {
            AndroidColor.rgb(
                AndroidColor.red(it),
                AndroidColor.green(it),
                AndroidColor.blue(it),
            )
        } ?: BrowserColors.Background.toArgb()

        val isDarkToolbar = ColorUtils.calculateLuminance(resolvedToolbarColor) < 0.5

        enableEdgeToEdge(
            statusBarStyle = if (isDarkToolbar) {
                SystemBarStyle.dark(AndroidColor.TRANSPARENT)
            } else {
                SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
            },
            navigationBarStyle = SystemBarStyle.light(
                AndroidColor.TRANSPARENT,
                AndroidColor.TRANSPARENT,
            ),
        )
        window.isNavigationBarContrastEnforced = false

        val appName = getString(R.string.app_name)

        downloadController = BrowserDownloadController.getInstance(applicationContext)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                launch {
                    downloadController.notificationPermissionRequests.collect {
                        hostDelegate.requestNotificationPermissionIfNeeded()
                    }
                }
                launch {
                    downloadController.toastMessages.collect { message ->
                        showToast(message)
                    }
                }
            }
        }

        setContent {
            BrowserTheme {
                Box(modifier = Modifier.fillMaxSize()) {
                    CustomTabScreen(
                        config = config,
                        toolbarColor = Color(resolvedToolbarColor),
                        isDarkToolbar = isDarkToolbar,
                        appName = appName,
                        fullscreenView = customFullscreenView,
                        webViewGeneration = webViewGeneration,
                        onExitFullscreen = { exitFullscreen() },
                        onCreateWebView = { initialDesktopMode, onStateTransform ->
                            val targetUrl = lastKnownUrl.ifBlank { config.initialUrl }
                            createConfiguredWebView(
                                initialUrl = targetUrl,
                                initialDesktopMode = initialDesktopMode,
                                onStateTransform = onStateTransform,
                            )
                        },
                        onReloadRequest = { targetUrl ->
                            reloadWebView(targetUrl)
                        },
                        onToggleDesktopMode = { enableDesktop ->
                            applyDesktopMode(enableDesktop)
                        },
                        onCopyUrl = { url -> copyUrlToClipboard(url) },
                        onShareUrl = { url, title -> shareUrl(url, title) },
                        onOpenInBrowser = { url -> openInFullBrowser(url) },
                        onInvokeCustomMenuItem = { item, url -> invokeCustomMenuItem(item, url) },
                        onClose = { closeCustomTab() },
                    )

                    DownloadFeedbackHost(
                        downloadController = downloadController,
                        onOpenDownloads = {
                            runCatching {
                                startActivity(
                                    BrowserDownloadController.buildOpenDownloadsIntent(this@CustomTabActivity),
                                )
                            }
                        },
                        bannerModifier = Modifier
                            .align(Alignment.BottomCenter)
                            .navigationBarsPadding()
                            .imePadding()
                            .padding(bottom = 24.dp),
                    )

                    contextMenuRequest?.let { req ->
                        WebContextMenuDialog(
                            request = req,
                            isCustomTab = true,
                            onDismiss = { contextMenuRequest = null },
                            onOpenLinkInNewTab = { url -> openUrlInMainNewTab(url) },
                            onCopyLink = { url -> copyUrlToClipboard(url) },
                            onShareLink = { url, title -> shareUrl(url, title.orEmpty()) },
                            onPreviewImage = { target -> imagePreviewRequest = target },
                            onSaveImage = { imageUrl, ua ->
                                saveImageViaDownloadManager(imageUrl, ua)
                            },
                            onOpenImageInNewTab = { imageUrl -> openUrlInMainNewTab(imageUrl) },
                            onCopyImageUrl = { imageUrl ->
                                WebContextMenuHelper.copyUrlToClipboard(
                                    context = this@CustomTabActivity,
                                    url = imageUrl,
                                    label = "Image URL",
                                    successMessage = "已复制图片链接",
                                    onMessage = ::showToast,
                                )
                            },
                            onShareImageUrl = { imageUrl -> shareUrl(imageUrl, "") },
                        )
                    }

                    imagePreviewRequest?.let { req ->
                        ImagePreviewDialog(
                            request = req,
                            onDismiss = { imagePreviewRequest = null },
                            onSaveImage = { imageUrl, ua ->
                                saveImageViaDownloadManager(imageUrl, ua)
                            },
                            onCopyUrl = { imageUrl ->
                                WebContextMenuHelper.copyUrlToClipboard(
                                    context = this@CustomTabActivity,
                                    url = imageUrl,
                                    label = "Image URL",
                                    successMessage = "已复制图片链接",
                                    onMessage = ::showToast,
                                )
                            },
                        )
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val nextUrl = CustomTabConfig.fromIntent(intent)?.initialUrl ?: return
        if (shouldRedirectToMainBrowser(intent)) {
            redirectToMainBrowser(nextUrl)
            return
        }
        lastPromptedLocalNetworkUrl = null
        val view = webView ?: return
        loadUrlWithLocalNetworkCheck(view, nextUrl)
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createConfiguredWebView(
        initialUrl: String,
        initialDesktopMode: Boolean,
        onStateTransform: ((CustomTabPageState) -> CustomTabPageState) -> Unit,
    ): WebView {
        val view = WebView(this).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
            setBackgroundColor(AndroidColor.WHITE)
            isVerticalScrollBarEnabled = true
            isHorizontalScrollBarEnabled = false
            overScrollMode = WebView.OVER_SCROLL_IF_CONTENT_SCROLLS

            if (defaultUserAgent == null) {
                defaultUserAgent = settings.userAgentString
            }
            WebViewConfigHelper.applyCommonSettings(
                webView = this,
                isDesktopMode = initialDesktopMode,
                defaultUserAgent = defaultUserAgent,
            )

            runCatching {
                val cookieManager = CookieManager.getInstance()
                cookieManager.setAcceptCookie(true)
                cookieManager.setAcceptThirdPartyCookies(this, true)
            }

            setDownloadListener { url, userAgent, contentDisposition, mimetype, _ ->
                WebViewNavigationHelper.startDownload(
                    context = this@CustomTabActivity,
                    url = url,
                    userAgent = userAgent,
                    contentDisposition = contentDisposition,
                    mimetype = mimetype,
                    onMessage = { showToast(it) },
                )
            }

            WebContextMenuHelper.attachLongClickListener(this) { req ->
                contextMenuRequest = req
            }

            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(
                    view: WebView?,
                    request: WebResourceRequest?,
                ): Boolean {
                    val targetUrl = request?.url?.toString().orEmpty()
                    if (targetUrl.isBlank()) return false
                    if (UrlUtils.isWebUrl(targetUrl)) {
                        return false
                    }
                    return WebViewNavigationHelper.handleExternalScheme(
                        context = this@CustomTabActivity,
                        urlString = targetUrl,
                        view = view,
                        onMessage = { showToast(it) },
                    )
                }

                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                    super.onPageStarted(view, url, favicon)
                    if (!url.isNullOrBlank() && !url.equals("about:blank", ignoreCase = true)) {
                        lastKnownUrl = url
                    }
                    onStateTransform { prev ->
                        prev.copy(
                            url = url ?: prev.url,
                            isLoading = true,
                            progress = 5,
                            canGoBack = view?.canGoBack() ?: prev.canGoBack,
                            canGoForward = view?.canGoForward() ?: prev.canGoForward,
                        )
                    }
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    if (!url.isNullOrBlank() && !url.equals("about:blank", ignoreCase = true)) {
                        lastKnownUrl = url
                    }
                    onStateTransform { prev ->
                        prev.copy(
                            url = url ?: prev.url,
                            title = view?.title?.takeIf { it.isNotBlank() } ?: prev.title,
                            isLoading = false,
                            progress = 100,
                            canGoBack = view?.canGoBack() ?: prev.canGoBack,
                            canGoForward = view?.canGoForward() ?: prev.canGoForward,
                        )
                    }
                }

                override fun doUpdateVisitedHistory(
                    view: WebView?,
                    url: String?,
                    isReload: Boolean,
                ) {
                    super.doUpdateVisitedHistory(view, url, isReload)
                    if (!url.isNullOrBlank() && !url.equals("about:blank", ignoreCase = true)) {
                        lastKnownUrl = url
                    }
                    onStateTransform { prev ->
                        prev.copy(
                            url = url ?: prev.url,
                            canGoBack = view?.canGoBack() ?: prev.canGoBack,
                            canGoForward = view?.canGoForward() ?: prev.canGoForward,
                        )
                    }
                }

                override fun onReceivedError(
                    view: WebView?,
                    request: WebResourceRequest?,
                    error: WebResourceError?,
                ) {
                    super.onReceivedError(view, request, error)
                    if (view !== webView || request?.isForMainFrame != true) return
                    val failingUrl = request.url?.toString().orEmpty()
                    if (failingUrl.isBlank() || failingUrl == lastPromptedLocalNetworkUrl) return
                    if (LocalNetworkPermissionHelper.needsLocalNetworkPermission(this@CustomTabActivity) &&
                        LocalNetworkPermissionHelper.isPossibleLocalNetworkError(
                            context = this@CustomTabActivity,
                            url = failingUrl,
                            description = error?.description,
                        )
                    ) {
                        lastPromptedLocalNetworkUrl = failingUrl
                        hostDelegate.requestLocalNetworkPermission { granted ->
                            if (granted && view === webView) {
                                view?.loadUrl(failingUrl)
                            }
                        }
                    }
                }

                override fun onRenderProcessGone(
                    view: WebView?,
                    detail: RenderProcessGoneDetail?,
                ): Boolean {
                    if (view != null && view === webView) {
                        exitFullscreen(notifyWebView = false)
                        WebViewConfigHelper.safeDestroyWebView(view, isRenderProcessGone = true)
                        webView = null
                        if (!isFinishing && !isDestroyed && lastKnownUrl.isNotBlank()) {
                            showToast("页面渲染进程已重启，正在恢复页面")
                            webViewGeneration++
                        } else {
                            showToast("页面渲染异常，已自动关闭")
                            closeCustomTab()
                        }
                    }
                    // 始终返回 true，避免系统直接终止整个应用进程
                    return true
                }
            }

            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                    super.onProgressChanged(view, newProgress)
                    onStateTransform { prev ->
                        prev.copy(
                            progress = newProgress,
                            isLoading = newProgress in 1..99,
                            canGoBack = view?.canGoBack() ?: prev.canGoBack,
                            canGoForward = view?.canGoForward() ?: prev.canGoForward,
                        )
                    }
                }

                override fun onReceivedTitle(view: WebView?, title: String?) {
                    super.onReceivedTitle(view, title)
                    if (!title.isNullOrBlank()) {
                        onStateTransform { prev -> prev.copy(title = title) }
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
                    hostDelegate.launchFileChooser(filePathCallback, acceptTypes, allowMultiple)
                    return true
                }

                override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                    if (view == null) {
                        runCatching { callback?.onCustomViewHidden() }
                        return
                    }
                    val currentView = customFullscreenView
                    if (currentView != null) {
                        if (currentView === view) {
                            customFullscreenCallback = callback
                            return
                        }
                        exitFullscreen(notifyWebView = true)
                    }
                    customFullscreenView = view
                    customFullscreenCallback = callback
                    hostDelegate.enterFullscreenWindow(webView)
                }

                override fun onHideCustomView() {
                    exitFullscreen(notifyWebView = false)
                }
            }

            post {
                if (webView !== this || isFinishing || isDestroyed) return@post
                loadUrlWithLocalNetworkCheck(this, initialUrl)
            }
        }

        webView = view
        return view
    }

    private fun loadUrlWithLocalNetworkCheck(view: WebView, targetUrl: String) {
        if (UrlUtils.isLocalNetworkUrl(targetUrl) &&
            LocalNetworkPermissionHelper.needsLocalNetworkPermission(this)
        ) {
            hostDelegate.requestLocalNetworkPermission { _ ->
                if (webView === view && !isFinishing && !isDestroyed) {
                    view.loadUrl(targetUrl)
                }
            }
        } else {
            view.loadUrl(targetUrl)
        }
    }

    private fun reloadWebView(currentUrl: String) {
        val view = webView ?: return
        lastPromptedLocalNetworkUrl = null
        if (UrlUtils.isLocalNetworkUrl(currentUrl) &&
            LocalNetworkPermissionHelper.needsLocalNetworkPermission(this)
        ) {
            hostDelegate.requestLocalNetworkPermission { _ ->
                if (webView === view && !isFinishing && !isDestroyed) {
                    view.reload()
                }
            }
        } else {
            view.reload()
        }
    }

    private fun applyDesktopMode(enableDesktop: Boolean) {
        val currentWebView = webView ?: return
        val baseUa = defaultUserAgent ?: currentWebView.settings.userAgentString
        currentWebView.settings.userAgentString = if (enableDesktop) {
            WebViewConfigHelper.DESKTOP_USER_AGENT
        } else {
            baseUa
        }
        currentWebView.settings.useWideViewPort = true
        currentWebView.settings.loadWithOverviewMode = true
        currentWebView.reload()
    }

    private fun exitFullscreen(notifyWebView: Boolean = true) {
        val view = customFullscreenView
        val callback = customFullscreenCallback
        if (view == null && callback == null) return
        // 先清空状态并移除视图，防止 Chromium 同步回调 onHideCustomView() 引发重入
        customFullscreenView = null
        customFullscreenCallback = null
        (view?.parent as? ViewGroup)?.removeView(view)
        if (notifyWebView) {
            runCatching { callback?.onCustomViewHidden() }
        }
        hostDelegate.exitFullscreenWindow()
    }

    private fun shouldRedirectToMainBrowser(intent: Intent?): Boolean {
        if (intent == null) return false
        // 明确携带 CustomTabsSession 的请求属于外部应用的 Custom Tab 调用
        if (intent.hasExtra(CustomTabsIntent.EXTRA_SESSION)) return false

        // 显式由浏览器自身发起（如网页选中链接文本点击“打开”）
        if (callingPackage == packageName) return true
        val refHost = referrer
            ?.takeIf { it.scheme.equals("android-app", ignoreCase = true) }
            ?.host
        if (refHost == packageName) return true

        // 浏览器正在前台（或刚切出不久），且由系统剪贴板/系统 UI/输入法/无明确第三方来源发起
        if (BrowserForegroundState.isMainInForeground()) {
            val defaultImePkg = getDefaultImePackageName()
            if (refHost.isNullOrBlank() ||
                refHost == "android" ||
                refHost == "com.android.systemui" ||
                refHost.contains("clipboard", ignoreCase = true) ||
                (!defaultImePkg.isNullOrBlank() && refHost == defaultImePkg)
            ) {
                return true
            }
        }
        return false
    }

    private fun getDefaultImePackageName(): String? {
        return runCatching {
            Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
                ?.substringBefore('/')
                ?.takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    private fun redirectToMainBrowser(url: String) {
        val mainIntent = Intent(this, MainActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            data = url.toUri()
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            putExtra(EXTRA_FORCE_NEW_TAB, true)
            putExtra(EXTRA_PRESERVE_CURRENT_MODE, true)
        }
        startActivity(mainIntent)
        closeCustomTab()
        overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
    }

    private fun openUrlInMainNewTab(url: String) {
        val targetUrl = url.takeIf { UrlUtils.isHttpOrHttpsUrl(it) } ?: run {
            showToast("当前链接无法在浏览器中打开")
            return
        }
        val mainIntent = Intent(this, MainActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            data = targetUrl.toUri()
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            putExtra(EXTRA_FORCE_NEW_TAB, true)
        }
        startActivity(mainIntent)
    }

    private fun saveImageViaDownloadManager(imageUrl: String, userAgent: String?) {
        WebViewNavigationHelper.startDownload(
            context = this,
            url = imageUrl,
            userAgent = userAgent,
            contentDisposition = null,
            mimetype = WebContextMenuHelper.guessImageMimeType(imageUrl),
            onMessage = ::showToast,
        )
    }

    private fun openInFullBrowser(url: String) {
        val targetUrl = url.takeIf { UrlUtils.isHttpOrHttpsUrl(it) } ?: run {
            showToast("当前页面链接无法在浏览器中打开")
            return
        }
        val mainIntent = Intent(this, MainActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            data = targetUrl.toUri()
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        startActivity(mainIntent)
        closeCustomTab()
    }

    private fun copyUrlToClipboard(url: String) {
        WebContextMenuHelper.copyUrlToClipboard(
            context = this,
            url = url,
            onMessage = ::showToast,
        )
    }

    private fun shareUrl(url: String, title: String) {
        WebContextMenuHelper.shareUrl(
            context = this,
            url = url,
            title = title,
            onMessage = ::showToast,
        )
    }

    private fun invokeCustomMenuItem(item: CustomTabMenuItem, currentUrl: String) {
        val fillInIntent = Intent().apply {
            if (currentUrl.isNotBlank()) {
                data = currentUrl.toUri()
            }
        }
        runCatching {
            item.pendingIntent.send(this, 0, fillInIntent)
        }.onFailure {
            showToast("操作执行失败")
        }
    }

    private fun closeCustomTab() {
        if (isTaskRoot) {
            finishAndRemoveTask()
        } else {
            finish()
        }
    }

    private fun showToast(message: String) {
        runOnUiThread {
            Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
        }
    }

    override fun onResume() {
        super.onResume()
        webView?.let { wv ->
            runCatching { wv.resumeTimers() }
            runCatching { wv.onResume() }
            wv.invalidate()
            wv.postInvalidateOnAnimation()
        }
        hostDelegate.syncFullscreenSystemBarsIfNeeded()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            hostDelegate.syncFullscreenSystemBarsIfNeeded()
        }
    }

    override fun onPause() {
        runCatching { CookieManager.getInstance().flush() }
        webView?.let { wv ->
            runCatching { wv.onPause() }
        }
        super.onPause()
    }

    override fun onDestroy() {
        exitFullscreen()
        hostDelegate.onDestroy()
        webView?.let { WebViewConfigHelper.safeDestroyWebView(it) }
        webView = null
        super.onDestroy()
    }

    companion object {
        const val EXTRA_FORCE_NEW_TAB = "com.miouu.browser.EXTRA_FORCE_NEW_TAB"
        const val EXTRA_PRESERVE_CURRENT_MODE = "com.miouu.browser.EXTRA_PRESERVE_CURRENT_MODE"
    }
}

private data class CustomTabPageState(
    val url: String,
    val title: String,
    val progress: Int,
    val isLoading: Boolean,
    val canGoBack: Boolean,
    val canGoForward: Boolean,
)

@Composable
private fun CustomTabScreen(
    config: CustomTabConfig,
    toolbarColor: Color,
    isDarkToolbar: Boolean,
    appName: String,
    fullscreenView: View?,
    webViewGeneration: Int,
    onExitFullscreen: () -> Unit,
    onCreateWebView: (Boolean, ((CustomTabPageState) -> CustomTabPageState) -> Unit) -> WebView,
    onReloadRequest: (String) -> Unit,
    onToggleDesktopMode: (Boolean) -> Unit,
    onCopyUrl: (String) -> Unit,
    onShareUrl: (String, String) -> Unit,
    onOpenInBrowser: (String) -> Unit,
    onInvokeCustomMenuItem: (CustomTabMenuItem, String) -> Unit,
    onClose: () -> Unit,
) {
    var pageState by remember {
        mutableStateOf(
            CustomTabPageState(
                url = config.initialUrl,
                title = "",
                progress = 0,
                isLoading = true,
                canGoBack = false,
                canGoForward = false,
            ),
        )
    }
    var webViewInstance by remember { mutableStateOf<WebView?>(null) }
    var isWebViewMounted by remember { mutableStateOf(false) }
    var isDesktopMode by remember { mutableStateOf(false) }
    var menuExpanded by remember { mutableStateOf(false) }

    LaunchedEffect(config.initialUrl) {
        // 先完成首帧纯 Compose 渲染，让活动立即跳转展示，再延迟挂载 WebView 加载网页
        withFrameNanos { }
        withFrameNanos { }
        isWebViewMounted = true
    }

    BackHandler {
        when {
            fullscreenView != null -> onExitFullscreen()
            webViewInstance?.canGoBack() == true -> webViewInstance?.goBack()
            else -> onClose()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(BrowserColors.Background),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .imePadding(),
        ) {
            CustomTabTopBar(
                toolbarColor = toolbarColor,
                isDarkToolbar = isDarkToolbar,
                pageState = pageState,
                showTitle = config.showTitle,
                showShareAction = config.showShareAction,
                appName = appName,
                isDesktopMode = isDesktopMode,
                customMenuItems = config.customMenuItems,
                menuExpanded = menuExpanded,
                onMenuExpandedChange = { menuExpanded = it },
                onClose = onClose,
                onCopyUrl = { onCopyUrl(pageState.url) },
                onShare = { onShareUrl(pageState.url, pageState.title) },
                onGoBack = { webViewInstance?.goBack() },
                onGoForward = { webViewInstance?.goForward() },
                onReloadOrStop = {
                    val view = webViewInstance
                    if (view != null) {
                        if (pageState.isLoading) {
                            view.stopLoading()
                            pageState = pageState.copy(isLoading = false)
                        } else {
                            pageState = pageState.copy(isLoading = true, progress = 0)
                            onReloadRequest(pageState.url)
                        }
                    }
                },
                onOpenInBrowser = { onOpenInBrowser(pageState.url) },
                onToggleDesktopMode = {
                    isDesktopMode = !isDesktopMode
                    onToggleDesktopMode(isDesktopMode)
                },
                onInvokeCustomMenuItem = { item ->
                    onInvokeCustomMenuItem(item, pageState.url)
                },
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .background(BrowserColors.Background),
            ) {
                if (isWebViewMounted) {
                    androidx.compose.runtime.key(webViewGeneration) {
                        AndroidView(
                            modifier = Modifier.fillMaxSize(),
                            factory = {
                                onCreateWebView(isDesktopMode) { transform ->
                                    pageState = transform(pageState)
                                }.also { created ->
                                    webViewInstance = created
                                }
                            },
                        )
                    }
                }
            }
        }

        if (fullscreenView != null) {
            AndroidView(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black),
                factory = { context ->
                    FrameLayout(context).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT,
                        )
                        setBackgroundColor(AndroidColor.BLACK)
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
            )
        }
    }
}

@Composable
private fun CustomTabTopBar(
    toolbarColor: Color,
    isDarkToolbar: Boolean,
    pageState: CustomTabPageState,
    showTitle: Boolean,
    showShareAction: Boolean,
    appName: String,
    isDesktopMode: Boolean,
    customMenuItems: List<CustomTabMenuItem>,
    menuExpanded: Boolean,
    onMenuExpandedChange: (Boolean) -> Unit,
    onClose: () -> Unit,
    onCopyUrl: () -> Unit,
    onShare: () -> Unit,
    onGoBack: () -> Unit,
    onGoForward: () -> Unit,
    onReloadOrStop: () -> Unit,
    onOpenInBrowser: () -> Unit,
    onToggleDesktopMode: () -> Unit,
    onInvokeCustomMenuItem: (CustomTabMenuItem) -> Unit,
) {
    val primaryContentColor = if (isDarkToolbar) Color.White else BrowserColors.TextPrimary
    val secondaryContentColor = if (isDarkToolbar) {
        Color.White.copy(alpha = 0.72f)
    } else {
        BrowserColors.TextSecondary
    }
    val dividerColor = if (isDarkToolbar) {
        Color.White.copy(alpha = 0.14f)
    } else {
        BrowserColors.Border
    }

    val displayHost = remember(pageState.url) {
        UrlUtils.extractDisplayHost(pageState.url).ifBlank { pageState.url }
    }
    val isHttps = pageState.url.startsWith("https://", ignoreCase = true)
    val headlineText = if (showTitle && pageState.title.isNotBlank()) {
        pageState.title
    } else {
        displayHost
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(toolbarColor)
            .statusBarsPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = onClose,
                modifier = Modifier.size(44.dp),
            ) {
                Icon(
                    imageVector = BrowserIcons.Close,
                    contentDescription = "关闭",
                    tint = primaryContentColor,
                    modifier = Modifier.size(20.dp),
                )
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .clickable(onClick = onCopyUrl)
                    .padding(horizontal = 4.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    text = headlineText,
                    color = primaryContentColor,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontSize = 15.sp,
                        lineHeight = 19.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (showTitle) {
                    Spacer(modifier = Modifier.height(1.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (isHttps) {
                            Icon(
                                imageVector = BrowserIcons.Lock,
                                contentDescription = "安全连接",
                                tint = secondaryContentColor,
                                modifier = Modifier.size(11.dp),
                            )
                            Spacer(modifier = Modifier.width(3.dp))
                        }
                        Text(
                            text = displayHost,
                            color = secondaryContentColor,
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontSize = 11.5.sp,
                                lineHeight = 14.sp,
                                fontWeight = FontWeight.Normal,
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            if (showShareAction) {
                IconButton(
                    onClick = onShare,
                    modifier = Modifier.size(44.dp),
                ) {
                    Icon(
                        imageVector = BrowserIcons.Share,
                        contentDescription = "分享",
                        tint = primaryContentColor,
                        modifier = Modifier.size(19.dp),
                    )
                }
            }

            Box {
                IconButton(
                    onClick = { onMenuExpandedChange(true) },
                    modifier = Modifier.size(44.dp),
                ) {
                    Icon(
                        imageVector = BrowserIcons.Menu,
                        contentDescription = "更多选项",
                        tint = primaryContentColor,
                        modifier = Modifier.size(20.dp),
                    )
                }

                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { onMenuExpandedChange(false) },
                    containerColor = BrowserColors.Background,
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(
                            onClick = {
                                onMenuExpandedChange(false)
                                onGoBack()
                            },
                            enabled = pageState.canGoBack,
                        ) {
                            Icon(
                                imageVector = BrowserIcons.ArrowBack,
                                contentDescription = "后退",
                                tint = if (pageState.canGoBack) {
                                    BrowserColors.TextPrimary
                                } else {
                                    BrowserColors.TextDisabled
                                },
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        IconButton(
                            onClick = {
                                onMenuExpandedChange(false)
                                onGoForward()
                            },
                            enabled = pageState.canGoForward,
                        ) {
                            Icon(
                                imageVector = BrowserIcons.ArrowForward,
                                contentDescription = "前进",
                                tint = if (pageState.canGoForward) {
                                    BrowserColors.TextPrimary
                                } else {
                                    BrowserColors.TextDisabled
                                },
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        IconButton(
                            onClick = {
                                onMenuExpandedChange(false)
                                onReloadOrStop()
                            },
                        ) {
                            Icon(
                                imageVector = if (pageState.isLoading) {
                                    BrowserIcons.Close
                                } else {
                                    BrowserIcons.Refresh
                                },
                                contentDescription = if (pageState.isLoading) "停止加载" else "刷新",
                                tint = BrowserColors.TextPrimary,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }

                    HorizontalDivider(color = BrowserColors.Border)

                    DropdownMenuItem(
                        text = {
                            Text(
                                text = "在${appName}中打开",
                                color = BrowserColors.TextPrimary,
                                fontWeight = FontWeight.Medium,
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = BrowserIcons.Globe,
                                contentDescription = null,
                                tint = BrowserColors.TextPrimary,
                                modifier = Modifier.size(18.dp),
                            )
                        },
                        onClick = {
                            onMenuExpandedChange(false)
                            onOpenInBrowser()
                        },
                    )

                    DropdownMenuItem(
                        text = {
                            Text(
                                text = "复制链接",
                                color = BrowserColors.TextPrimary,
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = BrowserIcons.Copy,
                                contentDescription = null,
                                tint = BrowserColors.TextSecondary,
                                modifier = Modifier.size(18.dp),
                            )
                        },
                        onClick = {
                            onMenuExpandedChange(false)
                            onCopyUrl()
                        },
                    )

                    DropdownMenuItem(
                        text = {
                            Text(
                                text = "桌面版网站",
                                color = BrowserColors.TextPrimary,
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = BrowserIcons.Desktop,
                                contentDescription = null,
                                tint = BrowserColors.TextSecondary,
                                modifier = Modifier.size(18.dp),
                            )
                        },
                        trailingIcon = if (isDesktopMode) {
                            {
                                Icon(
                                    imageVector = BrowserIcons.Check,
                                    contentDescription = "已启用",
                                    tint = BrowserColors.TextPrimary,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        } else {
                            null
                        },
                        onClick = {
                            onMenuExpandedChange(false)
                            onToggleDesktopMode()
                        },
                    )

                    if (customMenuItems.isNotEmpty()) {
                        HorizontalDivider(color = BrowserColors.Border)
                        customMenuItems.forEach { item ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = item.title,
                                        color = BrowserColors.TextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                },
                                onClick = {
                                    onMenuExpandedChange(false)
                                    onInvokeCustomMenuItem(item)
                                },
                            )
                        }
                    }
                }
            }
        }

        if (pageState.isLoading) {
            val progressColor = if (isDarkToolbar) Color.White else BrowserColors.ProgressIndicator
            val progressTrackColor = if (isDarkToolbar) {
                Color.White.copy(alpha = 0.2f)
            } else {
                BrowserColors.ProgressTrack
            }
            if (pageState.progress in 15..99) {
                LinearProgressIndicator(
                    progress = { pageState.progress / 100f },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.dp),
                    color = progressColor,
                    trackColor = progressTrackColor,
                    drawStopIndicator = {},
                )
            } else {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.dp),
                    color = progressColor,
                    trackColor = progressTrackColor,
                )
            }
        } else {
            HorizontalDivider(thickness = 1.dp, color = dividerColor)
        }
    }
}
