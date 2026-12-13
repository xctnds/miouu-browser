package com.miouu.browser

import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.webkit.CookieManager
import android.webkit.ValueCallback
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import com.miouu.browser.data.BrowserStorage
import com.miouu.browser.ui.BrowserApp
import com.miouu.browser.ui.FaviconCapturedEvent
import com.miouu.browser.ui.HistoryRecordEvent
import com.miouu.browser.ui.theme.BrowserTheme
import com.miouu.browser.web.BrowserTabManager
import kotlinx.coroutines.flow.MutableSharedFlow

class MainActivity : ComponentActivity() {

    private lateinit var storage: BrowserStorage
    private lateinit var tabManager: BrowserTabManager
    private val toastEvents = MutableSharedFlow<String>(extraBufferCapacity = 8)
    private val faviconEvents = MutableSharedFlow<FaviconCapturedEvent>(extraBufferCapacity = 16)
    private val historyEvents = MutableSharedFlow<HistoryRecordEvent>(extraBufferCapacity = 32)

    private var pendingFileCallback: ValueCallback<Array<Uri>>? = null

    private val singleFilePicker = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        pendingFileCallback?.onReceiveValue(if (uri != null) arrayOf(uri) else null)
        pendingFileCallback = null
    }

    private val multiFilePicker = registerForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        pendingFileCallback?.onReceiveValue(
            if (uris.isNotEmpty()) uris.toTypedArray() else null
        )
        pendingFileCallback = null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
        )
        // Prevent the system from drawing a translucent scrim behind the gesture navigation bar.
        window.isNavigationBarContrastEnforced = false

        // Ensure cookies are enabled globally before any WebView is initialized.
        runCatching { CookieManager.getInstance().setAcceptCookie(true) }

        storage = BrowserStorage(applicationContext)
        tabManager = BrowserTabManager(
            context = this,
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
            onFileChooserRequest = { callback, acceptTypes, allowMultiple ->
                pendingFileCallback?.onReceiveValue(null)
                pendingFileCallback = callback
                val mimeTypes = acceptTypes.ifEmpty { arrayOf("*/*") }
                runCatching {
                    if (allowMultiple) {
                        multiFilePicker.launch(mimeTypes)
                    } else {
                        singleFilePicker.launch(mimeTypes)
                    }
                }.onFailure {
                    pendingFileCallback?.onReceiveValue(null)
                    pendingFileCallback = null
                    toastEvents.tryEmit("无法打开文件选择器")
                }
            },
        )

        handleIncomingIntent(intent)

        setContent {
            BrowserTheme {
                BrowserApp(
                    tabManager = tabManager,
                    storage = storage,
                    toastEvents = toastEvents,
                    faviconEvents = faviconEvents,
                    historyEvents = historyEvents,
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
        if (intent?.action == Intent.ACTION_VIEW) {
            val url = intent.dataString
            if (!url.isNullOrBlank() &&
                (url.startsWith("http://", ignoreCase = true) ||
                    url.startsWith("https://", ignoreCase = true))
            ) {
                if (tabManager.activeTab.isHomePage) {
                    tabManager.loadUrl(tabManager.activeTab, url)
                } else {
                    tabManager.createNewTab(initialUrl = url, switchToNew = true)
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        tabManager.onHostResume()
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
        pendingFileCallback?.onReceiveValue(null)
        pendingFileCallback = null
        tabManager.destroyAll()
        super.onDestroy()
    }
}
