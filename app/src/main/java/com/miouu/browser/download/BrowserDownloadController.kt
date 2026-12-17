package com.miouu.browser.download

import android.app.Activity
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.os.Looper
import android.provider.MediaStore
import android.webkit.CookieManager
import android.webkit.URLUtil
import androidx.core.net.toUri
import com.miouu.browser.MainActivity
import com.miouu.browser.model.BrowserDownloadRecord
import com.miouu.browser.model.BrowserDownloadStatus
import com.miouu.browser.model.ResumeSupport
import com.miouu.browser.util.UrlUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.URLDecoder
import java.net.UnknownHostException
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

data class DownloadStartedEvent(
    val eventId: Long = System.nanoTime(),
    val recordId: String,
    val fileName: String,
)

data class DuplicateDownloadPromptEvent(
    val eventId: Long = System.nanoTime(),
    val existingFileName: String,
    val url: String,
    val userAgent: String?,
    val contentDisposition: String?,
    val mimeType: String?,
)

/**
 * Self-contained browser download manager:
 * - Executes HTTP/HTTPS streaming downloads directly with User-Agent, Cookie, and redirect handling.
 * - Supports genuine byte-range pause/resume with server capability inspection and warnings.
 * - Publishes completed files into MediaStore.Downloads (with app-external fallback) and cleans up
 *   partial files on cancel/delete.
 */
class BrowserDownloadController private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val store = DownloadRecordStore(appContext)
    private val notificationHelper = DownloadNotificationHelper(appContext)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _downloads = MutableStateFlow<List<BrowserDownloadRecord>>(emptyList())
    val downloads: StateFlow<List<BrowserDownloadRecord>> = _downloads.asStateFlow()

    private val _toastMessages = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val toastMessages: SharedFlow<String> = _toastMessages.asSharedFlow()

    private val _downloadStartedEvents = MutableSharedFlow<DownloadStartedEvent>(extraBufferCapacity = 8)
    val downloadStartedEvents: SharedFlow<DownloadStartedEvent> = _downloadStartedEvents.asSharedFlow()

    private val _duplicateDownloadPrompts =
        MutableSharedFlow<DuplicateDownloadPromptEvent>(extraBufferCapacity = 4)
    val duplicateDownloadPrompts: SharedFlow<DuplicateDownloadPromptEvent> =
        _duplicateDownloadPrompts.asSharedFlow()

    private val _notificationPermissionRequests = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
    val notificationPermissionRequests: SharedFlow<Unit> =
        _notificationPermissionRequests.asSharedFlow()

    private val activeJobs = ConcurrentHashMap<String, Job>()
    private val activeConnections = ConcurrentHashMap<String, HttpURLConnection>()
    private val openingRecordIds = ConcurrentHashMap.newKeySet<String>()

    init {
        reconcileInterruptedRecordsOnStartup()
    }

    private fun reconcileInterruptedRecordsOnStartup() {
        val records = store.getAllRecords()
        var changed = false
        val normalized = records.map { record ->
            if (!record.status.isActive) return@map record
            changed = true
            val partial = record.partialFilePath?.let(::File)
            if (partial != null && partial.exists() && partial.length() > 0L) {
                record.copy(
                    status = BrowserDownloadStatus.PAUSED,
                    downloadedBytes = partial.length(),
                    updatedAt = System.currentTimeMillis(),
                )
            } else {
                record.copy(
                    status = BrowserDownloadStatus.FAILED,
                    failureReason = "上次下载意外中断",
                    updatedAt = System.currentTimeMillis(),
                )
            }
        }
        if (changed) {
            store.saveAllRecords(normalized)
        }
        emitRecords(normalized)
    }

    fun enqueueDownload(
        url: String?,
        userAgent: String?,
        contentDisposition: String?,
        mimetype: String?,
        allowDuplicate: Boolean = false,
        onMessage: (String) -> Unit = { _toastMessages.tryEmit(it) },
    ) {
        val trimmedUrl = url?.trim().orEmpty()
        if (trimmedUrl.isEmpty()) {
            onMessage("下载链接为空，无法下载")
            return
        }
        val lowerUrl = trimmedUrl.lowercase(Locale.ROOT)
        if (lowerUrl.startsWith("blob:") || lowerUrl.startsWith("data:")) {
            onMessage("暂不支持下载内存数据链接")
            return
        }
        if (!UrlUtils.isHttpOrHttpsUrl(trimmedUrl)) {
            onMessage("暂不支持下载该类型链接")
            return
        }

        if (!allowDuplicate) {
            val normalizedTarget = normalizeUrlForDuplicateCheck(trimmedUrl)
            val existingRecords = store.getAllRecords()
            val activeDuplicate = existingRecords.firstOrNull {
                it.status.isActive && normalizeUrlForDuplicateCheck(it.url) == normalizedTarget
            }
            if (activeDuplicate != null) {
                onMessage("该文件正在下载中")
                return
            }

            val completedDuplicate = existingRecords.firstOrNull {
                it.status == BrowserDownloadStatus.SUCCESSFUL &&
                    normalizeUrlForDuplicateCheck(it.url) == normalizedTarget
            }
            if (completedDuplicate != null) {
                _duplicateDownloadPrompts.tryEmit(
                    DuplicateDownloadPromptEvent(
                        existingFileName = completedDuplicate.fileName,
                        url = trimmedUrl,
                        userAgent = userAgent,
                        contentDisposition = contentDisposition,
                        mimeType = mimetype,
                    ),
                )
                return
            }
        }

        val resolvedName = resolveSafeFileName(trimmedUrl, contentDisposition, mimetype)
        val fileName = resolveUniqueDisplayFileName(resolvedName)
        val normalizedMime = mimetype?.substringBefore(';')?.trim()?.takeIf { it.isNotEmpty() }
        val now = System.currentTimeMillis()
        val recordId = UUID.randomUUID().toString()
        val partialFile = partialFileFor(recordId)

        val record = BrowserDownloadRecord(
            recordId = recordId,
            url = trimmedUrl,
            fileName = fileName,
            mimeType = normalizedMime,
            downloadedBytes = 0L,
            totalBytes = -1L,
            createdAt = now,
            updatedAt = now,
            status = BrowserDownloadStatus.PENDING,
            partialFilePath = partialFile.absolutePath,
            userAgent = userAgent?.takeIf { it.isNotBlank() },
            resumeSupport = ResumeSupport.UNKNOWN,
        )

        store.upsertRecord(record)
        emitCurrentRecords()
        notifyDownloadStartedOrRequestPermission(record)
        _downloadStartedEvents.tryEmit(
            DownloadStartedEvent(
                recordId = record.recordId,
                fileName = record.fileName,
            ),
        )
        launchDownloadTask(recordId = record.recordId, attemptRangeResume = false)
    }

    fun confirmRedownloadDuplicate(prompt: DuplicateDownloadPromptEvent) {
        enqueueDownload(
            url = prompt.url,
            userAgent = prompt.userAgent,
            contentDisposition = prompt.contentDisposition,
            mimetype = prompt.mimeType,
            allowDuplicate = true,
        )
    }

    fun onNotificationPermissionGranted() {
        notificationHelper.ensureChannels()
        notificationHelper.refreshActive(_downloads.value)
    }

    private fun notifyDownloadStartedOrRequestPermission(record: BrowserDownloadRecord) {
        if (notificationHelper.hasNotificationPermission()) {
            notificationHelper.showProgress(record, force = true)
        } else {
            _notificationPermissionRequests.tryEmit(Unit)
        }
    }

    /**
     * Returns a clear warning message when pausing may lose progress or require redownloading,
     * or null when byte-range resume is confirmed supported.
     */
    fun getPauseWarningMessage(record: BrowserDownloadRecord): String? {
        if (!record.status.canPause) return null
        return when {
            record.resumeSupport == ResumeSupport.UNSUPPORTED -> {
                "该服务器不支持断点续传，暂停后无法从当前进度继续，恢复时会重新从头下载。确定要暂停吗？"
            }

            !record.hasKnownTotalSize -> {
                "当前文件大小未知，暂停后可能无法从当前进度继续，恢复时可能需要重新下载。确定要暂停吗？"
            }

            record.resumeSupport == ResumeSupport.UNKNOWN -> {
                "暂无法确认服务器是否支持断点续传，暂停后可能无法从当前进度继续，恢复时可能需要重新下载。确定要暂停吗？"
            }

            else -> null
        }
    }

    fun pauseDownload(recordId: String) {
        scope.launch {
            val current = store.findByRecordId(recordId) ?: return@launch
            if (!current.status.canPause) return@launch

            stopActiveJob(recordId)

            val partialFile = current.partialFilePath?.let(::File)
            val persistedBytes = if (partialFile != null && partialFile.exists()) {
                partialFile.length().coerceAtLeast(current.downloadedBytes)
            } else {
                current.downloadedBytes
            }

            val paused = store.updateRecord(recordId) {
                it.copy(
                    status = BrowserDownloadStatus.PAUSED,
                    downloadedBytes = persistedBytes,
                    failureReason = null,
                    updatedAt = System.currentTimeMillis(),
                )
            }
            emitCurrentRecords()
            paused?.let(notificationHelper::showPaused)
        }
    }

    fun resumeDownload(recordId: String) {
        scope.launch {
            val current = store.findByRecordId(recordId) ?: return@launch
            if (!current.status.canResume) return@launch

            if (!UrlUtils.isHttpOrHttpsUrl(current.url)) {
                _toastMessages.tryEmit("缺少有效的下载地址，无法继续下载")
                return@launch
            }

            stopActiveJob(recordId)

            val partialFile = current.partialFilePath?.let(::File) ?: partialFileFor(recordId)
            val canTryRange = partialFile.exists() &&
                partialFile.length() > 0L &&
                current.resumeSupport != ResumeSupport.UNSUPPORTED

            if (!canTryRange) {
                cleanupFileSafely(partialFile)
            }

            val resumed = store.updateRecord(recordId) {
                it.copy(
                    status = BrowserDownloadStatus.PENDING,
                    downloadedBytes = if (canTryRange) partialFile.length() else 0L,
                    partialFilePath = partialFile.absolutePath,
                    failureReason = null,
                    updatedAt = System.currentTimeMillis(),
                )
            }
            emitCurrentRecords()
            resumed?.let(::notifyDownloadStartedOrRequestPermission)

            launchDownloadTask(recordId = recordId, attemptRangeResume = canTryRange)
        }
    }

    fun cancelDownload(recordId: String) {
        scope.launch {
            val current = store.findByRecordId(recordId) ?: return@launch
            if (!current.status.canCancel) return@launch

            stopActiveJob(recordId)
            notificationHelper.cancel(recordId)
            cleanupPartialFile(current.partialFilePath)
            deleteLocalTargetSafely(current.localUri, current.localFilePath)

            store.updateRecord(recordId) {
                it.copy(
                    status = BrowserDownloadStatus.CANCELLED,
                    downloadedBytes = 0L,
                    partialFilePath = null,
                    localUri = null,
                    localFilePath = null,
                    failureReason = null,
                    updatedAt = System.currentTimeMillis(),
                )
            }
            emitCurrentRecords()
        }
    }

    fun redownload(recordId: String) {
        scope.launch {
            val current = store.findByRecordId(recordId) ?: return@launch
            if (!UrlUtils.isHttpOrHttpsUrl(current.url)) {
                _toastMessages.tryEmit("缺少有效的下载地址，无法重新下载")
                return@launch
            }

            val now = System.currentTimeMillis()
            val safeName = sanitizeFileName(
                current.fileName.ifBlank {
                    resolveSafeFileName(current.url, null, current.mimeType)
                },
            )

            if (current.status == BrowserDownloadStatus.SUCCESSFUL) {
                val newId = UUID.randomUUID().toString()
                val newPartial = partialFileFor(newId)
                val uniqueName = resolveUniqueDisplayFileName(safeName)
                val newRecord = BrowserDownloadRecord(
                    recordId = newId,
                    url = current.url,
                    fileName = uniqueName,
                    mimeType = current.mimeType,
                    downloadedBytes = 0L,
                    totalBytes = -1L,
                    createdAt = now,
                    updatedAt = now,
                    status = BrowserDownloadStatus.PENDING,
                    partialFilePath = newPartial.absolutePath,
                    userAgent = current.userAgent,
                    resumeSupport = ResumeSupport.UNKNOWN,
                )
                store.upsertRecord(newRecord)
                emitCurrentRecords()
                notifyDownloadStartedOrRequestPermission(newRecord)
                _downloadStartedEvents.tryEmit(
                    DownloadStartedEvent(recordId = newId, fileName = uniqueName),
                )
                launchDownloadTask(recordId = newId, attemptRangeResume = false)
            } else {
                stopActiveJob(recordId)
                cleanupPartialFile(current.partialFilePath)
                deleteLocalTargetSafely(current.localUri, current.localFilePath)
                val freshPartial = partialFileFor(recordId)

                val restarted = store.updateRecord(recordId) {
                    it.copy(
                        fileName = safeName,
                        downloadedBytes = 0L,
                        totalBytes = -1L,
                        createdAt = now,
                        updatedAt = now,
                        status = BrowserDownloadStatus.PENDING,
                        localUri = null,
                        localFilePath = null,
                        partialFilePath = freshPartial.absolutePath,
                        resumeSupport = ResumeSupport.UNKNOWN,
                        etag = null,
                        failureReason = null,
                    )
                }
                emitCurrentRecords()
                restarted?.let(::notifyDownloadStartedOrRequestPermission)
                _downloadStartedEvents.tryEmit(
                    DownloadStartedEvent(recordId = recordId, fileName = safeName),
                )
                launchDownloadTask(recordId = recordId, attemptRangeResume = false)
            }
        }
    }

    fun deleteRecord(recordId: String) {
        scope.launch {
            stopActiveJob(recordId)
            notificationHelper.cancel(recordId)
            val removed = store.removeRecord(recordId)
            if (removed == null) {
                emitCurrentRecords()
                return@launch
            }

            cleanupPartialFile(removed.partialFilePath)
            deleteLocalTargetSafely(removed.localUri, removed.localFilePath)

            emitCurrentRecords()
        }
    }

    fun renameRecord(
        recordId: String,
        newFileName: String,
    ) {
        scope.launch {
            val current = store.findByRecordId(recordId) ?: return@launch
            val rawTrimmed = newFileName.trim()
            if (rawTrimmed.isEmpty()) {
                _toastMessages.tryEmit("文件名不能为空")
                return@launch
            }
            val sanitized = sanitizeFileName(rawTrimmed)
            if (sanitized == current.fileName) return@launch

            var finalFileName = sanitized
            var updatedLocalPath = current.localFilePath

            if (current.status == BrowserDownloadStatus.SUCCESSFUL) {
                val contentUri = current.localUri
                    ?.takeIf { it.startsWith("content://", ignoreCase = true) }
                    ?.let { runCatching { it.toUri() }.getOrNull() }

                if (contentUri != null) {
                    val renamed = runCatching {
                        val values = ContentValues().apply {
                            put(MediaStore.Downloads.DISPLAY_NAME, sanitized)
                        }
                        val rows = appContext.contentResolver.update(contentUri, values, null, null)
                        if (rows > 0) {
                            queryDisplayName(contentUri) ?: sanitized
                        } else {
                            null
                        }
                    }.getOrNull()

                    if (renamed == null) {
                        _toastMessages.tryEmit("重命名失败，目标名称可能冲突或文件已移除")
                        return@launch
                    }
                    finalFileName = renamed
                } else if (!current.localFilePath.isNullOrBlank()) {
                    val source = File(current.localFilePath)
                    val parentDir = source.parentFile
                    if (!source.exists() || parentDir == null) {
                        _toastMessages.tryEmit("重命名失败，文件不存在")
                        return@launch
                    }
                    val target = resolveUniqueFile(parentDir, sanitized)
                    val renamedOk = runCatching { source.renameTo(target) }.getOrDefault(false)
                    if (!renamedOk) {
                        _toastMessages.tryEmit("重命名失败，请稍后重试")
                        return@launch
                    }
                    finalFileName = target.name
                    updatedLocalPath = target.absolutePath
                }
            }

            store.updateRecord(recordId) {
                it.copy(
                    fileName = finalFileName,
                    localFilePath = updatedLocalPath,
                    updatedAt = System.currentTimeMillis(),
                )
            }
            emitCurrentRecords()
        }
    }

    private fun queryDisplayName(uri: Uri): String? {
        return runCatching {
            appContext.contentResolver.query(
                uri,
                arrayOf(MediaStore.MediaColumns.DISPLAY_NAME),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    cursor.getString(0)?.takeIf { it.isNotBlank() }
                } else {
                    null
                }
            }
        }.getOrNull()
    }

    fun openDownloadedFile(
        context: Context,
        record: BrowserDownloadRecord,
        onMessage: (String) -> Unit = { _toastMessages.tryEmit(it) },
        onRequestInstallPermission: ((Intent) -> Unit)? = null,
    ) {
        if (record.status != BrowserDownloadStatus.SUCCESSFUL) {
            val message = when (record.status) {
                BrowserDownloadStatus.FAILED -> "下载失败，长按可重新下载"
                BrowserDownloadStatus.CANCELLED -> "下载已取消，长按可重新下载"
                else -> "文件尚未下载完成"
            }
            onMessage(message)
            return
        }

        if (!openingRecordIds.add(record.recordId)) return

        scope.launch(Dispatchers.Main.immediate) {
            try {
                when (val result = DownloadFileOpener.openFile(context, record)) {
                    is OpenFileResult.Opened -> Unit
                    is OpenFileResult.NeedInstallPermission -> {
                        onMessage(result.message)
                        if (onRequestInstallPermission != null) {
                            onRequestInstallPermission(result.settingsIntent)
                        } else {
                            val fallbackIntent = Intent(result.settingsIntent).apply {
                                if (context !is Activity) {
                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                }
                            }
                            runCatching { context.startActivity(fallbackIntent) }
                                .onFailure {
                                    onMessage("无法打开安装未知应用权限设置，请在系统设置中手动开启")
                                }
                        }
                    }

                    is OpenFileResult.Error -> onMessage(result.message)
                }
            } finally {
                openingRecordIds.remove(record.recordId)
            }
        }
    }

    private suspend fun stopActiveJob(recordId: String) {
        // 先标记协程取消，再断开底层连接，防止 IO 异常早于取消标志触发误报 FAILED
        val job = activeJobs.remove(recordId)
        job?.cancel()
        activeConnections.remove(recordId)?.let { conn ->
            runCatching { conn.disconnect() }
        }
        job?.join()
    }

    private fun launchDownloadTask(recordId: String, attemptRangeResume: Boolean) {
        activeJobs.remove(recordId)?.cancel()
        activeConnections.remove(recordId)?.let { conn ->
            runCatching { conn.disconnect() }
        }

        val job = scope.launch(start = CoroutineStart.LAZY) {
            val currentJob = coroutineContext[Job]
            val initial = store.findByRecordId(recordId) ?: return@launch
            val partialFile = initial.partialFilePath?.let(::File) ?: partialFileFor(recordId)
            partialFile.parentFile?.mkdirs()

            var connection: HttpURLConnection? = null
            try {
                var offset = if (attemptRangeResume && partialFile.exists()) {
                    partialFile.length().coerceAtLeast(0L)
                } else {
                    0L
                }

                connection = openConnectionFollowingRedirects(
                    recordId = recordId,
                    initialUrl = initial.url,
                    userAgent = initial.userAgent,
                    rangeOffset = offset,
                    ifRangeValidator = if (offset > 0L) initial.etag else null,
                    isActiveCheck = { isActive },
                )

                var responseCode = connection.responseCode

                // If server returns 416 Range Not Satisfiable, restart cleanly from byte 0.
                if (responseCode == HTTP_RANGE_NOT_SATISFIABLE && offset > 0L) {
                    activeConnections.remove(recordId, connection)
                    connection.disconnect()
                    cleanupFileSafely(partialFile)
                    offset = 0L
                    connection = openConnectionFollowingRedirects(
                        recordId = recordId,
                        initialUrl = initial.url,
                        userAgent = initial.userAgent,
                        rangeOffset = 0L,
                        ifRangeValidator = null,
                        isActiveCheck = { isActive },
                    )
                    responseCode = connection.responseCode
                }

                val appendMode: Boolean
                when (responseCode) {
                    HttpURLConnection.HTTP_PARTIAL -> {
                        appendMode = offset > 0L
                    }

                    HttpURLConnection.HTTP_OK -> {
                        if (offset > 0L) {
                            // Server ignored Range header and sent full body from start.
                            cleanupFileSafely(partialFile)
                            offset = 0L
                        }
                        appendMode = false
                    }

                    else -> {
                        if (isActive) {
                            failRecord(recordId, "服务器错误 ($responseCode)")
                        }
                        return@launch
                    }
                }

                if (!isActive) return@launch

                val acceptRanges = connection.getHeaderField("Accept-Ranges")?.trim().orEmpty()
                val contentRange = connection.getHeaderField("Content-Range")?.trim().orEmpty()
                val contentDisposition = connection.getHeaderField("Content-Disposition")
                val responseMime = connection.contentType
                    ?.substringBefore(';')
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() }
                val validator = connection.getHeaderField("ETag")?.trim()?.takeIf { it.isNotEmpty() }
                    ?: connection.getHeaderField("Last-Modified")?.trim()?.takeIf { it.isNotEmpty() }

                val responseLength = connection.contentLengthLong
                val totalFromRange = contentRange
                    .substringAfter('/', missingDelimiterValue = "")
                    .trim()
                    .toLongOrNull()
                    ?: -1L

                val totalBytes = when {
                    totalFromRange > 0L -> totalFromRange
                    appendMode && responseLength > 0L -> offset + responseLength
                    !appendMode && responseLength > 0L -> responseLength
                    initial.totalBytes > 0L -> initial.totalBytes
                    else -> -1L
                }

                val resumeSupport = when {
                    responseCode == HttpURLConnection.HTTP_PARTIAL -> ResumeSupport.SUPPORTED
                    acceptRanges.equals("bytes", ignoreCase = true) -> ResumeSupport.SUPPORTED
                    acceptRanges.equals("none", ignoreCase = true) -> ResumeSupport.UNSUPPORTED
                    attemptRangeResume -> ResumeSupport.UNSUPPORTED
                    totalBytes <= 0L -> ResumeSupport.UNSUPPORTED
                    else -> ResumeSupport.UNKNOWN
                }

                val refinedBaseName = refineFileNameFromResponse(
                    currentName = initial.fileName,
                    finalUrl = connection.url?.toString() ?: initial.url,
                    contentDisposition = contentDisposition,
                    responseMime = responseMime,
                )
                val refinedFileName = resolveUniqueDisplayFileName(
                    candidate = refinedBaseName,
                    excludeRecordId = recordId,
                )
                val effectiveMime = responseMime ?: initial.mimeType

                var downloaded = offset
                val startNow = System.currentTimeMillis()
                val runningRecord = store.updateRecord(recordId) {
                    it.copy(
                        fileName = refinedFileName,
                        mimeType = effectiveMime,
                        downloadedBytes = downloaded,
                        totalBytes = totalBytes,
                        status = BrowserDownloadStatus.RUNNING,
                        partialFilePath = partialFile.absolutePath,
                        resumeSupport = resumeSupport,
                        etag = validator ?: it.etag,
                        failureReason = null,
                        updatedAt = startNow,
                    )
                }
                emitCurrentRecords()
                runningRecord?.let { notificationHelper.showProgress(it, force = true) }

                var lastUiUpdateMs = startNow
                var lastStoreFlushMs = startNow

                connection.inputStream.use { input ->
                    FileOutputStream(partialFile, appendMode).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        while (isActive) {
                            val read = input.read(buffer)
                            if (read == -1) break
                            if (!isActive) break
                            output.write(buffer, 0, read)
                            downloaded += read

                            val now = System.currentTimeMillis()
                            if (now - lastUiUpdateMs >= UI_PROGRESS_INTERVAL_MS) {
                                lastUiUpdateMs = now
                                updateInMemoryProgress(
                                    recordId = recordId,
                                    downloaded = downloaded,
                                    total = totalBytes,
                                    updatedAt = now,
                                )
                            }
                            if (now - lastStoreFlushMs >= STORE_FLUSH_INTERVAL_MS) {
                                lastStoreFlushMs = now
                                store.updateRecord(recordId) {
                                    it.copy(
                                        downloadedBytes = downloaded,
                                        totalBytes = totalBytes,
                                        updatedAt = now,
                                    )
                                }
                            }
                        }
                        output.flush()
                    }
                }

                if (!isActive) return@launch

                if (totalBytes > 0L && downloaded < totalBytes) {
                    failRecord(recordId, "文件下载不完整，请重试")
                    return@launch
                }

                val targetFileName = store.findByRecordId(recordId)
                    ?.fileName
                    ?.takeIf { it.isNotBlank() }
                    ?: refinedFileName

                val published = publishCompletedFile(
                    sourceFile = partialFile,
                    fileName = targetFileName,
                    mimeType = effectiveMime,
                )
                if (published == null) {
                    if (isActive) {
                        failRecord(recordId, "保存文件失败")
                    }
                    return@launch
                }

                if (!isActive || store.findByRecordId(recordId) == null) {
                    deleteLocalTargetSafely(
                        localUri = published.contentUri?.toString(),
                        localFilePath = published.fallbackFilePath,
                    )
                    return@launch
                }

                cleanupFileSafely(partialFile)
                val finalSize = maxOf(downloaded, totalBytes.coerceAtLeast(0L))
                val publishedName = published.contentUri?.let(::queryDisplayName)
                    ?: published.fallbackFilePath?.let { File(it).name }
                    ?: targetFileName
                val completedRecord = store.updateRecord(recordId) {
                    it.copy(
                        fileName = publishedName,
                        mimeType = effectiveMime,
                        downloadedBytes = finalSize,
                        totalBytes = finalSize,
                        status = BrowserDownloadStatus.SUCCESSFUL,
                        localUri = published.contentUri?.toString(),
                        localFilePath = published.fallbackFilePath,
                        partialFilePath = null,
                        failureReason = null,
                        updatedAt = System.currentTimeMillis(),
                    )
                }
                emitCurrentRecords()
                completedRecord?.let(notificationHelper::showCompleted)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!isActive) return@launch
                val reason = mapNetworkException(e)
                val persistedBytes = if (partialFile.exists()) partialFile.length() else 0L
                val failedRecord = store.updateRecord(recordId) {
                    it.copy(
                        status = BrowserDownloadStatus.FAILED,
                        downloadedBytes = persistedBytes,
                        failureReason = reason,
                        updatedAt = System.currentTimeMillis(),
                    )
                }
                emitCurrentRecords()
                failedRecord?.let(notificationHelper::showFailed)
            } finally {
                connection?.let { conn ->
                    activeConnections.remove(recordId, conn)
                    runCatching { conn.disconnect() }
                }
                if (currentJob != null) {
                    activeJobs.remove(recordId, currentJob)
                }
            }
        }

        activeJobs[recordId] = job
        job.start()
    }

    private fun openConnectionFollowingRedirects(
        recordId: String,
        initialUrl: String,
        userAgent: String?,
        rangeOffset: Long,
        ifRangeValidator: String?,
        isActiveCheck: () -> Boolean,
    ): HttpURLConnection {
        var currentUrl = initialUrl
        var redirectCount = 0
        while (true) {
            if (!isActiveCheck()) throw CancellationException("下载已取消")
            val url = URL(currentUrl)
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                instanceFollowRedirects = false
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                setRequestProperty("Accept-Encoding", "identity")
                if (!userAgent.isNullOrBlank()) {
                    setRequestProperty("User-Agent", userAgent)
                }
                val cookies = runCatching {
                    CookieManager.getInstance().getCookie(currentUrl)
                }.getOrNull()
                if (!cookies.isNullOrBlank()) {
                    setRequestProperty("Cookie", cookies)
                }
                if (rangeOffset > 0L) {
                    setRequestProperty("Range", "bytes=$rangeOffset-")
                    if (!ifRangeValidator.isNullOrBlank()) {
                        setRequestProperty("If-Range", ifRangeValidator)
                    }
                }
            }
            activeConnections[recordId] = conn

            val code = conn.responseCode
            val isRedirect = code == HttpURLConnection.HTTP_MOVED_PERM ||
                code == HttpURLConnection.HTTP_MOVED_TEMP ||
                code == HttpURLConnection.HTTP_SEE_OTHER ||
                code == HTTP_TEMP_REDIRECT ||
                code == HTTP_PERM_REDIRECT

            if (!isRedirect) {
                return conn
            }

            val location = conn.getHeaderField("Location")?.trim().orEmpty()
            activeConnections.remove(recordId, conn)
            conn.disconnect()
            if (location.isEmpty()) {
                throw IOException("重定向目标为空")
            }
            val nextUrl = URL(url, location).toString()
            if (!UrlUtils.isHttpOrHttpsUrl(nextUrl)) {
                throw IOException("不支持的重定向协议")
            }
            if (redirectCount >= MAX_REDIRECTS) {
                throw IOException("重定向次数过多")
            }
            redirectCount++
            currentUrl = nextUrl
        }
    }

    private data class PublishedFile(
        val contentUri: Uri? = null,
        val fallbackFilePath: String? = null,
    )

    private fun publishCompletedFile(
        sourceFile: File,
        fileName: String,
        mimeType: String?,
    ): PublishedFile? {
        val safeName = sanitizeFileName(fileName)
        val resolvedMime = DownloadFileOpener.resolvePublishMimeType(safeName, mimeType)
        val resolver = appContext.contentResolver

        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, safeName)
            put(MediaStore.Downloads.MIME_TYPE, resolvedMime)
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            put(MediaStore.Downloads.IS_PENDING, 1)
        }

        val mediaUri = runCatching {
            resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
        }.getOrNull()

        if (mediaUri != null) {
            val saved = runCatching {
                resolver.openOutputStream(mediaUri)?.use { output ->
                    FileInputStream(sourceFile).use { input ->
                        input.copyTo(output)
                    }
                    output.flush()
                } ?: error("无法写入下载目录")

                val doneValues = ContentValues().apply {
                    put(MediaStore.Downloads.IS_PENDING, 0)
                }
                resolver.update(mediaUri, doneValues, null, null)
                true
            }.getOrDefault(false)

            if (saved) {
                return PublishedFile(contentUri = mediaUri)
            } else {
                runCatching { resolver.delete(mediaUri, null, null) }
            }
        }

        // Fallback to app-specific external Downloads folder (shared safely via FileProvider).
        return runCatching {
            val dir = appContext.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
                ?: File(appContext.filesDir, "completed_downloads")
            dir.mkdirs()
            val target = resolveUniqueFile(dir, safeName)
            FileInputStream(sourceFile).use { input ->
                FileOutputStream(target).use { output ->
                    input.copyTo(output)
                    output.flush()
                }
            }
            PublishedFile(fallbackFilePath = target.absolutePath)
        }.getOrNull()
    }

    private fun resolveUniqueFile(dir: File, fileName: String): File {
        val initial = File(dir, fileName)
        if (!initial.exists()) return initial
        for (i in 1..999) {
            val candidate = File(dir, appendNumericSuffix(fileName, i))
            if (!candidate.exists()) return candidate
        }
        return File(dir, appendNumericSuffix(fileName, (System.currentTimeMillis() % 100000).toInt()))
    }

    private fun normalizeUrlForDuplicateCheck(rawUrl: String): String {
        return rawUrl.trim().substringBefore('#')
    }

    private fun resolveUniqueDisplayFileName(
        candidate: String,
        excludeRecordId: String? = null,
    ): String {
        val safeCandidate = sanitizeFileName(candidate)
        val existingNames = store.getAllRecords()
            .asSequence()
            .filter { it.recordId != excludeRecordId }
            .map { it.fileName.lowercase(Locale.ROOT) }
            .toHashSet()

        fun isNameTaken(name: String): Boolean {
            if (name.lowercase(Locale.ROOT) in existingNames) return true
            if (existsInAppDownloadDirs(name)) return true
            if (existsInMediaStoreDownloads(name)) return true
            return false
        }

        if (!isNameTaken(safeCandidate)) {
            return safeCandidate
        }

        for (index in 1..999) {
            val suffixed = appendNumericSuffix(safeCandidate, index)
            if (!isNameTaken(suffixed)) {
                return suffixed
            }
        }
        return appendNumericSuffix(safeCandidate, (System.currentTimeMillis() % 100000).toInt())
    }

    private fun appendNumericSuffix(fileName: String, index: Int): String {
        val suffix = " ($index)"
        val dotIdx = fileName.lastIndexOf('.')
        val hasExtension = dotIdx in 1 until fileName.length - 1 && fileName.length - dotIdx <= 12
        return if (hasExtension) {
            val ext = fileName.substring(dotIdx)
            val maxBaseLen = (MAX_FILENAME_LENGTH - suffix.length - ext.length).coerceAtLeast(1)
            val base = fileName.substring(0, dotIdx).take(maxBaseLen)
            "$base$suffix$ext"
        } else {
            val maxBaseLen = (MAX_FILENAME_LENGTH - suffix.length).coerceAtLeast(1)
            "${fileName.take(maxBaseLen)}$suffix"
        }
    }

    private fun existsInAppDownloadDirs(fileName: String): Boolean {
        val extDir = appContext.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
        if (extDir != null && File(extDir, fileName).exists()) return true
        val fallbackDir = File(appContext.filesDir, "completed_downloads")
        return File(fallbackDir, fileName).exists()
    }

    private fun existsInMediaStoreDownloads(fileName: String): Boolean {
        if (Looper.myLooper() == Looper.getMainLooper()) return false
        return runCatching {
            appContext.contentResolver.query(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                arrayOf(MediaStore.Downloads._ID),
                "${MediaStore.Downloads.DISPLAY_NAME} = ?",
                arrayOf(fileName),
                null,
            )?.use { cursor ->
                cursor.moveToFirst()
            } ?: false
        }.getOrDefault(false)
    }

    private fun updateInMemoryProgress(
        recordId: String,
        downloaded: Long,
        total: Long,
        updatedAt: Long,
    ) {
        var updatedItem: BrowserDownloadRecord? = null
        _downloads.value = _downloads.value.map { item ->
            if (item.recordId == recordId) {
                item.copy(
                    downloadedBytes = downloaded,
                    totalBytes = total,
                    updatedAt = updatedAt,
                ).also { updatedItem = it }
            } else {
                item
            }
        }
        updatedItem?.let { notificationHelper.showProgress(it) }
    }

    private fun failRecord(recordId: String, reason: String) {
        val failed = store.updateRecord(recordId) {
            it.copy(
                status = BrowserDownloadStatus.FAILED,
                failureReason = reason,
                updatedAt = System.currentTimeMillis(),
            )
        }
        emitCurrentRecords()
        failed?.let(notificationHelper::showFailed)
    }

    private fun partialFileFor(recordId: String): File {
        val dir = File(appContext.filesDir, PARTIAL_DOWNLOAD_DIR).apply { mkdirs() }
        return File(dir, "$recordId.part")
    }

    private fun cleanupPartialFile(path: String?) {
        if (path.isNullOrBlank()) return
        cleanupFileSafely(File(path))
    }

    private fun cleanupFileSafely(file: File) {
        runCatching {
            if (file.exists()) file.delete()
        }
    }

    private fun deleteLocalTargetSafely(localUri: String?, localFilePath: String?) {
        if (!localUri.isNullOrBlank()) {
            val uri = runCatching { localUri.toUri() }.getOrNull()
            if (uri != null) {
                when (uri.scheme?.lowercase(Locale.ROOT)) {
                    "content" -> runCatching {
                        appContext.contentResolver.delete(uri, null, null)
                    }

                    "file" -> runCatching {
                        uri.path?.let(::File)?.let(::cleanupFileSafely)
                    }
                }
            }
        }
        if (!localFilePath.isNullOrBlank()) {
            cleanupFileSafely(File(localFilePath))
        }
    }

    private fun emitCurrentRecords() {
        emitRecords(store.getAllRecords())
    }

    private fun emitRecords(records: List<BrowserDownloadRecord>) {
        _downloads.value = records.sortedByDescending { it.createdAt }
    }

    private fun refineFileNameFromResponse(
        currentName: String,
        finalUrl: String,
        contentDisposition: String?,
        responseMime: String?,
    ): String {
        val fromHeader = parseContentDispositionFileName(contentDisposition)
        if (!fromHeader.isNullOrBlank()) {
            return sanitizeFileName(fromHeader)
        }
        val currentIsGeneric = currentName.isBlank() ||
            currentName.startsWith("downloadfile", ignoreCase = true) ||
            !currentName.contains('.')
        if (currentIsGeneric) {
            return resolveSafeFileName(finalUrl, contentDisposition, responseMime)
        }
        return currentName
    }

    private fun resolveSafeFileName(
        url: String,
        contentDisposition: String?,
        mimeType: String?,
    ): String {
        val fromDisposition = parseContentDispositionFileName(contentDisposition)
        val raw = if (!fromDisposition.isNullOrBlank()) {
            fromDisposition
        } else {
            runCatching { URLUtil.guessFileName(url, contentDisposition, mimeType) }
                .getOrNull()
                .orEmpty()
        }
        return sanitizeFileName(raw)
    }

    private fun parseContentDispositionFileName(disposition: String?): String? {
        if (disposition.isNullOrBlank()) return null

        val utf8Match = FILENAME_STAR_REGEX.find(disposition)
        if (utf8Match != null) {
            val encoded = utf8Match.groupValues[1].trim().trim('"', '\'')
            val decoded = runCatching {
                URLDecoder.decode(encoded, StandardCharsets.UTF_8.name())
            }.getOrNull()
            if (!decoded.isNullOrBlank()) return decoded
        }

        val plainMatch = FILENAME_PLAIN_REGEX.find(disposition)
        if (plainMatch != null) {
            val candidate = plainMatch.groupValues[1].trim().trim('"', '\'')
            if (candidate.isNotBlank()) return candidate
        }
        return null
    }

    private fun sanitizeFileName(raw: String): String {
        val cleaned = raw
            .replace(INVALID_FILENAME_CHARS, "_")
            .replace(Regex("\\s+"), " ")
            .trim()
            .trim('.')

        if (cleaned.isEmpty()) {
            return "download_${System.currentTimeMillis()}"
        }
        if (cleaned.length <= MAX_FILENAME_LENGTH) {
            return cleaned
        }

        val dotIdx = cleaned.lastIndexOf('.')
        return if (dotIdx in 1 until cleaned.length - 1 && cleaned.length - dotIdx <= 12) {
            val ext = cleaned.substring(dotIdx)
            val base = cleaned.substring(0, MAX_FILENAME_LENGTH - ext.length)
            "$base$ext"
        } else {
            cleaned.take(MAX_FILENAME_LENGTH)
        }
    }

    private fun mapNetworkException(error: Exception): String = when (error) {
        is UnknownHostException -> "无法解析服务器地址"
        is SocketTimeoutException -> "网络连接超时"
        is IOException -> error.message?.takeIf { it.isNotBlank() && it.length <= 24 } ?: "网络传输异常"
        else -> "下载失败"
    }

    companion object {
        const val ACTION_OPEN_DOWNLOAD_MANAGER = "com.miouu.browser.action.OPEN_DOWNLOAD_MANAGER"

        private const val PARTIAL_DOWNLOAD_DIR = "browser_downloads_part"
        private const val CONNECT_TIMEOUT_MS = 15_000
        private const val READ_TIMEOUT_MS = 25_000
        private const val MAX_REDIRECTS = 8
        private const val UI_PROGRESS_INTERVAL_MS = 180L
        private const val STORE_FLUSH_INTERVAL_MS = 1_000L
        private const val MAX_FILENAME_LENGTH = 120
        private const val HTTP_TEMP_REDIRECT = 307
        private const val HTTP_PERM_REDIRECT = 308
        private const val HTTP_RANGE_NOT_SATISFIABLE = 416

        private val INVALID_FILENAME_CHARS = Regex("[\\\\/:*?\"<>|\\p{Cntrl}]")
        private val FILENAME_STAR_REGEX = Regex(
            """filename\*\s*=\s*(?:UTF-8|utf-8)?''([^;]+)""",
            RegexOption.IGNORE_CASE,
        )
        private val FILENAME_PLAIN_REGEX = Regex(
            """filename\s*=\s*"?([^";]+)"?""",
            RegexOption.IGNORE_CASE,
        )

        @Volatile
        private var instance: BrowserDownloadController? = null

        fun getInstance(context: Context): BrowserDownloadController {
            return instance ?: synchronized(this) {
                instance ?: BrowserDownloadController(context.applicationContext).also {
                    instance = it
                }
            }
        }

        fun buildOpenDownloadsIntent(context: Context): Intent {
            return Intent(context.applicationContext, MainActivity::class.java).apply {
                action = ACTION_OPEN_DOWNLOAD_MANAGER
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP,
                )
            }
        }
    }
}
