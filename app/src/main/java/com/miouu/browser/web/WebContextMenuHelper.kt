package com.miouu.browser.web

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.view.HapticFeedbackConstants
import android.webkit.MimeTypeMap
import android.webkit.WebView
import com.miouu.browser.util.UrlUtils
import java.util.Locale

data class WebContextMenuRequest(
    val linkUrl: String? = null,
    val linkTitle: String? = null,
    val imageUrl: String? = null,
    val pageUrl: String? = null,
    val userAgent: String? = null,
) {
    val hasLink: Boolean get() = !linkUrl.isNullOrBlank()
    val hasImage: Boolean get() = !imageUrl.isNullOrBlank()
    val isWebLink: Boolean get() = linkUrl != null && UrlUtils.isHttpOrHttpsUrl(linkUrl)
    val isWebImage: Boolean get() = imageUrl != null && UrlUtils.isHttpOrHttpsUrl(imageUrl)
    val canPreviewImage: Boolean
        get() = imageUrl != null && (
            UrlUtils.isHttpOrHttpsUrl(imageUrl) ||
                imageUrl.startsWith("data:image/", ignoreCase = true)
            )

    val displayTitle: String?
        get() = linkTitle?.trim()?.takeIf { it.isNotEmpty() }

    val displaySubtitle: String
        get() = (linkUrl ?: imageUrl).orEmpty()
}

internal object WebContextMenuHelper {

    fun attachLongClickListener(
        webView: WebView,
        onRequest: (WebContextMenuRequest) -> Unit,
    ) {
        webView.setOnLongClickListener { view ->
            val targetView = view as? WebView ?: return@setOnLongClickListener false
            val hitResult = runCatching { targetView.hitTestResult }.getOrNull()
                ?: return@setOnLongClickListener false
            val hitType = hitResult.type
            val fallbackExtra = hitResult.extra?.trim()?.takeIf { it.isNotEmpty() }

            when (hitType) {
                WebView.HitTestResult.SRC_ANCHOR_TYPE -> {
                    if (fallbackExtra == null) return@setOnLongClickListener false
                }

                WebView.HitTestResult.IMAGE_TYPE -> {
                    if (fallbackExtra == null) return@setOnLongClickListener false
                }

                WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE -> Unit
                else -> return@setOnLongClickListener false
            }

            val pageUrl = runCatching { targetView.url }.getOrNull()
            val userAgent = runCatching { targetView.settings.userAgentString }.getOrNull()

            val handler = Handler(Looper.getMainLooper()) { msg ->
                val data = msg.data
                val bundleUrl = data?.getString("url")?.trim()?.takeIf { it.isNotEmpty() }
                val bundleTitle = data?.getString("title")?.trim()?.takeIf { it.isNotEmpty() }
                val bundleSrc = data?.getString("src")?.trim()?.takeIf { it.isNotEmpty() }

                val (linkUrl, imageUrl) = when (hitType) {
                    WebView.HitTestResult.SRC_ANCHOR_TYPE -> {
                        (bundleUrl ?: fallbackExtra) to null
                    }

                    WebView.HitTestResult.IMAGE_TYPE -> {
                        null to (fallbackExtra ?: bundleSrc)
                    }

                    WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE -> {
                        bundleUrl to (bundleSrc ?: fallbackExtra)
                    }

                    else -> null to null
                }

                if (linkUrl != null || imageUrl != null) {
                    targetView.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                    onRequest(
                        WebContextMenuRequest(
                            linkUrl = linkUrl,
                            linkTitle = bundleTitle,
                            imageUrl = imageUrl,
                            pageUrl = pageUrl,
                            userAgent = userAgent,
                        )
                    )
                }
                true
            }

            val message = Message.obtain(handler)
            runCatching {
                targetView.requestFocusNodeHref(message)
            }.onFailure {
                // Fallback directly from HitTestResult if requestFocusNodeHref is unavailable
                val (linkUrl, imageUrl) = when (hitType) {
                    WebView.HitTestResult.SRC_ANCHOR_TYPE -> fallbackExtra to null
                    WebView.HitTestResult.IMAGE_TYPE -> null to fallbackExtra
                    WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE -> null to fallbackExtra
                    else -> null to null
                }
                if (linkUrl != null || imageUrl != null) {
                    targetView.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                    onRequest(
                        WebContextMenuRequest(
                            linkUrl = linkUrl,
                            imageUrl = imageUrl,
                            pageUrl = pageUrl,
                            userAgent = userAgent,
                        )
                    )
                } else {
                    return@setOnLongClickListener false
                }
            }
            true
        }
    }

    fun guessImageMimeType(url: String): String? {
        val cleanPath = url
            .substringBefore('#')
            .substringBefore('?')
        val ext = MimeTypeMap.getFileExtensionFromUrl(cleanPath)
            ?.lowercase(Locale.ROOT)
            ?.takeIf { it.isNotEmpty() }
            ?: cleanPath.substringAfterLast('.', "").lowercase(Locale.ROOT)
                .takeIf { it.isNotEmpty() && it.length <= 5 }
            ?: return null
        return when (ext) {
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "gif" -> "image/gif"
            "webp" -> "image/webp"
            "avif" -> "image/avif"
            "bmp" -> "image/bmp"
            "svg" -> "image/svg+xml"
            "ico" -> "image/x-icon"
            else -> MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
                ?.takeIf { it.startsWith("image/", ignoreCase = true) }
        }
    }

    fun copyUrlToClipboard(
        context: Context,
        url: String,
        label: String = "URL",
        successMessage: String = "已复制链接",
        onMessage: (String) -> Unit,
    ) {
        if (url.isBlank()) return
        val clipboard = context.getSystemService(ClipboardManager::class.java)
        clipboard?.setPrimaryClip(ClipData.newPlainText(label, url))
        onMessage(successMessage)
    }

    fun shareUrl(
        context: Context,
        url: String,
        title: String? = null,
        chooserTitle: String = "分享链接",
        onMessage: (String) -> Unit,
    ) {
        if (url.isBlank()) return
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, url)
            if (!title.isNullOrBlank()) {
                putExtra(Intent.EXTRA_SUBJECT, title)
            }
        }
        runCatching {
            context.startActivity(Intent.createChooser(shareIntent, chooserTitle))
        }.onFailure {
            onMessage("无法打开分享面板")
        }
    }
}
