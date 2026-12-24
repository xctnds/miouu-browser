package com.miouu.browser.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import android.webkit.CookieManager
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.miouu.browser.ui.theme.BrowserColors
import com.miouu.browser.ui.theme.BrowserIcons
import com.miouu.browser.util.UrlUtils
import com.miouu.browser.web.WebContextMenuRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.max

/**
 * WebView 长按链接 / 图片 / 带链接图片的统一上下文菜单对话框。
 */
@Composable
fun WebContextMenuDialog(
    request: WebContextMenuRequest,
    isCustomTab: Boolean = false,
    onDismiss: () -> Unit,
    onOpenLinkInNewTab: (String) -> Unit,
    onOpenLinkInBackgroundTab: ((String) -> Unit)? = null,
    onCopyLink: (String) -> Unit,
    onShareLink: (String, String?) -> Unit,
    onPreviewImage: (WebContextMenuRequest) -> Unit,
    onSaveImage: (imageUrl: String, userAgent: String?) -> Unit,
    onOpenImageInNewTab: (String) -> Unit,
    onCopyImageUrl: (String) -> Unit,
    onShareImageUrl: (String) -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp),
            shape = RoundedCornerShape(22.dp),
            color = BrowserColors.Background,
            tonalElevation = 0.dp,
            shadowElevation = 8.dp,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(vertical = 8.dp),
            ) {
                // 顶部标题 / URL 摘要区
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                ) {
                    val title = request.displayTitle
                    if (!title.isNullOrBlank()) {
                        Text(
                            text = title,
                            color = BrowserColors.TextPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(modifier = Modifier.height(3.dp))
                    }
                    Text(
                        text = request.displaySubtitle,
                        color = if (title.isNullOrBlank()) {
                            BrowserColors.TextPrimary
                        } else {
                            BrowserColors.TextSecondary
                        },
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = BrowserColors.Border,
                    modifier = Modifier.padding(bottom = 4.dp),
                )

                // 链接操作区
                if (request.hasLink) {
                    val linkUrl = request.linkUrl.orEmpty()
                    if (request.isWebLink) {
                        ContextMenuRow(
                            icon = BrowserIcons.Add,
                            label = if (isCustomTab) "在浏览器新标签页打开" else "在新标签页中打开",
                            onClick = {
                                onDismiss()
                                onOpenLinkInNewTab(linkUrl)
                            },
                        )
                        if (!isCustomTab && onOpenLinkInBackgroundTab != null) {
                            ContextMenuRow(
                                icon = BrowserIcons.ArrowUpLeft,
                                label = "在后台新标签页打开",
                                onClick = {
                                    onDismiss()
                                    onOpenLinkInBackgroundTab(linkUrl)
                                },
                            )
                        }
                    }
                    ContextMenuRow(
                        icon = BrowserIcons.Copy,
                        label = "复制链接",
                        onClick = {
                            onDismiss()
                            onCopyLink(linkUrl)
                        },
                    )
                    ContextMenuRow(
                        icon = BrowserIcons.Share,
                        label = "分享链接",
                        onClick = {
                            onDismiss()
                            onShareLink(linkUrl, request.linkTitle)
                        },
                    )
                }

                // 带链接的图片在链接与图片操作间增加分组分隔线
                if (request.hasLink && request.hasImage) {
                    HorizontalDivider(
                        thickness = 0.5.dp,
                        color = BrowserColors.Border,
                        modifier = Modifier.padding(vertical = 4.dp),
                    )
                }

                // 图片操作区
                if (request.hasImage) {
                    val imageUrl = request.imageUrl.orEmpty()
                    if (request.canPreviewImage) {
                        ContextMenuRow(
                            icon = BrowserIcons.Eye,
                            label = "预览图片",
                            onClick = {
                                onDismiss()
                                onPreviewImage(request)
                            },
                        )
                    }
                    if (request.isWebImage) {
                        ContextMenuRow(
                            icon = BrowserIcons.Download,
                            label = "保存图片",
                            onClick = {
                                onDismiss()
                                onSaveImage(imageUrl, request.userAgent)
                            },
                        )
                        ContextMenuRow(
                            icon = BrowserIcons.Image,
                            label = if (isCustomTab) "在浏览器中打开图片" else "在新标签页打开图片",
                            onClick = {
                                onDismiss()
                                onOpenImageInNewTab(imageUrl)
                            },
                        )
                        ContextMenuRow(
                            icon = BrowserIcons.Copy,
                            label = "复制图片链接",
                            onClick = {
                                onDismiss()
                                onCopyImageUrl(imageUrl)
                            },
                        )
                        if (!request.hasLink) {
                            ContextMenuRow(
                                icon = BrowserIcons.Share,
                                label = "分享图片链接",
                                onClick = {
                                    onDismiss()
                                    onShareImageUrl(imageUrl)
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ContextMenuRow(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = BrowserColors.TextPrimary,
            modifier = Modifier.size(19.dp),
        )
        Spacer(modifier = Modifier.width(14.dp))
        Text(
            text = label,
            color = BrowserColors.TextPrimary,
            fontSize = 15.sp,
            fontWeight = FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private sealed interface ImagePreviewState {
    data object Loading : ImagePreviewState
    data class Success(val bitmap: ImageBitmap) : ImagePreviewState
    data class Error(val message: String) : ImagePreviewState
}

/**
 * 全屏图片预览弹窗：支持双指缩放、拖拽、双击放大与直接调用下载管理器保存图片。
 */
@Composable
fun ImagePreviewDialog(
    request: WebContextMenuRequest,
    onDismiss: () -> Unit,
    onSaveImage: (imageUrl: String, userAgent: String?) -> Unit,
    onCopyUrl: ((String) -> Unit)? = null,
) {
    val imageUrl = request.imageUrl.orEmpty()
    var loadState by remember(imageUrl) { mutableStateOf<ImagePreviewState>(ImagePreviewState.Loading) }
    var showChrome by remember { mutableStateOf(true) }
    var scale by remember(imageUrl) { mutableFloatStateOf(1f) }
    var offset by remember(imageUrl) { mutableStateOf(Offset.Zero) }
    var viewportSize by remember { mutableStateOf(IntSize.Zero) }

    LaunchedEffect(imageUrl, request.pageUrl, request.userAgent) {
        loadState = ImagePreviewState.Loading
        val result = withContext(Dispatchers.IO) {
            loadPreviewBitmap(
                imageUrl = imageUrl,
                pageUrl = request.pageUrl,
                userAgent = request.userAgent,
            )
        }
        loadState = if (result != null) {
            ImagePreviewState.Success(result.asImageBitmap())
        } else {
            ImagePreviewState.Error("无法加载图片预览")
        }
    }

    val isWebImage = UrlUtils.isHttpOrHttpsUrl(imageUrl)
    val hostLabel = remember(imageUrl) {
        UrlUtils.extractNormalizedHost(imageUrl).ifBlank { "图片预览" }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xEE000000))
                .onSizeChanged { viewportSize = it }
                .pointerInput(imageUrl) {
                    detectTapGestures(
                        onTap = { showChrome = !showChrome },
                        onDoubleTap = {
                            if (scale > 1.2f) {
                                scale = 1f
                                offset = Offset.Zero
                            } else {
                                scale = 2.5f
                            }
                        },
                    )
                }
                .pointerInput(imageUrl, viewportSize) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        val nextScale = (scale * zoom).coerceIn(1f, 4f)
                        scale = nextScale
                        if (nextScale <= 1.01f) {
                            offset = Offset.Zero
                        } else {
                            val maxX = viewportSize.width * (nextScale - 1f) / 2f
                            val maxY = viewportSize.height * (nextScale - 1f) / 2f
                            offset = Offset(
                                x = (offset.x + pan.x).coerceIn(-maxX, maxX),
                                y = (offset.y + pan.y).coerceIn(-maxY, maxY),
                            )
                        }
                    }
                },
        ) {
            when (val state = loadState) {
                ImagePreviewState.Loading -> {
                    CircularProgressIndicator(
                        color = Color.White,
                        strokeWidth = 2.5.dp,
                        modifier = Modifier
                            .size(32.dp)
                            .align(Alignment.Center),
                    )
                }

                is ImagePreviewState.Success -> {
                    Image(
                        bitmap = state.bitmap,
                        contentDescription = "图片预览",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                scaleX = scale
                                scaleY = scale
                                translationX = offset.x
                                translationY = offset.y
                            },
                    )
                }

                is ImagePreviewState.Error -> {
                    Column(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(horizontal = 32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Icon(
                            imageVector = BrowserIcons.Image,
                            contentDescription = null,
                            tint = Color.White.copy(alpha = 0.6f),
                            modifier = Modifier.size(36.dp),
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = state.message,
                            color = Color.White.copy(alpha = 0.85f),
                            fontSize = 14.sp,
                        )
                    }
                }
            }

            if (showChrome) {
                // 顶部栏
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .background(Color.Black.copy(alpha = 0.45f))
                        .statusBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = hostLabel,
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.size(40.dp),
                    ) {
                        Icon(
                            imageVector = BrowserIcons.Close,
                            contentDescription = "关闭预览",
                            tint = Color.White,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }

                // 底部操作栏
                if (isWebImage) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .align(Alignment.BottomCenter)
                            .navigationBarsPadding()
                            .padding(horizontal = 20.dp, vertical = 20.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (onCopyUrl != null) {
                            PreviewActionChip(
                                icon = BrowserIcons.Copy,
                                label = "复制图片链接",
                                onClick = { onCopyUrl(imageUrl) },
                            )
                        }
                        PreviewActionChip(
                            icon = BrowserIcons.Download,
                            label = "保存图片",
                            onClick = { onSaveImage(imageUrl, request.userAgent) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PreviewActionChip(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.16f))
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier.size(17.dp),
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = label,
            color = Color.White,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

private const val MAX_PREVIEW_BYTES = 16 * 1024 * 1024
private const val MAX_PREVIEW_DIMENSION_PX = 2048

private fun loadPreviewBitmap(
    imageUrl: String,
    pageUrl: String?,
    userAgent: String?,
): Bitmap? {
    if (imageUrl.isBlank()) return null

    if (imageUrl.startsWith("data:image/", ignoreCase = true)) {
        return runCatching {
            val commaIndex = imageUrl.indexOf(',')
            if (commaIndex <= 0) return@runCatching null
            val header = imageUrl.substring(0, commaIndex)
            if (!header.contains(";base64", ignoreCase = true)) return@runCatching null
            val bytes = Base64.decode(imageUrl.substring(commaIndex + 1), Base64.DEFAULT)
            decodeSampledBitmap(bytes)
        }.getOrNull()
    }

    if (!UrlUtils.isHttpOrHttpsUrl(imageUrl)) return null

    var currentUrl = imageUrl
    var redirects = 0
    while (redirects <= 5) {
        var connection: HttpURLConnection? = null
        try {
            connection = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 15_000
                readTimeout = 15_000
                requestMethod = "GET"
                if (!userAgent.isNullOrBlank()) {
                    setRequestProperty("User-Agent", userAgent)
                }
                if (!pageUrl.isNullOrBlank() && UrlUtils.isHttpOrHttpsUrl(pageUrl)) {
                    setRequestProperty("Referer", pageUrl)
                }
                val cookies = runCatching {
                    CookieManager.getInstance().getCookie(currentUrl)
                }.getOrNull()
                if (!cookies.isNullOrBlank()) {
                    setRequestProperty("Cookie", cookies)
                }
                setRequestProperty("Accept", "image/avif,image/webp,image/*,*/*;q=0.8")
            }

            val code = connection.responseCode
            if (code in 300..399) {
                val location = connection.getHeaderField("Location")?.trim()
                if (location.isNullOrEmpty()) return null
                val nextUrl = URL(URL(currentUrl), location).toString()
                if (!UrlUtils.isHttpOrHttpsUrl(nextUrl)) return null
                currentUrl = nextUrl
                redirects++
                continue
            }

            if (code !in 200..299) return null

            val bytes = connection.inputStream.use { input ->
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(16 * 1024)
                var total = 0
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    total += read
                    if (total > MAX_PREVIEW_BYTES) return null
                    output.write(buffer, 0, read)
                }
                output.toByteArray()
            }
            return decodeSampledBitmap(bytes)
        } catch (_: Throwable) {
            return null
        } finally {
            connection?.disconnect()
        }
    }
    return null
}

private fun decodeSampledBitmap(bytes: ByteArray): Bitmap? {
    if (bytes.isEmpty()) return null
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

    val maxSide = max(bounds.outWidth, bounds.outHeight)
    var sampleSize = 1
    while (maxSide / sampleSize > MAX_PREVIEW_DIMENSION_PX) {
        sampleSize *= 2
    }

    val options = BitmapFactory.Options().apply {
        inSampleSize = sampleSize
        inPreferredConfig = Bitmap.Config.ARGB_8888
    }
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
}
