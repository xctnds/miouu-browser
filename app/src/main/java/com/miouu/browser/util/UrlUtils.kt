package com.miouu.browser.util

import android.net.Uri
import android.util.Patterns
import com.miouu.browser.model.SearchEngine

object UrlUtils {

    private val SCHEME_REGEX = Regex("^[a-zA-Z][a-zA-Z0-9+.-]*://.*")
    private val LOCALHOST_OR_IP_REGEX = Regex(
        "^(localhost|\\d{1,3}(\\.\\d{1,3}){3})(:\\d{1,5})?(/.*)?$",
        RegexOption.IGNORE_CASE
    )
    private val DOMAIN_LIKE_REGEX = Regex(
        "^[a-zA-Z0-9-]+(\\.[a-zA-Z0-9-]+)+(:\\d{1,5})?(/.*)?$"
    )

    /**
     * Resolves raw user input from the search/address bar into a navigable URL.
     * - Full URLs with scheme (http/https) are loaded directly.
     * - Domain-like strings, localhost, or IP addresses get https:// prepended.
     * - Plain search keywords are queried via the selected search engine.
     */
    fun resolveInputToUrl(rawInput: String, searchEngine: SearchEngine): String {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return ""

        if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true) ||
            trimmed.startsWith("about:", ignoreCase = true) ||
            trimmed.startsWith("file://", ignoreCase = true)
        ) {
            return trimmed
        }

        if (!trimmed.contains(" ")) {
            if (LOCALHOST_OR_IP_REGEX.matches(trimmed)) {
                return "http://$trimmed"
            }
            if (DOMAIN_LIKE_REGEX.matches(trimmed) || Patterns.WEB_URL.matcher(trimmed).matches()) {
                return "https://$trimmed"
            }
        }

        return searchEngine.buildSearchUrl(trimmed)
    }

    /**
     * Normalizes a bookmark URL by automatically prepending https:// if no scheme is present.
     */
    fun normalizeBookmarkUrl(rawUrl: String): String {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return ""
        return if (SCHEME_REGEX.matches(trimmed)) {
            trimmed
        } else {
            "https://$trimmed"
        }
    }

    /**
     * Extracts a clean display host/domain from a URL for address bar or bookmark badges.
     */
    fun extractDisplayHost(url: String): String {
        if (url.isBlank()) return ""
        return runCatching {
            val host = Uri.parse(url).host.orEmpty()
            host.removePrefix("www.")
        }.getOrDefault("")
    }

    /**
     * Normalizes mobile/www subdomains (e.g. www.bilibili.com and m.bilibili.com -> bilibili.com)
     * so favicons and bookmark states stay matched across mobile redirects.
     */
    fun extractNormalizedHost(url: String): String {
        if (url.isBlank()) return ""
        return runCatching {
            val host = Uri.parse(url).host.orEmpty().lowercase()
            when {
                host.startsWith("www.") -> host.removePrefix("www.")
                host.startsWith("m.") -> host.removePrefix("m.")
                host.startsWith("mobile.") -> host.removePrefix("mobile.")
                else -> host
            }
        }.getOrDefault("")
    }

    fun isSamePageOrHost(urlA: String, urlB: String): Boolean {
        if (urlA.isBlank() || urlB.isBlank()) return false
        if (urlA.trimEnd('/').equals(urlB.trimEnd('/'), ignoreCase = true)) return true
        val uriA = runCatching { Uri.parse(urlA) }.getOrNull() ?: return false
        val uriB = runCatching { Uri.parse(urlB) }.getOrNull() ?: return false
        val hostA = extractNormalizedHost(urlA)
        val hostB = extractNormalizedHost(urlB)
        if (hostA.isBlank() || hostA != hostB) return false
        val pathA = uriA.path.orEmpty().trimEnd('/')
        val pathB = uriB.path.orEmpty().trimEnd('/')
        return pathA == pathB
    }

    fun isWebUrl(url: String): Boolean {
        val lower = url.lowercase()
        return lower.startsWith("http://") ||
            lower.startsWith("https://") ||
            lower.startsWith("about:") ||
            lower.startsWith("data:") ||
            lower.startsWith("blob:")
    }
}
