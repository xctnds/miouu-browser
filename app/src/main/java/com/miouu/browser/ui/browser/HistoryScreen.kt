package com.miouu.browser.ui.browser

import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.miouu.browser.R
import com.miouu.browser.model.HistoryItem
import com.miouu.browser.ui.theme.BrowserColors
import com.miouu.browser.ui.theme.BrowserIcons
import com.miouu.browser.util.UrlUtils
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

@Composable
fun HistoryScreen(
    history: List<HistoryItem>,
    onOpenUrl: (String) -> Unit,
    onDeleteItem: (HistoryItem) -> Unit,
    onClearAll: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var showClearConfirm by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(BrowserColors.Background)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onDismiss) {
                Icon(
                    imageVector = BrowserIcons.ArrowBack,
                    contentDescription = "返回",
                    tint = BrowserColors.TextPrimary,
                    modifier = Modifier.size(21.dp),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "历史记录",
                    color = BrowserColors.TextPrimary,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            if (history.isNotEmpty()) {
                TextButton(onClick = { showClearConfirm = true }) {
                    Text(
                        text = "清空",
                        color = BrowserColors.Danger,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
        }

        HorizontalDivider(thickness = 0.5.dp, color = BrowserColors.Border)

        if (history.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(54.dp)
                            .clip(CircleShape)
                            .background(BrowserColors.SurfaceMuted),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = BrowserIcons.History,
                            contentDescription = null,
                            tint = BrowserColors.TextSecondary,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                    Text(
                        text = "暂无浏览历史",
                        color = BrowserColors.TextSecondary,
                        fontSize = 14.sp,
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(vertical = 8.dp),
            ) {
                items(history, key = { it.id }) { item ->
                    HistoryItemRow(
                        item = item,
                        onClick = {
                            onOpenUrl(item.url)
                            onDismiss()
                        },
                        onDelete = { onDeleteItem(item) },
                    )
                }
            }
        }
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            containerColor = BrowserColors.Background,
            shape = RoundedCornerShape(22.dp),
            title = {
                Text(
                    text = "清除历史记录",
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = BrowserColors.TextPrimary,
                )
            },
            text = {
                Text(
                    text = "确定要清除全部浏览历史记录吗？",
                    fontSize = 14.sp,
                    color = BrowserColors.TextSecondary,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearConfirm = false
                        onClearAll()
                    }
                ) {
                    Text(
                        text = "清除",
                        color = BrowserColors.Danger,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) {
                    Text(text = "取消", color = BrowserColors.TextSecondary)
                }
            },
        )
    }
}

@Composable
private fun HistoryItemRow(
    item: HistoryItem,
    onClick: () -> Unit,
    onDelete: () -> Unit,
) {
    val host = remember(item.url) { UrlUtils.extractDisplayHost(item.url).ifBlank { item.url } }
    val normalizedHost = remember(item.url) { UrlUtils.extractNormalizedHost(item.url) }
    val timeText = remember(item.visitedAt) { formatHistoryTime(item.visitedAt) }
    val builtInIconRes = remember(normalizedHost) {
        when {
            normalizedHost == "google.com" ||
                normalizedHost.endsWith(".google.com") ||
                normalizedHost.startsWith("google.") -> R.drawable.ic_search_google
            normalizedHost == "bilibili.com" || normalizedHost.endsWith(".bilibili.com") ->
                R.drawable.ic_bookmark_bilibili
            normalizedHost == "bing.com" || normalizedHost.endsWith(".bing.com") ->
                R.drawable.ic_search_bing
            else -> null
        }
    }
    val faviconBitmap = remember(item.iconPath, builtInIconRes) {
        if (builtInIconRes != null) {
            null
        } else {
            item.iconPath?.let { HistoryFaviconCache.getOrLoad(it) }
        }
    }
    val badgeColor = remember(host) {
        when {
            host.contains("google", ignoreCase = true) -> Color(0xFF4285F4)
            host.contains("bilibili", ignoreCase = true) -> Color(0xFFFB7299)
            host.contains("github", ignoreCase = true) -> Color(0xFF111827)
            host.contains("bing", ignoreCase = true) -> Color(0xFF008373)
            host.contains("baidu", ignoreCase = true) -> Color(0xFF2932E1)
            else -> BrowserColors.TextPrimary
        }
    }
    val badgeLetter = remember(item.title, host) {
        val raw = item.title.trim().ifBlank { host }
        raw.firstOrNull()?.uppercaseChar()?.toString() ?: "W"
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(start = 18.dp, end = 8.dp, top = 11.dp, bottom = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(BrowserColors.SurfaceMuted)
                .border(0.5.dp, BrowserColors.Border, RoundedCornerShape(10.dp)),
            contentAlignment = Alignment.Center,
        ) {
            when {
                builtInIconRes != null -> {
                    Image(
                        painter = painterResource(id = builtInIconRes),
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.size(20.dp),
                    )
                }

                faviconBitmap != null -> {
                    Image(
                        bitmap = faviconBitmap,
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        filterQuality = FilterQuality.High,
                        modifier = Modifier.size(20.dp),
                    )
                }

                else -> {
                    Box(
                        modifier = Modifier
                            .size(22.dp)
                            .clip(CircleShape)
                            .background(badgeColor.copy(alpha = 0.12f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = badgeLetter,
                            color = badgeColor,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.title,
                color = BrowserColors.TextPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(modifier = Modifier.height(2.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = host,
                    color = BrowserColors.TextSecondary,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Text(
                    text = "· $timeText",
                    color = BrowserColors.TextSecondary.copy(alpha = 0.75f),
                    fontSize = 11.sp,
                    maxLines = 1,
                )
            }
        }

        IconButton(
            onClick = onDelete,
            modifier = Modifier.size(34.dp),
        ) {
            Icon(
                imageVector = BrowserIcons.Close,
                contentDescription = "删除记录",
                tint = BrowserColors.TextSecondary,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

private object HistoryFaviconCache {
    private val cache = LruCache<String, ImageBitmap>(64)

    fun getOrLoad(path: String): ImageBitmap? {
        if (path.isBlank()) return null
        cache.get(path)?.let { return it }
        if (!File(path).exists()) return null
        val decoded = runCatching {
            BitmapFactory.decodeFile(path)?.asImageBitmap()
        }.getOrNull() ?: return null
        cache.put(path, decoded)
        return decoded
    }
}

private fun formatHistoryTime(timestamp: Long): String {
    val now = Calendar.getInstance()
    val target = Calendar.getInstance().apply { timeInMillis = timestamp }
    val sameYear = now.get(Calendar.YEAR) == target.get(Calendar.YEAR)
    val dayDiff = now.get(Calendar.DAY_OF_YEAR) - target.get(Calendar.DAY_OF_YEAR)

    return when {
        sameYear && dayDiff == 0 -> {
            SimpleDateFormat("今天 HH:mm", Locale.getDefault()).format(Date(timestamp))
        }
        sameYear && dayDiff == 1 -> {
            SimpleDateFormat("昨天 HH:mm", Locale.getDefault()).format(Date(timestamp))
        }
        sameYear -> {
            SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(timestamp))
        }
        else -> {
            SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date(timestamp))
        }
    }
}
