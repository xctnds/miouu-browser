package com.miouu.browser.ui.browser

import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import com.miouu.browser.R
import com.miouu.browser.ui.theme.BrowserColors
import com.miouu.browser.util.FaviconFetcher
import com.miouu.browser.util.UrlUtils
import java.io.File

/**
 * Shared LRU cache for decoded website favicons across Bookmarks, History, and Tab Previews.
 */
object SiteFaviconCache {
    private val cache = LruCache<String, ImageBitmap>(96)

    fun getOrLoad(path: String?): ImageBitmap? {
        if (path.isNullOrBlank()) return null
        cache[path]?.let { return it }
        if (!File(path).exists()) return null
        val decoded = runCatching {
            BitmapFactory.decodeFile(path)?.asImageBitmap()
        }.getOrNull() ?: return null
        cache.put(path, decoded)
        return decoded
    }
}

@DrawableRes
fun resolveBuiltInSiteIconRes(normalizedHost: String): Int? = when {
    normalizedHost == "google.com" ||
        normalizedHost.endsWith(".google.com") ||
        normalizedHost.startsWith("google.") -> R.drawable.ic_search_google
    normalizedHost == "bilibili.com" || normalizedHost.endsWith(".bilibili.com") ->
        R.drawable.ic_bookmark_bilibili
    normalizedHost == "bing.com" || normalizedHost.endsWith(".bing.com") ->
        R.drawable.ic_search_bing
    else -> null
}

fun resolveSiteBadgeColor(host: String): Color = when {
    host.contains("google", ignoreCase = true) -> Color(0xFF4285F4)
    host.contains("bilibili", ignoreCase = true) -> Color(0xFFFB7299)
    host.contains("github", ignoreCase = true) -> Color(0xFF111827)
    host.contains("bing", ignoreCase = true) -> Color(0xFF008373)
    host.contains("baidu", ignoreCase = true) -> Color(0xFF2932E1)
    else -> BrowserColors.TextPrimary
}

fun resolveSiteBadgeLetter(title: String, host: String): String {
    val raw = title.trim().ifBlank { host }
    return raw.firstOrNull()?.uppercaseChar()?.toString() ?: "W"
}

/**
 * Shared website icon renderer reused by Bookmarks, History items, and Tab Preview cards.
 * Resolves built-in icons -> saved/cached favicon file -> colored monogram badge.
 */
@Composable
fun SiteFavicon(
    url: String,
    title: String,
    iconPath: String?,
    iconSize: Dp,
    modifier: Modifier = Modifier,
    fallbackCircleSize: Dp = iconSize,
    fallbackFontSize: TextUnit = 11.sp,
    contentDescription: String? = null,
) {
    val context = LocalContext.current
    val displayHost = remember(url) { UrlUtils.extractDisplayHost(url).ifBlank { url } }
    val normalizedHost = remember(url) { UrlUtils.extractNormalizedHost(url) }
    val builtInIconRes = remember(normalizedHost) { resolveBuiltInSiteIconRes(normalizedHost) }
    val resolvedIconPath = remember(iconPath, url, builtInIconRes) {
        if (builtInIconRes != null) {
            null
        } else {
            iconPath?.takeIf { it.isNotBlank() } ?: FaviconFetcher.findCachedIconPath(context, url)
        }
    }
    val faviconBitmap = remember(resolvedIconPath, builtInIconRes) {
        if (builtInIconRes != null) null else SiteFaviconCache.getOrLoad(resolvedIconPath)
    }
    val badgeColor = remember(displayHost) { resolveSiteBadgeColor(displayHost) }
    val badgeLetter = remember(title, displayHost) { resolveSiteBadgeLetter(title, displayHost) }

    when {
        builtInIconRes != null -> {
            Image(
                painter = painterResource(id = builtInIconRes),
                contentDescription = contentDescription,
                contentScale = ContentScale.Fit,
                modifier = modifier.size(iconSize),
            )
        }

        faviconBitmap != null -> {
            Image(
                bitmap = faviconBitmap,
                contentDescription = contentDescription,
                contentScale = ContentScale.Fit,
                filterQuality = FilterQuality.High,
                modifier = modifier.size(iconSize),
            )
        }

        else -> {
            Box(
                modifier = modifier
                    .size(fallbackCircleSize)
                    .clip(CircleShape)
                    .background(badgeColor.copy(alpha = 0.12f)),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = badgeLetter,
                    color = badgeColor,
                    fontSize = fallbackFontSize,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}
