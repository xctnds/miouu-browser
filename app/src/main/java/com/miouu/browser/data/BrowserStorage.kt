package com.miouu.browser.data

import android.content.Context
import com.miouu.browser.model.Bookmark
import com.miouu.browser.model.HistoryItem
import com.miouu.browser.model.SearchEngine
import com.miouu.browser.util.FaviconFetcher
import com.miouu.browser.util.UrlUtils
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

class BrowserStorage(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE
    )

    fun getSelectedSearchEngine(): SearchEngine {
        return SearchEngine.fromId(prefs.getString(KEY_SEARCH_ENGINE, SearchEngine.GOOGLE.id))
    }

    fun saveSelectedSearchEngine(engine: SearchEngine) {
        prefs.edit().putString(KEY_SEARCH_ENGINE, engine.id).apply()
    }

    /**
     * Transparency ratio of the floating capsule bar:
     * 0.0f = fully opaque (alpha 1.0), 0.75f = 75% transparent (alpha 0.25).
     */
    fun getCapsuleTransparency(): Float {
        return prefs.getFloat(KEY_CAPSULE_TRANSPARENCY, DEFAULT_CAPSULE_TRANSPARENCY)
            .coerceIn(0f, MAX_CAPSULE_TRANSPARENCY)
    }

    fun saveCapsuleTransparency(transparency: Float) {
        prefs.edit()
            .putFloat(KEY_CAPSULE_TRANSPARENCY, transparency.coerceIn(0f, MAX_CAPSULE_TRANSPARENCY))
            .apply()
    }

    fun isAutoHideCapsuleOnScroll(): Boolean {
        return prefs.getBoolean(KEY_AUTO_HIDE_CAPSULE_ON_SCROLL, true)
    }

    fun saveAutoHideCapsuleOnScroll(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_HIDE_CAPSULE_ON_SCROLL, enabled).apply()
    }

    fun getBookmarks(): List<Bookmark> {
        val rawJson = prefs.getString(KEY_BOOKMARKS, null)
        if (rawJson == null) {
            val defaults = defaultBookmarks()
            saveBookmarks(defaults)
            return defaults
        }
        if (rawJson.isBlank()) {
            return emptyList()
        }

        return runCatching {
            val array = JSONArray(rawJson)
            buildList(array.length()) {
                for (i in 0 until array.length()) {
                    val obj = array.getJSONObject(i)
                    val id = obj.optString("id").ifBlank { UUID.randomUUID().toString() }
                    val title = obj.optString("title")
                    val url = obj.optString("url")
                    val rawIconPath = obj.optString("iconPath").takeIf { it.isNotBlank() }
                    val validIconPath = rawIconPath?.takeIf { File(it).exists() }
                    if (title.isNotBlank() && url.isNotBlank()) {
                        add(
                            Bookmark(
                                id = id,
                                title = title,
                                url = url,
                                iconPath = validIconPath,
                            )
                        )
                    }
                }
            }
        }.getOrElse {
            defaultBookmarks().also { saveBookmarks(it) }
        }
    }

    fun addBookmark(
        title: String,
        rawUrl: String,
        iconPath: String? = null,
    ): List<Bookmark> {
        val normalizedUrl = UrlUtils.normalizeBookmarkUrl(rawUrl)
        if (normalizedUrl.isBlank()) return getBookmarks()
        val displayTitle = title.trim().ifBlank {
            UrlUtils.extractDisplayHost(normalizedUrl).ifBlank { normalizedUrl }
        }
        val current = getBookmarks().toMutableList()
        val existingIndex = current.indexOfFirst {
            UrlUtils.isSamePageOrHost(it.url, normalizedUrl)
        }
        if (existingIndex >= 0) {
            val existing = current[existingIndex]
            current[existingIndex] = existing.copy(
                title = displayTitle,
                iconPath = iconPath ?: existing.iconPath,
            )
        } else {
            current.add(
                Bookmark(
                    id = UUID.randomUUID().toString(),
                    title = displayTitle,
                    url = normalizedUrl,
                    iconPath = iconPath,
                )
            )
        }
        saveBookmarks(current)
        return current
    }

    fun updateBookmark(
        bookmarkId: String,
        title: String,
        rawUrl: String,
    ): List<Bookmark> {
        val normalizedUrl = UrlUtils.normalizeBookmarkUrl(rawUrl)
        if (normalizedUrl.isBlank()) return getBookmarks()
        val displayTitle = title.trim().ifBlank {
            UrlUtils.extractDisplayHost(normalizedUrl).ifBlank { normalizedUrl }
        }
        val current = getBookmarks()
        val oldIconPaths = mutableListOf<String>()
        val updated = current.map { bookmark ->
            if (bookmark.id == bookmarkId) {
                val oldHost = UrlUtils.extractNormalizedHost(bookmark.url)
                val newHost = UrlUtils.extractNormalizedHost(normalizedUrl)
                val keepIcon = oldHost.isNotBlank() && oldHost == newHost
                if (!keepIcon) {
                    bookmark.iconPath?.let { oldIconPaths.add(it) }
                }
                bookmark.copy(
                    title = displayTitle,
                    url = normalizedUrl,
                    iconPath = if (keepIcon) bookmark.iconPath else null,
                )
            } else {
                bookmark
            }
        }
        saveBookmarks(updated)
        if (oldIconPaths.isNotEmpty()) {
            val activePaths = updated.mapNotNull { it.iconPath }.toSet()
            oldIconPaths.forEach { oldPath ->
                if (oldPath !in activePaths) {
                    FaviconFetcher.deleteFileQuietly(oldPath)
                }
            }
        }
        return updated
    }

    fun updateBookmarkIcon(
        sourceBookmarkId: String?,
        pageUrl: String,
        iconPath: String,
    ): List<Bookmark>? {
        val current = getBookmarks()
        val pageHost = UrlUtils.extractNormalizedHost(pageUrl)
        var changed = false
        val replacedPaths = mutableListOf<String>()

        val updated = current.map { bookmark ->
            val matchedByUrl = UrlUtils.isSamePageOrHost(bookmark.url, pageUrl)
            val bookmarkHost = UrlUtils.extractNormalizedHost(bookmark.url)
            val matchedByHost = pageHost.isNotBlank() && pageHost == bookmarkHost
            // Only honor sourceBookmarkId when hosts are compatible (e.g. google.com -> google.com.hk)
            // so a stale or third-party navigation can never overwrite an unrelated bookmark's icon.
            val matchedById = sourceBookmarkId != null &&
                bookmark.id == sourceBookmarkId &&
                isCompatibleRedirectHost(bookmarkHost, pageHost)

            if ((matchedById || matchedByUrl || matchedByHost) &&
                FaviconFetcher.shouldReplaceIcon(bookmark.iconPath, iconPath)
            ) {
                changed = true
                bookmark.iconPath?.takeIf { it != iconPath }?.let { replacedPaths.add(it) }
                bookmark.copy(iconPath = iconPath)
            } else {
                bookmark
            }
        }

        if (!changed) return null
        saveBookmarks(updated)

        val activePaths = updated.mapNotNull { it.iconPath }.toSet()
        replacedPaths.forEach { oldPath ->
            if (oldPath !in activePaths) {
                FaviconFetcher.deleteFileQuietly(oldPath)
            }
        }
        return updated
    }

    private fun isCompatibleRedirectHost(bookmarkHost: String, pageHost: String): Boolean {
        if (bookmarkHost.isBlank() || pageHost.isBlank()) return false
        if (bookmarkHost == pageHost) return true
        if (pageHost.endsWith(".$bookmarkHost") || bookmarkHost.endsWith(".$pageHost")) return true
        val bookmarkLabel = bookmarkHost.substringBefore('.')
        val pageLabel = pageHost.substringBefore('.')
        return bookmarkLabel.length >= 3 && bookmarkLabel == pageLabel
    }

    fun removeBookmark(bookmarkId: String): List<Bookmark> {
        val current = getBookmarks()
        val removed = current.filter { it.id == bookmarkId }
        val updated = current.filterNot { it.id == bookmarkId }
        saveBookmarks(updated)
        cleanupRemovedIcons(removed, updated)
        return updated
    }

    private fun cleanupRemovedIcons(removed: List<Bookmark>, remaining: List<Bookmark>) {
        val activePaths = remaining.mapNotNull { it.iconPath }.toSet()
        removed.mapNotNull { it.iconPath }.forEach { oldPath ->
            if (oldPath !in activePaths) {
                FaviconFetcher.deleteFileQuietly(oldPath)
            }
        }
    }

    private fun saveBookmarks(bookmarks: List<Bookmark>) {
        val array = JSONArray()
        bookmarks.forEach { bookmark ->
            val obj = JSONObject().apply {
                put("id", bookmark.id)
                put("title", bookmark.title)
                put("url", bookmark.url)
                if (!bookmark.iconPath.isNullOrBlank()) {
                    put("iconPath", bookmark.iconPath)
                }
            }
            array.put(obj)
        }
        prefs.edit().putString(KEY_BOOKMARKS, array.toString()).apply()
    }

    private fun defaultBookmarks(): List<Bookmark> = listOf(
        Bookmark(
            id = "default_google",
            title = "Google",
            url = "https://www.google.com",
        ),
        Bookmark(
            id = "default_bilibili",
            title = "B站",
            url = "https://www.bilibili.com",
        ),
    )

    fun getHistory(): List<HistoryItem> {
        val rawJson = prefs.getString(KEY_HISTORY, null)
        if (rawJson.isNullOrBlank()) return emptyList()
        return runCatching {
            val array = JSONArray(rawJson)
            buildList(array.length()) {
                for (i in 0 until array.length()) {
                    val obj = array.getJSONObject(i)
                    val id = obj.optString("id").ifBlank { UUID.randomUUID().toString() }
                    val title = obj.optString("title")
                    val url = obj.optString("url")
                    val visitedAt = obj.optLong("visitedAt", 0L)
                    if (url.isNotBlank() && visitedAt > 0L) {
                        add(
                            HistoryItem(
                                id = id,
                                title = title.ifBlank { UrlUtils.extractDisplayHost(url).ifBlank { url } },
                                url = url,
                                visitedAt = visitedAt,
                            )
                        )
                    }
                }
            }
        }.getOrDefault(emptyList())
    }

    fun addHistoryEntry(
        title: String,
        url: String,
        visitedAt: Long = System.currentTimeMillis(),
    ): List<HistoryItem> {
        val trimmedUrl = url.trim()
        if (!UrlUtils.isWebUrl(trimmedUrl)) return getHistory()
        val displayTitle = title.trim().ifBlank {
            UrlUtils.extractDisplayHost(trimmedUrl).ifBlank { trimmedUrl }
        }
        val current = getHistory().toMutableList()
        // Deduplicate immediately repeated visits to the exact same URL (e.g. reload or late title update)
        val top = current.firstOrNull()
        if (top != null && top.url.equals(trimmedUrl, ignoreCase = true) &&
            (visitedAt - top.visitedAt) in 0L..60_000L
        ) {
            current[0] = top.copy(title = displayTitle, visitedAt = visitedAt)
        } else {
            current.add(
                0,
                HistoryItem(
                    id = UUID.randomUUID().toString(),
                    title = displayTitle,
                    url = trimmedUrl,
                    visitedAt = visitedAt,
                )
            )
        }
        val trimmedList = if (current.size > MAX_HISTORY_ITEMS) {
            current.subList(0, MAX_HISTORY_ITEMS).toList()
        } else {
            current.toList()
        }
        saveHistory(trimmedList)
        return trimmedList
    }

    fun removeHistoryItem(id: String): List<HistoryItem> {
        val updated = getHistory().filterNot { it.id == id }
        saveHistory(updated)
        return updated
    }

    fun clearHistory(): List<HistoryItem> {
        prefs.edit().remove(KEY_HISTORY).apply()
        return emptyList()
    }

    private fun saveHistory(items: List<HistoryItem>) {
        val array = JSONArray()
        items.forEach { item ->
            val obj = JSONObject().apply {
                put("id", item.id)
                put("title", item.title)
                put("url", item.url)
                put("visitedAt", item.visitedAt)
            }
            array.put(obj)
        }
        prefs.edit().putString(KEY_HISTORY, array.toString()).apply()
    }

    companion object {
        private const val PREFS_NAME = "minimal_browser_prefs"
        private const val KEY_BOOKMARKS = "bookmarks_json"
        private const val KEY_HISTORY = "history_json"
        private const val KEY_SEARCH_ENGINE = "selected_search_engine"
        private const val KEY_CAPSULE_TRANSPARENCY = "capsule_transparency"
        private const val KEY_AUTO_HIDE_CAPSULE_ON_SCROLL = "auto_hide_capsule_on_scroll"

        private const val MAX_HISTORY_ITEMS = 500

        const val DEFAULT_CAPSULE_TRANSPARENCY = 0.25f
        const val MAX_CAPSULE_TRANSPARENCY = 0.75f
    }
}
