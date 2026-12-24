package com.miouu.browser.ui.browser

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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.miouu.browser.ui.theme.BrowserColors
import com.miouu.browser.ui.theme.BrowserIcons
import com.miouu.browser.ui.theme.BrowserTheme

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowserMenuSheet(
    isOnWebPage: Boolean,
    isBookmarked: Boolean,
    isDesktopMode: Boolean,
    isTranslated: Boolean,
    isTranslating: Boolean,
    onDismiss: () -> Unit,
    onGoHome: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenDownloads: () -> Unit,
    onOpenSettings: () -> Unit,
    onToggleBookmark: () -> Unit,
    onToggleDesktopMode: () -> Unit,
    onTranslatePage: () -> Unit,
    onExitApp: () -> Unit,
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
        BrowserMenuGridContent(
            isOnWebPage = isOnWebPage,
            isBookmarked = isBookmarked,
            isDesktopMode = isDesktopMode,
            isTranslated = isTranslated,
            isTranslating = isTranslating,
            onDismiss = onDismiss,
            onGoHome = onGoHome,
            onOpenHistory = onOpenHistory,
            onOpenDownloads = onOpenDownloads,
            onOpenSettings = onOpenSettings,
            onToggleBookmark = onToggleBookmark,
            onToggleDesktopMode = onToggleDesktopMode,
            onTranslatePage = onTranslatePage,
            onExitApp = onExitApp,
        )
    }
}

@Composable
private fun BrowserMenuGridContent(
    isOnWebPage: Boolean,
    isBookmarked: Boolean,
    isDesktopMode: Boolean,
    isTranslated: Boolean,
    isTranslating: Boolean,
    onDismiss: () -> Unit,
    onGoHome: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenDownloads: () -> Unit,
    onOpenSettings: () -> Unit,
    onToggleBookmark: () -> Unit,
    onToggleDesktopMode: () -> Unit,
    onTranslatePage: () -> Unit,
    onExitApp: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // 第 1 行：主页、历史记录、下载、设置
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            MenuGridItem(
                icon = BrowserIcons.Home,
                label = "主页",
                enabled = isOnWebPage,
                onClick = {
                    onDismiss()
                    onGoHome()
                },
                modifier = Modifier.weight(1f),
            )
            MenuGridItem(
                icon = BrowserIcons.History,
                label = "历史记录",
                enabled = true,
                onClick = {
                    onDismiss()
                    onOpenHistory()
                },
                modifier = Modifier.weight(1f),
            )
            MenuGridItem(
                icon = BrowserIcons.Download,
                label = "下载",
                enabled = true,
                onClick = {
                    onDismiss()
                    onOpenDownloads()
                },
                modifier = Modifier.weight(1f),
            )
            MenuGridItem(
                icon = BrowserIcons.Settings,
                label = "设置",
                enabled = true,
                onClick = {
                    onDismiss()
                    onOpenSettings()
                },
                modifier = Modifier.weight(1f),
            )
        }

        // 第 2 行：添加收藏、桌面版、翻译、退出
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            MenuGridItem(
                icon = if (isBookmarked) BrowserIcons.BookmarkAdded else BrowserIcons.BookmarkAdd,
                label = if (isBookmarked) "已收藏" else "添加收藏",
                enabled = isOnWebPage,
                onClick = {
                    onDismiss()
                    onToggleBookmark()
                },
                modifier = Modifier.weight(1f),
            )
            MenuGridItem(
                icon = BrowserIcons.Desktop,
                label = if (isDesktopMode) "移动版" else "桌面版",
                enabled = isOnWebPage,
                onClick = {
                    onDismiss()
                    onToggleDesktopMode()
                },
                modifier = Modifier.weight(1f),
            )
            MenuGridItem(
                icon = BrowserIcons.Translate,
                label = when {
                    isTranslating -> "取消翻译"
                    isTranslated -> "恢复原文"
                    else -> "翻译"
                },
                enabled = isOnWebPage,
                tintOverride = if (isOnWebPage && (isTranslated || isTranslating)) {
                    BrowserColors.AccentBlue
                } else {
                    null
                },
                onClick = {
                    onDismiss()
                    onTranslatePage()
                },
                modifier = Modifier.weight(1f),
            )
            MenuGridItem(
                icon = BrowserIcons.Exit,
                label = "退出",
                enabled = true,
                onClick = {
                    onDismiss()
                    onExitApp()
                },
                modifier = Modifier.weight(1f),
            )
        }

        Spacer(modifier = Modifier.height(6.dp))
    }
}

@Composable
private fun MenuGridItem(
    icon: ImageVector,
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tintOverride: androidx.compose.ui.graphics.Color? = null,
) {
    val contentColor = when {
        tintOverride != null -> tintOverride
        enabled -> BrowserColors.TextPrimary
        else -> BrowserColors.TextDisabled
    }

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = contentColor,
            modifier = Modifier.size(22.dp),
        )
        Spacer(modifier = Modifier.height(7.dp))
        Text(
            text = label,
            color = contentColor,
            fontSize = 11.sp,
            lineHeight = 13.5.sp,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Preview(name = "Browser Menu Grid")
@Composable
private fun BrowserMenuGridPreview() {
    BrowserTheme {
        Surface(color = BrowserColors.Background) {
            BrowserMenuGridContent(
                isOnWebPage = true,
                isBookmarked = false,
                isDesktopMode = true,
                isTranslated = false,
                isTranslating = false,
                onDismiss = {},
                onGoHome = {},
                onOpenHistory = {},
                onOpenDownloads = {},
                onOpenSettings = {},
                onToggleBookmark = {},
                onToggleDesktopMode = {},
                onTranslatePage = {},
                onExitApp = {},
            )
        }
    }
}
