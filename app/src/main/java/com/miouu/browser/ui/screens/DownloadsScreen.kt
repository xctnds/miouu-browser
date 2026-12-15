package com.miouu.browser.ui.screens

import android.os.SystemClock
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.miouu.browser.model.BrowserDownloadRecord
import com.miouu.browser.model.BrowserDownloadStatus
import com.miouu.browser.ui.components.BrowserConfirmDialog
import com.miouu.browser.ui.components.BrowserSubScreenTopBar
import com.miouu.browser.ui.theme.BrowserColors
import com.miouu.browser.ui.theme.BrowserIcons
import com.miouu.browser.util.FormatUtils

private data class PauseWarningPrompt(
    val record: BrowserDownloadRecord,
    val message: String,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadsScreen(
    downloads: List<BrowserDownloadRecord>,
    onOpenFile: (BrowserDownloadRecord) -> Unit,
    getPauseWarningMessage: (BrowserDownloadRecord) -> String?,
    onPauseDownload: (BrowserDownloadRecord) -> Unit,
    onResumeDownload: (BrowserDownloadRecord) -> Unit,
    onCancelDownload: (BrowserDownloadRecord) -> Unit,
    onRedownload: (BrowserDownloadRecord) -> Unit,
    onRenameDownload: (BrowserDownloadRecord, String) -> Unit,
    onDeleteDownload: (BrowserDownloadRecord) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    var actionMenuRecordId by remember { mutableStateOf<String?>(null) }
    var deleteConfirmRecord by remember { mutableStateOf<BrowserDownloadRecord?>(null) }
    var renameTargetRecord by remember { mutableStateOf<BrowserDownloadRecord?>(null) }
    var pauseWarningPrompt by remember { mutableStateOf<PauseWarningPrompt?>(null) }
    var lastDeleteClickAt by remember { mutableLongStateOf(0L) }

    val actionMenuRecord = remember(downloads, actionMenuRecordId) {
        actionMenuRecordId?.let { id -> downloads.firstOrNull { it.recordId == id } }
    }

    fun requestPause(target: BrowserDownloadRecord) {
        val warning = getPauseWarningMessage(target)
        if (warning != null) {
            pauseWarningPrompt = PauseWarningPrompt(target, warning)
        } else {
            onPauseDownload(target)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(BrowserColors.Background)
            .statusBarsPadding(),
    ) {
        BrowserSubScreenTopBar(
            title = "下载管理",
            onBack = onDismiss,
        )

        if (downloads.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(bottom = navBarBottom),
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
                            imageVector = BrowserIcons.Download,
                            contentDescription = null,
                            tint = BrowserColors.TextSecondary,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                    Text(
                        text = "暂无下载记录",
                        color = BrowserColors.TextPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(
                        text = "网页中下载的文件会显示在这里",
                        color = BrowserColors.TextSecondary,
                        fontSize = 13.sp,
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(
                    top = 6.dp,
                    bottom = navBarBottom + 16.dp,
                ),
            ) {
                items(
                    items = downloads,
                    key = { it.recordId },
                ) { record ->
                    DownloadItemRow(
                        record = record,
                        onClick = {
                            when {
                                record.status.canPause -> requestPause(record)
                                record.status.canResume -> onResumeDownload(record)
                                else -> onOpenFile(record)
                            }
                        },
                        onLongClick = { actionMenuRecordId = record.recordId },
                        onDeleteClick = {
                            val now = SystemClock.elapsedRealtime()
                            if ((now - lastDeleteClickAt) >= 350L) {
                                lastDeleteClickAt = now
                                deleteConfirmRecord = record
                            }
                        },
                    )
                    HorizontalDivider(
                        thickness = 0.5.dp,
                        color = BrowserColors.Border.copy(alpha = 0.6f),
                        modifier = Modifier.padding(horizontal = 18.dp),
                    )
                }
            }
        }
    }

    if (actionMenuRecord != null) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { actionMenuRecordId = null },
            sheetState = sheetState,
            containerColor = BrowserColors.Background,
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
            dragHandle = {
                Box(
                    modifier = Modifier
                        .padding(top = 12.dp, bottom = 6.dp)
                        .size(width = 36.dp, height = 4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(BrowserColors.Border),
                )
            },
        ) {
            DownloadActionSheetContent(
                record = actionMenuRecord,
                onRename = {
                    actionMenuRecordId = null
                    renameTargetRecord = actionMenuRecord
                },
                onPause = {
                    actionMenuRecordId = null
                    requestPause(actionMenuRecord)
                },
                onResume = {
                    actionMenuRecordId = null
                    onResumeDownload(actionMenuRecord)
                },
                onCancel = {
                    actionMenuRecordId = null
                    onCancelDownload(actionMenuRecord)
                },
                onRedownload = {
                    actionMenuRecordId = null
                    onRedownload(actionMenuRecord)
                },
            )
        }
    }

    pauseWarningPrompt?.let { prompt ->
        BrowserConfirmDialog(
            title = "暂停下载提醒",
            message = prompt.message,
            confirmText = "仍然暂停",
            dismissText = "继续下载",
            isDestructive = true,
            onConfirm = {
                val target = prompt.record
                pauseWarningPrompt = null
                onPauseDownload(target)
            },
            onDismiss = { pauseWarningPrompt = null },
        )
    }

    deleteConfirmRecord?.let { target ->
        BrowserConfirmDialog(
            title = "删除下载记录",
            message = "确定要删除“${target.fileName}”的下载记录及对应本地文件吗？",
            confirmText = "删除",
            isDestructive = true,
            onConfirm = {
                deleteConfirmRecord = null
                onDeleteDownload(target)
            },
            onDismiss = { deleteConfirmRecord = null },
        )
    }

    renameTargetRecord?.let { target ->
        RenameDownloadDialog(
            initialFileName = target.fileName,
            onDismiss = { renameTargetRecord = null },
            onConfirm = { newName ->
                renameTargetRecord = null
                onRenameDownload(target, newName)
            },
        )
    }
}

@Composable
private fun DownloadItemRow(
    record: BrowserDownloadRecord,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onDeleteClick: () -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    val subtitleText = remember(
        record.status,
        record.downloadedBytes,
        record.totalBytes,
        record.failureReason,
        record.createdAt,
    ) {
        formatCompactSubtitle(record)
    }
    val subtitleColor = when (record.status) {
        BrowserDownloadStatus.FAILED -> BrowserColors.Danger
        else -> BrowserColors.TextSecondary
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = onClick,
                onLongClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    onLongClick()
                },
            )
            .padding(start = 18.dp, end = 10.dp, top = 13.dp, bottom = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DownloadLeadingIcon(record = record)

        Spacer(modifier = Modifier.width(14.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = record.fileName,
                color = BrowserColors.TextPrimary,
                fontSize = 14.5.sp,
                lineHeight = 20.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.MiddleEllipsis,
            )

            Spacer(modifier = Modifier.height(4.dp))

            Text(
                text = subtitleText,
                color = subtitleColor,
                fontSize = 12.5.sp,
                lineHeight = 17.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Spacer(modifier = Modifier.width(8.dp))

        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .clickable(onClick = onDeleteClick),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = BrowserIcons.Close,
                contentDescription = "删除下载记录",
                tint = BrowserColors.TextPrimary,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

@Composable
private fun DownloadLeadingIcon(
    record: BrowserDownloadRecord,
) {
    val isActive = record.status.isActive
    val isPaused = record.status == BrowserDownloadStatus.PAUSED
    val showRing = isActive || isPaused
    val isIndeterminate = isActive && record.progressFraction == null

    val infiniteAngleState: State<Float>? = if (isIndeterminate) {
        val transition = rememberInfiniteTransition(label = "downloadRing")
        transition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1100, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "downloadSpin",
        )
    } else {
        null
    }

    Box(
        modifier = Modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(BrowserColors.SurfaceMuted),
        contentAlignment = Alignment.Center,
    ) {
        if (showRing) {
            val fraction = record.progressFraction ?: 0f
            val ringColor = if (isActive) {
                BrowserColors.TextPrimary
            } else {
                BrowserColors.TextSecondary
            }
            val trackColor = BrowserColors.Border

            Canvas(modifier = Modifier.fillMaxSize()) {
                val strokePx = 2.2.dp.toPx()
                val inset = strokePx / 2f + 1.dp.toPx()
                val arcSize = Size(size.width - inset * 2f, size.height - inset * 2f)
                val topLeft = Offset(inset, inset)
                val stroke = Stroke(width = strokePx, cap = StrokeCap.Round)

                drawArc(
                    color = trackColor,
                    startAngle = 0f,
                    sweepAngle = 360f,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = stroke,
                )

                if (infiniteAngleState != null) {
                    drawArc(
                        color = ringColor,
                        startAngle = infiniteAngleState.value - 90f,
                        sweepAngle = 95f,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = stroke,
                    )
                } else {
                    val sweep = (fraction * 360f).coerceIn(if (isActive) 8f else 0f, 360f)
                    if (sweep > 0f) {
                        drawArc(
                            color = ringColor,
                            startAngle = -90f,
                            sweepAngle = sweep,
                            useCenter = false,
                            topLeft = topLeft,
                            size = arcSize,
                            style = stroke,
                        )
                    }
                }
            }

            Icon(
                imageVector = if (isActive) BrowserIcons.Pause else BrowserIcons.Play,
                contentDescription = if (isActive) "暂停下载" else "继续下载",
                tint = BrowserColors.TextPrimary,
                modifier = Modifier.size(16.dp),
            )
        } else {
            val iconTint = when (record.status) {
                BrowserDownloadStatus.FAILED -> BrowserColors.Danger
                BrowserDownloadStatus.CANCELLED -> BrowserColors.TextSecondary
                else -> BrowserColors.TextPrimary
            }
            Icon(
                imageVector = BrowserIcons.FileDocument,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(19.dp),
            )
        }
    }
}

@Composable
private fun RenameDownloadDialog(
    initialFileName: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    val initialSelectionEnd = remember(initialFileName) {
        val dotIdx = initialFileName.lastIndexOf('.')
        if (dotIdx in 1 until initialFileName.length - 1) dotIdx else initialFileName.length
    }
    var nameField by remember(initialFileName) {
        mutableStateOf(
            TextFieldValue(
                text = initialFileName,
                selection = TextRange(0, initialSelectionEnd),
            ),
        )
    }
    val trimmed = nameField.text.trim()

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = BrowserColors.Background,
        shape = RoundedCornerShape(22.dp),
        title = {
            Text(
                text = "重命名",
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                color = BrowserColors.TextPrimary,
            )
        },
        text = {
            OutlinedTextField(
                value = nameField,
                onValueChange = { nameField = it },
                singleLine = true,
                placeholder = {
                    Text(
                        text = "输入新文件名",
                        color = BrowserColors.TextSecondary,
                        fontSize = 14.sp,
                    )
                },
                shape = RoundedCornerShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = BrowserColors.TextPrimary,
                    unfocusedBorderColor = BrowserColors.Border,
                    cursorColor = BrowserColors.TextPrimary,
                    focusedTextColor = BrowserColors.TextPrimary,
                    unfocusedTextColor = BrowserColors.TextPrimary,
                ),
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(
                enabled = trimmed.isNotEmpty(),
                onClick = { onConfirm(trimmed) },
            ) {
                Text(
                    text = "确定",
                    color = if (trimmed.isNotEmpty()) BrowserColors.TextPrimary else BrowserColors.TextSecondary,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(text = "取消", color = BrowserColors.TextSecondary)
            }
        },
    )
}

@Composable
private fun DownloadActionSheetContent(
    record: BrowserDownloadRecord,
    onRename: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onCancel: () -> Unit,
    onRedownload: () -> Unit,
) {
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = navBarBottom + 18.dp),
    ) {
        Text(
            text = record.fileName,
            color = BrowserColors.TextPrimary,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(modifier = Modifier.height(3.dp))
        Text(
            text = formatSheetMeta(record),
            color = BrowserColors.TextSecondary,
            fontSize = 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )

        Spacer(modifier = Modifier.height(14.dp))
        HorizontalDivider(thickness = 0.5.dp, color = BrowserColors.Border)
        Spacer(modifier = Modifier.height(6.dp))

        ActionMenuRow(
            icon = BrowserIcons.Edit,
            label = "重命名",
            onClick = onRename,
        )

        if (record.status.canPause) {
            ActionMenuRow(
                icon = BrowserIcons.Pause,
                label = "暂停下载",
                onClick = onPause,
            )
        }

        if (record.status.canResume) {
            ActionMenuRow(
                icon = BrowserIcons.Play,
                label = "继续下载",
                onClick = onResume,
            )
        }

        if (record.status.canRedownload) {
            ActionMenuRow(
                icon = BrowserIcons.Refresh,
                label = "重新下载",
                onClick = onRedownload,
            )
        }

        if (record.status.canCancel) {
            ActionMenuRow(
                icon = BrowserIcons.Close,
                label = "取消下载",
                tint = BrowserColors.Danger,
                onClick = onCancel,
            )
        }
    }
}

@Composable
private fun ActionMenuRow(
    icon: ImageVector,
    label: String,
    tint: Color = BrowserColors.TextPrimary,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(19.dp),
        )
        Spacer(modifier = Modifier.width(14.dp))
        Text(
            text = label,
            color = tint,
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

private fun formatCompactSubtitle(record: BrowserDownloadRecord): String {
    val downloaded = record.downloadedBytes
    val total = record.totalBytes
    val timeText = FormatUtils.formatRelativeTime(
        timestampMillis = record.createdAt,
        prefixToday = true,
        includeTimeForSameYear = true,
    )

    return when (record.status) {
        BrowserDownloadStatus.SUCCESSFUL -> {
            val size = when {
                total > 0L -> FormatUtils.formatBytes(total)
                downloaded > 0L -> FormatUtils.formatBytes(downloaded)
                else -> "大小未知"
            }
            "$size · $timeText"
        }

        BrowserDownloadStatus.RUNNING -> {
            when {
                total > 0L -> "${FormatUtils.formatBytes(downloaded)} / ${FormatUtils.formatBytes(total)}"
                downloaded > 0L -> FormatUtils.formatBytes(downloaded)
                else -> "下载中..."
            }
        }

        BrowserDownloadStatus.PENDING -> {
            val reason = record.failureReason?.takeIf { it.isNotBlank() }
            when {
                reason != null -> reason
                total > 0L -> "${FormatUtils.formatBytes(downloaded)} / ${FormatUtils.formatBytes(total)}"
                downloaded > 0L -> FormatUtils.formatBytes(downloaded)
                else -> "等待下载"
            }
        }

        BrowserDownloadStatus.PAUSED -> {
            val progressSize = when {
                total > 0L -> "${FormatUtils.formatBytes(downloaded)} / ${FormatUtils.formatBytes(total)}"
                downloaded > 0L -> FormatUtils.formatBytes(downloaded)
                else -> null
            }
            if (progressSize != null) "已暂停 · $progressSize" else "已暂停"
        }

        BrowserDownloadStatus.FAILED -> {
            val reason = record.failureReason?.takeIf { it.isNotBlank() }
            if (reason != null) "下载失败 · $reason" else "下载失败"
        }

        BrowserDownloadStatus.CANCELLED -> {
            "已取消 · $timeText"
        }
    }
}

private fun formatSheetMeta(record: BrowserDownloadRecord): String {
    val size = when {
        record.status.isActive || record.status == BrowserDownloadStatus.PAUSED -> {
            when {
                record.totalBytes > 0L -> "${FormatUtils.formatBytes(record.downloadedBytes)} / ${FormatUtils.formatBytes(record.totalBytes)}"
                record.downloadedBytes > 0L -> FormatUtils.formatBytes(record.downloadedBytes)
                else -> "大小未知"
            }
        }

        record.totalBytes > 0L -> FormatUtils.formatBytes(record.totalBytes)
        record.downloadedBytes > 0L -> FormatUtils.formatBytes(record.downloadedBytes)
        else -> "大小未知"
    }
    val timeText = FormatUtils.formatRelativeTime(
        timestampMillis = record.createdAt,
        prefixToday = true,
        includeTimeForSameYear = true,
    )
    return "${record.fileTypeDisplay} · $size · $timeText"
}
