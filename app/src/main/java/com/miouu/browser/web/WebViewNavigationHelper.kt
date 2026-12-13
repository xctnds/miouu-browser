package com.miouu.browser.web

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Environment
import android.webkit.CookieManager
import android.webkit.URLUtil
import android.webkit.WebView
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.createBitmap
import androidx.core.net.toUri
import com.miouu.browser.util.UrlUtils

/**
 * Helper utilities for WebView external scheme launches, DownloadManager downloads,
 * and tab preview thumbnail capture.
 */
internal object WebViewNavigationHelper {

    fun handleExternalScheme(
        context: Context,
        urlString: String,
        view: WebView?,
        onMessage: (String) -> Unit,
    ): Boolean {
        if (urlString.startsWith("intent://", ignoreCase = true)) {
            return runCatching {
                val intent = Intent.parseUri(urlString, Intent.URI_INTENT_SCHEME).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                val packageManager = context.packageManager
                if (intent.resolveActivity(packageManager) != null) {
                    context.startActivity(intent)
                    true
                } else {
                    val fallbackUrl = intent.getStringExtra("browser_fallback_url")
                    if (!fallbackUrl.isNullOrBlank() && UrlUtils.isWebUrl(fallbackUrl)) {
                        view?.loadUrl(fallbackUrl)
                        true
                    } else {
                        onMessage("未找到可打开此链接的应用")
                        true
                    }
                }
            }.getOrElse {
                onMessage("无法打开此外部链接")
                true
            }
        }

        return runCatching {
            val intent = Intent(Intent.ACTION_VIEW, urlString.toUri()).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        }.getOrElse {
            onMessage("未找到可处理该链接的应用")
            true
        }
    }

    fun startDownload(
        context: Context,
        url: String,
        userAgent: String?,
        contentDisposition: String?,
        mimetype: String?,
        onMessage: (String) -> Unit,
    ) {
        if (!UrlUtils.isHttpOrHttpsUrl(url)) {
            onMessage("暂不支持下载该类型链接")
            return
        }

        runCatching {
            val fileName = URLUtil.guessFileName(url, contentDisposition, mimetype)
            val request = DownloadManager.Request(url.toUri()).apply {
                setTitle(fileName)
                setDescription("正在下载文件")
                if (!mimetype.isNullOrBlank()) {
                    setMimeType(mimetype)
                }
                val cookies = CookieManager.getInstance().getCookie(url)
                if (!cookies.isNullOrBlank()) {
                    addRequestHeader("Cookie", cookies)
                }
                if (!userAgent.isNullOrBlank()) {
                    addRequestHeader("User-Agent", userAgent)
                }
                setNotificationVisibility(
                    DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED,
                )
                setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName)
            }
            val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            dm.enqueue(request)
            onMessage("已开始下载：$fileName")
        }.onFailure {
            onMessage("下载启动失败")
        }
    }

    fun captureThumbnail(webView: WebView): ImageBitmap? {
        if (webView.width <= 0 || webView.height <= 0) return null
        return runCatching {
            val targetWidth = 360
            val scale = targetWidth.toFloat() / webView.width.toFloat()
            val targetHeight = (webView.height * scale).toInt().coerceIn(220, 640)
            val bitmap = createBitmap(targetWidth, targetHeight, Bitmap.Config.RGB_565)
            val canvas = Canvas(bitmap)
            canvas.drawColor(android.graphics.Color.WHITE)
            canvas.scale(scale, scale)
            canvas.translate(-webView.scrollX.toFloat(), -webView.scrollY.toFloat())
            webView.draw(canvas)
            bitmap.asImageBitmap()
        }.getOrNull()
    }
}
