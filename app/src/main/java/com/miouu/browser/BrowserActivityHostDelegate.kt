package com.miouu.browser

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.webkit.ValueCallback
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import com.miouu.browser.util.LocalNetworkPermissionHelper

/**
 * 统一封装 [MainActivity] 与 [com.miouu.browser.customtab.CustomTabActivity] 共享的
 * 通知权限、Android 17 本地网络权限队列及 WebView 文件选择器逻辑，消除两处重复代码。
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

    fun onDestroy() {
        pendingFileCallback?.onReceiveValue(null)
        pendingFileCallback = null
        pendingLocalNetworkCallbacks.clear()
        isRequestingLocalNetworkPermission = false
    }
}
