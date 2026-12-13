package com.miouu.browser.ui.browser

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.miouu.browser.ui.theme.BrowserColors
import com.miouu.browser.ui.theme.BrowserIcons
import com.miouu.browser.ui.theme.BrowserTheme

/**
 * Full-width docked traditional navigation bar anchored to the bottom of the screen.
 * Occupies real layout height so web content is never obscured, and extends its solid
 * background seamlessly under the system navigation/gesture bar.
 */
@Composable
fun TraditionalBottomBar(
    canGoBack: Boolean,
    canGoForward: Boolean,
    canRefresh: Boolean,
    isLoading: Boolean,
    tabCount: Int,
    onBackClick: () -> Unit,
    onForwardClick: () -> Unit,
    onMenuClick: () -> Unit,
    onTabsClick: () -> Unit,
    onRefreshClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(BrowserColors.Background)
            .navigationBarsPadding(),
    ) {
        HorizontalDivider(
            thickness = 0.5.dp,
            color = BrowserColors.Border,
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(42.dp)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TraditionalBarIconButton(
                enabled = canGoBack,
                contentDescription = "后退",
                onClick = onBackClick,
                modifier = Modifier.weight(1f),
            ) {
                Icon(
                    imageVector = BrowserIcons.ArrowBack,
                    contentDescription = "后退",
                    tint = if (canGoBack) BrowserColors.TextPrimary else BrowserColors.TextDisabled,
                    modifier = Modifier.size(22.dp),
                )
            }

            TraditionalBarIconButton(
                enabled = canGoForward,
                contentDescription = "前进",
                onClick = onForwardClick,
                modifier = Modifier.weight(1f),
            ) {
                Icon(
                    imageVector = BrowserIcons.ArrowForward,
                    contentDescription = "前进",
                    tint = if (canGoForward) BrowserColors.TextPrimary else BrowserColors.TextDisabled,
                    modifier = Modifier.size(22.dp),
                )
            }

            TraditionalBarIconButton(
                enabled = true,
                contentDescription = "菜单",
                onClick = onMenuClick,
                modifier = Modifier.weight(1f),
            ) {
                Icon(
                    imageVector = BrowserIcons.Menu,
                    contentDescription = "菜单",
                    tint = BrowserColors.TextPrimary,
                    modifier = Modifier.size(22.dp),
                )
            }

            TraditionalBarIconButton(
                enabled = true,
                contentDescription = "页面管理器",
                onClick = onTabsClick,
                modifier = Modifier.weight(1f),
            ) {
                TabCountIcon(count = tabCount)
            }

            TraditionalBarIconButton(
                enabled = canRefresh,
                contentDescription = if (isLoading) "停止加载" else "刷新",
                onClick = onRefreshClick,
                modifier = Modifier.weight(1f),
            ) {
                Icon(
                    imageVector = if (isLoading) BrowserIcons.Close else BrowserIcons.Refresh,
                    contentDescription = if (isLoading) "停止加载" else "刷新",
                    tint = if (canRefresh) BrowserColors.TextPrimary else BrowserColors.TextDisabled,
                    modifier = Modifier.size(22.dp),
                )
            }
        }
    }
}

@Composable
private fun TraditionalBarIconButton(
    enabled: Boolean,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .height(38.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(
                enabled = enabled,
                interactionSource = interactionSource,
                indication = ripple(bounded = true),
                onClickLabel = contentDescription,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}

@Preview(name = "Traditional Bottom Bar")
@Composable
private fun TraditionalBottomBarPreview() {
    BrowserTheme {
        TraditionalBottomBar(
            canGoBack = true,
            canGoForward = true,
            canRefresh = true,
            isLoading = false,
            tabCount = 3,
            onBackClick = {},
            onForwardClick = {},
            onMenuClick = {},
            onTabsClick = {},
            onRefreshClick = {},
        )
    }
}
