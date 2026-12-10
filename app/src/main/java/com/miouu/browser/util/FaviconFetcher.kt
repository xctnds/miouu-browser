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
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

object FaviconFetcher {

    private const val DIR_NAME = "favicons"
    private const val ICON_VERSION = "v2"
    private const val OUTPUT_CANVAS_PX = 128
    private const val CONNECT_TIMEOUT_MS = 5000
    private const val READ_TIMEOUT_MS = 5000
    private const val MAX_CANDIDATES_TO_TRY = 6
    private const val HIGH_RES_ENOUGH_PX = 96

    private val QUALITY_REGEX = Regex("_${ICON_VERSION}_s(\\d+)_")

    fun parseIconQuality(iconPath: String?): Int {
        if (iconPath.isNullOrBlank()) return 0
        val name = File(iconPath).name
        val match = QUALITY_REGEX.find(name) ?: return 0
        return match.groupValues.getOrNull(1)?.toIntOrNull() ?: 0
    }

    fun shouldReplaceIcon(existingPath: String?, newPath: String): Boolean {
        if (existingPath.isNullOrBlank() || !File(existingPath).exists()) return true
        if (existingPath == newPath) return false
        val existingQuality = parseIconQuality(existingPath)
        val newQuality = parseIconQuality(newPath)
        // Always upgrade legacy v1 icons (quality == 0); never downgrade a sharper v2 icon
        if (existingQuality == 0) return true
        return newQuality >= existingQuality
    }

    fun deleteFileQuietly(path: String?) {
        if (path.isNullOrBlank()) return
        runCatching { File(path).delete() }
    }

    /**
     * Scans the local favicon cache directory once and maps each host hash prefix
     * to the sharpest (and newest) cached icon file path.
     */
    fun buildCachedIconIndex(context: Context): Map<String, String> {
        val dir = File(context.applicationContext.filesDir, DIR_NAME)
        val files = dir.listFiles { file ->
            file.isFile && file.name.endsWith(".png", ignoreCase = true)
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
        return path.takeIf { File(it).exists() }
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
        val candidateQuality = parseIconQuality(candidate.absolutePath)
        val currentQuality = parseIconQuality(current.absolutePath)
        if (candidateQuality != currentQuality) {
            return candidateQuality > currentQuality
        }
        return candidate.lastModified() > current.lastModified()
    }

    fun saveDataUrlIcon(context: Context, pageUrl: String, dataUrl: String): String? {
        val bitmap = decodeDataUriBitmap(dataUrl) ?: return null
        return try {
            val baseHost = UrlUtils.extractNormalizedHost(pageUrl).ifBlank { pageUrl }
            saveBitmap(context, baseHost, bitmap)
        } finally {
            bitmap.recycle()
        }
    }

    fun saveBitmap(context: Context, key: String, bitmap: Bitmap): String? {
        if (bitmap.width <= 0 || bitmap.height <= 0) return null
        return runCatching {
            val dir = File(context.applicationContext.filesDir, DIR_NAME).apply { mkdirs() }
            val hash = sha256(key)
            val sourceQuality = minOf(bitmap.width, bitmap.height).coerceAtLeast(1)
            val newFile = File(
                dir,
                "${hash}_${ICON_VERSION}_s${sourceQuality}_${System.currentTimeMillis()}.png",
            )
            val normalized = normalizeIconBitmap(bitmap)
            try {
                FileOutputStream(newFile).use { out ->
                    normalized.compress(Bitmap.CompressFormat.PNG, 100, out)
                }
            } finally {
                normalized.recycle()
            }
            // Never delete older icon files here: BrowserStorage owns cleanup only after
            // persisting the new path, preventing icon loss when a page is aborted mid-load.
            newFile.absolutePath
        }.getOrNull()
    }

    fun fetchAndSaveBestIcon(
        context: Context,
        pageUrl: String,
        candidateUrls: List<String>,
        userAgent: String? = null,
    ): String? {
        val baseHost = UrlUtils.extractNormalizedHost(pageUrl).ifBlank { pageUrl }
        val resolvedCandidates = buildList {
            candidateUrls.forEach { raw ->
                resolveCandidateUrl(pageUrl, raw)?.let { add(it) }
            }
            runCatching {
                val parsed = URL(pageUrl)
                val origin = "${parsed.protocol}://${parsed.authority}"
                add("$origin/apple-touch-icon.png")
                add("$origin/apple-touch-icon-precomposed.png")
                add("$origin/favicon.ico")
            }
        }.distinct().take(MAX_CANDIDATES_TO_TRY)

        var bestBitmap: Bitmap? = null
        var bestScore = -1

        try {
            for (iconUrl in resolvedCandidates) {
                val bitmap = if (iconUrl.startsWith("data:", ignoreCase = true)) {
                    decodeDataUriBitmap(iconUrl)
                } else {
                    downloadBitmap(iconUrl, pageUrl, userAgent)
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

            val chosen = bestBitmap ?: return null
            return saveBitmap(context, baseHost, chosen)
        } finally {
            bestBitmap?.recycle()
        }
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
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.takeIf {
                it.width >= 16 && it.height >= 16
            }
        }.getOrNull()
    }

    /**
     * Normalizes favicons onto a uniform 128x128 transparent canvas:
     * 1. Trims excess outer transparent padding so sparse logos don't look tiny.
     * 2. Detects opaque full-bleed squares (e.g. apple-touch-icons) and gives them
     *    slightly smaller optical bounds + rounded corners so they match circular/shaped logos.
     * 3. Caps upscaling of very small legacy icons (16px-32px) to prevent blurry stretching.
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
                if (Color.alpha(pixels[rowOffset + x]) > 16) {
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

        // Optical target box: full-bleed squares need ~80% box to match circular/shaped ~88% icons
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

        val output = Bitmap.createBitmap(OUTPUT_CANVAS_PX, OUTPUT_CANVAS_PX, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

        if (isFullBleedSquare) {
            val cornerRadius = minOf(drawW, drawH) * 0.22f
            val clipPath = Path().apply {
                addRoundRect(dstRect, cornerRadius, cornerRadius, Path.Direction.CW)
            }
            canvas.save()
            canvas.clipPath(clipPath)
            canvas.drawBitmap(argb, srcRect, dstRect, paint)
            canvas.restore()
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

    private fun downloadBitmap(iconUrl: String, pageUrl: String, userAgent: String?): Bitmap? {
        var connection: HttpURLConnection? = null
        return runCatching {
            connection = (URL(iconUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                instanceFollowRedirects = true
                if (!userAgent.isNullOrBlank()) {
                    setRequestProperty("User-Agent", userAgent)
                }
                if (pageUrl.startsWith("http://", ignoreCase = true) ||
                    pageUrl.startsWith("https://", ignoreCase = true)
                ) {
                    setRequestProperty("Referer", pageUrl)
                }
                val cookies = runCatching { CookieManager.getInstance().getCookie(iconUrl) }.getOrNull()
                if (!cookies.isNullOrBlank()) {
                    setRequestProperty("Cookie", cookies)
                }
            }
            val conn = connection ?: return null
            if (conn.responseCode !in 200..299) return null
            val contentType = conn.contentType.orEmpty().lowercase()
            if (contentType.contains("svg") || contentType.contains("html") || contentType.contains("xml")) {
                return null
            }
            val bytes = conn.inputStream.use { it.readBytes() }
            if (bytes.isEmpty() || bytes.size > 2 * 1024 * 1024) return null
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.takeIf {
                it.width >= 16 && it.height >= 16
            }
        }.getOrNull().also {
            connection?.disconnect()
        }
    }

    private fun sha256(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray())
        return digest.joinToString("") { "%02x".format(it) }.take(24)
    }
}
