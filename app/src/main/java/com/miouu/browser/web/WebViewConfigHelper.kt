package com.miouu.browser.web

import android.annotation.SuppressLint
import android.view.ViewGroup
import android.webkit.WebSettings
import android.webkit.WebView
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewFeature

/**
 * 统一主浏览器与 Custom Tabs 的 WebView 通用设置、BFCache 配置、桌面 UA 与安全销毁流程，
 * 避免两处配置漂移。
 */
internal object WebViewConfigHelper {

    private const val BFCACHE_TIMEOUT_SECONDS = 600L
    private const val BFCACHE_MAX_PAGES = 10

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

    fun safeDestroyWebView(webView: WebView, clearBrowsingHistory: Boolean = false) {
        runCatching {
            (webView.parent as? ViewGroup)?.removeView(webView)
            if (webView is ObservableWebView) {
                webView.onVerticalScrollChanged = null
                webView.onVerticalTouchGesture = null
                webView.onPullRefreshMove = null
                webView.onPullRefreshRelease = null
                webView.onPullRefreshCancel = null
            }
            webView.stopLoading()
            webView.onPause()
            webView.setDownloadListener(null)
            webView.loadUrl("about:blank")
            if (clearBrowsingHistory) {
                webView.clearCache(true)
            }
            webView.clearHistory()
            webView.removeAllViews()
            webView.destroy()
        }
    }
}
