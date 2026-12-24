package com.miouu.browser.web

import android.os.Bundle
import android.webkit.WebView
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import com.miouu.browser.util.UrlUtils
import java.util.UUID

internal class TabPageEntry(
    var webView: WebView?,
    var url: String = "",
    var lastUrl: String = url,
    var title: String = "",
    var faviconPath: String? = null,
    var progress: Int = 0,
    var isLoading: Boolean = false,
    var hasCommittedContent: Boolean = false,
    var thumbnail: ImageBitmap? = null,
    var savedState: Bundle? = null,
    var needsRestore: Boolean = false,
    var renderCrashCount: Int = 0,
    var lastRenderCrashMs: Long = 0L,
    var isWebViewPaused: Boolean = false,
    var isAudioMuted: Boolean = false,
    var internalBackSteps: Int = 0,
    var isInternalHistoryNavigating: Boolean = false,
    var isReloading: Boolean = false,
    var localNetworkPromptedEpoch: Int = -1,
    var pausedAtMs: Long = 0L,
    var lastAccessTimeMs: Long = System.currentTimeMillis(),
)

@Stable
class BrowserTab(
    val id: String = UUID.randomUUID().toString(),
    initialHomePage: Boolean = true,
    initialIncognito: Boolean = false,
) {
    internal val pageStack = mutableListOf<TabPageEntry>()
    internal var currentPageIndex: Int = -1
    internal val activeEntry: TabPageEntry?
        get() = pageStack.getOrNull(currentPageIndex)
    val webView: WebView?
        get() = activeEntry?.webView

    var sourceBookmarkId: String? = null
    var navigationEpoch: Int = 0

    var activePageVersion by mutableIntStateOf(0)
    var isHomePage by mutableStateOf(initialHomePage)
    var url by mutableStateOf("")
    var title by mutableStateOf("")
    var progress by mutableIntStateOf(0)
    var isLoading by mutableStateOf(false)
    var canGoBack by mutableStateOf(false)
    var canGoForward by mutableStateOf(false)
    var isDesktopMode by mutableStateOf(false)
    var isIncognito by mutableStateOf(initialIncognito)
    var isForeignPage by mutableStateOf(false)
    var isTranslated by mutableStateOf(false)
    var isTranslating by mutableStateOf(false)
    var faviconPath by mutableStateOf<String?>(null)
    var thumbnail by mutableStateOf<ImageBitmap?>(null)

    val displayTitle: String
        get() = when {
            isHomePage -> "新标签页"
            title.isNotBlank() && !title.equals("about:blank", ignoreCase = true) -> title
            else -> UrlUtils.extractDisplayHost(url).ifBlank { "浏览器" }
        }

    val addressBarTitle: String
        get() = when {
            title.isNotBlank() && !title.equals("about:blank", ignoreCase = true) -> title
            else -> UrlUtils.extractDisplayHost(url).ifBlank {
                url.takeIf { it.isNotBlank() && !it.equals("about:blank", ignoreCase = true) }.orEmpty()
            }
        }
}
