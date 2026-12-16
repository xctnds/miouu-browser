package com.miouu.browser.data

import android.net.Uri
import android.util.LruCache
import androidx.core.net.toUri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.miouu.browser.model.Bookmark
import com.miouu.browser.model.HistoryItem
import com.miouu.browser.model.SearchEngine
import com.miouu.browser.util.UrlUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

sealed interface AddressSuggestion {
    val key: String
    val submitValue: String
    val fillText: String

    data class DirectUrl(
        val displayUrl: String,
        val targetUrl: String,
    ) : AddressSuggestion {
        override val key: String get() = "direct:$targetUrl"
        override val submitValue: String get() = targetUrl
        override val fillText: String get() = displayUrl
    }

    data class BookmarkMatch(
        val bookmark: Bookmark,
    ) : AddressSuggestion {
        override val key: String get() = "bookmark:${bookmark.id}"
        override val submitValue: String get() = bookmark.url
        override val fillText: String get() = UrlUtils.formatUrlForDisplay(bookmark.url)
    }

    data class HistoryMatch(
        val item: HistoryItem,
    ) : AddressSuggestion {
        override val key: String get() = "history:${item.id}"
        override val submitValue: String get() = item.url
        override val fillText: String get() = UrlUtils.formatUrlForDisplay(item.url)
    }

    data class SearchQuery(
        val query: String,
    ) : AddressSuggestion {
        override val key: String get() = "query:${query.lowercase()}"
        override val submitValue: String get() = query
        override val fillText: String get() = query
    }

    data class SearchAction(
        val query: String,
        val engine: SearchEngine,
    ) : AddressSuggestion {
        override val key: String get() = "action:${engine.id}:${query.lowercase()}"
        override val submitValue: String get() = query
        override val fillText: String get() = query
    }
}

object AddressSuggestionEngine {

    private const val MAX_LOCAL_SITE_MATCHES = 3
    private const val MAX_LOCAL_SITE_MATCHES_FOR_URL = 4

    fun buildSuggestions(
        rawQuery: String,
        searchEngine: SearchEngine,
        bookmarks: List<Bookmark>,
        history: List<HistoryItem>,
        remoteQueries: List<String>,
        maxTotal: Int = 7,
    ): List<AddressSuggestion> {
        val trimmed = rawQuery.trim()
        if (trimmed.isEmpty() || maxTotal <= 0) return emptyList()

        val isDirectUrl = UrlUtils.isDirectUrlInput(trimmed)
        val result = ArrayList<AddressSuggestion>(maxTotal)

        val directTargetUrl = if (isDirectUrl) {
            UrlUtils.resolveInputToUrl(trimmed, searchEngine)
        } else {
            ""
        }

        if (isDirectUrl && directTargetUrl.isNotBlank()) {
            result.add(
                AddressSuggestion.DirectUrl(
                    displayUrl = UrlUtils.formatUrlForDisplay(directTargetUrl).ifBlank { trimmed },
                    targetUrl = directTargetUrl,
                )
            )
        }

        val siteLimit = if (isDirectUrl) MAX_LOCAL_SITE_MATCHES_FOR_URL else MAX_LOCAL_SITE_MATCHES
        val localSiteMatches = matchLocalSites(
            rawQuery = trimmed,
            bookmarks = bookmarks,
            history = history,
            excludeUrl = directTargetUrl,
            limit = siteLimit,
        )
        for (site in localSiteMatches) {
            if (result.size >= maxTotal) break
            result.add(site)
        }

        val seenQueries = HashSet<String>()
        if (!isDirectUrl) {
            for (suggestion in remoteQueries) {
                if (result.size >= maxTotal) break
                val cleaned = suggestion.trim()
                if (cleaned.isEmpty()) continue
                val key = cleaned.lowercase()
                if (seenQueries.add(key)) {
                    result.add(AddressSuggestion.SearchQuery(cleaned))
                }
            }

            if (result.none {
                    (it is AddressSuggestion.SearchQuery && it.query.equals(trimmed, ignoreCase = true)) ||
                        it is AddressSuggestion.SearchAction
                }
            ) {
                val searchAction = AddressSuggestion.SearchAction(trimmed, searchEngine)
                if (result.isEmpty()) {
                    result.add(searchAction)
                } else if (remoteQueries.isEmpty() && result.size < maxTotal) {
                    result.add(searchAction)
                }
            }
        }

        return result
    }

    private data class ScoredSite(
        val suggestion: AddressSuggestion,
        val normalizedPageKey: String,
        val score: Int,
        val recency: Long,
    )

    private fun matchLocalSites(
        rawQuery: String,
        bookmarks: List<Bookmark>,
        history: List<HistoryItem>,
        excludeUrl: String,
        limit: Int,
    ): List<AddressSuggestion> {
        if (limit <= 0) return emptyList()
        val queryLower = rawQuery.lowercase()
        val strippedQuery = stripUrlPrefix(queryLower)
        val tokens = queryLower.split(Regex("\\s+")).filter { it.isNotEmpty() }

        val candidates = ArrayList<ScoredSite>()

        bookmarks.forEachIndexed { index, bookmark ->
            if (excludeUrl.isNotBlank() && UrlUtils.isSamePage(bookmark.url, excludeUrl)) {
                return@forEachIndexed
            }
            val score = scoreSite(
                title = bookmark.title,
                url = bookmark.url,
                queryLower = queryLower,
                strippedQuery = strippedQuery,
                tokens = tokens,
                isBookmark = true,
            )
            if (score > 0) {
                candidates.add(
                    ScoredSite(
                        suggestion = AddressSuggestion.BookmarkMatch(bookmark),
                        normalizedPageKey = pageDedupKey(bookmark.url),
                        score = score,
                        // 书签列表靠前的权重稍高
                        recency = Long.MAX_VALUE - index,
                    )
                )
            }
        }

        history.forEach { item ->
            if (excludeUrl.isNotBlank() && UrlUtils.isSamePage(item.url, excludeUrl)) {
                return@forEach
            }
            val score = scoreSite(
                title = item.title,
                url = item.url,
                queryLower = queryLower,
                strippedQuery = strippedQuery,
                tokens = tokens,
                isBookmark = false,
            )
            if (score > 0) {
                candidates.add(
                    ScoredSite(
                        suggestion = AddressSuggestion.HistoryMatch(item),
                        normalizedPageKey = pageDedupKey(item.url),
                        score = score,
                        recency = item.visitedAt,
                    )
                )
            }
        }

        if (candidates.isEmpty()) return emptyList()

        candidates.sortWith(
            compareByDescending<ScoredSite> { it.score }
                .thenByDescending { it.recency }
        )

        val deduped = ArrayList<AddressSuggestion>(limit)
        val seenPages = HashSet<String>()
        for (candidate in candidates) {
            if (seenPages.add(candidate.normalizedPageKey)) {
                deduped.add(candidate.suggestion)
                if (deduped.size >= limit) break
            }
        }
        return deduped
    }

    private fun scoreSite(
        title: String,
        url: String,
        queryLower: String,
        strippedQuery: String,
        tokens: List<String>,
        isBookmark: Boolean,
    ): Int {
        val titleLower = title.trim().lowercase()
        val displayUrlLower = UrlUtils.formatUrlForDisplay(url).lowercase()
        val hostLower = UrlUtils.extractNormalizedHost(url)

        val baseScore = when {
            strippedQuery.isNotEmpty() && hostLower.startsWith(strippedQuery) -> 100
            titleLower.startsWith(queryLower) -> 85
            strippedQuery.isNotEmpty() && displayUrlLower.startsWith(strippedQuery) -> 78
            strippedQuery.isNotEmpty() && hostLower.contains(strippedQuery) -> 62
            titleLower.contains(queryLower) -> 52
            strippedQuery.isNotEmpty() && displayUrlLower.contains(strippedQuery) -> 42
            tokens.size > 1 && tokens.all { token ->
                titleLower.contains(token) || displayUrlLower.contains(token)
            } -> 36
            else -> 0
        }

        if (baseScore == 0) return 0
        return if (isBookmark) baseScore + 18 else baseScore
    }

    private fun stripUrlPrefix(lowerInput: String): String {
        val withoutScheme = when {
            lowerInput.startsWith("https://") -> lowerInput.substring(8)
            lowerInput.startsWith("http://") -> lowerInput.substring(7)
            else -> lowerInput
        }
        return when {
            withoutScheme.startsWith("www.") -> withoutScheme.substring(4)
            else -> withoutScheme
        }
    }

    private fun pageDedupKey(url: String): String {
        val stripped = UrlUtils.stripFragment(url.trim()).trimEnd('/')
        val host = UrlUtils.extractNormalizedHost(stripped)
        if (host.isBlank()) return stripped.lowercase()
        val uri = runCatching { stripped.toUri() }.getOrNull() ?: return stripped.lowercase()
        val path = uri.path.orEmpty().trimEnd('/')
        val query = uri.encodedQuery.orEmpty()
        return if (query.isEmpty()) "$host$path" else "$host$path?$query"
    }
}

object SearchSuggestionClient {

    private const val CONNECT_TIMEOUT_MS = 2_500
    private const val READ_TIMEOUT_MS = 2_500
    private const val MAX_RESPONSE_BYTES = 64 * 1024
    private const val MAX_REMOTE_SUGGESTIONS = 6
    private const val MAX_QUERY_LENGTH = 80

    private val cache = LruCache<String, List<String>>(48)

    fun shouldFetchRemote(rawQuery: String): Boolean {
        val trimmed = rawQuery.trim()
        if (trimmed.isEmpty() || trimmed.length > MAX_QUERY_LENGTH) return false
        if (UrlUtils.isDirectUrlInput(trimmed)) return false
        return true
    }

    fun getCached(engine: SearchEngine, rawQuery: String): List<String>? {
        val key = cacheKey(engine, rawQuery)
        synchronized(cache) {
            return cache[key]
        }
    }

    suspend fun fetchSuggestions(
        engine: SearchEngine,
        rawQuery: String,
    ): List<String> {
        val trimmed = rawQuery.trim()
        if (!shouldFetchRemote(trimmed)) return emptyList()

        getCached(engine, trimmed)?.let { return it }

        val fetched = withContext(Dispatchers.IO) {
            runCatching {
                requestRemoteSuggestions(engine, trimmed)
            }.getOrDefault(emptyList())
        }

        if (fetched.isNotEmpty()) {
            val key = cacheKey(engine, trimmed)
            synchronized(cache) {
                cache.put(key, fetched)
            }
        }
        return fetched
    }

    private fun requestRemoteSuggestions(engine: SearchEngine, query: String): List<String> {
        val encoded = Uri.encode(query)
        val endpoint = when (engine) {
            SearchEngine.GOOGLE ->
                "https://suggestqueries.google.com/complete/search?client=firefox&q=$encoded"
            SearchEngine.BING ->
                "https://api.bing.com/osjson.aspx?query=$encoded"
        }

        val connection = (URL(endpoint).openConnection() as? HttpURLConnection) ?: return emptyList()
        return try {
            connection.requestMethod = "GET"
            connection.connectTimeout = CONNECT_TIMEOUT_MS
            connection.readTimeout = READ_TIMEOUT_MS
            connection.instanceFollowRedirects = true
            connection.setRequestProperty(
                "User-Agent",
                "Mozilla/5.0 (Linux; Android 16) AppleWebKit/537.36 (KHTML, like Gecko) Mobile Safari/537.36",
            )
            connection.setRequestProperty("Accept", "application/json, text/plain, */*")

            val status = connection.responseCode
            if (status !in 200..299) return emptyList()

            val body = readBodyBounded(connection)
            parseOpenSearchSuggestions(body)
        } finally {
            connection.disconnect()
        }
    }

    private fun readBodyBounded(connection: HttpURLConnection): String {
        BufferedInputStream(connection.inputStream).use { input ->
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(4096)
            var total = 0
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                val allowed = (MAX_RESPONSE_BYTES - total).coerceAtMost(read)
                if (allowed > 0) {
                    output.write(buffer, 0, allowed)
                    total += allowed
                }
                if (total >= MAX_RESPONSE_BYTES) break
            }
            return output.toString(Charsets.UTF_8.name())
        }
    }

    private fun parseOpenSearchSuggestions(rawJson: String): List<String> {
        val trimmed = rawJson.trim()
        if (!trimmed.startsWith("[")) return emptyList()
        val root = JSONArray(trimmed)
        if (root.length() < 2) return emptyList()
        val items = root.optJSONArray(1) ?: return emptyList()
        val results = ArrayList<String>(items.length().coerceAtMost(MAX_REMOTE_SUGGESTIONS))
        for (index in 0 until items.length()) {
            val text = items.optString(index).trim()
            if (text.isNotEmpty()) {
                results.add(text)
                if (results.size >= MAX_REMOTE_SUGGESTIONS) break
            }
        }
        return results
    }

    private fun cacheKey(engine: SearchEngine, rawQuery: String): String {
        return "${engine.id}:${rawQuery.trim().lowercase()}"
    }
}

@Composable
fun rememberAddressSuggestions(
    query: String,
    searchEngine: SearchEngine,
    bookmarks: List<Bookmark>,
    history: List<HistoryItem>,
    enabled: Boolean = true,
    maxTotal: Int = 7,
): List<AddressSuggestion> {
    val trimmed = query.trim()
    var remoteQueries by remember { mutableStateOf<List<String>>(emptyList()) }

    LaunchedEffect(enabled, trimmed, searchEngine) {
        if (!enabled || !SearchSuggestionClient.shouldFetchRemote(trimmed)) {
            remoteQueries = emptyList()
            return@LaunchedEffect
        }

        val cached = SearchSuggestionClient.getCached(searchEngine, trimmed)
        if (cached != null) {
            remoteQueries = cached
            return@LaunchedEffect
        }

        // 防抖等待期间仅保留仍包含当前输入的联想，避免闪烁或短暂展示无关词
        remoteQueries = remoteQueries.filter { it.contains(trimmed, ignoreCase = true) }

        delay(220L)
        remoteQueries = SearchSuggestionClient.fetchSuggestions(searchEngine, trimmed)
    }

    return remember(enabled, trimmed, searchEngine, bookmarks, history, remoteQueries, maxTotal) {
        if (!enabled || trimmed.isEmpty()) {
            emptyList()
        } else {
            AddressSuggestionEngine.buildSuggestions(
                rawQuery = trimmed,
                searchEngine = searchEngine,
                bookmarks = bookmarks,
                history = history,
                remoteQueries = remoteQueries,
                maxTotal = maxTotal,
            )
        }
    }
}
