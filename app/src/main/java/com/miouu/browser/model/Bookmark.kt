package com.miouu.browser.model

data class Bookmark(
    val id: String,
    val title: String,
    val url: String,
    val iconPath: String? = null,
)
