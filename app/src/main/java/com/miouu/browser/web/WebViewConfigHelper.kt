package com.miouu.browser.web

import android.annotation.SuppressLint
import android.content.Context
import android.view.ViewGroup
import android.webkit.WebSettings
import android.webkit.WebView
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewFeature
import java.io.File

/**
 * 统一主浏览器与 Custom Tabs 的 WebView 通用设置、BFCache 配置、桌面 UA 与安全销毁流程，
 * 避免多处配置漂移。
 */
internal object WebViewConfigHelper {

    private const val BFCACHE_TIMEOUT_SECONDS = 3600L
    private const val BFCACHE_MAX_PAGES = 20

    const val DESKTOP_USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/134.0.0.0 Safari/537.36"

    @SuppressLint("SetJavaScriptEnabled")
    fun applyCommonSettings(
        webView: WebView,
        isDesktopMode: Boolean = false,
        defaultUserAgent: String? = null,
    ) {
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            useWideViewPort = true
            loadWithOverviewMode = true
            builtInZoomControls = true
            displayZoomControls = false
            setSupportZoom(true)
            loadsImagesAutomatically = true
            mediaPlaybackRequiresUserGesture = false
            setSupportMultipleWindows(false)
            javaScriptCanOpenWindowsAutomatically = true
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            allowFileAccess = false
            allowContentAccess = true
            cacheMode = WebSettings.LOAD_DEFAULT
            if (isDesktopMode) {
                userAgentString = DESKTOP_USER_AGENT
            } else if (!defaultUserAgent.isNullOrBlank()) {
                userAgentString = defaultUserAgent
            }
            configureBackForwardCache(this)
        }
    }

    @SuppressLint("WrongConstant")
    @androidx.annotation.OptIn(WebSettingsCompat.ExperimentalBackForwardCacheSettings::class)
    fun configureBackForwardCache(settings: WebSettings) {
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

    /**
     * 安全销毁 WebView 实例。注意：绝不在销毁单标签或回收实例时调用 clearCache(true)，
     * 因为 WebView.clearCache(true) 会清空整个应用的全局磁盘 HTTP 缓存。
     */
    fun safeDestroyWebView(webView: WebView, isRenderProcessGone: Boolean = false) {
        runCatching {
            (webView.parent as? ViewGroup)?.removeView(webView)
            if (webView is ObservableWebView) {
                webView.onVerticalScrollChanged = null
                webView.onVerticalTouchGesture = null
                webView.onPullRefreshMove = null
                webView.onPullRefreshRelease = null
                webView.onPullRefreshCancel = null
            }
            webView.setDownloadListener(null)
            if (!isRenderProcessGone) {
                webView.stopLoading()
                webView.onPause()
                webView.loadUrl("about:blank")
                webView.clearHistory()
            }
            webView.removeAllViews()
            webView.destroy()
        }
    }

    /**
     * 仅清理 WebView HTTP/Code 磁盘缓存，绝不删除 app_webview 目录下的 Cookie 与 domStorage 登录态。
     */
    fun clearWebViewHttpCache(context: Context, liveWebView: WebView?) {
        if (liveWebView != null) {
            runCatching { liveWebView.clearCache(true) }
            return
        }
        val cacheRoot = File(context.applicationContext.cacheDir, "WebView/Default")
        runCatching { File(cacheRoot, "HTTP Cache").deleteRecursively() }
        runCatching { File(cacheRoot, "Code Cache").deleteRecursively() }
    }
}
