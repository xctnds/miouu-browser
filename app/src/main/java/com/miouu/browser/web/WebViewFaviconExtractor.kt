package com.miouu.browser.web

import android.content.Context
import android.graphics.Bitmap
import android.os.Handler
import android.webkit.WebView
import com.miouu.browser.util.FaviconFetcher
import com.miouu.browser.util.UrlUtils
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ExecutorService

private data class ExtractedFavicons(
    val iconSvgUrls: List<String>,
    val iconRasterUrls: List<String>,
    val touchIconUrls: List<String>,
)

/**
 * Extracts raster and SVG favicons from a loaded WebView without attaching any
 * addJavascriptInterface bridge (preserving Chromium WebView BFCache eligibility).
 */
internal class WebViewFaviconExtractor(
    context: Context,
    private val ioExecutor: ExecutorService,
    private val mainHandler: Handler,
    private val onIconSaved: (
        tab: BrowserTab,
        entry: TabPageEntry,
        bookmarkId: String?,
        pageUrl: String,
        savedPath: String,
        requestEpoch: Int,
    ) -> Unit,
) {
    private val appContext = context.applicationContext

    fun saveBitmapFavicon(
        tab: BrowserTab,
        entry: TabPageEntry,
        pageUrl: String,
        bitmap: Bitmap,
        requestEpoch: Int,
    ) {
        // 无痕标签不向磁盘落盘图标，避免留下域名哈希痕迹
        if (tab.isIncognito) return
        val copy = bitmap.copy(Bitmap.Config.ARGB_8888, false) ?: return
        val key = UrlUtils.extractNormalizedHost(pageUrl).ifBlank { pageUrl }
        val bookmarkId = tab.sourceBookmarkId
        runCatching {
            ioExecutor.execute {
                val savedPath = try {
                    FaviconFetcher.saveBitmap(appContext, key, copy, isPageExtracted = false)
                } finally {
                    copy.recycle()
                }
                if (savedPath != null) {
                    mainHandler.post {
                        onIconSaved(tab, entry, bookmarkId, pageUrl, savedPath, requestEpoch)
                    }
                }
            }
        }.onFailure {
            copy.recycle()
        }
    }

    fun extractAndFetchFavicon(
        tab: BrowserTab,
        entry: TabPageEntry,
        webView: WebView,
        pageUrl: String,
        requestEpoch: Int,
    ) {
        if (tab.isIncognito || !UrlUtils.isHttpOrHttpsUrl(pageUrl)) return
        val userAgent = webView.settings.userAgentString
        val bookmarkId = tab.sourceBookmarkId
        webView.evaluateJavascript(FAVICON_EXTRACT_JS) { rawResult ->
            if (!isEntryStillValid(tab, entry, webView, requestEpoch)) {
                return@evaluateJavascript
            }
            val extracted = parseExtractedFavicons(rawResult)
            val fallbackToRaster: () -> Unit = {
                if (isEntryStillValid(tab, entry, webView, requestEpoch)) {
                    fetchAndSaveRasterFavicon(
                        tab = tab,
                        entry = entry,
                        bookmarkId = bookmarkId,
                        pageUrl = pageUrl,
                        userAgent = userAgent,
                        sendCookies = !tab.isIncognito,
                        pageIconUrls = extracted.iconRasterUrls,
                        touchIconUrls = extracted.touchIconUrls,
                        requestEpoch = requestEpoch,
                    )
                }
            }
            // 与桌面浏览器一致：页面显式声明 SVG <link rel="icon"> 时优先渲染，
            // 渲染失败/超时/跨域受限再回退到 <link rel="icon"> 栅格图、/favicon.ico、apple-touch-icon。
            if (extracted.iconSvgUrls.isNotEmpty()) {
                renderSvgFaviconsInWebView(
                    tab = tab,
                    entry = entry,
                    webView = webView,
                    bookmarkId = bookmarkId,
                    pageUrl = pageUrl,
                    svgUrls = extracted.iconSvgUrls,
                    requestEpoch = requestEpoch,
                    onFallback = fallbackToRaster,
                )
            } else {
                fallbackToRaster()
            }
        }
    }

    private fun fetchAndSaveRasterFavicon(
        tab: BrowserTab,
        entry: TabPageEntry,
        bookmarkId: String?,
        pageUrl: String,
        userAgent: String?,
        sendCookies: Boolean,
        pageIconUrls: List<String>,
        touchIconUrls: List<String>,
        requestEpoch: Int,
    ) {
        runCatching {
            ioExecutor.execute {
                val savedPath = FaviconFetcher.fetchAndSaveBestIcon(
                    context = appContext,
                    pageUrl = pageUrl,
                    pageIconUrls = pageIconUrls,
                    touchIconUrls = touchIconUrls,
                    userAgent = userAgent,
                    sendCookies = sendCookies,
                )
                if (savedPath != null) {
                    mainHandler.post {
                        onIconSaved(tab, entry, bookmarkId, pageUrl, savedPath, requestEpoch)
                    }
                }
            }
        }
    }

    private fun renderSvgFaviconsInWebView(
        tab: BrowserTab,
        entry: TabPageEntry,
        webView: WebView,
        bookmarkId: String?,
        pageUrl: String,
        svgUrls: List<String>,
        requestEpoch: Int,
        onFallback: () -> Unit,
    ) {
        val urlsJson = JSONArray(svgUrls.take(3)).toString()
        val js = """
            (function(){
              var urls = $urlsJson;
              var epoch = $requestEpoch;
              if (!urls || !urls.length) return;
              window.__miouuSvgFavicon = { epoch: epoch, status: 'pending', png: null };
              function finish(status, png) {
                if (window.__miouuSvgFavicon && window.__miouuSvgFavicon.epoch === epoch) {
                  window.__miouuSvgFavicon = { epoch: epoch, status: status, png: png || null };
                }
              }
              function ensureSvgDimensions(svgText) {
                return svgText.replace(/<svg\b([^>]*)>/i, function(match, attrs) {
                  var hasW = /\bwidth\s*=/i.test(attrs);
                  var hasH = /\bheight\s*=/i.test(attrs);
                  if (hasW && hasH) return match;
                  return '<svg' + attrs + (hasW ? '' : ' width="128"') + (hasH ? '' : ' height="128"') + '>';
                });
              }
              function normalizeDataSvg(url) {
                try {
                  if (/^data:image\/svg\+xml;base64,/i.test(url)) {
                    var raw = atob(url.substring(url.indexOf(',') + 1));
                    return 'data:image/svg+xml;charset=utf-8,' + encodeURIComponent(ensureSvgDimensions(raw));
                  }
                  if (/^data:image\/svg\+xml/i.test(url)) {
                    var comma = url.indexOf(',');
                    if (comma > 0) {
                      var decoded = decodeURIComponent(url.substring(comma + 1));
                      return 'data:image/svg+xml;charset=utf-8,' + encodeURIComponent(ensureSvgDimensions(decoded));
                    }
                  }
                } catch (e) {}
                return url;
              }
              function renderFromSrc(src, onFail) {
                var img = new Image();
                img.crossOrigin = 'anonymous';
                img.onload = function() {
                  try {
                    var size = 128;
                    var canvas = document.createElement('canvas');
                    canvas.width = size;
                    canvas.height = size;
                    var ctx = canvas.getContext('2d');
                    var w = img.naturalWidth || size;
                    var h = img.naturalHeight || size;
                    var ratio = Math.min(size / w, size / h);
                    var dw = Math.max(1, Math.round(w * ratio));
                    var dh = Math.max(1, Math.round(h * ratio));
                    ctx.clearRect(0, 0, size, size);
                    ctx.drawImage(img, Math.floor((size - dw) / 2), Math.floor((size - dh) / 2), dw, dh);
                    var png = canvas.toDataURL('image/png');
                    if (png && png.indexOf('data:image/png;base64,') === 0) {
                      finish('done', png);
                      return;
                    }
                  } catch (e) {}
                  onFail();
                };
                img.onerror = onFail;
                img.src = src;
              }
              function tryIndex(i) {
                if (i >= urls.length) {
                  finish('failed', null);
                  return;
                }
                var u = urls[i];
                if (/^data:/i.test(u)) {
                  renderFromSrc(normalizeDataSvg(u), function() { tryIndex(i + 1); });
                } else {
                  fetch(u, { credentials: 'include', cache: 'no-cache' })
                    .then(function(resp) {
                      if (!resp.ok) throw new Error('status');
                      return resp.text();
                    })
                    .then(function(text) {
                      if (!text || !/<svg\b/i.test(text)) throw new Error('not svg');
                      var dataSrc = 'data:image/svg+xml;charset=utf-8,' + encodeURIComponent(ensureSvgDimensions(text));
                      renderFromSrc(dataSrc, function() { tryIndex(i + 1); });
                    })
                    .catch(function() {
                      renderFromSrc(u, function() { tryIndex(i + 1); });
                    });
                }
              }
              tryIndex(0);
            })();
        """.trimIndent()
        webView.evaluateJavascript(js, null)
        pollRenderedSvgFavicon(
            tab = tab,
            entry = entry,
            webView = webView,
            bookmarkId = bookmarkId,
            pageUrl = pageUrl,
            requestEpoch = requestEpoch,
            attempt = 0,
            onFallback = onFallback,
        )
    }

    private fun pollRenderedSvgFavicon(
        tab: BrowserTab,
        entry: TabPageEntry,
        webView: WebView,
        bookmarkId: String?,
        pageUrl: String,
        requestEpoch: Int,
        attempt: Int,
        onFallback: () -> Unit,
    ) {
        val delayMs = when (attempt) {
            0 -> 250L
            1 -> 500L
            2 -> 800L
            else -> 1200L
        }
        val isLastAttempt = attempt >= 3
        webView.postDelayed({
            if (!isEntryStillValid(tab, entry, webView, requestEpoch)) {
                return@postDelayed
            }
            val pollJs = """
                (function(){
                  var r = window.__miouuSvgFavicon;
                  if (!r || r.epoch !== $requestEpoch) return 'NONE';
                  if (r.status === 'pending') {
                    if ($isLastAttempt) { try { delete window.__miouuSvgFavicon; } catch (e) {} }
                    return 'PENDING';
                  }
                  var out = r.status === 'done' && r.png ? r.png : 'FAILED';
                  try { delete window.__miouuSvgFavicon; } catch (e) {}
                  return out;
                })();
            """.trimIndent()
            webView.evaluateJavascript(pollJs) { rawResult ->
                if (!isEntryStillValid(tab, entry, webView, requestEpoch)) {
                    return@evaluateJavascript
                }
                val result = decodeJsString(rawResult)
                when {
                    result == "PENDING" && !isLastAttempt -> {
                        pollRenderedSvgFavicon(
                            tab = tab,
                            entry = entry,
                            webView = webView,
                            bookmarkId = bookmarkId,
                            pageUrl = pageUrl,
                            requestEpoch = requestEpoch,
                            attempt = attempt + 1,
                            onFallback = onFallback,
                        )
                    }
                    result != null &&
                        result.startsWith("data:image/png;base64,", ignoreCase = true) &&
                        result.length <= MAX_DATA_URL_LENGTH -> {
                        runCatching {
                            ioExecutor.execute {
                                val savedPath = FaviconFetcher.saveDataUrlIcon(
                                    context = appContext,
                                    pageUrl = pageUrl,
                                    dataUrl = result,
                                    isPageExtracted = true,
                                )
                                mainHandler.post {
                                    if (savedPath != null) {
                                        onIconSaved(tab, entry, bookmarkId, pageUrl, savedPath, requestEpoch)
                                    } else {
                                        onFallback()
                                    }
                                }
                            }
                        }.onFailure {
                            onFallback()
                        }
                    }
                    else -> {
                        onFallback()
                    }
                }
            }
        }, delayMs)
    }

    private fun isEntryStillValid(
        tab: BrowserTab,
        entry: TabPageEntry,
        webView: WebView,
        requestEpoch: Int,
    ): Boolean =
        tab.navigationEpoch == requestEpoch &&
            !tab.isHomePage &&
            tab.activeEntry === entry &&
            entry.webView === webView

    private fun decodeJsString(rawResult: String?): String? {
        if (rawResult.isNullOrBlank() || rawResult == "null") return null
        return runCatching {
            if (rawResult.startsWith("\"") && rawResult.endsWith("\"")) {
                JSONArray("[$rawResult]").getString(0)
            } else {
                rawResult
            }
        }.getOrNull()
    }

    private fun parseExtractedFavicons(rawResult: String?): ExtractedFavicons {
        if (rawResult.isNullOrBlank() || rawResult == "null") {
            return ExtractedFavicons(emptyList(), emptyList(), emptyList())
        }
        return runCatching {
            val unescaped = decodeJsString(rawResult) ?: rawResult
            val obj = JSONObject(unescaped)
            ExtractedFavicons(
                iconSvgUrls = readUrlArray(obj.optJSONArray("iconSvg")),
                iconRasterUrls = readUrlArray(obj.optJSONArray("iconRaster")),
                touchIconUrls = readUrlArray(obj.optJSONArray("touchIcons")),
            )
        }.getOrDefault(ExtractedFavicons(emptyList(), emptyList(), emptyList()))
    }

    private fun readUrlArray(array: JSONArray?): List<String> = buildList {
        if (array != null) {
            for (i in 0 until array.length()) {
                val item = array.optString(i).trim()
                if (item.isNotEmpty()) add(item)
            }
        }
    }

    companion object {
        private const val MAX_DATA_URL_LENGTH = 512_000

        private const val FAVICON_EXTRACT_JS =
            "(function(){" +
                "var iconSvg=[];var iconRaster=[];var touchIcons=[];" +
                "document.querySelectorAll('link[rel]').forEach(function(el){" +
                "var rawHref=(el.getAttribute('href')||'').trim();" +
                "if(!rawHref||!el.href)return;" +
                "var tokens=(el.getAttribute('rel')||'').toLowerCase().trim().split(/\\s+/);" +
                "var isTouch=tokens.indexOf('apple-touch-icon')!==-1||tokens.indexOf('apple-touch-icon-precomposed')!==-1;" +
                "var isStandard=tokens.indexOf('icon')!==-1;" +
                "if(!isStandard&&!isTouch)return;" +
                "var href=el.href;" +
                "var type=(el.getAttribute('type')||'').toLowerCase();" +
                "var lowerHref=href.toLowerCase();" +
                "var isSvg=type.indexOf('svg')!==-1||lowerHref.indexOf('data:image/svg+xml')===0||lowerHref.split('?')[0].split('#')[0].endsWith('.svg');" +
                "var score=0;" +
                "var sizes=(el.getAttribute('sizes')||'').toLowerCase();" +
                "var m=sizes.match(/(\\d+)x(\\d+)/);" +
                "if(m){score=Math.max(parseInt(m[1],10)||0,parseInt(m[2],10)||0);}" +
                "if(isStandard){(isSvg?iconSvg:iconRaster).push({href:href,score:score});}" +
                "else if(isTouch&&!isSvg){touchIcons.push({href:href,score:score});}" +
                "});" +
                "function collect(arr){" +
                "arr.sort(function(a,b){return b.score-a.score;});" +
                "var out=[];arr.forEach(function(it){if(out.indexOf(it.href)===-1)out.push(it.href);});" +
                "return out;" +
                "}" +
                "return JSON.stringify({iconSvg:collect(iconSvg),iconRaster:collect(iconRaster),touchIcons:collect(touchIcons)});" +
                "})();"
    }
}
