package com.miouu.browser.model

data class BookmarkSyncConfig(
    val endpointUrl: String = "",
    val token: String = "",
    val autoSync: Boolean = true,
    val lastSyncedAt: Long = 0L,
) {
    val isConfigured: Boolean
        get() = endpointUrl.isNotBlank() && token.isNotBlank()
}
