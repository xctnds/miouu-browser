package com.miouu.browser.model

import java.util.Locale

enum class BrowserDownloadStatus {
    PENDING,
    RUNNING,
    PAUSED,
    SUCCESSFUL,
    FAILED,
    CANCELLED,
    ;

    val isActive: Boolean
        get() = this == PENDING || this == RUNNING

    val canPause: Boolean
        get() = this == PENDING || this == RUNNING

    val canResume: Boolean
        get() = this == PAUSED

    val canCancel: Boolean
        get() = this == PENDING || this == RUNNING || this == PAUSED

    val canRedownload: Boolean
        get() = this == FAILED || this == CANCELLED || this == PAUSED || this == SUCCESSFUL
}

enum class ResumeSupport {
    UNKNOWN,
    SUPPORTED,
    UNSUPPORTED,
}

data class BrowserDownloadRecord(
    val recordId: String,
    val url: String = "",
    val fileName: String,
    val mimeType: String? = null,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = -1L,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = createdAt,
    val status: BrowserDownloadStatus = BrowserDownloadStatus.PENDING,
    val localUri: String? = null,
    val localFilePath: String? = null,
    val partialFilePath: String? = null,
    val userAgent: String? = null,
    val resumeSupport: ResumeSupport = ResumeSupport.UNKNOWN,
    val etag: String? = null,
    val failureReason: String? = null,
) {
    val hasKnownTotalSize: Boolean
        get() = totalBytes > 0L

    val progressFraction: Float?
        get() = if (totalBytes > 0L) {
            (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
        } else {
            null
        }

    val progressPercent: Int?
        get() = progressFraction?.let { (it * 100f).toInt().coerceIn(0, 100) }

    val fileExtension: String
        get() {
            val cleanName = fileName.substringBefore('?').substringBefore('#')
            val dotIndex = cleanName.lastIndexOf('.')
            if (dotIndex <= 0 || dotIndex >= cleanName.length - 1) return ""
            val ext = cleanName.substring(dotIndex + 1).trim()
            return if (ext.length in 1..8 && ext.all { it.isLetterOrDigit() }) {
                ext.lowercase(Locale.ROOT)
            } else {
                ""
            }
        }

    val fileTypeDisplay: String
        get() {
            val ext = fileExtension
            if (ext.isNotEmpty()) {
                return ext.uppercase(Locale.ROOT)
            }
            val rawMime = mimeType?.trim().orEmpty()
            if (rawMime.isEmpty() || rawMime == "*/*" || rawMime == "application/octet-stream") {
                return "文件"
            }
            val subType = rawMime.substringAfter('/', missingDelimiterValue = rawMime)
                .substringBefore(';')
                .trim()
            return when {
                subType.equals("vnd.android.package-archive", ignoreCase = true) -> "APK"
                subType.equals("pdf", ignoreCase = true) -> "PDF"
                subType.equals("zip", ignoreCase = true) -> "ZIP"
                subType.equals("plain", ignoreCase = true) -> "TXT"
                subType.equals("html", ignoreCase = true) -> "HTML"
                subType.length in 1..10 -> subType.uppercase(Locale.ROOT)
                else -> rawMime.substringBefore('/').uppercase(Locale.ROOT)
            }
        }
}
