package com.miouu.browser.model

data class HistoryItem(
    val id: String,
    val title: String,
    val url: String,
    val visitedAt: Long,
    val iconPath: String? = null,
)
