package com.miouu.browser.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.miouu.browser.download.BrowserDownloadController
import com.miouu.browser.download.DownloadStartedEvent
import com.miouu.browser.download.DuplicateDownloadPromptEvent
import com.miouu.browser.ui.theme.BrowserColors
import com.miouu.browser.ui.theme.BrowserIcons
import kotlinx.coroutines.delay

/**
 * 统一收集并渲染下载开始提示胶囊与重复下载确认弹窗（主浏览器与 Custom Tabs 共用）。
 */
@Composable
fun DownloadFeedbackHost(
    downloadController: BrowserDownloadController,
    onOpenDownloads: () -> Unit,
    bannerModifier: Modifier = Modifier,
    bannerEnabled: Boolean = true,
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    var activeDownloadBanner by remember { mutableStateOf<DownloadStartedEvent?>(null) }
    var duplicateDownloadPrompt by remember { mutableStateOf<DuplicateDownloadPromptEvent?>(null) }

    LaunchedEffect(downloadController, lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            downloadController.downloadStartedEvents.collect { event ->
                activeDownloadBanner = event
            }
        }
    }
    LaunchedEffect(downloadController, lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            downloadController.duplicateDownloadPrompts.collect { prompt ->
                duplicateDownloadPrompt = prompt
            }
        }
    }
    LaunchedEffect(activeDownloadBanner?.eventId) {
        val currentBanner = activeDownloadBanner ?: return@LaunchedEffect
        delay(3_500L)
        if (activeDownloadBanner?.eventId == currentBanner.eventId) {
            activeDownloadBanner = null
        }
    }
    LaunchedEffect(bannerEnabled) {
        if (!bannerEnabled) {
            activeDownloadBanner = null
        }
    }

    DownloadStartedBanner(
        visible = activeDownloadBanner != null && bannerEnabled,
        onClick = {
            activeDownloadBanner = null
            onOpenDownloads()
        },
        modifier = bannerModifier,
    )

    val prompt = duplicateDownloadPrompt
    if (prompt != null) {
        BrowserConfirmDialog(
            title = "文件已下载",
            message = "“${prompt.existingFileName}”已经下载过，是否重新下载？",
            confirmText = "重新下载",
            onConfirm = {
                duplicateDownloadPrompt = null
                downloadController.confirmRedownloadDuplicate(prompt)
            },
            onDismiss = { duplicateDownloadPrompt = null },
        )
    }
}

@Composable
private fun DownloadStartedBanner(
    visible: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = visible,
        enter = slideInVertically(
            animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing),
            initialOffsetY = { it / 2 + 24 },
        ) + fadeIn(tween(durationMillis = 160)),
        exit = slideOutVertically(
            animationSpec = tween(durationMillis = 160, easing = FastOutSlowInEasing),
            targetOffsetY = { it / 2 + 24 },
        ) + fadeOut(tween(durationMillis = 140)),
        modifier = modifier.padding(horizontal = 24.dp),
    ) {
        val shape = RoundedCornerShape(999.dp)
        Row(
            modifier = Modifier
                .shadow(
                    elevation = 10.dp,
                    shape = shape,
                    ambientColor = Color.Black.copy(alpha = 0.08f),
                    spotColor = Color.Black.copy(alpha = 0.14f),
                )
                .clip(shape)
                .background(BrowserColors.Background)
                .border(0.6.dp, BrowserColors.Border, shape)
                .clickable(onClick = onClick)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = BrowserIcons.Download,
                contentDescription = null,
                tint = BrowserColors.TextPrimary,
                modifier = Modifier.size(15.dp),
            )

            Spacer(modifier = Modifier.width(8.dp))

            Text(
                text = "下载已开始",
                color = BrowserColors.TextPrimary,
                fontSize = 13.5.sp,
                lineHeight = 18.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
            )

            Spacer(modifier = Modifier.width(10.dp))

            Box(
                modifier = Modifier
                    .width(0.8.dp)
                    .height(12.dp)
                    .background(BrowserColors.Border),
            )

            Spacer(modifier = Modifier.width(10.dp))

            Text(
                text = "查看",
                color = BrowserColors.TextSecondary,
                fontSize = 13.sp,
                lineHeight = 18.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
            )

            Spacer(modifier = Modifier.width(2.dp))

            Icon(
                imageVector = BrowserIcons.ChevronRight,
                contentDescription = "跳转到下载管理",
                tint = BrowserColors.TextSecondary,
                modifier = Modifier.size(14.dp),
            )
        }
    }
}
