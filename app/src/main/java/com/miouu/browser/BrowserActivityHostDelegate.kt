package com.miouu.browser

import android.Manifest
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.view.WindowManager
import android.webkit.ValueCallback
import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.miouu.browser.util.LocalNetworkPermissionHelper

/**
 * 统一封装 [MainActivity] 与 [com.miouu.browser.customtab.CustomTabActivity] 共享的
 * 通知权限、Android 17 本地网络权限队列、WebView 文件选择器及全屏窗口/方向控制逻辑，
 * 消除两处重复代码。
 */
internal class BrowserActivityHostDelegate(
    private val activity: ComponentActivity,
    private val onMessage: (String) -> Unit,
    private val onNotificationPermissionGranted: () -> Unit,
) {
    private var pendingFileCallback: ValueCallback<Array<Uri>>? = null
    private val pendingLocalNetworkCallbacks = mutableListOf<(Boolean) -> Unit>()
    private var isRequestingLocalNetworkPermission = false
    private var hasRequestedNotificationPermission = false
    private var isFullscreenWindowActive = false
    private var fullscreenSessionId = 0
    private var hasOverriddenOrientation = false
    private var savedRequestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED

    private val notificationPermissionLauncher = activity.registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            onNotificationPermissionGranted()
        } else {
            onMessage("未授予通知权限，可在系统设置中开启以显示下载通知")
        }
    }

    private val localNetworkPermissionLauncher = activity.registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        isRequestingLocalNetworkPermission = false
        val callbacks = pendingLocalNetworkCallbacks.toList()
        pendingLocalNetworkCallbacks.clear()
        if (!granted) {
            onMessage("未授予本地网络权限，请在系统设置中允许访问本地网络后重试")
        }
        callbacks.forEach { it(granted) }
    }

    private val singleFilePicker = activity.registerForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        pendingFileCallback?.onReceiveValue(if (uri != null) arrayOf(uri) else null)
        pendingFileCallback = null
    }

    private val multiFilePicker = activity.registerForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        pendingFileCallback?.onReceiveValue(
            if (uris.isNotEmpty()) uris.toTypedArray() else null,
        )
        pendingFileCallback = null
    }

    fun requestNotificationPermissionIfNeeded() {
        if (ContextCompat.checkSelfPermission(
                activity,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        ) {
            onNotificationPermissionGranted()
            return
        }
        if (!hasRequestedNotificationPermission) {
            hasRequestedNotificationPermission = true
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    fun requestLocalNetworkPermission(onResult: (Boolean) -> Unit) {
        if (!LocalNetworkPermissionHelper.needsLocalNetworkPermission(activity)) {
            onResult(true)
            return
        }
        pendingLocalNetworkCallbacks.add(onResult)
        if (!isRequestingLocalNetworkPermission) {
            isRequestingLocalNetworkPermission = true
            localNetworkPermissionLauncher.launch(
                LocalNetworkPermissionHelper.PERMISSION_ACCESS_LOCAL_NETWORK,
            )
        }
    }

    fun launchFileChooser(
        callback: ValueCallback<Array<Uri>>,
        acceptTypes: Array<String>,
        allowMultiple: Boolean,
    ) {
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
            onMessage("无法打开文件选择器")
        }
    }

    fun enterFullscreenWindow(webView: WebView?) {
        val sessionId = ++fullscreenSessionId
        isFullscreenWindowActive = true
        applyFullscreenSystemBars(visible = false)
        activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        if (activity.resources.configuration.smallestScreenWidthDp < COMPACT_SCREEN_WIDTH_DP) {
            if (webView != null && webView.settings.javaScriptEnabled) {
                runCatching {
                    webView.evaluateJavascript(FULLSCREEN_VIDEO_ORIENTATION_PROBE_JS) { raw ->
                        if (!isFullscreenWindowActive ||
                            sessionId != fullscreenSessionId ||
                            activity.isFinishing ||
                            activity.isDestroyed
                        ) {
                            return@evaluateJavascript
                        }
                        val orientation = raw?.trim()?.removeSurrounding("\"")
                        if (orientation != "portrait") {
                            lockLandscapeOrientation()
                        }
                    }
                }.onFailure {
                    if (isFullscreenWindowActive &&
                        sessionId == fullscreenSessionId &&
                        !activity.isFinishing &&
                        !activity.isDestroyed
                    ) {
                        lockLandscapeOrientation()
                    }
                }
            } else {
                lockLandscapeOrientation()
            }
        }
    }

    fun exitFullscreenWindow() {
        fullscreenSessionId++
        if (!isFullscreenWindowActive && !hasOverriddenOrientation) return
        isFullscreenWindowActive = false
        activity.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        applyFullscreenSystemBars(visible = true)
        if (hasOverriddenOrientation) {
            activity.requestedOrientation = savedRequestedOrientation
            hasOverriddenOrientation = false
            savedRequestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    fun syncFullscreenSystemBarsIfNeeded() {
        if (isFullscreenWindowActive) {
            applyFullscreenSystemBars(visible = false)
        }
    }

    private fun applyFullscreenSystemBars(visible: Boolean) {
        val controller = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
        if (visible) {
            controller.show(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    private fun lockLandscapeOrientation() {
        if (!hasOverriddenOrientation) {
            savedRequestedOrientation = activity.requestedOrientation
            hasOverriddenOrientation = true
        }
        activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
    }

    fun onDestroy() {
        exitFullscreenWindow()
        pendingFileCallback?.onReceiveValue(null)
        pendingFileCallback = null
        pendingLocalNetworkCallbacks.clear()
        isRequestingLocalNetworkPermission = false
    }

    companion object {
        private const val COMPACT_SCREEN_WIDTH_DP = 600
        private val FULLSCREEN_VIDEO_ORIENTATION_PROBE_JS = """
            (function() {
                try {
                    function classifyVideo(video) {
                        if (!video || video.tagName !== 'VIDEO') return null;
                        var vw = video.videoWidth || 0;
                        var vh = video.videoHeight || 0;
                        if (vw > 0 && vh > 0) {
                            return vw > vh ? 'landscape' : 'portrait';
                        }
                        return null;
                    }

                    function findVideoInRoot(root, depth) {
                        if (!root || depth > 5) return null;
                        if (root.tagName === 'VIDEO') {
                            return root;
                        }
                        var direct = root.querySelector ? root.querySelector('video') : null;
                        if (direct) return direct;
                        var elements = root.querySelectorAll ? root.querySelectorAll('*') : [];
                        for (var i = 0; i < elements.length; i++) {
                            var el = elements[i];
                            if (el.shadowRoot) {
                                var inShadow = findVideoInRoot(el.shadowRoot, depth + 1);
                                if (inShadow) return inShadow;
                            }
                            if (el.tagName === 'IFRAME' || el.tagName === 'FRAME') {
                                try {
                                    var subDoc = el.contentDocument;
                                    if (subDoc) {
                                        var inFrame = findVideoInRoot(subDoc, depth + 1);
                                        if (inFrame) return inFrame;
                                    }
                                } catch (e) {}
                            }
                        }
                        return null;
                    }

                    var fsEl = document.fullscreenElement || document.webkitFullscreenElement;
                    if (fsEl) {
                        var directRes = classifyVideo(fsEl);
                        if (directRes) return directRes;
                        var nestedVideo = findVideoInRoot(fsEl, 0);
                        var nestedRes = classifyVideo(nestedVideo);
                        if (nestedRes) return nestedRes;
                        if (fsEl.shadowRoot) {
                            var shadowRes = classifyVideo(findVideoInRoot(fsEl.shadowRoot, 0));
                            if (shadowRes) return shadowRes;
                        }
                        if (fsEl.tagName === 'IFRAME' || fsEl.tagName === 'FRAME') {
                            try {
                                if (fsEl.contentDocument) {
                                    var frameRes = classifyVideo(findVideoInRoot(fsEl.contentDocument, 0));
                                    if (frameRes) return frameRes;
                                }
                            } catch (e) {}
                        }
                    }

                    var videos = document.querySelectorAll('video');
                    var playing = [];
                    for (var j = 0; j < videos.length; j++) {
                        if (!videos[j].paused && !videos[j].ended) {
                            playing.push(videos[j]);
                        }
                    }
                    if (playing.length > 0) {
                        var playingRes = classifyVideo(playing[0]);
                        if (playingRes) return playingRes;
                    }
                    if (videos.length === 1) {
                        var singleRes = classifyVideo(videos[0]);
                        if (singleRes) return singleRes;
                    }
                    return 'landscape';
                } catch (e) {
                    return 'landscape';
                }
            })();
        """.trimIndent()
    }
}
