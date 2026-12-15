package com.miouu.browser.ui.browser

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.miouu.browser.ui.theme.BrowserColors
import com.miouu.browser.ui.theme.BrowserIcons
import com.miouu.browser.ui.theme.BrowserTheme

/**
 * Minimalist floating capsule navigation bar hovering cleanly above the gesture bar area.
 *
 * Uses a custom pill-only outer ambient halo clipped with ClipOp.Difference instead of
 * hardware shadowElevation so:
 * 1. Returning from TabManagerOverlay / AnimatedVisibility never produces a rectangular shadow artifact.
 * 2. Translucent capsule backgrounds stay crystal clear without muddy gray shadow bleed-through.
 */
@Composable
fun FloatingCapsuleBar(
    canGoBack: Boolean,
    canGoForward: Boolean,
    tabCount: Int,
    transparency: Float,
    onBackClick: () -> Unit,
    onForwardClick: () -> Unit,
    onNewTabClick: () -> Unit,
    onTabsClick: () -> Unit,
    onMenuClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bgAlpha = (1f - transparency).coerceIn(0.25f, 1f)
    val borderAlpha = (0.35f + bgAlpha * 0.65f).coerceIn(0.35f, 1f)
    val haloScale = (0.4f + bgAlpha * 0.6f).coerceIn(0.4f, 1f)

    Box(
        modifier = modifier
            .padding(horizontal = 10.dp, vertical = 8.dp)
            .drawWithCache {
                val radius = size.height / 2f
                val pillPath = Path().apply {
                    addRoundRect(
                        RoundRect(
                            rect = Rect(Offset.Zero, size),
                            cornerRadius = CornerRadius(radius, radius),
                        )
                    )
                }
                val spread1 = 1.5.dp.toPx()
                val yOffset1 = 1.dp.toPx()
                val spread2 = 3.5.dp.toPx()
                val yOffset2 = 2.dp.toPx()
                val spread3 = 6.dp.toPx()
                val yOffset3 = 3.dp.toPx()
                val color1 = Color.Black.copy(alpha = 0.045f * haloScale)
                val color2 = Color.Black.copy(alpha = 0.028f * haloScale)
                val color3 = Color.Black.copy(alpha = 0.014f * haloScale)

                onDrawBehind {
                    // 仅在胶囊外部绘制柔和环境光晕，避免半透明背景透出灰影
                    clipPath(pillPath, clipOp = ClipOp.Difference) {
                        drawRoundRect(
                            color = color1,
                            topLeft = Offset(-spread1, -spread1 + yOffset1),
                            size = Size(size.width + spread1 * 2f, size.height + spread1 * 2f),
                            cornerRadius = CornerRadius(radius + spread1, radius + spread1),
                        )
                        drawRoundRect(
                            color = color2,
                            topLeft = Offset(-spread2, -spread2 + yOffset2),
                            size = Size(size.width + spread2 * 2f, size.height + spread2 * 2f),
                            cornerRadius = CornerRadius(radius + spread2, radius + spread2),
                        )
                        drawRoundRect(
                            color = color3,
                            topLeft = Offset(-spread3, -spread3 + yOffset3),
                            size = Size(size.width + spread3 * 2f, size.height + spread3 * 2f),
                            cornerRadius = CornerRadius(radius + spread3, radius + spread3),
                        )
                    }
                }
            }
    ) {
        Surface(
            modifier = Modifier.height(54.dp),
            shape = CircleShape,
            color = BrowserColors.Background.copy(alpha = bgAlpha),
            shadowElevation = 0.dp,
            border = BorderStroke(1.dp, BrowserColors.Border.copy(alpha = borderAlpha)),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                CapsuleIconButton(
                    enabled = canGoBack,
                    contentDescription = "后退",
                    onClick = onBackClick,
                ) {
                    Icon(
                        imageVector = BrowserIcons.ArrowBack,
                        contentDescription = "后退",
                        tint = if (canGoBack) BrowserColors.TextPrimary else BrowserColors.TextDisabled,
                        modifier = Modifier.size(22.dp),
                    )
                }

                CapsuleIconButton(
                    enabled = canGoForward,
                    contentDescription = "前进",
                    onClick = onForwardClick,
                ) {
                    Icon(
                        imageVector = BrowserIcons.ArrowForward,
                        contentDescription = "前进",
                        tint = if (canGoForward) BrowserColors.TextPrimary else BrowserColors.TextDisabled,
                        modifier = Modifier.size(22.dp),
                    )
                }

                CapsuleIconButton(
                    enabled = true,
                    contentDescription = "新增标签页",
                    onClick = onNewTabClick,
                ) {
                    Icon(
                        imageVector = BrowserIcons.Add,
                        contentDescription = "新增标签页",
                        tint = BrowserColors.TextPrimary,
                        modifier = Modifier.size(22.dp),
                    )
                }

                CapsuleIconButton(
                    enabled = true,
                    contentDescription = "标签页管理",
                    onClick = onTabsClick,
                ) {
                    TabCountIcon(count = tabCount)
                }

                CapsuleIconButton(
                    enabled = true,
                    contentDescription = "菜单",
                    onClick = onMenuClick,
                ) {
                    Icon(
                        imageVector = BrowserIcons.Menu,
                        contentDescription = "菜单",
                        tint = BrowserColors.TextPrimary,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun CapsuleIconButton(
    enabled: Boolean,
    contentDescription: String,
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier
            .size(width = 48.dp, height = 42.dp)
            .clip(CircleShape)
            .clickable(
                enabled = enabled,
                interactionSource = interactionSource,
                indication = ripple(bounded = true, radius = 22.dp),
                onClickLabel = contentDescription,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}

@Composable
internal fun TabCountIcon(count: Int) {
    val label = if (count > 99) "99" else count.coerceAtLeast(1).toString()
    Box(
        modifier = Modifier
            .size(16.5.dp)
            .border(
                width = 1.7.dp,
                color = BrowserColors.TextPrimary,
                shape = RoundedCornerShape(4.5.dp),
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = BrowserColors.TextPrimary,
            style = TextStyle(
                fontSize = if (label.length >= 2) 8.5.sp else 10.sp,
                fontWeight = FontWeight.Bold,
                lineHeight = if (label.length >= 2) 8.5.sp else 10.sp,
                platformStyle = PlatformTextStyle(includeFontPadding = false),
            ),
        )
    }
}

@Preview(name = "Floating Capsule Bar")
@Composable
private fun FloatingCapsuleBarPreview() {
    BrowserTheme {
        FloatingCapsuleBar(
            canGoBack = true,
            canGoForward = true,
            tabCount = 3,
            transparency = 0.25f,
            onBackClick = {},
            onForwardClick = {},
            onNewTabClick = {},
            onTabsClick = {},
            onMenuClick = {},
        )
    }
}
