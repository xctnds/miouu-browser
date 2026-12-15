package com.miouu.browser.download

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import com.miouu.browser.model.BrowserDownloadRecord
import java.io.File
import java.util.Locale

internal sealed interface OpenFileResult {
    data object Opened : OpenFileResult
    data class Error(val message: String) : OpenFileResult
}

/**
 * Resolves browser-downloaded files to permission-safe content URIs
 * (MediaStore content:// URI or FileProvider URI) and opens them via system apps / chooser.
 */
internal object DownloadFileOpener {

    private const val FILE_PROVIDER_SUFFIX = ".fileprovider"

    fun openFile(
        context: Context,
        record: BrowserDownloadRecord,
    ): OpenFileResult {
        val contentUri = resolveShareableContentUri(context, record)
            ?: return OpenFileResult.Error("文件不存在或已被移除，可长按重新下载")

        val resolvedMimeType = resolveMimeType(context, record, contentUri)
        val viewIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(contentUri, resolvedMimeType)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            clipData = ClipData.newRawUri(record.fileName, contentUri)
        }

        val matchingActivities = runCatching {
            context.packageManager.queryIntentActivities(
                viewIntent,
                PackageManager.MATCH_DEFAULT_ONLY,
            )
        }.getOrDefault(emptyList())

        return runCatching {
            val shouldShowChooser =
                matchingActivities.isNotEmpty() &&
                    (resolvedMimeType == "*/*" || matchingActivities.size > 1)

            if (shouldShowChooser) {
                val chooser = Intent.createChooser(viewIntent, "选择打开方式").apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(chooser)
            } else {
                context.startActivity(viewIntent)
            }
            OpenFileResult.Opened
        }.getOrElse { error ->
            when (error) {
                is ActivityNotFoundException -> {
                    val typeHint = record.fileExtension
                        .takeIf { it.isNotEmpty() }
                        ?.let { "（.$it）" }
                        .orEmpty()
                    OpenFileResult.Error("未找到可打开此类型文件的应用$typeHint")
                }

                is SecurityException -> {
                    OpenFileResult.Error("暂无权限访问该文件，可尝试重新下载")
                }

                else -> {
                    OpenFileResult.Error("无法打开该文件")
                }
            }
        }
    }

    private fun resolveShareableContentUri(
        context: Context,
        record: BrowserDownloadRecord,
    ): Uri? {
        // 1. Check MediaStore / stored content:// URI or file:// URI via FileProvider.
        val storedUriString = record.localUri
        if (!storedUriString.isNullOrBlank()) {
            val parsed = runCatching { storedUriString.toUri() }.getOrNull()
            if (parsed != null) {
                when (parsed.scheme?.lowercase(Locale.ROOT)) {
                    "content" -> {
                        if (isReadableContentUri(context, parsed)) {
                            return parsed
                        }
                    }

                    "file" -> {
                        val filePath = parsed.path
                        if (!filePath.isNullOrBlank()) {
                            val providerUri = toFileProviderUri(context, File(filePath))
                            if (providerUri != null) return providerUri
                        }
                    }
                }
            }
        }

        // 2. Fallback to local file path shared through FileProvider.
        val localFilePath = record.localFilePath
        if (!localFilePath.isNullOrBlank()) {
            val providerUri = toFileProviderUri(context, File(localFilePath))
            if (providerUri != null) return providerUri
        }

        return null
    }

    private fun toFileProviderUri(context: Context, file: File): Uri? {
        if (!file.exists() || !file.isFile) return null
        val authority = "${context.packageName}$FILE_PROVIDER_SUFFIX"
        return runCatching {
            FileProvider.getUriForFile(context, authority, file)
        }.getOrNull()
    }

    private fun isReadableContentUri(context: Context, uri: Uri): Boolean {
        return runCatching {
            context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { true } ?: false
        }.getOrDefault(false)
    }

    private fun resolveMimeType(
        context: Context,
        record: BrowserDownloadRecord,
        uri: Uri,
    ): String {
        val ext = record.fileExtension
        val extMime = if (ext.isNotEmpty()) {
            guessMimeFromExtension(ext)
        } else {
            null
        }

        val resolverMime = runCatching {
            context.contentResolver.getType(uri)
        }.getOrNull()?.takeIf { !isGenericMime(it) }

        val recordedMime = record.mimeType
            ?.substringBefore(';')
            ?.trim()
            ?.takeIf { !isGenericMime(it) }

        return extMime ?: resolverMime ?: recordedMime ?: "*/*"
    }

    private fun isGenericMime(mime: String?): Boolean {
        val normalized = mime?.substringBefore(';')?.trim()?.lowercase(Locale.ROOT).orEmpty()
        return normalized.isEmpty() ||
            normalized == "*/*" ||
            normalized == "application/octet-stream" ||
            normalized == "binary/octet-stream"
    }

    private fun guessMimeFromExtension(ext: String): String? {
        return when (val lower = ext.lowercase(Locale.ROOT)) {
            "apk" -> "application/vnd.android.package-archive"
            "pdf" -> "application/pdf"
            "zip" -> "application/zip"
            "rar" -> "application/vnd.rar"
            "7z" -> "application/x-7z-compressed"
            "gz", "tgz" -> "application/gzip"
            "txt", "log", "md", "csv" -> "text/plain"
            "json" -> "application/json"
            "xml" -> "text/xml"
            "html", "htm" -> "text/html"
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "gif" -> "image/gif"
            "webp" -> "image/webp"
            "svg" -> "image/svg+xml"
            "mp4", "m4v" -> "video/mp4"
            "mkv" -> "video/x-matroska"
            "webm" -> "video/webm"
            "mp3" -> "audio/mpeg"
            "m4a" -> "audio/mp4"
            "flac" -> "audio/flac"
            "wav" -> "audio/wav"
            "ogg" -> "audio/ogg"
            "doc" -> "application/msword"
            "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
            "xls" -> "application/vnd.ms-excel"
            "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
            "ppt" -> "application/vnd.ms-powerpoint"
            "pptx" -> "application/vnd.openxmlformats-officedocument.presentationml.presentation"
            "epub" -> "application/epub+zip"
            else -> MimeTypeMap.getSingleton().getMimeTypeFromExtension(lower)
        }
    }
}
