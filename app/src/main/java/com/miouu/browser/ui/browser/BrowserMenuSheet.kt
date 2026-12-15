package com.miouu.browser.ui.browser

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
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
    onDismiss: () -> Unit,
    onGoHome: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenDownloads: () -> Unit,
    onOpenSettings: () -> Unit,
    onToggleBookmark: () -> Unit,
    onToggleDesktopMode: () -> Unit,
    onDeleteData: () -> Unit,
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
            onDismiss = onDismiss,
            onGoHome = onGoHome,
            onOpenHistory = onOpenHistory,
            onOpenDownloads = onOpenDownloads,
            onOpenSettings = onOpenSettings,
            onToggleBookmark = onToggleBookmark,
            onToggleDesktopMode = onToggleDesktopMode,
            onDeleteData = onDeleteData,
            onExitApp = onExitApp,
        )
    }
}

@Composable
private fun BrowserMenuGridContent(
    isOnWebPage: Boolean,
    isBookmarked: Boolean,
    isDesktopMode: Boolean,
    onDismiss: () -> Unit,
    onGoHome: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenDownloads: () -> Unit,
    onOpenSettings: () -> Unit,
    onToggleBookmark: () -> Unit,
    onToggleDesktopMode: () -> Unit,
    onDeleteData: () -> Unit,
    onExitApp: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Row 1: 主页、历史记录、下载、设置
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            MenuGridCard(
                icon = BrowserIcons.Home,
                label = "主页",
                enabled = isOnWebPage,
                onClick = {
                    onDismiss()
                    onGoHome()
                },
                modifier = Modifier.weight(1f),
            )
            MenuGridCard(
                icon = BrowserIcons.History,
                label = "历史记录",
                enabled = true,
                onClick = {
                    onDismiss()
                    onOpenHistory()
                },
                modifier = Modifier.weight(1f),
            )
            MenuGridCard(
                icon = BrowserIcons.Download,
                label = "下载",
                enabled = true,
                onClick = {
                    onDismiss()
                    onOpenDownloads()
                },
                modifier = Modifier.weight(1f),
            )
            MenuGridCard(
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

        // Row 2: 添加收藏、桌面版、删除数据、退出
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            MenuGridCard(
                icon = if (isBookmarked) BrowserIcons.BookmarkAdded else BrowserIcons.BookmarkAdd,
                label = if (isBookmarked) "已收藏" else "添加收藏",
                enabled = isOnWebPage,
                onClick = {
                    onDismiss()
                    onToggleBookmark()
                },
                modifier = Modifier.weight(1f),
            )
            MenuGridCard(
                icon = BrowserIcons.Desktop,
                label = if (isDesktopMode) "移动版" else "桌面版",
                enabled = isOnWebPage,
                highlighted = isOnWebPage && isDesktopMode,
                onClick = {
                    onDismiss()
                    onToggleDesktopMode()
                },
                modifier = Modifier.weight(1f),
            )
            MenuGridCard(
                icon = BrowserIcons.Trash,
                label = "删除数据",
                enabled = true,
                onClick = {
                    onDismiss()
                    onDeleteData()
                },
                modifier = Modifier.weight(1f),
            )
            MenuGridCard(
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
private fun MenuGridCard(
    icon: ImageVector,
    label: String,
    enabled: Boolean,
    highlighted: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val containerColor = if (highlighted) BrowserColors.TextPrimary else BrowserColors.SurfaceMuted
    val contentColor = when {
        highlighted -> BrowserColors.Background
        enabled -> BrowserColors.TextPrimary
        else -> BrowserColors.TextDisabled
    }
    val borderColor = if (highlighted) BrowserColors.TextPrimary else BrowserColors.Border

    Surface(
        modifier = modifier
            .height(78.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(enabled = enabled, onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 4.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = contentColor,
                modifier = Modifier.size(20.dp),
            )
            Spacer(modifier = Modifier.height(6.dp))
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
}

@Preview(name = "Browser Menu Grid")
@Composable
private fun BrowserMenuGridPreview() {
    BrowserTheme {
        Surface(color = BrowserColors.Background) {
            BrowserMenuGridContent(
                isOnWebPage = true,
                isBookmarked = false,
                isDesktopMode = false,
                onDismiss = {},
                onGoHome = {},
                onOpenHistory = {},
                onOpenDownloads = {},
                onOpenSettings = {},
                onToggleBookmark = {},
                onToggleDesktopMode = {},
                onDeleteData = {},
                onExitApp = {},
            )
        }
    }
}
