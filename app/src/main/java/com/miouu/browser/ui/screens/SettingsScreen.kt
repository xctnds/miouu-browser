package com.miouu.browser.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.miouu.browser.data.BookmarkSyncClient
import com.miouu.browser.data.BrowserStorage
import com.miouu.browser.model.BookmarkSyncConfig
import com.miouu.browser.model.BottomBarStyle
import com.miouu.browser.model.TranslationProvider
import com.miouu.browser.ui.components.BrowserConfirmDialog
import com.miouu.browser.ui.components.BrowserSubScreenTopBar
import com.miouu.browser.ui.components.browserOutlinedFieldColors
import com.miouu.browser.ui.components.browserSwitchColors
import com.miouu.browser.ui.theme.BrowserColors
import com.miouu.browser.ui.theme.BrowserIcons
import com.miouu.browser.util.FormatUtils
import com.miouu.browser.util.UrlUtils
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
    bottomBarStyle: BottomBarStyle,
    autoHideCapsuleOnScroll: Boolean,
    capsuleTransparency: Float,
    translationProvider: TranslationProvider,
    historyCount: Int,
    bookmarkCount: Int,
    syncConfig: BookmarkSyncConfig,
    isSyncingBookmarks: Boolean,
    onBottomBarStyleChange: (BottomBarStyle) -> Unit,
    onToggleAutoHideCapsule: (Boolean) -> Unit,
    onCapsuleTransparencyChange: (Float) -> Unit,
    onCapsuleTransparencyChangeFinished: () -> Unit,
    onTranslationProviderChange: (TranslationProvider) -> Unit,
    onSaveSyncConfig: (endpointUrl: String, token: String) -> Unit,
    onClearSyncConfig: () -> Unit,
    onToggleAutoSync: (Boolean) -> Unit,
    onPushBookmarks: () -> Unit,
    onPullBookmarks: () -> Unit,
    onClearHistory: () -> Unit,
    onClearLoginCredentials: () -> Unit,
    onClearCacheOnly: () -> Unit,
    onClearAllData: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var pendingAction by remember { mutableStateOf<PendingClearAction?>(null) }
    var showSyncConfigDialog by remember { mutableStateOf(false) }
    var showPullConfirmDialog by remember { mutableStateOf(false) }
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(BrowserColors.Background)
            .statusBarsPadding(),
    ) {
        BrowserSubScreenTopBar(
            title = "设置",
            onBack = onDismiss,
        )

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(
                    start = 16.dp,
                    end = 16.dp,
                    top = 16.dp,
                    bottom = 16.dp + navBarBottom,
                ),
        ) {
            SettingsSectionLabel("底栏与交互")

            Surface(
                shape = RoundedCornerShape(18.dp),
                color = BrowserColors.SurfaceMuted,
                border = BorderStroke(1.dp, BrowserColors.Border),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = BrowserIcons.BottomBar,
                                contentDescription = null,
                                tint = BrowserColors.TextPrimary,
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "底栏样式",
                                    color = BrowserColors.TextPrimary,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Medium,
                                )
                                Text(
                                    text = if (bottomBarStyle == BottomBarStyle.FLOATING) {
                                        "悬浮胶囊样式，支持调节菜单栏透明度"
                                    } else {
                                        "贴底通栏样式，不遮挡网页底部内容"
                                    },
                                    color = BrowserColors.TextSecondary,
                                    fontSize = 12.sp,
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = BrowserColors.Background,
                            border = BorderStroke(1.dp, BrowserColors.Border),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 32.dp),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(3.dp),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                BottomBarStyle.entries.forEach { style ->
                                    val selected = bottomBarStyle == style
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(34.dp)
                                            .clip(RoundedCornerShape(9.dp))
                                            .background(
                                                if (selected) BrowserColors.TextPrimary else Color.Transparent
                                            )
                                            .clickable {
                                                if (!selected) {
                                                    onBottomBarStyleChange(style)
                                                }
                                            },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            text = style.displayName,
                                            color = if (selected) {
                                                BrowserColors.Background
                                            } else {
                                                BrowserColors.TextSecondary
                                            },
                                            fontSize = 13.sp,
                                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    HorizontalDivider(thickness = 0.5.dp, color = BrowserColors.Border)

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
                                text = "滑动隐藏底栏",
                                color = BrowserColors.TextPrimary,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium,
                            )
                            Text(
                                text = "上滑浏览网页时隐藏底栏，下滑恢复",
                                color = BrowserColors.TextSecondary,
                                fontSize = 12.sp,
                            )
                        }
                        Switch(
                            checked = autoHideCapsuleOnScroll,
                            onCheckedChange = onToggleAutoHideCapsule,
                            colors = browserSwitchColors(),
                        )
                    }

                    AnimatedVisibility(
                        visible = bottomBarStyle == BottomBarStyle.FLOATING,
                        enter = expandVertically(
                            animationSpec = tween(200, easing = FastOutSlowInEasing),
                        ) + fadeIn(tween(180, easing = FastOutSlowInEasing)),
                        exit = shrinkVertically(
                            animationSpec = tween(180, easing = FastOutSlowInEasing),
                        ) + fadeOut(tween(140, easing = FastOutSlowInEasing)),
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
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
                                        text = "菜单栏透明度",
                                        color = BrowserColors.TextPrimary,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Medium,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Text(
                                        text = "$percent%",
                                        color = BrowserColors.TextPrimary,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }

                                Slider(
                                    value = capsuleTransparency.coerceIn(0f, BrowserStorage.MAX_CAPSULE_TRANSPARENCY),
                                    onValueChange = onCapsuleTransparencyChange,
                                    onValueChangeFinished = onCapsuleTransparencyChangeFinished,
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
                }
            }

            Spacer(modifier = Modifier.height(22.dp))

            SettingsSectionLabel("网页翻译")

            Surface(
                shape = RoundedCornerShape(18.dp),
                color = BrowserColors.SurfaceMuted,
                border = BorderStroke(1.dp, BrowserColors.Border),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = BrowserIcons.Translate,
                            contentDescription = null,
                            tint = BrowserColors.TextPrimary,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "翻译接口",
                                color = BrowserColors.TextPrimary,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium,
                            )
                            Text(
                                text = if (translationProvider == TranslationProvider.BING) {
                                    "使用 Bing（Edge 免费接口），国内网络通常更稳定"
                                } else {
                                    "使用 Google 网页翻译接口，覆盖语种广泛"
                                },
                                color = BrowserColors.TextSecondary,
                                fontSize = 12.sp,
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = BrowserColors.Background,
                        border = BorderStroke(1.dp, BrowserColors.Border),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 32.dp),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(3.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            TranslationProvider.entries.forEach { provider ->
                                val selected = translationProvider == provider
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(34.dp)
                                        .clip(RoundedCornerShape(9.dp))
                                        .background(
                                            if (selected) BrowserColors.TextPrimary else Color.Transparent
                                        )
                                        .clickable {
                                            if (!selected) {
                                                onTranslationProviderChange(provider)
                                            }
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = provider.displayName,
                                        color = if (selected) {
                                            BrowserColors.Background
                                        } else {
                                            BrowserColors.TextSecondary
                                        },
                                        fontSize = 13.sp,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(22.dp))

            SettingsSectionLabel("云同步")

            Surface(
                shape = RoundedCornerShape(18.dp),
                color = BrowserColors.SurfaceMuted,
                border = BorderStroke(1.dp, BrowserColors.Border),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp)) {
                    val syncHost = remember(syncConfig.endpointUrl) {
                        UrlUtils.extractDisplayHost(syncConfig.endpointUrl)
                            .ifBlank { syncConfig.endpointUrl }
                    }
                    val syncStatusText = remember(syncConfig) {
                        if (!syncConfig.isConfigured) {
                            "未配置，点击填写 Cloudflare 同步地址与密钥"
                        } else if (syncConfig.lastSyncedAt > 0L) {
                            val syncedTime = FormatUtils.formatRelativeTime(
                                timestampMillis = syncConfig.lastSyncedAt,
                                prefixToday = true,
                                includeTimeForSameYear = true,
                            )
                            "$syncHost · 上次同步 $syncedTime"
                        } else {
                            "$syncHost · 尚未同步（本地 $bookmarkCount 条书签）"
                        }
                    }

                    SettingsActionRow(
                        icon = BrowserIcons.CloudSync,
                        title = "Cloudflare 书签同步",
                        subtitle = syncStatusText,
                        onClick = { showSyncConfigDialog = true },
                    )

                    AnimatedVisibility(
                        visible = syncConfig.isConfigured,
                        enter = expandVertically(
                            animationSpec = tween(200, easing = FastOutSlowInEasing),
                        ) + fadeIn(tween(180, easing = FastOutSlowInEasing)),
                        exit = shrinkVertically(
                            animationSpec = tween(180, easing = FastOutSlowInEasing),
                        ) + fadeOut(tween(140, easing = FastOutSlowInEasing)),
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            HorizontalDivider(thickness = 0.5.dp, color = BrowserColors.Border)

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onToggleAutoSync(!syncConfig.autoSync) }
                                    .padding(vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = BrowserIcons.Refresh,
                                    contentDescription = null,
                                    tint = BrowserColors.TextPrimary,
                                    modifier = Modifier.size(20.dp),
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "自动同步书签",
                                        color = BrowserColors.TextPrimary,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Medium,
                                    )
                                    Text(
                                        text = "启动时自动检查云端，修改书签后自动上传",
                                        color = BrowserColors.TextSecondary,
                                        fontSize = 12.sp,
                                    )
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                Switch(
                                    checked = syncConfig.autoSync,
                                    onCheckedChange = onToggleAutoSync,
                                    colors = browserSwitchColors(),
                                )
                            }

                            HorizontalDivider(thickness = 0.5.dp, color = BrowserColors.Border)

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 12.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Surface(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(40.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable(enabled = !isSyncingBookmarks, onClick = onPushBookmarks),
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (isSyncingBookmarks) {
                                        BrowserColors.TextPrimary.copy(alpha = 0.65f)
                                    } else {
                                        BrowserColors.TextPrimary
                                    },
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxSize(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.Center,
                                    ) {
                                        if (isSyncingBookmarks) {
                                            CircularProgressIndicator(
                                                color = BrowserColors.Background,
                                                strokeWidth = 2.dp,
                                                modifier = Modifier.size(14.dp),
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                        }
                                        Text(
                                            text = if (isSyncingBookmarks) "同步中..." else "上传到云端",
                                            color = BrowserColors.Background,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                    }
                                }

                                Surface(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(40.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable(enabled = !isSyncingBookmarks) {
                                            showPullConfirmDialog = true
                                        },
                                    shape = RoundedCornerShape(12.dp),
                                    color = BrowserColors.Background,
                                    border = BorderStroke(1.dp, BrowserColors.Border),
                                ) {
                                    Box(
                                        modifier = Modifier.fillMaxSize(),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            text = "从云端拉取",
                                            color = if (isSyncingBookmarks) {
                                                BrowserColors.TextDisabled
                                            } else {
                                                BrowserColors.TextPrimary
                                            },
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Medium,
                                        )
                                    }
                                }
                            }
                        }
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
        BrowserConfirmDialog(
            title = action.title,
            message = action.message,
            confirmText = action.confirmLabel,
            isDestructive = true,
            onConfirm = {
                when (action) {
                    PendingClearAction.HISTORY -> onClearHistory()
                    PendingClearAction.CREDENTIALS -> onClearLoginCredentials()
                    PendingClearAction.ALL -> onClearAllData()
                }
                pendingAction = null
            },
            onDismiss = { pendingAction = null },
        )
    }

    if (showSyncConfigDialog) {
        BookmarkSyncConfigDialog(
            initialConfig = syncConfig,
            onDismiss = { showSyncConfigDialog = false },
            onClear = {
                showSyncConfigDialog = false
                onClearSyncConfig()
            },
            onSave = { endpoint, token ->
                showSyncConfigDialog = false
                onSaveSyncConfig(endpoint, token)
            },
        )
    }

    if (showPullConfirmDialog) {
        BrowserConfirmDialog(
            title = "从云端拉取书签",
            message = "将使用 Cloudflare 云端书签覆盖当前本地的 $bookmarkCount 条书签，确定继续吗？",
            confirmText = "确认拉取",
            onConfirm = {
                showPullConfirmDialog = false
                onPullBookmarks()
            },
            onDismiss = { showPullConfirmDialog = false },
        )
    }
}

@Composable
private fun BookmarkSyncConfigDialog(
    initialConfig: BookmarkSyncConfig,
    onDismiss: () -> Unit,
    onClear: () -> Unit,
    onSave: (endpointUrl: String, token: String) -> Unit,
) {
    var endpoint by remember(initialConfig.endpointUrl) { mutableStateOf(initialConfig.endpointUrl) }
    var token by remember(initialConfig.token) { mutableStateOf(initialConfig.token) }
    var showToken by remember { mutableStateOf(false) }
    var endpointError by remember { mutableStateOf(false) }
    var tokenError by remember { mutableStateOf(false) }

    val fieldColors = browserOutlinedFieldColors()

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = BrowserColors.Background,
        shape = RoundedCornerShape(24.dp),
        title = {
            Text(
                text = "Cloudflare 书签同步",
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
                color = BrowserColors.TextPrimary,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = endpoint,
                    onValueChange = {
                        endpoint = it
                        if (endpointError) endpointError = false
                    },
                    label = { Text("同步地址", fontSize = 13.sp) },
                    placeholder = {
                        Text(
                            "https://sync.example.com/bookmarks",
                            color = BrowserColors.TextSecondary,
                            fontSize = 13.sp,
                        )
                    },
                    supportingText = {
                        Text(
                            text = if (endpointError) "请输入同步接口地址" else "只填域名时会自动补全 https:// 与 /bookmarks",
                            fontSize = 11.sp,
                            color = if (endpointError) BrowserColors.Danger else BrowserColors.TextSecondary,
                        )
                    },
                    isError = endpointError,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Next,
                    ),
                    shape = RoundedCornerShape(14.dp),
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth(),
                )

                OutlinedTextField(
                    value = token,
                    onValueChange = {
                        token = it
                        if (tokenError) tokenError = false
                    },
                    label = { Text("同步密钥 (SYNC_TOKEN)", fontSize = 13.sp) },
                    placeholder = {
                        Text(
                            "仅填密钥本身，无需 Bearer",
                            color = BrowserColors.TextSecondary,
                            fontSize = 13.sp,
                        )
                    },
                    trailingIcon = {
                        Text(
                            text = if (showToken) "隐藏" else "显示",
                            color = BrowserColors.TextSecondary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { showToken = !showToken }
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    },
                    supportingText = if (tokenError) {
                        {
                            Text(
                                text = "请输入同步密钥",
                                fontSize = 11.sp,
                                color = BrowserColors.Danger,
                            )
                        }
                    } else {
                        null
                    },
                    isError = tokenError,
                    singleLine = true,
                    visualTransformation = if (showToken) {
                        VisualTransformation.None
                    } else {
                        PasswordVisualTransformation()
                    },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        imeAction = ImeAction.Done,
                    ),
                    shape = RoundedCornerShape(14.dp),
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val trimmedUrl = endpoint.trim()
                    val trimmedToken = token.trim()
                    val normalizedEndpoint = BookmarkSyncClient.normalizeEndpointUrl(trimmedUrl)
                    endpointError = trimmedUrl.isEmpty() ||
                        UrlUtils.extractDisplayHost(normalizedEndpoint).isBlank()
                    tokenError = trimmedToken.isEmpty()
                    if (!endpointError && !tokenError) {
                        onSave(trimmedUrl, trimmedToken)
                    }
                },
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = BrowserColors.TextPrimary,
                    contentColor = BrowserColors.Background,
                ),
            ) {
                Text("保存", fontSize = 14.sp)
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (initialConfig.isConfigured) {
                    TextButton(onClick = onClear) {
                        Text(
                            text = "清除",
                            color = BrowserColors.Danger,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
                TextButton(onClick = onDismiss) {
                    Text("取消", color = BrowserColors.TextSecondary, fontSize = 14.sp)
                }
            }
        },
    )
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
