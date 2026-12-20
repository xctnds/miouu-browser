package com.miouu.browser.web

import android.app.Application
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider

/**
 * 持久化托管主浏览器的标签页与 WebView 实例，使其脱离 Composable 与 Activity 重建生命周期。
 */
class BrowserViewModel(application: Application) : ViewModel() {

    val tabManager = BrowserTabManager(application.applicationContext)

    private var exitedAndCleared = false

    fun exitAndClearCache() {
        if (exitedAndCleared) return
        exitedAndCleared = true
        tabManager.destroyAll(clearCacheOnExit = true)
    }

    override fun onCleared() {
        if (!exitedAndCleared) {
            exitedAndCleared = true
            tabManager.destroyAll(clearCacheOnExit = true)
        }
        super.onCleared()
    }

    companion object {
        fun factory(application: Application): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    if (modelClass.isAssignableFrom(BrowserViewModel::class.java)) {
                        return BrowserViewModel(application) as T
                    }
                    throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
                }
            }
    }
}
