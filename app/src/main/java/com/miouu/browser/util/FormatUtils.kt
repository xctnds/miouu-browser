package com.miouu.browser.util

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/**
 * 通用时间与字节大小格式化工具（统一供下载、历史、设置页面与通知栏复用）。
 */
object FormatUtils {

    private val TIME_ONLY_FORMATTER: DateTimeFormatter =
        DateTimeFormatter.ofPattern("HH:mm", Locale.US)
    private val MONTH_DAY_TIME_FORMATTER: DateTimeFormatter =
        DateTimeFormatter.ofPattern("MM-dd HH:mm", Locale.US)
    private val MONTH_DAY_FORMATTER: DateTimeFormatter =
        DateTimeFormatter.ofPattern("MM-dd", Locale.US)
    private val YEAR_MONTH_DAY_FORMATTER: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.US)

    /**
     * 格式化相对时间（基于 java.time，正确处理跨年“昨天”场景）：
     * - 当天：HH:mm（[prefixToday] 为 true 时返回 "今天 HH:mm"）
     * - 昨天："昨天 HH:mm"
     * - 同年其它日期：MM-dd（[includeTimeForSameYear] 为 true 时返回 "MM-dd HH:mm"）
     * - 跨年：yyyy-MM-dd
     */
    fun formatRelativeTime(
        timestampMillis: Long,
        prefixToday: Boolean = false,
        includeTimeForSameYear: Boolean = false,
    ): String {
        if (timestampMillis <= 0L) return ""
        val zone = ZoneId.systemDefault()
        val dateTime = Instant.ofEpochMilli(timestampMillis).atZone(zone)
        val today = LocalDate.now(zone)
        val targetDate = dateTime.toLocalDate()
        val dayDiff = ChronoUnit.DAYS.between(targetDate, today)
        return when {
            dayDiff == 0L -> {
                val time = dateTime.format(TIME_ONLY_FORMATTER)
                if (prefixToday) "今天 $time" else time
            }
            dayDiff == 1L -> "昨天 ${dateTime.format(TIME_ONLY_FORMATTER)}"
            targetDate.year == today.year -> {
                val formatter = if (includeTimeForSameYear) {
                    MONTH_DAY_TIME_FORMATTER
                } else {
                    MONTH_DAY_FORMATTER
                }
                dateTime.format(formatter)
            }
            else -> dateTime.format(YEAR_MONTH_DAY_FORMATTER)
        }
    }

    /**
     * 将字节数格式化为人类可读大小（B / KB / MB / GB）。
     */
    fun formatBytes(bytes: Long): String {
        val safe = bytes.coerceAtLeast(0L)
        return when {
            safe < 1024L -> "$safe B"
            safe < 1024L * 1024L -> String.format(Locale.US, "%.1f KB", safe / 1024.0)
            safe < 1024L * 1024L * 1024L -> String.format(Locale.US, "%.2f MB", safe / (1024.0 * 1024.0))
            else -> String.format(Locale.US, "%.2f GB", safe / (1024.0 * 1024.0 * 1024.0))
        }
    }
}
