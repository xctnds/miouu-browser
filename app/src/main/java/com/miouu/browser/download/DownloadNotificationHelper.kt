package com.miouu.browser.download

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.pm.PackageManager
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.miouu.browser.R
import com.miouu.browser.model.BrowserDownloadRecord
import com.miouu.browser.model.BrowserDownloadStatus
import com.miouu.browser.util.FormatUtils
import java.util.concurrent.ConcurrentHashMap

/**
 * Publishes system status-bar notifications for browser-managed downloads
 * (progress, paused, completed, failed) and routes clicks directly to the
 * in-app Download Manager.
 */
internal class DownloadNotificationHelper(context: Context) {

    private val appContext = context.applicationContext
    private val notificationManager = NotificationManagerCompat.from(appContext)
    private val lastProgressPostAt = ConcurrentHashMap<String, Long>()

    init {
        ensureChannels()
    }

    fun ensureChannels() {
        val manager = appContext.getSystemService(NotificationManager::class.java) ?: return
        val progressChannel = NotificationChannel(
            CHANNEL_PROGRESS,
            "下载进度",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "显示正在进行中的文件下载进度"
            setShowBadge(false)
            enableVibration(false)
            setSound(null, null)
        }

        val completedChannel = NotificationChannel(
            CHANNEL_COMPLETED,
            "下载完成与提醒",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = "下载完成或下载失败时提醒"
        }

        manager.createNotificationChannel(progressChannel)
        manager.createNotificationChannel(completedChannel)
    }

    fun hasNotificationPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
    }

    @SuppressLint("MissingPermission")
    fun showProgress(record: BrowserDownloadRecord, force: Boolean = false) {
        if (!canPostNotifications()) return

        val percent = record.progressPercent ?: -1
        val now = SystemClock.elapsedRealtime()
        if (!force) {
            val prevAt = lastProgressPostAt[record.recordId] ?: 0L
            if ((now - prevAt) < PROGRESS_THROTTLE_MS && percent < 100) {
                return
            }
        }
        lastProgressPostAt[record.recordId] = now

        val indeterminate = percent < 0
        val contentText = buildProgressSubtext(record, percent)

        val notification = NotificationCompat.Builder(appContext, CHANNEL_PROGRESS)
            .setSmallIcon(R.drawable.ic_stat_download)
            .setContentTitle(record.fileName)
            .setContentText(contentText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setProgress(100, percent.coerceIn(0, 100), indeterminate)
            .setContentIntent(buildOpenDownloadsPendingIntent(record.recordId))
            .build()

        runCatching {
            notificationManager.notify(notificationIdFor(record.recordId), notification)
        }
    }

    @SuppressLint("MissingPermission")
    fun showPaused(record: BrowserDownloadRecord) {
        clearThrottleState(record.recordId)
        if (!canPostNotifications()) return

        val progressText = when {
            record.totalBytes > 0L -> "${FormatUtils.formatBytes(record.downloadedBytes)} / ${FormatUtils.formatBytes(record.totalBytes)}"
            record.downloadedBytes > 0L -> FormatUtils.formatBytes(record.downloadedBytes)
            else -> null
        }
        val contentText = if (progressText != null) "已暂停 · $progressText" else "已暂停"

        val notification = NotificationCompat.Builder(appContext, CHANNEL_PROGRESS)
            .setSmallIcon(R.drawable.ic_stat_download)
            .setContentTitle(record.fileName)
            .setContentText(contentText)
            .setOngoing(false)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(buildOpenDownloadsPendingIntent(record.recordId))
            .build()

        runCatching {
            notificationManager.notify(notificationIdFor(record.recordId), notification)
        }
    }

    @SuppressLint("MissingPermission")
    fun showCompleted(record: BrowserDownloadRecord) {
        clearThrottleState(record.recordId)
        val id = notificationIdFor(record.recordId)
        // Clear progress notification first so the completion alert uses the completed channel cleanly.
        runCatching { notificationManager.cancel(id) }
        if (!canPostNotifications()) return

        val sizeText = when {
            record.totalBytes > 0L -> FormatUtils.formatBytes(record.totalBytes)
            record.downloadedBytes > 0L -> FormatUtils.formatBytes(record.downloadedBytes)
            else -> null
        }
        val contentText = if (sizeText != null) {
            "${record.fileName} · $sizeText"
        } else {
            record.fileName
        }

        val notification = NotificationCompat.Builder(appContext, CHANNEL_COMPLETED)
            .setSmallIcon(R.drawable.ic_stat_download)
            .setContentTitle("下载完成")
            .setContentText(contentText)
            .setOngoing(false)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(buildOpenDownloadsPendingIntent(record.recordId))
            .build()

        runCatching {
            notificationManager.notify(id, notification)
        }
    }

    @SuppressLint("MissingPermission")
    fun showFailed(record: BrowserDownloadRecord) {
        clearThrottleState(record.recordId)
        val id = notificationIdFor(record.recordId)
        runCatching { notificationManager.cancel(id) }
        if (!canPostNotifications()) return

        val reason = record.failureReason?.takeIf { it.isNotBlank() }
        val contentText = if (reason != null) {
            "${record.fileName} · $reason"
        } else {
            record.fileName
        }

        val notification = NotificationCompat.Builder(appContext, CHANNEL_COMPLETED)
            .setSmallIcon(R.drawable.ic_stat_download)
            .setContentTitle("下载失败")
            .setContentText(contentText)
            .setOngoing(false)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_ERROR)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(buildOpenDownloadsPendingIntent(record.recordId))
            .build()

        runCatching {
            notificationManager.notify(id, notification)
        }
    }

    fun cancel(recordId: String) {
        clearThrottleState(recordId)
        runCatching {
            notificationManager.cancel(notificationIdFor(recordId))
        }
    }

    fun refreshActive(records: List<BrowserDownloadRecord>) {
        if (!canPostNotifications()) return
        records.forEach { record ->
            when (record.status) {
                BrowserDownloadStatus.PENDING,
                BrowserDownloadStatus.RUNNING,
                -> showProgress(record, force = true)

                else -> Unit
            }
        }
    }

    private fun canPostNotifications(): Boolean {
        return hasNotificationPermission() && notificationManager.areNotificationsEnabled()
    }

    private fun clearThrottleState(recordId: String) {
        lastProgressPostAt.remove(recordId)
    }

    private fun buildOpenDownloadsPendingIntent(recordId: String): PendingIntent {
        val intent = BrowserDownloadController.buildOpenDownloadsIntent(appContext)
        return PendingIntent.getActivity(
            appContext,
            notificationIdFor(recordId),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun notificationIdFor(recordId: String): Int {
        val positive = recordId.hashCode() and 0x7FFFFFFF
        return if (positive == 0) 1001 else positive
    }

    private fun buildProgressSubtext(record: BrowserDownloadRecord, percent: Int): String {
        val downloaded = record.downloadedBytes
        val total = record.totalBytes
        return when {
            record.status == BrowserDownloadStatus.PENDING -> "准备下载..."
            total > 0L && percent >= 0 -> "${FormatUtils.formatBytes(downloaded)} / ${FormatUtils.formatBytes(total)} · $percent%"
            downloaded > 0L -> "正在下载 · ${FormatUtils.formatBytes(downloaded)}"
            else -> "正在下载..."
        }
    }

    companion object {
        private const val CHANNEL_PROGRESS = "browser_download_progress"
        private const val CHANNEL_COMPLETED = "browser_download_completed"
        private const val PROGRESS_THROTTLE_MS = 600L
    }
}
