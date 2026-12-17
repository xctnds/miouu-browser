package com.miouu.browser.download

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import com.miouu.browser.model.BrowserDownloadRecord
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.Locale

internal sealed interface OpenFileResult {
    data object Opened : OpenFileResult
    data class NeedInstallPermission(
        val settingsIntent: Intent,
        val message: String = "请先开启「允许安装未知应用」权限，开启后将自动安装",
    ) : OpenFileResult

    data class Error(val message: String) : OpenFileResult
}

/**
 * Resolves browser-downloaded files to permission-safe content URIs
 * (MediaStore content:// URI or FileProvider URI).
 * APK packages are routed directly to the system package installer instead of an app chooser.
 */
internal object DownloadFileOpener {

    private const val FILE_PROVIDER_SUFFIX = ".fileprovider"
    private const val APK_INSTALL_CACHE_DIR = "apk_install"
    internal const val APK_MIME_TYPE = "application/vnd.android.package-archive"

    suspend fun openFile(
        context: Context,
        record: BrowserDownloadRecord,
    ): OpenFileResult {
        val contentUri = withContext(Dispatchers.IO) {
            resolveShareableContentUri(context, record)
        } ?: return OpenFileResult.Error("文件不存在或已被移除，可长按重新下载")

        val resolvedMimeType = resolveMimeType(context, record, contentUri)
        if (isApkFile(record, resolvedMimeType)) {
            return openApkInstaller(context, record, contentUri)
        }

        return openGenericFile(context, record, contentUri, resolvedMimeType)
    }

    fun resolvePublishMimeType(fileName: String, rawMimeType: String?): String {
        val ext = extractExtension(fileName)
        val extMime = ext.takeIf { it.isNotEmpty() }?.let(::guessMimeFromExtension)
        val normalized = rawMimeType?.substringBefore(';')?.trim()
        if (ext.equals("apk", ignoreCase = true) && isGenericMime(normalized)) {
            return APK_MIME_TYPE
        }
        return normalized?.takeIf { it.isNotBlank() } ?: extMime ?: "application/octet-stream"
    }

    private suspend fun openApkInstaller(
        context: Context,
        record: BrowserDownloadRecord,
        sourceUri: Uri,
    ): OpenFileResult {
        if (!context.packageManager.canRequestPackageInstalls()) {
            val settingsIntent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                "package:${context.packageName}".toUri(),
            )
            return OpenFileResult.NeedInstallPermission(settingsIntent)
        }

        val installUri = withContext(Dispatchers.IO) {
            prepareApkInstallUri(context, record, sourceUri)
        }

        val baseIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(installUri, APK_MIME_TYPE)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (context !is Activity) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            clipData = ClipData.newRawUri(record.fileName, installUri)
        }

        val systemInstaller = findSystemPackageInstaller(context, baseIntent)

        return withContext(Dispatchers.Main.immediate) {
            runCatching {
                startApkInstallIntent(context, baseIntent, installUri, systemInstaller)
                OpenFileResult.Opened
            }.getOrElse { error ->
                mapOpenError(error, record, isApk = true)
            }
        }
    }

    private fun startApkInstallIntent(
        context: Context,
        baseIntent: Intent,
        installUri: Uri,
        systemInstaller: ComponentName?,
    ) {
        if (systemInstaller != null) {
            runCatching {
                context.grantUriPermission(
                    systemInstaller.packageName,
                    installUri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            }
            val componentStarted = runCatching {
                context.startActivity(Intent(baseIntent).setComponent(systemInstaller))
            }.isSuccess
            if (componentStarted) return

            val packageStarted = runCatching {
                context.startActivity(Intent(baseIntent).setPackage(systemInstaller.packageName))
            }.isSuccess
            if (packageStarted) return
        }

        // Fallback to direct ACTION_VIEW without wrapping in Intent.createChooser.
        context.startActivity(baseIntent)
    }

    /**
     * Ensures the APK is backed by our FileProvider URI so system PackageInstaller implementations
     * across OEM ROMs can reliably read and parse it without MediaStore cross-process permission issues.
     */
    private fun prepareApkInstallUri(
        context: Context,
        record: BrowserDownloadRecord,
        sourceUri: Uri,
    ): Uri {
        val expectedAuthority = "${context.packageName}$FILE_PROVIDER_SUFFIX"
        if (sourceUri.authority == expectedAuthority) {
            return sourceUri
        }

        val cacheDir = File(context.cacheDir, APK_INSTALL_CACHE_DIR).apply { mkdirs() }
        val safeId = record.recordId.replace(Regex("[^A-Za-z0-9._-]"), "_")
            .ifBlank { System.currentTimeMillis().toString() }
        val targetFile = File(cacheDir, "$safeId.apk")

        // Remove stale cached APKs from previous installs to keep cache footprint small.
        cacheDir.listFiles()?.forEach { existing ->
            if (existing.name != targetFile.name) {
                runCatching { existing.delete() }
            }
        }

        val sourceSize = runCatching {
            context.contentResolver.openAssetFileDescriptor(sourceUri, "r")?.use { it.length }
        }.getOrNull() ?: -1L

        val canReuseCache = targetFile.exists() &&
            targetFile.length() > 0L &&
            (sourceSize <= 0L || targetFile.length() == sourceSize) &&
            (record.updatedAt <= 0L || targetFile.lastModified() >= record.updatedAt)

        if (!canReuseCache) {
            val tempFile = File(cacheDir, "$safeId.apk.tmp")
            val copied = runCatching {
                context.contentResolver.openInputStream(sourceUri)?.use { input ->
                    FileOutputStream(tempFile).use { output ->
                        input.copyTo(output)
                        output.flush()
                    }
                } ?: return@runCatching false

                if (targetFile.exists()) {
                    targetFile.delete()
                }
                if (!tempFile.renameTo(targetFile)) {
                    tempFile.copyTo(targetFile, overwrite = true)
                    tempFile.delete()
                }
                targetFile.exists() && targetFile.length() > 0L
            }.getOrDefault(false)

            if (!copied) {
                runCatching { tempFile.delete() }
                return sourceUri
            }
        }

        return toFileProviderUri(context, targetFile) ?: sourceUri
    }

    private fun findSystemPackageInstaller(
        context: Context,
        installIntent: Intent,
    ): ComponentName? {
        val pm = context.packageManager
        val activities = runCatching {
            pm.queryIntentActivities(installIntent, PackageManager.MATCH_DEFAULT_ONLY)
        }.getOrDefault(emptyList())
        if (activities.isEmpty()) return null

        val privilegedSystemInstaller = activities.firstOrNull { info ->
            val activityInfo = info.activityInfo ?: return@firstOrNull false
            isSystemApp(activityInfo.applicationInfo) &&
                pm.checkPermission(
                    Manifest.permission.INSTALL_PACKAGES,
                    activityInfo.packageName,
                ) == PackageManager.PERMISSION_GRANTED
        }
        if (privilegedSystemInstaller?.activityInfo != null) {
            return ComponentName(
                privilegedSystemInstaller.activityInfo.packageName,
                privilegedSystemInstaller.activityInfo.name,
            )
        }

        val namedSystemInstaller = activities.firstOrNull { info ->
            val activityInfo = info.activityInfo ?: return@firstOrNull false
            isSystemApp(activityInfo.applicationInfo) &&
                activityInfo.packageName.contains("packageinstaller", ignoreCase = true)
        }
        if (namedSystemInstaller?.activityInfo != null) {
            return ComponentName(
                namedSystemInstaller.activityInfo.packageName,
                namedSystemInstaller.activityInfo.name,
            )
        }

        return null
    }

    private fun isSystemApp(appInfo: ApplicationInfo): Boolean {
        return (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0 ||
            (appInfo.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
    }

    private suspend fun openGenericFile(
        context: Context,
        record: BrowserDownloadRecord,
        contentUri: Uri,
        resolvedMimeType: String,
    ): OpenFileResult {
        val viewIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(contentUri, resolvedMimeType)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (context !is Activity) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            clipData = ClipData.newRawUri(record.fileName, contentUri)
        }

        val matchingActivities = runCatching {
            context.packageManager.queryIntentActivities(
                viewIntent,
                PackageManager.MATCH_DEFAULT_ONLY,
            )
        }.getOrDefault(emptyList())

        return withContext(Dispatchers.Main.immediate) {
            runCatching {
                val shouldShowChooser =
                    matchingActivities.isNotEmpty() &&
                        (resolvedMimeType == "*/*" || matchingActivities.size > 1)

                if (shouldShowChooser) {
                    val chooser = Intent.createChooser(viewIntent, "选择打开方式").apply {
                        if (context !is Activity) {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                    }
                    context.startActivity(chooser)
                } else {
                    context.startActivity(viewIntent)
                }
                OpenFileResult.Opened
            }.getOrElse { error ->
                mapOpenError(error, record, isApk = false)
            }
        }
    }

    private fun mapOpenError(
        error: Throwable,
        record: BrowserDownloadRecord,
        isApk: Boolean,
    ): OpenFileResult.Error {
        return when (error) {
            is ActivityNotFoundException -> {
                if (isApk) {
                    OpenFileResult.Error("未找到可用的系统应用安装程序")
                } else {
                    val typeHint = record.fileExtension
                        .takeIf { it.isNotEmpty() }
                        ?.let { "（.$it）" }
                        .orEmpty()
                    OpenFileResult.Error("未找到可打开此类型文件的应用$typeHint")
                }
            }

            is SecurityException -> {
                OpenFileResult.Error(
                    if (isApk) "暂无权限安装该安装包，请检查应用安装权限" else "暂无权限访问该文件，可尝试重新下载",
                )
            }

            else -> {
                OpenFileResult.Error(if (isApk) "无法启动安装包安装程序" else "无法打开该文件")
            }
        }
    }

    private fun isApkFile(record: BrowserDownloadRecord, resolvedMimeType: String): Boolean {
        return record.fileExtension.equals("apk", ignoreCase = true) ||
            resolvedMimeType.equals(APK_MIME_TYPE, ignoreCase = true)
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

    private fun extractExtension(fileName: String): String {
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

    private fun isGenericMime(mime: String?): Boolean {
        val normalized = mime?.substringBefore(';')?.trim()?.lowercase(Locale.ROOT).orEmpty()
        return normalized.isEmpty() ||
            normalized == "*/*" ||
            normalized == "application/octet-stream" ||
            normalized == "binary/octet-stream"
    }

    private fun guessMimeFromExtension(ext: String): String? {
        return when (val lower = ext.lowercase(Locale.ROOT)) {
            "apk" -> APK_MIME_TYPE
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
