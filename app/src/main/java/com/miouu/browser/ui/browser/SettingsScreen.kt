package com.miouu.browser.ui.browser

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.miouu.browser.data.BrowserStorage
import com.miouu.browser.ui.theme.BrowserColors
import com.miouu.browser.ui.theme.BrowserIcons
import kotlin.math.roundToInt

private enum class PendingClearAction(
    val title: String,
    val message: String,
    val confirmLabel: String,
) {
    HISTORY(
        title = "清除历史记录",
        message = "将删除所有已记录的网页浏览历史，不影响已登录的网站。",
        confirmLabel = "清除历史",
    ),
    CREDENTIALS(
        title = "清除登录凭证",
        message = "将清除所有网站的 Cookie、本地登录令牌（WebStorage）及 HTTP 认证信息，已登录的网站需要重新登录。",
        confirmLabel = "清除凭证",
    ),
    ALL(
        title = "清除全部浏览数据",
        message = "将同时清除浏览历史记录、登录凭证（Cookie 与站点数据）及网页缓存。",
        confirmLabel = "全部清除",
    ),
}

@Composable
fun SettingsScreen(
    autoHideCapsuleOnScroll: Boolean,
    capsuleTransparency: Float,
    historyCount: Int,
    onToggleAutoHideCapsule: (Boolean) -> Unit,
    onCapsuleTransparencyChange: (Float) -> Unit,
    onClearHistory: () -> Unit,
    onClearLoginCredentials: () -> Unit,
    onClearCacheOnly: () -> Unit,
    onClearAllData: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var pendingAction by remember { mutableStateOf<PendingClearAction?>(null) }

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
            Text(
                text = "设置",
                color = BrowserColors.TextPrimary,
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }

        HorizontalDivider(thickness = 0.5.dp, color = BrowserColors.Border)

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 16.dp),
        ) {
            SettingsSectionLabel("胶囊与交互")

            Surface(
                shape = RoundedCornerShape(18.dp),
                color = BrowserColors.SurfaceMuted,
                border = BorderStroke(1.dp, BrowserColors.Border),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onToggleAutoHideCapsule(!autoHideCapsuleOnScroll) }
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = BrowserIcons.ScrollHide,
                            contentDescription = null,
                            tint = BrowserColors.TextPrimary,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "滑动隐藏胶囊",
                                color = BrowserColors.TextPrimary,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium,
                            )
                            Text(
                                text = "上滑浏览网页时隐藏底部胶囊，下滑恢复",
                                color = BrowserColors.TextSecondary,
                                fontSize = 12.sp,
                            )
                        }
                        Switch(
                            checked = autoHideCapsuleOnScroll,
                            onCheckedChange = onToggleAutoHideCapsule,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = BrowserColors.Background,
                                checkedTrackColor = BrowserColors.TextPrimary,
                                uncheckedThumbColor = BrowserColors.Background,
                                uncheckedTrackColor = BrowserColors.Border,
                                uncheckedBorderColor = BrowserColors.Border,
                            ),
                        )
                    }

                    HorizontalDivider(thickness = 0.5.dp, color = BrowserColors.Border)

                    val percent = (capsuleTransparency * 100f).roundToInt()
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 12.dp, bottom = 4.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = BrowserIcons.Opacity,
                                contentDescription = null,
                                tint = BrowserColors.TextPrimary,
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(
                                text = "胶囊透明度",
                                color = BrowserColors.TextPrimary,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = "${percent}%",
                                color = BrowserColors.TextPrimary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }

                        Slider(
                            value = capsuleTransparency.coerceIn(0f, BrowserStorage.MAX_CAPSULE_TRANSPARENCY),
                            onValueChange = onCapsuleTransparencyChange,
                            valueRange = 0f..BrowserStorage.MAX_CAPSULE_TRANSPARENCY,
                            colors = SliderDefaults.colors(
                                thumbColor = BrowserColors.TextPrimary,
                                activeTrackColor = BrowserColors.TextPrimary,
                                inactiveTrackColor = BrowserColors.Border,
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 28.dp),
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(22.dp))

            SettingsSectionLabel("隐私与数据清理")

            Surface(
                shape = RoundedCornerShape(18.dp),
                color = BrowserColors.SurfaceMuted,
                border = BorderStroke(1.dp, BrowserColors.Border),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp)) {
                    SettingsActionRow(
                        icon = BrowserIcons.History,
                        title = "清除历史记录",
                        subtitle = if (historyCount > 0) "当前共 $historyCount 条浏览记录" else "暂无浏览历史",
                        onClick = { pendingAction = PendingClearAction.HISTORY },
                    )
                    HorizontalDivider(thickness = 0.5.dp, color = BrowserColors.Border)
                    SettingsActionRow(
                        icon = BrowserIcons.Key,
                        title = "清除登录凭证",
                        subtitle = "清除 Cookie、站点本地登录态与 HTTP 认证",
                        onClick = { pendingAction = PendingClearAction.CREDENTIALS },
                    )
                    HorizontalDivider(thickness = 0.5.dp, color = BrowserColors.Border)
                    SettingsActionRow(
                        icon = BrowserIcons.Refresh,
                        title = "清除网页缓存",
                        subtitle = "仅清理缓存文件，保留网站登录状态",
                        onClick = onClearCacheOnly,
                    )
                    HorizontalDivider(thickness = 0.5.dp, color = BrowserColors.Border)
                    SettingsActionRow(
                        icon = BrowserIcons.Trash,
                        title = "清除全部浏览数据",
                        subtitle = "同时清除历史记录、登录凭证与网页缓存",
                        tint = BrowserColors.Danger,
                        onClick = { pendingAction = PendingClearAction.ALL },
                    )
                }
            }
        }
    }

    pendingAction?.let { action ->
        AlertDialog(
            onDismissRequest = { pendingAction = null },
            containerColor = BrowserColors.Background,
            shape = RoundedCornerShape(22.dp),
            title = {
                Text(
                    text = action.title,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = BrowserColors.TextPrimary,
                )
            },
            text = {
                Text(
                    text = action.message,
                    fontSize = 14.sp,
                    color = BrowserColors.TextSecondary,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        when (action) {
                            PendingClearAction.HISTORY -> onClearHistory()
                            PendingClearAction.CREDENTIALS -> onClearLoginCredentials()
                            PendingClearAction.ALL -> onClearAllData()
                        }
                        pendingAction = null
                    }
                ) {
                    Text(
                        text = action.confirmLabel,
                        color = BrowserColors.Danger,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingAction = null }) {
                    Text(text = "取消", color = BrowserColors.TextSecondary)
                }
            },
        )
    }
}

@Composable
private fun SettingsSectionLabel(text: String) {
    Text(
        text = text,
        color = BrowserColors.TextSecondary,
        fontSize = 12.sp,
        fontWeight = FontWeight.Medium,
        modifier = Modifier.padding(start = 6.dp, bottom = 8.dp),
    )
}

@Composable
private fun SettingsActionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    tint: Color = BrowserColors.TextPrimary,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(20.dp),
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = tint,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
            )
            Text(
                text = subtitle,
                color = BrowserColors.TextSecondary,
                fontSize = 12.sp,
            )
        }
        Icon(
            imageVector = BrowserIcons.ChevronRight,
            contentDescription = null,
            tint = BrowserColors.TextSecondary,
            modifier = Modifier.size(16.dp),
        )
    }
}
