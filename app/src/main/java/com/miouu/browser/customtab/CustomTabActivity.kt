package com.miouu.browser.customtab

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.graphics.ColorUtils
import androidx.core.net.toUri
import com.miouu.browser.MainActivity
import com.miouu.browser.R
import com.miouu.browser.ui.theme.BrowserColors
import com.miouu.browser.ui.theme.BrowserIcons
import com.miouu.browser.ui.theme.BrowserTheme
import com.miouu.browser.util.UrlUtils
import com.miouu.browser.web.WebViewNavigationHelper

/**
 * Lightweight browser activity for Custom Tabs and external http/https VIEW intents.
 * Runs in the caller's task stack (when launched without NEW_TASK) or a separate affinity task
 * so opening a link from another app does not bring up the full browser UI unless the user
 * explicitly selects "在浏览器中打开" from the top menu.
 */
class CustomTabActivity : ComponentActivity() {

    private var webView: WebView? = null
    private var defaultUserAgent: String? = null
    private var pendingFileCallback: ValueCallback<Array<Uri>>? = null

    private var customFullscreenView by mutableStateOf<View?>(null)
    private var customFullscreenCallback: WebChromeClient.CustomViewCallback? = null

    private val singleFilePicker = registerForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        pendingFileCallback?.onReceiveValue(if (uri != null) arrayOf(uri) else null)
        pendingFileCallback = null
    }

    private val multiFilePicker = registerForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        pendingFileCallback?.onReceiveValue(
            if (uris.isNotEmpty()) uris.toTypedArray() else null,
        )
        pendingFileCallback = null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val config = CustomTabConfig.fromIntent(intent)
        if (config == null) {
            finish()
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

        runCatching { CookieManager.getInstance().setAcceptCookie(true) }

        val appName = getString(R.string.app_name)

        setContent {
            BrowserTheme {
                CustomTabScreen(
                    config = config,
                    toolbarColor = Color(resolvedToolbarColor),
                    isDarkToolbar = isDarkToolbar,
                    appName = appName,
                    fullscreenView = customFullscreenView,
                    onExitFullscreen = { exitFullscreen() },
                    onCreateWebView = { onStateUpdate ->
                        createConfiguredWebView(config.initialUrl, onStateUpdate)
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
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createConfiguredWebView(
        initialUrl: String,
        onStateUpdate: (CustomTabPageState) -> Unit,
    ): WebView {
        var currentState = CustomTabPageState(
            url = initialUrl,
            title = "",
            progress = 10,
            isLoading = true,
            canGoBack = false,
            canGoForward = false,
        )

        fun emit(transform: (CustomTabPageState) -> CustomTabPageState) {
            currentState = transform(currentState)
            onStateUpdate(currentState)
        }

        val view = WebView(this).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
            setBackgroundColor(AndroidColor.WHITE)
            isVerticalScrollBarEnabled = true
            isHorizontalScrollBarEnabled = false
            overScrollMode = WebView.OVER_SCROLL_IF_CONTENT_SCROLLS

            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                useWideViewPort = true
                loadWithOverviewMode = true
                builtInZoomControls = true
                displayZoomControls = false
                loadsImagesAutomatically = true
                mediaPlaybackRequiresUserGesture = false
                setSupportMultipleWindows(false)
                javaScriptCanOpenWindowsAutomatically = true
                mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                allowContentAccess = true
                if (defaultUserAgent == null) {
                    defaultUserAgent = userAgentString
                }
            }

            runCatching {
                CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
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
                    emit { prev ->
                        prev.copy(
                            url = url ?: prev.url,
                            isLoading = true,
                            progress = prev.progress.coerceAtLeast(10),
                            canGoBack = view?.canGoBack() ?: prev.canGoBack,
                            canGoForward = view?.canGoForward() ?: prev.canGoForward,
                        )
                    }
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    emit { prev ->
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
                    emit { prev ->
                        prev.copy(
                            url = url ?: prev.url,
                            canGoBack = view?.canGoBack() ?: prev.canGoBack,
                            canGoForward = view?.canGoForward() ?: prev.canGoForward,
                        )
                    }
                }

                override fun onRenderProcessGone(
                    view: WebView?,
                    detail: RenderProcessGoneDetail?,
                ): Boolean {
                    if (view === webView) {
                        (view?.parent as? ViewGroup)?.removeView(view)
                        view?.destroy()
                        webView = null
                        showToast("页面渲染异常，已自动关闭")
                        closeCustomTab()
                        return true
                    }
                    return false
                }
            }

            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                    super.onProgressChanged(view, newProgress)
                    emit { prev ->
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
                        emit { prev -> prev.copy(title = title) }
                    }
                }

                override fun onShowFileChooser(
                    webView: WebView?,
                    filePathCallback: ValueCallback<Array<Uri>>?,
                    fileChooserParams: FileChooserParams?,
                ): Boolean {
                    if (filePathCallback == null) return false
                    pendingFileCallback?.onReceiveValue(null)
                    pendingFileCallback = filePathCallback
                    val acceptTypes = fileChooserParams?.acceptTypes
                        ?.filter { it.isNotBlank() }
                        ?.toTypedArray()
                        ?.takeIf { it.isNotEmpty() }
                        ?: arrayOf("*/*")
                    val allowMultiple =
                        fileChooserParams?.mode == FileChooserParams.MODE_OPEN_MULTIPLE
                    return runCatching {
                        if (allowMultiple) {
                            multiFilePicker.launch(acceptTypes)
                        } else {
                            singleFilePicker.launch(acceptTypes)
                        }
                        true
                    }.getOrElse {
                        pendingFileCallback?.onReceiveValue(null)
                        pendingFileCallback = null
                        showToast("无法打开文件选择器")
                        false
                    }
                }

                override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                    if (view == null) return
                    customFullscreenCallback?.onCustomViewHidden()
                    customFullscreenView = view
                    customFullscreenCallback = callback
                }

                override fun onHideCustomView() {
                    exitFullscreen()
                }
            }

            loadUrl(initialUrl)
        }

        webView = view
        return view
    }

    private fun applyDesktopMode(enableDesktop: Boolean) {
        val currentWebView = webView ?: return
        val baseUa = defaultUserAgent ?: currentWebView.settings.userAgentString
        currentWebView.settings.userAgentString = if (enableDesktop) {
            DESKTOP_USER_AGENT
        } else {
            baseUa
        }
        currentWebView.settings.useWideViewPort = true
        currentWebView.settings.loadWithOverviewMode = true
        currentWebView.reload()
    }

    private fun exitFullscreen() {
        customFullscreenView = null
        customFullscreenCallback?.onCustomViewHidden()
        customFullscreenCallback = null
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
        if (url.isBlank()) return
        val clipboard = getSystemService(ClipboardManager::class.java)
        clipboard?.setPrimaryClip(ClipData.newPlainText("URL", url))
        showToast("已复制链接")
    }

    private fun shareUrl(url: String, title: String) {
        if (url.isBlank()) return
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, url)
            if (title.isNotBlank()) {
                putExtra(Intent.EXTRA_SUBJECT, title)
            }
        }
        runCatching {
            startActivity(Intent.createChooser(shareIntent, "分享链接"))
        }.onFailure {
            showToast("无法打开分享面板")
        }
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
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    override fun onResume() {
        super.onResume()
        webView?.onResume()
    }

    override fun onPause() {
        webView?.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        exitFullscreen()
        pendingFileCallback?.onReceiveValue(null)
        pendingFileCallback = null
        webView?.let { view ->
            view.stopLoading()
            (view.parent as? ViewGroup)?.removeView(view)
            view.destroy()
        }
        webView = null
        super.onDestroy()
    }

    private companion object {
        const val DESKTOP_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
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
    onExitFullscreen: () -> Unit,
    onCreateWebView: ((CustomTabPageState) -> Unit) -> WebView,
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
                progress = 10,
                isLoading = true,
                canGoBack = false,
                canGoForward = false,
            ),
        )
    }
    var webViewInstance by remember { mutableStateOf<WebView?>(null) }
    var isDesktopMode by remember { mutableStateOf(false) }
    var menuExpanded by remember { mutableStateOf(false) }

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
                        if (pageState.isLoading) view.stopLoading() else view.reload()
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
                    .weight(1f),
            ) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = {
                        onCreateWebView { updated ->
                            pageState = updated
                        }.also { created ->
                            webViewInstance = created
                        }
                    },
                )
            }
        }

        if (fullscreenView != null) {
            AndroidView(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black),
                factory = { context ->
                    FrameLayout(context).apply {
                        setBackgroundColor(AndroidColor.BLACK)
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

        if (pageState.isLoading && pageState.progress in 1..99) {
            LinearProgressIndicator(
                progress = { pageState.progress / 100f },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp),
                color = if (isDarkToolbar) Color.White else BrowserColors.ProgressIndicator,
                trackColor = if (isDarkToolbar) {
                    Color.White.copy(alpha = 0.2f)
                } else {
                    BrowserColors.ProgressTrack
                },
                drawStopIndicator = {},
            )
        } else {
            HorizontalDivider(thickness = 1.dp, color = dividerColor)
        }
    }
}
