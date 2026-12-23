package com.miouu.browser.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.util.Base64
import android.webkit.CookieManager
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withClip
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicLong

object FaviconFetcher {

    private const val DIR_NAME = "favicons"
    private const val LEGACY_ICON_VERSION = "v2"
    private const val ICON_VERSION = "v3"
    private const val SOURCE_PAGE_EXTRACTED = "p"
    private const val SOURCE_WEBVIEW_CALLBACK = "w"
    private const val RANK_LEGACY_V1 = 0
    private const val RANK_WEBVIEW_CALLBACK = 1
    private const val RANK_LEGACY_V2 = 2
    private const val RANK_PAGE_EXTRACTED = 3
    private const val OUTPUT_CANVAS_PX = 128
    private const val MAX_DECODE_DIMENSION_PX = 512
    private const val MAX_DOWNLOAD_BYTES = 2 * 1024 * 1024
    private const val CONNECT_TIMEOUT_MS = 5000
    private const val READ_TIMEOUT_MS = 5000
    private const val MAX_CANDIDATES_TO_TRY = 6
    private const val MAX_REDIRECTS = 5
    private const val HIGH_RES_ENOUGH_PX = 96

    private val V2_META_REGEX = Regex("_${LEGACY_ICON_VERSION}_s(\\d+)_(\\d+)_(\\d+)\\.png$", RegexOption.IGNORE_CASE)
    private val V3_META_REGEX = Regex(
        "_${ICON_VERSION}_([pw])_s(\\d+)_c([0-9a-f]+)_(\\d+)_(\\d+)\\.png$",
        RegexOption.IGNORE_CASE,
    )
    private val fileSequence = AtomicLong(0L)

    private data class IconMeta(
        val rank: Int,
        val quality: Int,
        val contentHash: String?,
        val timestamp: Long,
        val seq: Long,
    )

    private fun parseIconMeta(iconPath: String?): IconMeta {
        if (iconPath.isNullOrBlank()) {
            return IconMeta(RANK_LEGACY_V1, 0, null, 0L, 0L)
        }
        val name = File(iconPath).name
        V3_META_REGEX.find(name)?.let { match ->
            val rank = if (match.groupValues[1].equals(SOURCE_PAGE_EXTRACTED, ignoreCase = true)) {
                RANK_PAGE_EXTRACTED
            } else {
                RANK_WEBVIEW_CALLBACK
            }
            return IconMeta(
                rank = rank,
                quality = match.groupValues[2].toIntOrNull() ?: 0,
                contentHash = match.groupValues[3].lowercase(),
                timestamp = match.groupValues[4].toLongOrNull() ?: 0L,
                seq = match.groupValues[5].toLongOrNull() ?: 0L,
            )
        }
        V2_META_REGEX.find(name)?.let { match ->
            return IconMeta(
                rank = RANK_LEGACY_V2,
                quality = match.groupValues[1].toIntOrNull() ?: 0,
                contentHash = null,
                timestamp = match.groupValues[2].toLongOrNull() ?: 0L,
                seq = match.groupValues[3].toLongOrNull() ?: 0L,
            )
        }
        return IconMeta(RANK_LEGACY_V1, 0, null, 0L, 0L)
    }

    private fun compareFreshness(candidate: IconMeta, current: IconMeta): Int {
        val timeDiff = candidate.timestamp.compareTo(current.timestamp)
        if (timeDiff != 0) return timeDiff
        return candidate.seq.compareTo(current.seq)
    }

    fun parseIconQuality(iconPath: String?): Int = parseIconMeta(iconPath).quality

    fun shouldReplaceIcon(existingPath: String?, newPath: String): Boolean {
        if (existingPath.isNullOrBlank() || !File(existingPath).exists()) return true
        if (existingPath == newPath) return false
        val existing = parseIconMeta(existingPath)
        val candidate = parseIconMeta(newPath)
        // 内容完全一致时避免无谓落盘与刷新；仅在来源等级提升时升级元数据
        if (existing.contentHash != null && existing.contentHash == candidate.contentHash) {
            return candidate.rank > existing.rank
        }
        if (candidate.rank != existing.rank) {
            return candidate.rank > existing.rank
        }
        return if (candidate.rank == RANK_PAGE_EXTRACTED) {
            // 与桌面浏览器一致：网页端重新抓取的图标只要内容变化即以最新结果为准（允许分辨率变小）
            compareFreshness(candidate, existing) > 0
        } else {
            // 回退来源（如 WebView onReceivedIcon）及旧版缓存不主动降级
            candidate.quality >= existing.quality
        }
    }

    fun deleteFileQuietly(path: String?) {
        if (path.isNullOrBlank()) return
        runCatching { File(path).delete() }
    }

    /**
     * 扫描本地图标缓存目录，建立 host hash 到最高清/最新缓存图标路径的索引。
     */
    fun buildCachedIconIndex(context: Context): Map<String, String> {
        val dir = File(context.applicationContext.filesDir, DIR_NAME)
        val files = dir.listFiles { file ->
            file.isFile && file.length() > 0L && file.name.endsWith(".png", ignoreCase = true)
        } ?: return emptyMap()

        val bestByHash = HashMap<String, File>(files.size)
        for (file in files) {
            val hash = file.nameWithoutExtension.substringBefore('_')
            if (hash.isBlank()) continue
            val existing = bestByHash[hash]
            if (existing == null || isBetterCachedFile(file, existing)) {
                bestByHash[hash] = file
            }
        }
        return bestByHash.mapValues { (_, file) -> file.absolutePath }
    }

    fun lookupCachedIcon(iconIndex: Map<String, String>, pageUrl: String): String? {
        if (iconIndex.isEmpty()) return null
        val baseHost = UrlUtils.extractNormalizedHost(pageUrl).ifBlank { return null }
        val path = iconIndex[sha256(baseHost)] ?: return null
        return path.takeIf { File(it).let { f -> f.exists() && f.length() > 0L } }
    }

    fun findCachedIconPath(context: Context, pageUrl: String): String? {
        val baseHost = UrlUtils.extractNormalizedHost(pageUrl).ifBlank { return null }
        val dir = File(context.applicationContext.filesDir, DIR_NAME)
        if (!dir.exists()) return null
        val hash = sha256(baseHost)
        val prefix = "${hash}_"
        val exactName = "$hash.png"
        val candidates = dir.listFiles { file ->
            file.isFile &&
                file.length() > 0L &&
                file.name.endsWith(".png", ignoreCase = true) &&
                (file.name.startsWith(prefix) || file.name == exactName)
        } ?: return null

        var best: File? = null
        for (file in candidates) {
            if (best == null || isBetterCachedFile(file, best)) {
                best = file
            }
        }
        return best?.absolutePath
    }

    private fun isBetterCachedFile(candidate: File, current: File): Boolean {
        val candidateMeta = parseIconMeta(candidate.absolutePath)
        val currentMeta = parseIconMeta(current.absolutePath)
        if (candidateMeta.rank != currentMeta.rank) {
            return candidateMeta.rank > currentMeta.rank
        }
        if (candidateMeta.rank == RANK_PAGE_EXTRACTED) {
            val freshness = compareFreshness(candidateMeta, currentMeta)
            if (freshness != 0) return freshness > 0
            return candidate.lastModified() > current.lastModified()
        }
        if (candidateMeta.quality != currentMeta.quality) {
            return candidateMeta.quality > currentMeta.quality
        }
        return candidate.lastModified() > current.lastModified()
    }

    fun saveDataUrlIcon(
        context: Context,
        pageUrl: String,
        dataUrl: String,
        isPageExtracted: Boolean = true,
    ): String? {
        val bitmap = decodeDataUriBitmap(dataUrl) ?: return null
        return try {
            val baseHost = UrlUtils.extractNormalizedHost(pageUrl).ifBlank { pageUrl }
            saveBitmap(context, baseHost, bitmap, isPageExtracted = isPageExtracted)
        } finally {
            bitmap.recycle()
        }
    }

    fun saveBitmap(
        context: Context,
        key: String,
        bitmap: Bitmap,
        isPageExtracted: Boolean = false,
    ): String? {
        if (bitmap.width <= 0 || bitmap.height <= 0) return null
        return runCatching {
            val dir = File(context.applicationContext.filesDir, DIR_NAME).apply { mkdirs() }
            val hash = sha256(key)
            val sourceQuality = minOf(bitmap.width, bitmap.height).coerceAtLeast(1)
            val sourceCode = if (isPageExtracted) SOURCE_PAGE_EXTRACTED else SOURCE_WEBVIEW_CALLBACK
            val normalized = normalizeIconBitmap(bitmap)
            val pngBytes = try {
                ByteArrayOutputStream().use { out ->
                    check(normalized.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                        "PNG compress failed"
                    }
                    out.toByteArray()
                }
            } finally {
                normalized.recycle()
            }
            val contentHash = sha256Hex(pngBytes, 12)
            val uniqueSuffix = "${System.currentTimeMillis()}_${fileSequence.incrementAndGet()}"
            val targetFile = File(
                dir,
                "${hash}_${ICON_VERSION}_${sourceCode}_s${sourceQuality}_c${contentHash}_${uniqueSuffix}.png",
            )
            val tempFile = File(dir, ".tmp_${targetFile.name}")
            try {
                FileOutputStream(tempFile).use { out ->
                    out.write(pngBytes)
                    out.fd.sync()
                }
                if (!tempFile.renameTo(targetFile)) {
                    tempFile.copyTo(targetFile, overwrite = true)
                    tempFile.delete()
                }
            } catch (e: Throwable) {
                tempFile.delete()
                targetFile.delete()
                throw e
            }
            // 不在此处删除旧图标，由 BrowserStorage 在持久化新路径后统一清理
            targetFile.absolutePath
        }.getOrNull()
    }

    fun fetchAndSaveBestIcon(
        context: Context,
        pageUrl: String,
        pageIconUrls: List<String>,
        touchIconUrls: List<String> = emptyList(),
        userAgent: String? = null,
        sendCookies: Boolean = true,
    ): String? {
        val baseHost = UrlUtils.extractNormalizedHost(pageUrl).ifBlank { pageUrl }
        val origin = runCatching {
            val parsed = URL(pageUrl)
            "${parsed.protocol}://${parsed.authority}"
        }.getOrNull()

        // 与桌面浏览器一致：
        // 1. 优先使用页面声明的 <link rel="icon"> / <link rel="shortcut icon">
        val declaredIconCandidates = resolveDistinctCandidates(pageUrl, pageIconUrls)
        if (declaredIconCandidates.isNotEmpty()) {
            val chosen = fetchBestFromTier(declaredIconCandidates, pageUrl, userAgent, sendCookies)
            if (chosen != null) {
                return saveAndRecycle(context, baseHost, chosen)
            }
        }

        // 2. 未声明或全部失败时，尝试同源 /favicon.ico
        if (origin != null) {
            val chosen = fetchBestFromTier(listOf("$origin/favicon.ico"), pageUrl, userAgent, sendCookies)
            if (chosen != null) {
                return saveAndRecycle(context, baseHost, chosen)
            }
        }

        // 3. 最后才回退到 <link rel="apple-touch-icon"> 与根目录 apple-touch-icon*.png
        val touchCandidates = buildList {
            addAll(resolveDistinctCandidates(pageUrl, touchIconUrls))
            if (origin != null) {
                add("$origin/apple-touch-icon.png")
                add("$origin/apple-touch-icon-precomposed.png")
            }
        }.distinct().take(MAX_CANDIDATES_TO_TRY)
        if (touchCandidates.isNotEmpty()) {
            val chosen = fetchBestFromTier(touchCandidates, pageUrl, userAgent, sendCookies)
            if (chosen != null) {
                return saveAndRecycle(context, baseHost, chosen)
            }
        }

        return null
    }

    private fun resolveDistinctCandidates(pageUrl: String, rawUrls: List<String>): List<String> =
        rawUrls.mapNotNull { resolveCandidateUrl(pageUrl, it) }
            .distinct()
            .take(MAX_CANDIDATES_TO_TRY)

    private fun fetchBestFromTier(
        candidates: List<String>,
        pageUrl: String,
        userAgent: String?,
        sendCookies: Boolean,
    ): Bitmap? {
        var bestBitmap: Bitmap? = null
        var bestScore = -1
        for (iconUrl in candidates) {
            if (Thread.currentThread().isInterrupted) break
            val bitmap = if (iconUrl.startsWith("data:", ignoreCase = true)) {
                decodeDataUriBitmap(iconUrl)
            } else {
                downloadBitmap(iconUrl, pageUrl, userAgent, sendCookies)
            } ?: continue
            val minSide = minOf(bitmap.width, bitmap.height)
            val maxSide = maxOf(bitmap.width, bitmap.height)
            val aspectPenalty = if (maxSide > minSide * 2) -40 else 0
            val score = minSide + aspectPenalty

            if (score > bestScore) {
                bestBitmap?.recycle()
                bestBitmap = bitmap
                bestScore = score
            } else {
                bitmap.recycle()
            }

            if (minSide >= HIGH_RES_ENOUGH_PX && aspectPenalty == 0) {
                break
            }
        }
        return bestBitmap
    }

    private fun saveAndRecycle(
        context: Context,
        baseHost: String,
        bitmap: Bitmap,
    ): String? = try {
        saveBitmap(context, baseHost, bitmap, isPageExtracted = true)
    } finally {
        bitmap.recycle()
    }

    private fun decodeDataUriBitmap(dataUrl: String): Bitmap? {
        val trimmed = dataUrl.trim()
        if (!trimmed.startsWith("data:image/", ignoreCase = true)) return null
        if (trimmed.contains("image/svg", ignoreCase = true)) return null
        val commaIndex = trimmed.indexOf(',')
        if (commaIndex <= 0) return null
        val header = trimmed.substring(0, commaIndex).lowercase()
        if (!header.contains(";base64")) return null
        val base64Payload = trimmed.substring(commaIndex + 1)
        if (base64Payload.isEmpty() || base64Payload.length > 700_000) return null
        return runCatching {
            val bytes = Base64.decode(base64Payload, Base64.DEFAULT)
            decodeBoundedBitmap(bytes)
        }.getOrNull()
    }

    private fun decodeBoundedBitmap(bytes: ByteArray): Bitmap? {
        if (bytes.isEmpty()) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val rawW = bounds.outWidth
        val rawH = bounds.outHeight
        if (rawW < 16 || rawH < 16) return null

        var sampleSize = 1
        while (rawW / sampleSize > MAX_DECODE_DIMENSION_PX || rawH / sampleSize > MAX_DECODE_DIMENSION_PX) {
            sampleSize *= 2
        }
        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts)?.takeIf {
            it.width >= 16 && it.height >= 16
        }
    }

    /**
     * 将网站图标视觉归一化到统一的 128x128 透明画布：
     * 1. 裁去外围多余透明留白；
     * 2. 识别满出血矩形图标（如 apple-touch-icon）并自动圆角与轻微缩小，使其与异形/圆形图标视觉等大；
     * 3. 限制超小旧图标（16px-32px）放大倍数避免糊边。
     */
    private fun normalizeIconBitmap(raw: Bitmap): Bitmap {
        val argb = if (raw.config == Bitmap.Config.ARGB_8888) {
            raw
        } else {
            raw.copy(Bitmap.Config.ARGB_8888, false) ?: raw
        }

        val width = argb.width
        val height = argb.height
        val pixels = IntArray(width * height)
        argb.getPixels(pixels, 0, width, 0, 0, width, height)

        var minX = width
        var minY = height
        var maxX = -1
        var maxY = -1
        for (y in 0 until height) {
            val rowOffset = y * width
            for (x in 0 until width) {
                if (Color.alpha(pixels[rowOffset + x]) > 20) {
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                }
            }
        }

        val srcRect = if (maxX >= minX && maxY >= minY) {
            Rect(minX, minY, maxX + 1, maxY + 1)
        } else {
            Rect(0, 0, width, height)
        }

        val contentW = srcRect.width().coerceAtLeast(1)
        val contentH = srcRect.height().coerceAtLeast(1)
        val aspect = contentW.toFloat() / contentH.toFloat()

        fun alphaAt(x: Int, y: Int): Int {
            val cx = x.coerceIn(0, width - 1)
            val cy = y.coerceIn(0, height - 1)
            return Color.alpha(pixels[cy * width + cx])
        }

        val insetX = (contentW * 0.04f).toInt()
        val insetY = (contentH * 0.04f).toInt()
        val opaqueCorners = listOf(
            alphaAt(srcRect.left + insetX, srcRect.top + insetY),
            alphaAt(srcRect.right - 1 - insetX, srcRect.top + insetY),
            alphaAt(srcRect.left + insetX, srcRect.bottom - 1 - insetY),
            alphaAt(srcRect.right - 1 - insetX, srcRect.bottom - 1 - insetY),
        ).count { it >= 200 }

        val isFullBleedSquare = opaqueCorners >= 3 && aspect in 0.85f..1.18f

        val maxContentDim = maxOf(contentW, contentH).toFloat()
        val baseTarget = if (isFullBleedSquare) OUTPUT_CANVAS_PX * 0.80f else OUTPUT_CANVAS_PX * 0.88f
        val targetBox = if (maxContentDim < 40f) {
            minOf(baseTarget, maxContentDim * 2.5f).coerceAtLeast(68f)
        } else {
            baseTarget
        }

        val scale = targetBox / maxContentDim
        val drawW = contentW * scale
        val drawH = contentH * scale
        val left = (OUTPUT_CANVAS_PX - drawW) / 2f
        val top = (OUTPUT_CANVAS_PX - drawH) / 2f
        val dstRect = RectF(left, top, left + drawW, top + drawH)

        val output = createBitmap(OUTPUT_CANVAS_PX, OUTPUT_CANVAS_PX)
        val canvas = Canvas(output)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

        if (isFullBleedSquare) {
            val cornerRadius = minOf(drawW, drawH) * 0.22f
            val clipPath = Path().apply {
                addRoundRect(dstRect, cornerRadius, cornerRadius, Path.Direction.CW)
            }
            canvas.withClip(clipPath) {
                drawBitmap(argb, srcRect, dstRect, paint)
            }
        } else {
            canvas.drawBitmap(argb, srcRect, dstRect, paint)
        }

        if (argb !== raw) {
            argb.recycle()
        }
        return output
    }

    private fun resolveCandidateUrl(pageUrl: String, href: String): String? {
        val trimmed = href.trim()
        if (trimmed.isEmpty()) return null
        if (trimmed.startsWith("data:image/", ignoreCase = true)) {
            return if (trimmed.contains("image/svg", ignoreCase = true)) null else trimmed
        }
        if (trimmed.lowercase().substringBefore('?').endsWith(".svg")) return null
        return runCatching {
            URL(URL(pageUrl), trimmed).toString()
        }.getOrNull()
    }

    private fun downloadBitmap(
        iconUrl: String,
        pageUrl: String,
        userAgent: String?,
        sendCookies: Boolean,
    ): Bitmap? {
        var currentUrl = iconUrl
        for (redirect in 0..MAX_REDIRECTS) {
            if (Thread.currentThread().isInterrupted) return null
            var connection: HttpURLConnection? = null
            try {
                val conn = (URL(currentUrl).openConnection() as? HttpURLConnection) ?: return null
                connection = conn
                conn.connectTimeout = CONNECT_TIMEOUT_MS
                conn.readTimeout = READ_TIMEOUT_MS
                conn.instanceFollowRedirects = false
                conn.useCaches = false
                if (!userAgent.isNullOrBlank()) {
                    conn.setRequestProperty("User-Agent", userAgent)
                }
                if (UrlUtils.isHttpOrHttpsUrl(pageUrl)) {
                    conn.setRequestProperty("Referer", pageUrl)
                }
                if (sendCookies) {
                    val cookies = runCatching { CookieManager.getInstance().getCookie(currentUrl) }.getOrNull()
                    if (!cookies.isNullOrBlank()) {
                        conn.setRequestProperty("Cookie", cookies)
                    }
                }
                val status = conn.responseCode
                if (status in listOf(301, 302, 303, 307, 308)) {
                    val location = conn.getHeaderField("Location")?.trim().orEmpty()
                    if (location.isEmpty() || redirect == MAX_REDIRECTS) return null
                    val nextUrl = runCatching { URL(URL(currentUrl), location).toString() }.getOrNull()
                        ?: return null
                    if (!UrlUtils.isHttpOrHttpsUrl(nextUrl)) return null
                    currentUrl = nextUrl
                    continue
                }
                if (status !in 200..299) return null
                val contentType = conn.contentType.orEmpty().lowercase()
                if (contentType.contains("svg") || contentType.contains("html") || contentType.contains("xml")) {
                    return null
                }
                val contentLength = conn.contentLengthLong
                if (contentLength > MAX_DOWNLOAD_BYTES) return null
                val bytes = conn.inputStream.use { readLimitedBytes(it) } ?: return null
                return decodeBoundedBitmap(bytes)
            } catch (_: Throwable) {
                return null
            } finally {
                connection?.disconnect()
            }
        }
        return null
    }

    private fun readLimitedBytes(input: InputStream): ByteArray? {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        var total = 0
        while (true) {
            if (Thread.currentThread().isInterrupted) return null
            val read = input.read(buffer)
            if (read == -1) break
            total += read
            if (total > MAX_DOWNLOAD_BYTES) return null
            output.write(buffer, 0, read)
        }
        return output.toByteArray().takeIf { it.isNotEmpty() }
    }

    private fun sha256(input: String): String = sha256Hex(input.toByteArray(), 24)

    private fun sha256Hex(bytes: ByteArray, length: Int): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }.take(length)
    }
}
