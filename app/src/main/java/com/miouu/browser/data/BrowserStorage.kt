package com.miouu.browser.data

import android.content.Context
import com.miouu.browser.model.Bookmark
import com.miouu.browser.model.BookmarkSyncConfig
import com.miouu.browser.model.BottomBarStyle
import com.miouu.browser.model.HistoryItem
import com.miouu.browser.model.SearchEngine
import com.miouu.browser.model.TranslationProvider
import com.miouu.browser.util.FaviconFetcher
import com.miouu.browser.util.UrlUtils
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

class BrowserStorage(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(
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

    fun getBottomBarStyle(): BottomBarStyle {
        return BottomBarStyle.fromId(prefs.getString(KEY_BOTTOM_BAR_STYLE, BottomBarStyle.FLOATING.id))
    }

    fun saveBottomBarStyle(style: BottomBarStyle) {
        prefs.edit().putString(KEY_BOTTOM_BAR_STYLE, style.id).apply()
    }

    fun getTranslationProvider(): TranslationProvider {
        return TranslationProvider.fromId(
            prefs.getString(KEY_TRANSLATION_PROVIDER, TranslationProvider.BING.id)
        )
    }

    fun saveTranslationProvider(provider: TranslationProvider) {
        prefs.edit().putString(KEY_TRANSLATION_PROVIDER, provider.id).apply()
    }

    fun getBookmarkSyncConfig(): BookmarkSyncConfig {
        return BookmarkSyncConfig(
            endpointUrl = prefs.getString(KEY_SYNC_ENDPOINT_URL, "").orEmpty(),
            token = prefs.getString(KEY_SYNC_TOKEN, "").orEmpty(),
            autoSync = prefs.getBoolean(KEY_SYNC_AUTO_ENABLED, true),
            lastSyncedAt = prefs.getLong(KEY_SYNC_LAST_SYNCED_AT, 0L),
        )
    }

    fun saveBookmarkSyncConfig(config: BookmarkSyncConfig): BookmarkSyncConfig {
        val normalized = config.copy(
            endpointUrl = BookmarkSyncClient.normalizeEndpointUrl(config.endpointUrl),
            token = config.token.trim(),
        )
        prefs.edit()
            .putString(KEY_SYNC_ENDPOINT_URL, normalized.endpointUrl)
            .putString(KEY_SYNC_TOKEN, normalized.token)
            .putBoolean(KEY_SYNC_AUTO_ENABLED, normalized.autoSync)
            .putLong(KEY_SYNC_LAST_SYNCED_AT, normalized.lastSyncedAt)
            .apply()
        return normalized
    }

    fun updateLastSyncedAt(timestamp: Long): BookmarkSyncConfig {
        prefs.edit().putLong(KEY_SYNC_LAST_SYNCED_AT, timestamp).apply()
        return getBookmarkSyncConfig()
    }

    fun getBookmarksUpdatedAt(): Long {
        return prefs.getLong(KEY_BOOKMARKS_UPDATED_AT, 0L)
    }

    fun setBookmarksUpdatedAt(timestamp: Long) {
        prefs.edit().putLong(KEY_BOOKMARKS_UPDATED_AT, timestamp.coerceAtLeast(0L)).apply()
    }

    fun replaceBookmarksFromCloud(
        remoteBookmarks: List<Bookmark>,
        remoteUpdatedAt: Long,
    ): List<Bookmark> {
        val currentBookmarks = getBookmarks()
        val existingIconMap = buildBookmarkIconMap(currentBookmarks)
        val cachedIconIndex = FaviconFetcher.buildCachedIconIndex(appContext)
        val previousPaths = currentBookmarks.mapNotNull { it.iconPath }

        val hydrated = remoteBookmarks.map { item ->
            val host = UrlUtils.extractNormalizedHost(item.url)
            val resolvedIcon = existingIconMap[host]
                ?: FaviconFetcher.lookupCachedIcon(cachedIconIndex, item.url)
            item.copy(iconPath = resolvedIcon)
        }

        saveBookmarks(hydrated, markUserUpdated = false)
        setBookmarksUpdatedAt(remoteUpdatedAt)
        cleanupOrphanedIcons(previousPaths, bookmarks = hydrated)
        return hydrated
    }

    fun getBookmarks(): List<Bookmark> {
        val rawJson = prefs.getString(KEY_BOOKMARKS, null)
        if (rawJson == null) {
            val defaults = defaultBookmarks()
            saveBookmarks(defaults, markUserUpdated = false)
            return defaults
        }
        if (rawJson.isBlank()) {
            return emptyList()
        }

        return runCatching {
            val array = JSONArray(rawJson)
            buildList(array.length()) {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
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
            defaultBookmarks().also { saveBookmarks(it, markUserUpdated = false) }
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
            UrlUtils.isSamePage(it.url, normalizedUrl)
        }
        val replacedPaths = mutableListOf<String>()
        if (existingIndex >= 0) {
            val existing = current[existingIndex]
            val nextIconPath = iconPath ?: existing.iconPath
            if (nextIconPath != null && existing.iconPath != null && existing.iconPath != nextIconPath) {
                replacedPaths.add(existing.iconPath)
            }
            current[existingIndex] = existing.copy(
                title = displayTitle,
                url = normalizedUrl,
                iconPath = nextIconPath,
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
        cleanupOrphanedIcons(replacedPaths, bookmarks = current)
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
        cleanupOrphanedIcons(oldIconPaths, bookmarks = updated)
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
            val bookmarkHost = UrlUtils.extractNormalizedHost(bookmark.url)
            val matchedByHost = UrlUtils.isSameNormalizedHost(bookmark.url, pageUrl)
            // 仅当重定向后域名与原书签域名兼容（如 google.com -> google.com.hk 或同主域子域）
            // 才允许通过 sourceBookmarkId 更新，防止第三方跳转覆盖无关书签图标。
            val matchedById = sourceBookmarkId != null &&
                bookmark.id == sourceBookmarkId &&
                isCompatibleRedirectHost(bookmarkHost, pageHost)

            if ((matchedById || matchedByHost) &&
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
        saveBookmarks(updated, markUserUpdated = false)
        cleanupOrphanedIcons(replacedPaths, bookmarks = updated)
        return updated
    }

    private fun isCompatibleRedirectHost(bookmarkHost: String, pageHost: String): Boolean {
        if (bookmarkHost.isBlank() || pageHost.isBlank()) return false
        if (bookmarkHost == pageHost) return true
        if (pageHost.endsWith(".$bookmarkHost") || bookmarkHost.endsWith(".$pageHost")) return true
        // 仅允许根域名与地区顶级域重定向（如 google.com -> google.com.hk），排除多级子域前缀巧合（如 docs.google.com vs docs.github.com）
        val bookmarkParts = bookmarkHost.split('.')
        val pageParts = pageHost.split('.')
        return bookmarkParts.size == 2 &&
            pageParts.size in 2..3 &&
            bookmarkParts[0].length >= 3 &&
            bookmarkParts[0] == pageParts[0] &&
            (pageParts.size == 2 || pageParts[1] == bookmarkParts[1])
    }

    fun removeBookmark(bookmarkId: String): List<Bookmark> {
        val current = getBookmarks()
        val removedPaths = current.filter { it.id == bookmarkId }.mapNotNull { it.iconPath }
        val updated = current.filterNot { it.id == bookmarkId }
        saveBookmarks(updated)
        cleanupOrphanedIcons(candidatePaths = removedPaths, bookmarks = updated)
        return updated
    }

    fun reorderBookmarks(orderedIds: List<String>): List<Bookmark> {
        val current = getBookmarks()
        if (current.size <= 1) return current

        val byId = current.associateBy { it.id }
        val seenIds = HashSet<String>(current.size)
        val reordered = ArrayList<Bookmark>(current.size)

        orderedIds.forEach { id ->
            val item = byId[id]
            if (item != null && seenIds.add(id)) {
                reordered.add(item)
            }
        }
        // 将未出现在 orderedIds 中的现有书签按原相对顺序保底追加，防止并发变更丢失数据
        current.forEach { item ->
            if (seenIds.add(item.id)) {
                reordered.add(item)
            }
        }

        if (reordered.map { it.id } == current.map { it.id }) {
            return current
        }

        saveBookmarks(reordered, markUserUpdated = true)
        return reordered
    }

    private fun cleanupOrphanedIcons(
        candidatePaths: Collection<String>,
        bookmarks: List<Bookmark> = getBookmarks(),
        history: List<HistoryItem> = readRawHistory(),
    ) {
        if (candidatePaths.isEmpty()) return
        val activePaths = buildSet {
            bookmarks.forEach { bookmark ->
                bookmark.iconPath?.takeIf { it.isNotBlank() }?.let(::add)
            }
            history.forEach { item ->
                item.iconPath?.takeIf { it.isNotBlank() }?.let(::add)
            }
        }
        candidatePaths.distinct().forEach { oldPath ->
            if (oldPath !in activePaths) {
                FaviconFetcher.deleteFileQuietly(oldPath)
            }
        }
    }

    private fun saveBookmarks(
        bookmarks: List<Bookmark>,
        markUserUpdated: Boolean = true,
    ) {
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
        prefs.edit().apply {
            putString(KEY_BOOKMARKS, array.toString())
            if (markUserUpdated) {
                putLong(KEY_BOOKMARKS_UPDATED_AT, System.currentTimeMillis())
            }
        }.apply()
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
        val raw = readRawHistory()
        if (raw.isEmpty() || raw.none { it.iconPath == null }) return raw

        val bookmarkIconsByHost = buildBookmarkIconMap()
        val cachedIconIndex = FaviconFetcher.buildCachedIconIndex(appContext)
        var changed = false
        val backfilled = raw.map { item ->
            if (item.iconPath != null) {
                item
            } else {
                val host = UrlUtils.extractNormalizedHost(item.url)
                val resolved = bookmarkIconsByHost[host]
                    ?: FaviconFetcher.lookupCachedIcon(cachedIconIndex, item.url)
                if (resolved != null) {
                    changed = true
                    item.copy(iconPath = resolved)
                } else {
                    item
                }
            }
        }
        if (changed) {
            saveHistory(backfilled)
        }
        return backfilled
    }

    fun addHistoryEntry(
        title: String,
        url: String,
        iconPath: String? = null,
        visitedAt: Long = System.currentTimeMillis(),
    ): List<HistoryItem> {
        val trimmedUrl = url.trim()
        if (!UrlUtils.isHttpOrHttpsUrl(trimmedUrl)) return getHistory()
        val displayTitle = title.trim().ifBlank {
            UrlUtils.extractDisplayHost(trimmedUrl).ifBlank { trimmedUrl }
        }
        val current = readRawHistory().toMutableList()
        val resolvedIconPath = resolveIconPathForUrl(
            url = trimmedUrl,
            candidatePath = iconPath,
            existingHistory = current,
        )
        // Deduplicate immediately repeated visits to the exact same URL (e.g. reload or late title update)
        val top = current.firstOrNull()
        val replacedPaths = mutableListOf<String>()
        if (top != null && top.url.equals(trimmedUrl, ignoreCase = true) &&
            (visitedAt - top.visitedAt) in 0L..60_000L
        ) {
            val nextIconPath = if (resolvedIconPath != null &&
                FaviconFetcher.shouldReplaceIcon(top.iconPath, resolvedIconPath)
            ) {
                top.iconPath?.takeIf { it != resolvedIconPath }?.let(replacedPaths::add)
                resolvedIconPath
            } else {
                top.iconPath
            }
            current[0] = top.copy(
                title = displayTitle,
                visitedAt = visitedAt,
                iconPath = nextIconPath,
            )
        } else {
            current.add(
                0,
                HistoryItem(
                    id = UUID.randomUUID().toString(),
                    title = displayTitle,
                    url = trimmedUrl,
                    visitedAt = visitedAt,
                    iconPath = resolvedIconPath,
                )
            )
        }
        val trimmedList = if (current.size > MAX_HISTORY_ITEMS) {
            current.subList(MAX_HISTORY_ITEMS, current.size)
                .mapNotNull { it.iconPath }
                .let(replacedPaths::addAll)
            current.subList(0, MAX_HISTORY_ITEMS).toList()
        } else {
            current.toList()
        }
        saveHistory(trimmedList)
        cleanupOrphanedIcons(replacedPaths, history = trimmedList)
        return trimmedList
    }

    fun updateHistoryIcon(
        pageUrl: String,
        iconPath: String,
    ): List<HistoryItem>? {
        if (iconPath.isBlank() || !File(iconPath).exists()) return null
        val current = readRawHistory()
        if (current.isEmpty()) return null
        var changed = false
        val replacedPaths = mutableListOf<String>()

        val updated = current.map { item ->
            val matchedByHost = UrlUtils.isSameNormalizedHost(item.url, pageUrl)

            if (matchedByHost &&
                FaviconFetcher.shouldReplaceIcon(item.iconPath, iconPath)
            ) {
                changed = true
                item.iconPath?.takeIf { it != iconPath }?.let(replacedPaths::add)
                item.copy(iconPath = iconPath)
            } else {
                item
            }
        }

        if (!changed) return null
        saveHistory(updated)
        cleanupOrphanedIcons(replacedPaths, history = updated)
        return updated
    }

    fun removeHistoryItem(id: String): List<HistoryItem> {
        val current = readRawHistory()
        val removedPaths = current.filter { it.id == id }.mapNotNull { it.iconPath }
        val updated = current.filterNot { it.id == id }
        saveHistory(updated)
        cleanupOrphanedIcons(removedPaths, history = updated)
        return updated
    }

    fun clearHistory(): List<HistoryItem> {
        val removedPaths = readRawHistory().mapNotNull { it.iconPath }
        prefs.edit().remove(KEY_HISTORY).apply()
        cleanupOrphanedIcons(removedPaths, history = emptyList())
        return emptyList()
    }

    private fun readRawHistory(): List<HistoryItem> {
        val rawJson = prefs.getString(KEY_HISTORY, null)
        if (rawJson.isNullOrBlank()) return emptyList()
        return runCatching {
            val array = JSONArray(rawJson)
            buildList(array.length()) {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val id = obj.optString("id").ifBlank { UUID.randomUUID().toString() }
                    val title = obj.optString("title")
                    val url = obj.optString("url")
                    val visitedAt = obj.optLong("visitedAt", 0L)
                    val iconPath = obj.optString("iconPath")
                        .takeIf { it.isNotBlank() && File(it).exists() }
                    if (url.isNotBlank() && visitedAt > 0L) {
                        add(
                            HistoryItem(
                                id = id,
                                title = title.ifBlank { UrlUtils.extractDisplayHost(url).ifBlank { url } },
                                url = url,
                                visitedAt = visitedAt,
                                iconPath = iconPath,
                            )
                        )
                    }
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun buildBookmarkIconMap(bookmarks: List<Bookmark> = getBookmarks()): Map<String, String> {
        val map = HashMap<String, String>()
        bookmarks.forEach { bookmark ->
            val path = bookmark.iconPath?.takeIf { it.isNotBlank() && File(it).exists() }
                ?: return@forEach
            val host = UrlUtils.extractNormalizedHost(bookmark.url)
            if (host.isNotBlank()) {
                val existing = map[host]
                if (existing == null || FaviconFetcher.shouldReplaceIcon(existing, path)) {
                    map[host] = path
                }
            }
        }
        return map
    }

    private fun resolveIconPathForUrl(
        url: String,
        candidatePath: String?,
        existingHistory: List<HistoryItem>,
    ): String? {
        if (!candidatePath.isNullOrBlank() && File(candidatePath).exists()) {
            return candidatePath
        }
        val host = UrlUtils.extractNormalizedHost(url)
        if (host.isNotBlank()) {
            val fromHistory = existingHistory.firstOrNull { item ->
                !item.iconPath.isNullOrBlank() &&
                    UrlUtils.extractNormalizedHost(item.url) == host &&
                    File(item.iconPath).exists()
            }?.iconPath
            if (fromHistory != null) return fromHistory

            val fromBookmark = getBookmarks().firstOrNull { bookmark ->
                !bookmark.iconPath.isNullOrBlank() &&
                    UrlUtils.extractNormalizedHost(bookmark.url) == host &&
                    File(bookmark.iconPath).exists()
            }?.iconPath
            if (fromBookmark != null) return fromBookmark
        }
        return FaviconFetcher.findCachedIconPath(appContext, url)
    }

    private fun saveHistory(items: List<HistoryItem>) {
        val array = JSONArray()
        items.forEach { item ->
            val obj = JSONObject().apply {
                put("id", item.id)
                put("title", item.title)
                put("url", item.url)
                put("visitedAt", item.visitedAt)
                if (!item.iconPath.isNullOrBlank()) {
                    put("iconPath", item.iconPath)
                }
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
        private const val KEY_BOTTOM_BAR_STYLE = "bottom_bar_style"
        private const val KEY_TRANSLATION_PROVIDER = "translation_provider"
        private const val KEY_BOOKMARKS_UPDATED_AT = "bookmarks_updated_at"
        private const val KEY_SYNC_ENDPOINT_URL = "bookmark_sync_endpoint_url"
        private const val KEY_SYNC_TOKEN = "bookmark_sync_token"
        private const val KEY_SYNC_AUTO_ENABLED = "bookmark_sync_auto_enabled"
        private const val KEY_SYNC_LAST_SYNCED_AT = "bookmark_sync_last_synced_at"

        private const val MAX_HISTORY_ITEMS = 500

        private const val DEFAULT_CAPSULE_TRANSPARENCY = 0.25f
        const val MAX_CAPSULE_TRANSPARENCY = 0.75f
    }
}
