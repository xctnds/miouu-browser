package com.miouu.browser.ui.browser

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.miouu.browser.ui.theme.BrowserColors
import com.miouu.browser.ui.theme.BrowserIcons

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowserMenuSheet(
    isOnWebPage: Boolean,
    isBookmarked: Boolean,
    isDesktopMode: Boolean,
    isIncognito: Boolean,
    historyCount: Int,
    onDismiss: () -> Unit,
    onToggleBookmark: () -> Unit,
    onCopyLink: () -> Unit,
    onShareLink: () -> Unit,
    onGoHome: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenSettings: () -> Unit,
    onToggleDesktopMode: () -> Unit,
    onToggleIncognito: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = BrowserColors.Background,
        shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp),
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(top = 10.dp, bottom = 4.dp)
                    .size(width = 36.dp, height = 4.dp)
                    .clip(CircleShape)
                    .background(BrowserColors.Border)
            )
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 18.dp, vertical = 8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                QuickActionCard(
                    icon = if (isBookmarked) BrowserIcons.BookmarkAdded else BrowserIcons.BookmarkAdd,
                    label = if (isBookmarked) "已收藏" else "添加书签",
                    enabled = isOnWebPage,
                    onClick = {
                        onToggleBookmark()
                        onDismiss()
                    },
                    modifier = Modifier.weight(1f),
                )
                QuickActionCard(
                    icon = BrowserIcons.Copy,
                    label = "复制链接",
                    enabled = isOnWebPage,
                    onClick = {
                        onCopyLink()
                        onDismiss()
                    },
                    modifier = Modifier.weight(1f),
                )
                QuickActionCard(
                    icon = BrowserIcons.Share,
                    label = "分享链接",
                    enabled = isOnWebPage,
                    onClick = {
                        onShareLink()
                        onDismiss()
                    },
                    modifier = Modifier.weight(1f),
                )
                QuickActionCard(
                    icon = BrowserIcons.Home,
                    label = "主页",
                    enabled = isOnWebPage,
                    onClick = {
                        onGoHome()
                        onDismiss()
                    },
                    modifier = Modifier.weight(1f),
                )
            }

            Spacer(modifier = Modifier.height(12.dp))
            HorizontalDivider(thickness = 0.5.dp, color = BrowserColors.Border)
            Spacer(modifier = Modifier.height(4.dp))

            MenuNavigationRow(
                icon = BrowserIcons.History,
                title = "历史记录",
                trailingText = if (historyCount > 0) "${historyCount}条" else null,
                onClick = {
                    onDismiss()
                    onOpenHistory()
                },
            )

            MenuNavigationRow(
                icon = BrowserIcons.Settings,
                title = "设置",
                trailingText = "底栏 · 同步 · 清理",
                onClick = {
                    onDismiss()
                    onOpenSettings()
                },
            )

            Spacer(modifier = Modifier.height(4.dp))
            HorizontalDivider(thickness = 0.5.dp, color = BrowserColors.Border)
            Spacer(modifier = Modifier.height(4.dp))

            MenuToggleRow(
                icon = BrowserIcons.Desktop,
                title = "桌面版网站",
                subtitle = if (isDesktopMode) "当前桌面版 UA" else "当前移动版 UA",
                checked = isDesktopMode,
                onCheckedChange = {
                    onToggleDesktopMode()
                    onDismiss()
                },
            )

            MenuToggleRow(
                icon = BrowserIcons.Incognito,
                title = "无痕模式",
                subtitle = if (isIncognito) "不记录历史、不保存登录态" else "正常浏览模式",
                checked = isIncognito,
                onCheckedChange = {
                    onToggleIncognito()
                    onDismiss()
                },
            )

            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

@Composable
private fun MenuNavigationRow(
    icon: ImageVector,
    title: String,
    trailingText: String?,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = BrowserColors.TextPrimary,
            modifier = Modifier.size(20.dp),
        )
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = title,
            color = BrowserColors.TextPrimary,
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(1f),
        )
        if (!trailingText.isNullOrBlank()) {
            Text(
                text = trailingText,
                color = BrowserColors.TextSecondary,
                fontSize = 12.sp,
            )
            Spacer(modifier = Modifier.width(4.dp))
        }
        Icon(
            imageVector = BrowserIcons.ChevronRight,
            contentDescription = null,
            tint = BrowserColors.TextSecondary,
            modifier = Modifier.size(16.dp),
        )
    }
}

@Composable
private fun QuickActionCard(
    icon: ImageVector,
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(enabled = enabled, onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = BrowserColors.SurfaceMuted,
        border = BorderStroke(1.dp, BrowserColors.Border),
    ) {
        Column(
            modifier = Modifier.padding(vertical = 12.dp, horizontal = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (enabled) BrowserColors.TextPrimary else BrowserColors.TextDisabled,
                modifier = Modifier.size(20.dp),
            )
            Text(
                text = label,
                color = if (enabled) BrowserColors.TextPrimary else BrowserColors.TextDisabled,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun MenuToggleRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = BrowserColors.TextPrimary,
            modifier = Modifier.size(20.dp),
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = BrowserColors.TextPrimary,
                fontSize = 15.sp,
                lineHeight = 19.sp,
                fontWeight = FontWeight.Medium,
            )
            Text(
                text = subtitle,
                color = BrowserColors.TextSecondary,
                fontSize = 12.sp,
                lineHeight = 15.sp,
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.scale(0.88f),
            colors = SwitchDefaults.colors(
                checkedThumbColor = BrowserColors.Background,
                checkedTrackColor = BrowserColors.TextPrimary,
                uncheckedThumbColor = BrowserColors.Background,
                uncheckedTrackColor = BrowserColors.Border,
                uncheckedBorderColor = BrowserColors.Border,
            ),
        )
    }
}
