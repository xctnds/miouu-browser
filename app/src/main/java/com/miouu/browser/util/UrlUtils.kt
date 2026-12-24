package com.miouu.browser.util

import android.net.Uri
import android.util.Patterns
import com.miouu.browser.model.SearchEngine

object UrlUtils {

    private data class ParsedHttpAuthority(
        val scheme: String,
        val host: String,
        val port: Int,
    )

    private val SCHEME_REGEX = Regex("^[a-zA-Z][a-zA-Z0-9+.-]*://.*")
    private val LOCALHOST_OR_IP_REGEX = Regex(
        "^(localhost|\\d{1,3}(\\.\\d{1,3}){3}|\\[[0-9a-fA-F:]+])(:\\d{1,5})?(/.*)?$",
        RegexOption.IGNORE_CASE,
    )
    private val DOMAIN_LIKE_REGEX = Regex(
        "^[a-zA-Z0-9-]+(\\.[a-zA-Z0-9-]+)+(:\\d{1,5})?(/.*)?$",
    )
    private val IPV4_REGEX = Regex("^(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})$")
    private val LOCAL_SUFFIXES = listOf(
        ".local",
        ".lan",
        ".home",
        ".internal",
        ".localhost",
        ".localdomain",
        ".home.arpa",
    )
    private val ROUTER_ADMIN_DOMAINS = setOf(
        "miwifi.com",
        "router.miwifi.com",
        "www.miwifi.com",
        "tplogin.cn",
        "melogin.cn",
        "falogin.cn",
        "mwlogin.cn",
        "tendawifi.com",
        "routerlogin.net",
        "routerlogin.com",
        "router.asus.com",
        "asusrouter.com",
        "tplinkwifi.net",
        "tplinklogin.net",
        "hiwifi.com",
        "phicomm.me",
        "homerouter.cpe",
        "linksyssmartwifi.com",
        "myrepeater.net",
        "re.jcg.cn",
    )

    fun isDirectUrlInput(rawInput: String): Boolean {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return false

        if (isHttpOrHttpsUrl(trimmed) ||
            trimmed.startsWith("about:", ignoreCase = true) ||
            trimmed.startsWith("file://", ignoreCase = true)
        ) {
            return true
        }

        if (!trimmed.contains(" ")) {
            if (LOCALHOST_OR_IP_REGEX.matches(trimmed)) {
                return true
            }
            if (DOMAIN_LIKE_REGEX.matches(trimmed) || Patterns.WEB_URL.matcher(trimmed).matches()) {
                return true
            }
        }
        return false
    }

    fun formatUrlForDisplay(url: String): String {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return ""
        val withoutScheme = when {
            trimmed.startsWith("https://", ignoreCase = true) -> trimmed.substring(8)
            trimmed.startsWith("http://", ignoreCase = true) -> trimmed.substring(7)
            else -> trimmed
        }
        return withoutScheme.trimEnd('/')
    }

    /**
     * Resolves raw user input from the search/address bar into a navigable URL.
     * - Full URLs with scheme (http/https/about/file) are loaded directly.
     * - Localhost, IP addresses, .local/.lan and common router admin domains get http:// prepended.
     * - Other domain-like strings get https:// prepended.
     * - Plain search keywords are queried via the selected search engine.
     */
    fun resolveInputToUrl(rawInput: String, searchEngine: SearchEngine): String {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return ""

        if (isHttpOrHttpsUrl(trimmed) ||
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
                val candidateHttp = "http://$trimmed"
                return if (isLocalNetworkUrl(candidateHttp)) candidateHttp else "https://$trimmed"
            }
        }

        return searchEngine.buildSearchUrl(trimmed)
    }

    private val EMBEDDED_URL_REGEX = Regex(
        """(https?://[^\s<>"'()（）\[\]【】《》“”‘’]+|www\.[a-zA-Z0-9-]+(\.[a-zA-Z0-9-]+)+(:[0-9]{1,5})?(/[^\s<>"'()（）\[\]【】《》“”‘’]*)?)""",
        RegexOption.IGNORE_CASE,
    )
    private val EMAIL_ONLY_REGEX = Regex("""^[^\s@]+@[^\s@]+\.[^\s@]+$""")
    private val PURE_NUMBER_OR_VERSION_REGEX = Regex("""^\d+(\.\d+)+$""")

    /**
     * Extracts a navigable HTTP/HTTPS URL from user-selected web text, or returns null when
     * the selection does not look like a URL.
     */
    fun extractUrlFromSelectedText(rawText: String): String? {
        val trimmed = rawText.trim()
        if (trimmed.isEmpty() || trimmed.length > 2048) return null

        val cleaned = trimmed
            .trimStart('(', '（', '[', '【', '<', '《', '"', '\'', '“', '‘')
            .trimEnd(')', '）', ']', '】', '>', '》', '"', '\'', '”', '’', '.', ',', ';', ':', '!', '?', '，', '。', '；', '：', '！', '？')
            .trim()

        if (cleaned.isNotEmpty() && !cleaned.any { it.isWhitespace() }) {
            if (EMAIL_ONLY_REGEX.matches(cleaned) || PURE_NUMBER_OR_VERSION_REGEX.matches(cleaned)) {
                return null
            }
            if (isHttpOrHttpsUrl(cleaned)) {
                return cleaned
            }
            if (LOCALHOST_OR_IP_REGEX.matches(cleaned)) {
                return "http://$cleaned"
            }
            if (Patterns.WEB_URL.matcher(cleaned).matches()) {
                val candidateHttp = "http://$cleaned"
                return if (isLocalNetworkUrl(candidateHttp)) candidateHttp else "https://$cleaned"
            }
        }

        // 若选中内容包含少量附带文字（如“地址：https://...”），尝试提取其中的明确网址
        if (trimmed.length <= 300) {
            val match = EMBEDDED_URL_REGEX.find(trimmed)?.value
                ?.trimEnd('.', ',', ';', ':', '!', '?', ')', '）', ']', '】', '>', '》', '"', '\'', '”', '’', '，', '。', '；', '：', '！', '？')
                ?.trim()
            if (!match.isNullOrEmpty() && !EMAIL_ONLY_REGEX.matches(match)) {
                return if (isHttpOrHttpsUrl(match)) match else "https://$match"
            }
        }

        return null
    }

    /**
     * Returns true when the URL points to a LAN/router/loopback host that requires
     * Android 17's `ACCESS_LOCAL_NETWORK` permission.
     */
    fun isLocalNetworkUrl(rawUrl: String): Boolean {
        val host = parseHttpAuthority(rawUrl)?.host ?: return false
        if (host == "localhost" || host == "::1" || host == "[::1]") return true
        if (LOCAL_SUFFIXES.any { host.endsWith(it) }) return true
        if (host in ROUTER_ADMIN_DOMAINS) return true
        if (!host.contains('.') && !host.contains(':')) return true

        if (isLocalIpv4(host)) return true

        val unbracketed = host.removePrefix("[").removeSuffix("]")
        if (unbracketed.contains(':')) {
            val lower = unbracketed.lowercase()
            if (lower == "::1" || lower == "0:0:0:0:0:0:0:1") return true
            if (lower.startsWith("::ffff:")) {
                val mappedIpv4 = lower.removePrefix("::ffff:")
                if (isLocalIpv4(mappedIpv4)) return true
            }
            return lower.startsWith("fe8") ||
                lower.startsWith("fe9") ||
                lower.startsWith("fea") ||
                lower.startsWith("feb") ||
                lower.startsWith("fc") ||
                lower.startsWith("fd")
        }

        return false
    }

    private fun isLocalIpv4(host: String): Boolean {
        val ipv4Match = IPV4_REGEX.matchEntire(host) ?: return false
        val a = ipv4Match.groupValues[1].toIntOrNull() ?: return false
        val b = ipv4Match.groupValues[2].toIntOrNull() ?: return false
        val c = ipv4Match.groupValues[3].toIntOrNull() ?: return false
        val d = ipv4Match.groupValues[4].toIntOrNull() ?: return false
        if (a !in 0..255 || b !in 0..255 || c !in 0..255 || d !in 0..255) return false
        return a == 0 ||
            a == 10 ||
            a == 127 ||
            (a == 192 && b == 168) ||
            (a == 172 && b in 16..31) ||
            (a == 169 && b == 254) ||
            (a == 100 && b in 64..127)
    }

    /**
     * Normalizes a bookmark URL by prepending http:// for local/LAN addresses or https:// otherwise.
     */
    fun normalizeBookmarkUrl(rawUrl: String): String {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return ""
        if (SCHEME_REGEX.matches(trimmed)) return trimmed
        if (LOCALHOST_OR_IP_REGEX.matches(trimmed)) return "http://$trimmed"
        val candidateHttp = "http://$trimmed"
        return if (isLocalNetworkUrl(candidateHttp)) candidateHttp else "https://$trimmed"
    }

    /**
     * Extracts a clean display host/domain from a URL for address bar or bookmark badges.
     */
    fun extractDisplayHost(url: String): String {
        if (url.isBlank()) return ""
        return runCatching {
            val host = Uri.parse(url).host.orEmpty()
            if (host.startsWith("www.", ignoreCase = true)) {
                host.substring(4)
            } else {
                host
            }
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

    /**
     * 页面级匹配：比较规范化主机、路径与查询参数（忽略末尾 `/` 与 `#fragment`），
     * 用于判断当前页面是否已收藏以及书签去重，避免同路径不同 query 的页面误判为同一页。
     */
    fun isSamePage(urlA: String, urlB: String): Boolean {
        if (urlA.isBlank() || urlB.isBlank()) return false
        val strippedA = stripFragment(urlA.trim()).trimEnd('/')
        val strippedB = stripFragment(urlB.trim()).trimEnd('/')
        if (strippedA.equals(strippedB, ignoreCase = true)) return true
        val uriA = runCatching { Uri.parse(strippedA) }.getOrNull() ?: return false
        val uriB = runCatching { Uri.parse(strippedB) }.getOrNull() ?: return false
        val hostA = extractNormalizedHost(strippedA)
        val hostB = extractNormalizedHost(strippedB)
        if (hostA.isBlank() || hostA != hostB) return false
        val pathA = uriA.path.orEmpty().trimEnd('/')
        val pathB = uriB.path.orEmpty().trimEnd('/')
        if (pathA != pathB) return false
        return uriA.encodedQuery.orEmpty() == uriB.encodedQuery.orEmpty()
    }

    /**
     * 站点级匹配：仅比较规范化主机名（用于更新同站点书签/历史记录的网站图标）。
     */
    fun isSameNormalizedHost(urlA: String, urlB: String): Boolean {
        val hostA = extractNormalizedHost(urlA)
        val hostB = extractNormalizedHost(urlB)
        return hostA.isNotBlank() && hostA == hostB
    }

    fun isWebUrl(url: String): Boolean {
        val lower = url.trim().lowercase()
        return lower.startsWith("http://") ||
            lower.startsWith("https://") ||
            lower.startsWith("about:") ||
            lower.startsWith("data:") ||
            lower.startsWith("blob:") ||
            lower.startsWith("file://")
    }

    fun isHttpOrHttpsUrl(url: String): Boolean {
        val trimmed = url.trim()
        return trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
    }

    fun stripFragment(url: String): String {
        val hashIndex = url.indexOf('#')
        return if (hashIndex >= 0) url.substring(0, hashIndex) else url
    }

    fun isSameDocumentIgnoringFragment(urlA: String, urlB: String): Boolean {
        val a = urlA.trim()
        val b = urlB.trim()
        return a.isNotEmpty() && b.isNotEmpty() && stripFragment(a) == stripFragment(b)
    }

    fun isSameOrigin(urlA: String, urlB: String): Boolean {
        val parsedA = parseHttpAuthority(urlA) ?: return false
        val parsedB = parseHttpAuthority(urlB) ?: return false
        return parsedA == parsedB
    }

    private fun parseHttpAuthority(rawUrl: String): ParsedHttpAuthority? {
        val trimmed = rawUrl.trim()
        if (!isHttpOrHttpsUrl(trimmed)) return null
        val schemeEnd = trimmed.indexOf("://")
        if (schemeEnd <= 0) return null
        val scheme = trimmed.substring(0, schemeEnd).lowercase()
        val afterScheme = trimmed.substring(schemeEnd + 3)
        val authorityEnd = afterScheme.indexOfAny(charArrayOf('/', '?', '#')).let {
            if (it >= 0) it else afterScheme.length
        }
        val authority = afterScheme.substring(0, authorityEnd).substringAfterLast('@').trim()
        if (authority.isEmpty()) return null

        val defaultPort = if (scheme == "https") 443 else 80
        val (host, port) = if (authority.startsWith("[")) {
            val closeBracket = authority.indexOf(']')
            if (closeBracket < 0) return null
            val ipv6Host = authority.substring(0, closeBracket + 1).lowercase()
            val remainder = authority.substring(closeBracket + 1)
            val parsedPort = if (remainder.startsWith(":")) {
                remainder.substring(1).toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
            } else if (remainder.isEmpty()) {
                defaultPort
            } else {
                return null
            }
            ipv6Host to parsedPort
        } else {
            val colonIndex = authority.lastIndexOf(':')
            if (colonIndex > 0) {
                val parsedPort = authority.substring(colonIndex + 1).toIntOrNull()
                    ?.takeIf { it in 1..65535 } ?: return null
                authority.substring(0, colonIndex).lowercase() to parsedPort
            } else {
                authority.lowercase() to defaultPort
            }
        }
        if (host.isEmpty()) return null
        return ParsedHttpAuthority(scheme = scheme, host = host, port = port)
    }
}
