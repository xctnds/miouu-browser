package com.miouu.browser.model

import android.net.Uri
import androidx.annotation.DrawableRes
import com.miouu.browser.R

enum class SearchEngine(
    val id: String,
    val displayName: String,
    @param:DrawableRes @get:DrawableRes val iconRes: Int,
    private val queryPrefix: String,
) {
    GOOGLE(
        id = "google",
        displayName = "Google",
        iconRes = R.drawable.ic_search_google,
        queryPrefix = "https://www.google.com/search?q=",
    ),
    BING(
        id = "bing",
        displayName = "Bing",
        iconRes = R.drawable.ic_search_bing,
        queryPrefix = "https://www.bing.com/search?q=",
    );

    fun buildSearchUrl(query: String): String {
        return queryPrefix + Uri.encode(query.trim())
    }

    companion object {
        fun fromId(id: String?): SearchEngine {
            return entries.firstOrNull { it.id == id } ?: GOOGLE
        }
    }
}
