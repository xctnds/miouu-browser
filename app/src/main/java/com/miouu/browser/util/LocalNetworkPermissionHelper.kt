package com.miouu.browser.util

import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import androidx.core.content.ContextCompat

/**
 * Handles Android 17 (API 37+) Local Network Protection permission (`ACCESS_LOCAL_NETWORK`)
 * required for WebViews targeting SDK 37+ to access router admin pages and LAN hosts.
 */
object LocalNetworkPermissionHelper {
    const val PERMISSION_ACCESS_LOCAL_NETWORK = "android.permission.ACCESS_LOCAL_NETWORK"

    private fun isPermissionEnforcedByPlatform(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= 37) return true
        return runCatching {
            context.packageManager.getPermissionInfo(PERMISSION_ACCESS_LOCAL_NETWORK, 0)
            true
        }.getOrDefault(false)
    }

    fun needsLocalNetworkPermission(context: Context): Boolean {
        if (!isPermissionEnforcedByPlatform(context)) return false
        return ContextCompat.checkSelfPermission(
            context,
            PERMISSION_ACCESS_LOCAL_NETWORK,
        ) != PackageManager.PERMISSION_GRANTED
    }

    fun isPossibleLocalNetworkError(
        context: Context,
        url: String,
        description: CharSequence?,
    ): Boolean {
        if (UrlUtils.isLocalNetworkUrl(url)) return true
        val desc = description?.toString().orEmpty().uppercase()
        val isLocalNetworkHint = desc.contains("LOCAL_NETWORK") ||
            desc.contains("EPERM") ||
            desc.contains("ACCESS_DENIED") ||
            desc.contains("PERMISSION")
        if (isLocalNetworkHint) return true

        // 仅在存在有效 Wi-Fi / 以太网局域网连接时才将 ADDRESS_UNREACHABLE 视为可能的局域网权限受限，
        // 避免飞行模式或公网断网时对普通公网站点误弹本地网络权限请求。
        if (desc.contains("ADDRESS_UNREACHABLE") && hasActiveLocalTransport(context)) {
            return true
        }
        return false
    }

    private fun hasActiveLocalTransport(context: Context): Boolean {
        return runCatching {
            val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
            val network = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(network) ?: return false
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
        }.getOrDefault(false)
    }
}
