package com.miouu.browser.web

import android.webkit.WebView
import com.miouu.browser.model.TranslationProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import kotlin.coroutines.resume

internal sealed interface TranslateResult {
    data class Success(val translatedCount: Int) : TranslateResult
    data object NothingToTranslate : TranslateResult
    data object Cancelled : TranslateResult
    data class Failure(val message: String) : TranslateResult
}

/**
 * 网页内嵌翻译引擎（无 addJavascriptInterface，保持 WebView BFCache 资格）：
 * - 通过一次性 evaluateJavascript 检测页面语言、提取文本节点并保留原文本以支持恢复原文；
 * - 支持 Bing（Edge 免鉴权 translatetext 接口）与 Google（gtx 免费网页接口）；
 * - 按批次去重请求并实时逐批回填 DOM。
 */
internal object WebPageTranslator {

    private const val MAX_NODES = 600
    private const val BING_BATCH_MAX_ITEMS = 40
    private const val BING_BATCH_MAX_CHARS = 4_000
    private const val GOOGLE_BATCH_MAX_ITEMS = 25
    private const val GOOGLE_BATCH_MAX_CHARS = 2_400
    private const val CONNECT_TIMEOUT_MS = 12_000
    private const val READ_TIMEOUT_MS = 15_000

    private const val DEFAULT_USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36 Edg/131.0.0.0"

    fun detectIsForeignPage(webView: WebView, onResult: (Boolean) -> Unit) {
        runCatching {
            webView.evaluateJavascript(DETECT_FOREIGN_PAGE_JS) { raw ->
                val isForeign = raw?.trim()?.equals("true", ignoreCase = true) == true
                onResult(isForeign)
            }
        }.onFailure {
            onResult(false)
        }
    }

    suspend fun translatePage(
        webView: WebView,
        provider: TranslationProvider,
        isStillValid: () -> Boolean,
    ): TranslateResult {
        if (!isStillValid()) return TranslateResult.Cancelled

        val rawJson = evalJsOnMain(webView, EXTRACT_TEXT_NODES_JS)
        if (!isStillValid()) return TranslateResult.Cancelled

        val items = parseExtractedNodes(rawJson)
        if (items.isEmpty()) {
            return TranslateResult.NothingToTranslate
        }

        val maxItems = when (provider) {
            TranslationProvider.BING -> BING_BATCH_MAX_ITEMS
            TranslationProvider.GOOGLE -> GOOGLE_BATCH_MAX_ITEMS
        }
        val maxChars = when (provider) {
            TranslationProvider.BING -> BING_BATCH_MAX_CHARS
            TranslationProvider.GOOGLE -> GOOGLE_BATCH_MAX_CHARS
        }

        val batches = buildBatches(items, maxItems, maxChars)
        var appliedCount = 0

        for (batch in batches) {
            if (!isStillValid()) return TranslateResult.Cancelled

            // 批次内去重，减少网络请求
            val uniqueTexts = LinkedHashMap<String, Int>()
            val indexMap = IntArray(batch.size)
            batch.forEachIndexed { idx, item ->
                val mappedIndex = uniqueTexts.getOrPut(item.coreText) { uniqueTexts.size }
                indexMap[idx] = mappedIndex
            }
            val requestTexts = uniqueTexts.keys.toList()

            val translatedUnique = try {
                withContext(Dispatchers.IO) {
                    when (provider) {
                        TranslationProvider.BING -> translateWithBing(requestTexts)
                        TranslationProvider.GOOGLE -> translateWithGoogle(requestTexts)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (appliedCount > 0) {
                    return TranslateResult.Success(appliedCount)
                }
                return TranslateResult.Failure(
                    e.message?.takeIf { it.isNotBlank() } ?: "翻译请求失败"
                )
            }

            if (!isStillValid()) return TranslateResult.Cancelled

            val payload = JSONArray()
            batch.forEachIndexed { idx, item ->
                val translated = translatedUnique.getOrNull(indexMap[idx])?.takeIf { it.isNotBlank() }
                if (translated != null && translated != item.coreText) {
                    payload.put(
                        JSONObject().apply {
                            put("id", item.id)
                            put("text", translated)
                        }
                    )
                    appliedCount++
                }
            }

            if (payload.length() > 0) {
                val applyJs = buildApplyTranslationsJs(payload.toString())
                evalJsOnMain(webView, applyJs)
            }
        }

        return if (appliedCount > 0) {
            TranslateResult.Success(appliedCount)
        } else {
            TranslateResult.NothingToTranslate
        }
    }

    suspend fun restorePage(webView: WebView) {
        evalJsOnMain(webView, RESTORE_TEXT_NODES_JS)
    }

    private data class ExtractedNode(
        val id: Int,
        val coreText: String,
    )

    private fun parseExtractedNodes(rawEvaluateResult: String?): List<ExtractedNode> {
        if (rawEvaluateResult.isNullOrBlank() || rawEvaluateResult == "null") return emptyList()
        return runCatching {
            val decoded = JSONTokener(rawEvaluateResult).nextValue()
            val array = when (decoded) {
                is String -> JSONArray(decoded)
                is JSONArray -> decoded
                else -> return@runCatching emptyList()
            }
            val list = ArrayList<ExtractedNode>(array.length())
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val id = obj.optInt("id", -1)
                val text = obj.optString("text", "")
                if (id >= 0 && text.isNotBlank()) {
                    list.add(ExtractedNode(id = id, coreText = text))
                }
            }
            list
        }.getOrDefault(emptyList())
    }

    private fun buildBatches(
        items: List<ExtractedNode>,
        maxItems: Int,
        maxChars: Int,
    ): List<List<ExtractedNode>> {
        val batches = mutableListOf<List<ExtractedNode>>()
        var current = mutableListOf<ExtractedNode>()
        var currentChars = 0
        for (item in items) {
            val len = item.coreText.length
            if (current.isNotEmpty() && (current.size >= maxItems || currentChars + len > maxChars)) {
                batches.add(current)
                current = mutableListOf()
                currentChars = 0
            }
            current.add(item)
            currentChars += len
        }
        if (current.isNotEmpty()) {
            batches.add(current)
        }
        return batches
    }

    private suspend fun translateWithBing(texts: List<String>): List<String> {
        val bodyArray = JSONArray()
        texts.forEach { text ->
            bodyArray.put(text)
        }
        val bodyBytes = bodyArray.toString().toByteArray(StandardCharsets.UTF_8)

        val endpoint = "https://edge.microsoft.com/translate/translatetext" +
            "?from=&to=zh-Hans&isEnterpriseClient=false"
        val (code, responseText) = withContext(Dispatchers.IO) {
            val connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", DEFAULT_USER_AGENT)
            }
            try {
                connection.outputStream.use { it.write(bodyBytes) }
                val status = connection.responseCode
                val body = if (status in 200..299) {
                    connection.inputStream.bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
                } else {
                    ""
                }
                status to body
            } finally {
                connection.disconnect()
            }
        }
        if (code !in 200..299) {
            throw IOException("Bing 翻译失败 (HTTP $code)")
        }
        val responseArray = JSONArray(responseText)
        if (responseArray.length() != texts.size) {
            throw IOException("Bing 返回数量不匹配")
        }
        return List(texts.size) { idx ->
            val item = responseArray.optJSONObject(idx)
            val translations = item?.optJSONArray("translations")
            translations?.optJSONObject(0)?.optString("text", texts[idx]) ?: texts[idx]
        }
    }

    private suspend fun translateWithGoogle(texts: List<String>): List<String> {
        val formBody = texts.joinToString("&") { text ->
            "q=" + URLEncoder.encode(text, StandardCharsets.UTF_8.name())
        }.toByteArray(StandardCharsets.UTF_8)

        val endpoint = "https://translate.googleapis.com/translate_a/t?client=gtx&sl=auto&tl=zh-CN"
        val parsed = withContext(Dispatchers.IO) {
            val connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
                setRequestProperty("User-Agent", DEFAULT_USER_AGENT)
            }
            try {
                connection.outputStream.use { it.write(formBody) }
                val code = connection.responseCode
                if (code !in 200..299) {
                    return@withContext null
                }
                val responseText = connection.inputStream.bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
                parseGoogleBatchResponse(responseText, texts.size)
            } catch (_: Exception) {
                null
            } finally {
                connection.disconnect()
            }
        }

        if (parsed != null) return parsed

        // 回退到单条并发请求，确保不会因为响应格式差异导致翻译失败
        val semaphore = Semaphore(4)
        return coroutineScope {
            texts.map { text ->
                async {
                    semaphore.withPermit {
                        withContext(Dispatchers.IO) {
                            translateSingleWithGoogle(text)
                        }
                    }
                }
            }.awaitAll()
        }
    }

    private fun parseGoogleBatchResponse(responseText: String, expectedSize: Int): List<String>? {
        val array = runCatching { JSONArray(responseText) }.getOrNull() ?: return null
        if (array.length() != expectedSize) return null
        val out = ArrayList<String>(expectedSize)
        for (i in 0 until expectedSize) {
            val elem = array.opt(i)
            val text = when (elem) {
                is String -> elem
                is JSONArray -> elem.optString(0, "")
                else -> ""
            }
            if (text.isBlank()) return null
            out.add(text)
        }
        return out
    }

    private fun translateSingleWithGoogle(text: String): String {
        val encoded = URLEncoder.encode(text, StandardCharsets.UTF_8.name())
        val endpoint = "https://translate.googleapis.com/translate_a/single" +
            "?client=gtx&sl=auto&tl=zh-CN&dt=t&q=$encoded"
        val connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            setRequestProperty("User-Agent", DEFAULT_USER_AGENT)
        }
        try {
            val code = connection.responseCode
            if (code !in 200..299) {
                throw IOException("Google 翻译失败 (HTTP $code)")
            }
            val responseText = connection.inputStream.bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
            val root = JSONArray(responseText)
            val sentences = root.optJSONArray(0) ?: return text
            val sb = StringBuilder()
            for (i in 0 until sentences.length()) {
                val seg = sentences.optJSONArray(i) ?: continue
                sb.append(seg.optString(0, ""))
            }
            return sb.toString().ifBlank { text }
        } finally {
            connection.disconnect()
        }
    }

    private suspend fun evalJsOnMain(webView: WebView, script: String): String? {
        return withContext(Dispatchers.Main.immediate) {
            suspendCancellableCoroutine { cont ->
                runCatching {
                    webView.evaluateJavascript(script) { value ->
                        if (cont.isActive) cont.resume(value)
                    }
                }.onFailure {
                    if (cont.isActive) cont.resume(null)
                }
            }
        }
    }

    private val DETECT_FOREIGN_PAGE_JS = """
        (function() {
            if (!document.body) return false;
            var text = (document.body.innerText || '').replace(/\s+/g, '');
            var sample = text.slice(0, 2500);
            var cjkMatches = sample.match(/[\u4E00-\u9FFF]/g);
            var foreignMatches = sample.match(/[A-Za-z\u00C0-\u024F\u0400-\u04FF\u3040-\u30FF\uAC00-\uD7AF\u0600-\u06FF\u0E00-\u0E7F]/g);
            var cjk = cjkMatches ? cjkMatches.length : 0;
            var foreign = foreignMatches ? foreignMatches.length : 0;
            var total = cjk + foreign;
            if (total < 20) {
                var lang = ((document.documentElement && document.documentElement.lang) || '').trim().toLowerCase();
                if (!lang) return false;
                if (lang.indexOf('zh') === 0) return false;
                return /^[a-z]{2,3}(-[a-z0-9]+)?$/.test(lang);
            }
            return foreign >= 15 && (cjk / total) < 0.25;
        })();
    """.trimIndent()

    private val EXTRACT_TEXT_NODES_JS = """
        (function() {
            if (!document.body) return "[]";
            if (!window.__miouuTranslateState) {
                window.__miouuTranslateState = { entries: [] };
            } else {
                var old = window.__miouuTranslateState.entries || [];
                for (var k = 0; k < old.length; k++) {
                    var e = old[k];
                    if (e && e.node && e.node.parentNode) {
                        e.node.nodeValue = e.orig;
                    }
                }
                window.__miouuTranslateState = { entries: [] };
            }
            var skipTags = {
                SCRIPT: 1, STYLE: 1, NOSCRIPT: 1, CODE: 1, PRE: 1,
                TEXTAREA: 1, INPUT: 1, SELECT: 1, OPTION: 1,
                SVG: 1, MATH: 1, IFRAME: 1, KBD: 1, SAMP: 1, CANVAS: 1
            };
            var urlRe = /^(https?:\/\/|www\.|mailto:|[\w.+-]+@[\w-]+\.[\w.-]+$)/i;
            var alphaRe = /[A-Za-z\u00C0-\u024F\u0400-\u04FF\u3040-\u30FF\uAC00-\uD7AF\u0600-\u06FF\u0E00-\u0E7F]/;
            var cjkRe = /[\u4E00-\u9FFF]/g;
            var nonWsRe = /\S/g;
            var entries = window.__miouuTranslateState.entries;
            var out = [];
            var walker = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT, {
                acceptNode: function(node) {
                    var parent = node.parentElement;
                    if (!parent) return NodeFilter.FILTER_REJECT;
                    if (skipTags[parent.tagName]) return NodeFilter.FILTER_REJECT;
                    if (parent.isContentEditable) return NodeFilter.FILTER_REJECT;
                    if (parent.closest && parent.closest('[translate="no"], .notranslate, code, pre, script, style, svg')) {
                        return NodeFilter.FILTER_REJECT;
                    }
                    var style = window.getComputedStyle(parent);
                    if (style && (style.display === 'none' || style.visibility === 'hidden')) {
                        return NodeFilter.FILTER_REJECT;
                    }
                    var raw = node.nodeValue || '';
                    var trimmed = raw.trim();
                    if (trimmed.length < 2) return NodeFilter.FILTER_REJECT;
                    if (urlRe.test(trimmed)) return NodeFilter.FILTER_REJECT;
                    if (!alphaRe.test(trimmed)) return NodeFilter.FILTER_REJECT;
                    var cjkMatches = trimmed.match(cjkRe);
                    var nonWsMatches = trimmed.match(nonWsRe);
                    if (cjkMatches && nonWsMatches && cjkMatches.length / nonWsMatches.length > 0.65) {
                        return NodeFilter.FILTER_REJECT;
                    }
                    return NodeFilter.FILTER_ACCEPT;
                }
            });
            var node;
            while ((node = walker.nextNode()) && out.length < $MAX_NODES) {
                var raw = node.nodeValue;
                var startIdx = raw.search(/\S/);
                var endMatch = raw.match(/\s*$/);
                var endIdx = endMatch ? raw.length - endMatch[0].length : raw.length;
                if (startIdx < 0 || endIdx <= startIdx) continue;
                var lead = raw.slice(0, startIdx);
                var core = raw.slice(startIdx, endIdx);
                var trail = raw.slice(endIdx);
                var id = entries.length;
                entries.push({ node: node, orig: raw, lead: lead, trail: trail });
                out.push({ id: id, text: core });
            }
            return JSON.stringify(out);
        })();
    """.trimIndent()

    private fun buildApplyTranslationsJs(jsonArrayString: String): String {
        return """
            (function() {
                var state = window.__miouuTranslateState;
                if (!state || !state.entries) return;
                var updates = $jsonArrayString;
                for (var i = 0; i < updates.length; i++) {
                    var u = updates[i];
                    var entry = state.entries[u.id];
                    if (entry && entry.node && entry.node.parentNode) {
                        entry.node.nodeValue = entry.lead + u.text + entry.trail;
                    }
                }
            })();
        """.trimIndent()
    }

    private val RESTORE_TEXT_NODES_JS = """
        (function() {
            var state = window.__miouuTranslateState;
            if (!state || !state.entries) return;
            var entries = state.entries;
            for (var i = 0; i < entries.length; i++) {
                var entry = entries[i];
                if (entry && entry.node && entry.node.parentNode) {
                    entry.node.nodeValue = entry.orig;
                }
            }
            window.__miouuTranslateState = null;
        })();
    """.trimIndent()
}
