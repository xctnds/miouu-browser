package com.miouu.browser.ui.browser

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.miouu.browser.ui.components.SiteFavicon
import com.miouu.browser.ui.theme.BrowserColors
import com.miouu.browser.ui.theme.BrowserIcons
import com.miouu.browser.util.UrlUtils
import com.miouu.browser.web.BrowserTab
import kotlinx.coroutines.launch
import kotlin.math.abs

@Composable
fun TabManagerOverlay(
    tabs: List<BrowserTab>,
    activeTabId: String,
    activeTabIsIncognito: Boolean,
    onSelectTab: (String) -> Unit,
    onCloseTab: (String) -> Unit,
    onNewTab: (incognito: Boolean) -> Unit,
    onCloseAll: (incognito: Boolean) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var selectedIncognito by remember { mutableStateOf(activeTabIsIncognito) }

    val normalTabs by remember(tabs) { derivedStateOf { tabs.filter { !it.isIncognito } } }
    val incognitoTabs by remember(tabs) { derivedStateOf { tabs.filter { it.isIncognito } } }
    val displayedTabs = if (selectedIncognito) incognitoTabs else normalTabs

    val canCloseAllCurrentGroup = if (selectedIncognito) {
        incognitoTabs.isNotEmpty()
    } else {
        normalTabs.size > 1 || (normalTabs.isNotEmpty() && incognitoTabs.isNotEmpty())
    }

    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val buttonBottomPadding = (navBarBottom + 12.dp) * (2f / 3f)

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(BrowserColors.SurfaceMuted)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(BrowserColors.Background)
                    .statusBarsPadding()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .padding(horizontal = 18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (selectedIncognito) {
                            "无痕页面 (${incognitoTabs.size})"
                        } else {
                            "普通页面 (${normalTabs.size})"
                        },
                        color = BrowserColors.TextPrimary,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f),
                    )

                    if (canCloseAllCurrentGroup) {
                        Text(
                            text = "全部关闭",
                            color = BrowserColors.TextSecondary,
                            fontSize = 14.sp,
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable { onCloseAll(selectedIncognito) }
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                    }

                    Text(
                        text = "完成",
                        color = BrowserColors.TextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable(onClick = onDismiss)
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }

                TabModeSwitcher(
                    selectedIncognito = selectedIncognito,
                    normalCount = normalTabs.size,
                    incognitoCount = incognitoTabs.size,
                    onSelectMode = { selectedIncognito = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                )
            }

            HorizontalDivider(thickness = 0.5.dp, color = BrowserColors.Border)

            if (displayedTabs.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(bottom = navBarBottom + 96.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(horizontal = 32.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(54.dp)
                                .clip(CircleShape)
                                .background(
                                    if (selectedIncognito) {
                                        BrowserColors.IncognitoBg.copy(alpha = 0.08f)
                                    } else {
                                        BrowserColors.Background
                                    }
                                )
                                .border(0.5.dp, BrowserColors.Border, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = if (selectedIncognito) BrowserIcons.Incognito else BrowserIcons.Globe,
                                contentDescription = null,
                                tint = BrowserColors.TextSecondary,
                                modifier = Modifier.size(24.dp),
                            )
                        }
                        Text(
                            text = if (selectedIncognito) "暂无无痕页面" else "暂无普通页面",
                            color = BrowserColors.TextPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                        )
                        Text(
                            text = if (selectedIncognito) {
                                "无痕页面不保存历史记录和登录状态"
                            } else {
                                "点击下方按钮新建普通页面"
                            },
                            color = BrowserColors.TextSecondary,
                            fontSize = 13.sp,
                        )
                    }
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = 16.dp,
                        bottom = navBarBottom + 96.dp,
                    ),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(displayedTabs, key = { it.id }) { tab ->
                        TabPreviewCard(
                            tab = tab,
                            isActive = tab.id == activeTabId,
                            onSelect = {
                                onSelectTab(tab.id)
                                onDismiss()
                            },
                            onClose = { onCloseTab(tab.id) },
                            modifier = Modifier.animateItem(),
                        )
                    }
                }
            }
        }

        // Clean flat pill button without hardware shadowElevation so overlay fade has zero artifacts
        Surface(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = buttonBottomPadding)
                .height(48.dp)
                .clip(CircleShape)
                .clickable {
                    onNewTab(selectedIncognito)
                    onDismiss()
                },
            shape = CircleShape,
            color = if (selectedIncognito) BrowserColors.IncognitoBg else BrowserColors.TextPrimary,
            shadowElevation = 0.dp,
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 22.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = BrowserIcons.Add,
                    contentDescription = null,
                    tint = BrowserColors.Background,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = if (selectedIncognito) "新建无痕页面" else "新建普通页面",
                    color = BrowserColors.Background,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
        }
    }
}

@Composable
private fun TabModeSwitcher(
    selectedIncognito: Boolean,
    normalCount: Int,
    incognitoCount: Int,
    onSelectMode: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .height(40.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(BrowserColors.SurfaceMuted)
            .border(0.5.dp, BrowserColors.Border, RoundedCornerShape(12.dp))
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        TabModeSegment(
            icon = BrowserIcons.Globe,
            label = "普通页面",
            count = normalCount,
            selected = !selectedIncognito,
            isIncognitoStyle = false,
            onClick = { onSelectMode(false) },
            modifier = Modifier.weight(1f),
        )
        TabModeSegment(
            icon = BrowserIcons.Incognito,
            label = "无痕页面",
            count = incognitoCount,
            selected = selectedIncognito,
            isIncognitoStyle = true,
            onClick = { onSelectMode(true) },
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun TabModeSegment(
    icon: ImageVector,
    label: String,
    count: Int,
    selected: Boolean,
    isIncognitoStyle: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val containerColor = when {
        selected && isIncognitoStyle -> BrowserColors.IncognitoBg
        selected -> BrowserColors.Background
        else -> Color.Transparent
    }
    val contentColor = when {
        selected && isIncognitoStyle -> BrowserColors.IncognitoText
        selected -> BrowserColors.TextPrimary
        else -> BrowserColors.TextSecondary
    }
    val borderStroke = if (selected && !isIncognitoStyle) {
        BorderStroke(0.5.dp, BrowserColors.Border)
    } else {
        null
    }

    Surface(
        modifier = modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(9.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(9.dp),
        color = containerColor,
        border = borderStroke,
        shadowElevation = 0.dp,
    ) {
        Row(
            modifier = Modifier.fillMaxSize(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(14.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = "$label ($count)",
                color = contentColor,
                fontSize = 13.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun TabPreviewCard(
    tab: BrowserTab,
    isActive: Boolean,
    onSelect: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val coroutineScope = rememberCoroutineScope()
    val offsetX = remember(tab.id) { Animatable(0f) }
    var cardWidthPx by remember(tab.id) { mutableFloatStateOf(1f) }
    var isDragging by remember(tab.id) { mutableStateOf(false) }
    var isDismissed by remember(tab.id) { mutableStateOf(false) }

    val isElevated by remember(tab.id) {
        derivedStateOf { isDragging || abs(offsetX.value) > 1f }
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .zIndex(if (isElevated) 1f else 0f)
            .onSizeChanged { size ->
                if (size.width > 0) {
                    cardWidthPx = size.width.toFloat()
                }
            }
            .graphicsLayer {
                val dx = offsetX.value
                val dragProgress = (abs(dx) / (cardWidthPx * 1.15f)).coerceIn(0f, 1f)
                translationX = dx
                alpha = (1f - dragProgress * 0.85f).coerceIn(0.12f, 1f)
            }
            .draggable(
                orientation = Orientation.Horizontal,
                enabled = !isDismissed,
                state = rememberDraggableState { delta ->
                    coroutineScope.launch {
                        offsetX.snapTo(offsetX.value + delta)
                    }
                },
                onDragStarted = {
                    isDragging = true
                },
                onDragStopped = { velocity ->
                    isDragging = false
                    val currentOffset = offsetX.value
                    val dismissThreshold = cardWidthPx * 0.42f
                    // If the user swipes back toward the center, cancel closing and spring back.
                    val isSwipingBack =
                        (currentOffset > 0f && velocity < -300f) ||
                            (currentOffset < 0f && velocity > 300f)
                    val isFlingOut =
                        !isSwipingBack &&
                            abs(velocity) >= 950f &&
                            abs(currentOffset) >= cardWidthPx * 0.16f &&
                            (velocity * currentOffset > 0f)
                    val shouldDismiss =
                        !isSwipingBack && (abs(currentOffset) >= dismissThreshold || isFlingOut)

                    if (shouldDismiss) {
                        isDismissed = true
                        val direction = if (currentOffset >= 0f) 1f else -1f
                        val targetX = direction * (cardWidthPx * 1.85f)
                        coroutineScope.launch {
                            offsetX.animateTo(
                                targetValue = targetX,
                                animationSpec = tween(
                                    durationMillis = 170,
                                    easing = FastOutSlowInEasing,
                                ),
                            )
                            onClose()
                        }
                    } else {
                        coroutineScope.launch {
                            offsetX.animateTo(
                                targetValue = 0f,
                                animationSpec = spring(
                                    dampingRatio = 0.78f,
                                    stiffness = Spring.StiffnessMedium,
                                ),
                            )
                        }
                    }
                },
            )
            .clip(RoundedCornerShape(18.dp))
            .clickable(
                enabled = !isDismissed && !isDragging,
                onClick = {
                    if (abs(offsetX.value) < 6f) {
                        onSelect()
                    }
                },
            ),
        shape = RoundedCornerShape(18.dp),
        color = BrowserColors.Background,
        border = BorderStroke(
            width = if (isActive) 1.6.dp else 1.dp,
            color = if (isActive) BrowserColors.TextPrimary else BrowserColors.Border,
        ),
        shadowElevation = 0.dp,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(38.dp)
                    .padding(start = 10.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (tab.isHomePage) {
                    Icon(
                        imageVector = if (tab.isIncognito) BrowserIcons.Incognito else BrowserIcons.Home,
                        contentDescription = null,
                        tint = if (tab.isIncognito) BrowserColors.TextPrimary else BrowserColors.TextSecondary,
                        modifier = Modifier.size(15.dp),
                    )
                } else {
                    SiteFavicon(
                        url = tab.url,
                        title = tab.displayTitle,
                        iconPath = tab.faviconPath,
                        iconSize = 16.dp,
                        fallbackCircleSize = 16.dp,
                        fallbackFontSize = 9.sp,
                    )
                }
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = tab.displayTitle,
                    color = BrowserColors.TextPrimary,
                    fontSize = 12.sp,
                    fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                IconButton(
                    onClick = onClose,
                    modifier = Modifier.size(28.dp),
                ) {
                    Icon(
                        imageVector = BrowserIcons.Close,
                        contentDescription = "关闭页面",
                        tint = BrowserColors.TextSecondary,
                        modifier = Modifier.size(15.dp),
                    )
                }
            }

            HorizontalDivider(thickness = 0.5.dp, color = BrowserColors.Border)

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(0.84f)
                    .background(BrowserColors.Background),
                contentAlignment = Alignment.Center,
            ) {
                val thumbnail = tab.thumbnail
                if (!tab.isHomePage && thumbnail != null) {
                    Image(
                        bitmap = thumbnail,
                        contentDescription = tab.displayTitle,
                        contentScale = ContentScale.Crop,
                        alignment = Alignment.TopCenter,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else if (tab.isHomePage) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(16.dp),
                    ) {
                        if (tab.isIncognito) {
                            Icon(
                                imageVector = BrowserIcons.Incognito,
                                contentDescription = null,
                                tint = BrowserColors.TextSecondary.copy(alpha = 0.65f),
                                modifier = Modifier.size(22.dp),
                            )
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(0.75f)
                                .height(22.dp)
                                .clip(CircleShape)
                                .background(BrowserColors.SurfaceMuted)
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            repeat(3) {
                                Box(
                                    modifier = Modifier
                                        .size(18.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(BrowserColors.SurfaceMuted)
                                )
                            }
                        }
                    }
                } else {
                    val host = remember(tab.url, tab.displayTitle) {
                        UrlUtils.extractDisplayHost(tab.url).ifBlank { tab.displayTitle }
                    }
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(16.dp),
                    ) {
                        SiteFavicon(
                            url = tab.url,
                            title = tab.displayTitle,
                            iconPath = tab.faviconPath,
                            iconSize = 30.dp,
                            fallbackCircleSize = 30.dp,
                            fallbackFontSize = 13.sp,
                        )
                        Text(
                            text = host,
                            color = BrowserColors.TextSecondary,
                            fontSize = 12.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}
