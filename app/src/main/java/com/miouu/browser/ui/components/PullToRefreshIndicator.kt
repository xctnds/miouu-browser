package com.miouu.browser.ui.components

import android.view.HapticFeedbackConstants
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import com.miouu.browser.ui.theme.BrowserColors
import com.miouu.browser.ui.theme.BrowserIcons
import kotlin.math.ln

/**
 * 极简下拉刷新指示器：从地址栏正下方滑出，超过阈值震动高亮，松手刷新，反向滑回则平滑取消。
 */
@Composable
fun PullToRefreshIndicator(
    pullDistancePx: Float,
    thresholdPx: Float,
    isDragging: Boolean,
    triggerEpoch: Int,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val view = LocalView.current

    val safeThreshold = thresholdPx.coerceAtLeast(1f)
    val rawProgress = (pullDistancePx / safeThreshold).coerceAtLeast(0f)
    val dampedProgress = if (rawProgress <= 1f) {
        rawProgress
    } else {
        (1f + ln(1f + (rawProgress - 1f)) * 0.45f).coerceAtMost(1.45f)
    }
    val isReadyToRefresh = isDragging && rawProgress >= 1f

    val visualProgress = remember { Animatable(0f) }
    val spinRotation = remember { Animatable(0f) }
    var isSpinningOut by remember { mutableStateOf(false) }
    var wasReadyHaptic by remember { mutableStateOf(false) }
    var handledTriggerEpoch by remember { mutableIntStateOf(triggerEpoch) }

    LaunchedEffect(isReadyToRefresh, isDragging) {
        if (isReadyToRefresh && !wasReadyHaptic) {
            wasReadyHaptic = true
            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        } else if (!isDragging || rawProgress < 0.92f) {
            wasReadyHaptic = false
        }
    }

    LaunchedEffect(triggerEpoch) {
        if (triggerEpoch > handledTriggerEpoch) {
            handledTriggerEpoch = triggerEpoch
            isSpinningOut = true
            val startProgress = visualProgress.value.coerceAtLeast(0.85f)
            visualProgress.animateTo(
                targetValue = startProgress.coerceAtMost(0.95f),
                animationSpec = tween(durationMillis = 80, easing = FastOutSlowInEasing),
            )
            spinRotation.snapTo(0f)
            spinRotation.animateTo(
                targetValue = 360f,
                animationSpec = tween(durationMillis = 260, easing = LinearEasing),
            )
            visualProgress.animateTo(
                targetValue = 0f,
                animationSpec = tween(durationMillis = 170, easing = FastOutSlowInEasing),
            )
            spinRotation.snapTo(0f)
            isSpinningOut = false
        }
    }

    LaunchedEffect(isDragging, dampedProgress) {
        if (isDragging) {
            isSpinningOut = false
            spinRotation.snapTo(0f)
            visualProgress.snapTo(dampedProgress)
        } else if (!isSpinningOut && triggerEpoch == handledTriggerEpoch) {
            visualProgress.animateTo(
                targetValue = 0f,
                animationSpec = spring(
                    dampingRatio = 0.85f,
                    stiffness = Spring.StiffnessMediumLow,
                ),
            )
        }
    }

    val isVisible by remember(isDragging, isSpinningOut) {
        derivedStateOf { visualProgress.value > 0.01f || isDragging || isSpinningOut }
    }
    if (!isVisible) return

    val highlighted = isReadyToRefresh || isSpinningOut || triggerEpoch > handledTriggerEpoch
    val iconTint by animateColorAsState(
        targetValue = if (highlighted) BrowserColors.TextPrimary else BrowserColors.TextSecondary,
        animationSpec = tween(durationMillis = 130),
        label = "ptr_icon_tint",
    )

    val hiddenYOffsetPx = with(density) { -42.dp.toPx() }
    val activeTravelPx = with(density) { 58.dp.toPx() }
    val extraTravelPx = with(density) { 44.dp.toPx() }

    Surface(
        modifier = modifier
            .size(38.dp)
            .graphicsLayer {
                val p = visualProgress.value
                translationY = if (p <= 1f) {
                    hiddenYOffsetPx + activeTravelPx * p
                } else {
                    hiddenYOffsetPx + activeTravelPx + extraTravelPx * (p - 1f)
                }
                val scale = (0.76f + p.coerceAtMost(1.1f) * 0.24f).coerceIn(0.76f, 1.05f)
                scaleX = scale
                scaleY = scale
                alpha = (p * 2.4f).coerceIn(0f, 1f)
            },
        shape = CircleShape,
        color = BrowserColors.Background,
        border = BorderStroke(1.dp, BrowserColors.Border),
        shadowElevation = 3.dp,
    ) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = BrowserIcons.Refresh,
                contentDescription = "下拉刷新",
                tint = iconTint,
                modifier = Modifier
                    .size(18.dp)
                    .graphicsLayer {
                        rotationZ = (visualProgress.value * 220f) + spinRotation.value
                    },
            )
        }
    }
}
