package com.miouu.browser.web

import android.content.Context
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.webkit.WebView
import kotlin.math.abs

/**
 * WebView subclass that reports:
 * 1. Content scroll deltas and single-finger vertical swipe gestures for auto-hiding the bottom bar.
 * 2. Top-of-page pull-down-to-refresh gestures while suppressing bottom-bar hide gestures during
 *    an active pull-to-refresh drag (including sliding back up to cancel).
 */
internal class ObservableWebView(context: Context) : WebView(context) {
    var onVerticalScrollChanged: ((scrollY: Int, deltaY: Int) -> Unit)? = null
    var onVerticalTouchGesture: ((deltaY: Float) -> Unit)? = null
    var onPullRefreshMove: ((pullDistancePx: Float) -> Unit)? = null
    var onPullRefreshRelease: ((pullDistancePx: Float) -> Unit)? = null
    var onPullRefreshCancel: (() -> Unit)? = null

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
    private val gestureThresholdPx =
        (20f * context.resources.displayMetrics.density).coerceAtLeast(touchSlop * 2f)
    private var activePointerId = MotionEvent.INVALID_POINTER_ID
    private var downX = 0f
    private var downY = 0f
    private var lastTouchX = 0f
    private var lastTouchY = 0f
    private var cumulativeDragX = 0f
    private var cumulativeDragY = 0f
    private var ignoreGesture = false
    private var canStartPullRefresh = false
    private var isPullRefreshing = false
    private var hasSentCancelToSuper = false
    private var pullDistancePx = 0f

    override fun onScrollChanged(l: Int, t: Int, oldl: Int, oldt: Int) {
        super.onScrollChanged(l, t, oldl, oldt)
        if (isPullRefreshing) return
        val deltaY = t - oldt
        if (deltaY != 0) {
            onVerticalScrollChanged?.invoke(t, deltaY)
        }
    }

    override fun onDetachedFromWindow() {
        val wasPulling = isPullRefreshing
        resetTouchTracking()
        if (wasPulling) {
            onPullRefreshCancel?.invoke()
        }
        super.onDetachedFromWindow()
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                activePointerId = ev.getPointerId(0)
                downX = ev.x
                downY = ev.y
                lastTouchX = ev.x
                lastTouchY = ev.y
                cumulativeDragX = 0f
                cumulativeDragY = 0f
                ignoreGesture = false
                canStartPullRefresh = (scrollY <= 1 && !canScrollVertically(-1))
                isPullRefreshing = false
                hasSentCancelToSuper = false
                pullDistancePx = 0f
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                ignoreGesture = true
                canStartPullRefresh = false
                cumulativeDragX = 0f
                cumulativeDragY = 0f
                if (isPullRefreshing) {
                    isPullRefreshing = false
                    pullDistancePx = 0f
                    onPullRefreshCancel?.invoke()
                }
                if (hasSentCancelToSuper) {
                    // 之前已向 super 发送过 ACTION_CANCEL，本次手势周期不再透传后续事件
                    return true
                }
            }

            MotionEvent.ACTION_MOVE -> {
                if (hasSentCancelToSuper && !isPullRefreshing) {
                    return true
                }
                if (!ignoreGesture && ev.pointerCount == 1) {
                    val pointerIndex = ev.findPointerIndex(activePointerId)
                    if (pointerIndex >= 0) {
                        val x = ev.getX(pointerIndex)
                        val y = ev.getY(pointerIndex)
                        val dx = x - lastTouchX
                        val dyDown = y - lastTouchY
                        // Positive dyUp = finger swipes up (上滑页面)
                        val dyUp = -dyDown
                        lastTouchX = x
                        lastTouchY = y

                        if (isPullRefreshing) {
                            pullDistancePx = (pullDistancePx + dyDown).coerceAtLeast(0f)
                            onPullRefreshMove?.invoke(pullDistancePx)
                            return true
                        }

                        if (canStartPullRefresh && onPullRefreshMove != null) {
                            if (scrollY > 1 || canScrollVertically(-1)) {
                                canStartPullRefresh = false
                            } else {
                                val totalDx = x - downX
                                val totalDyDown = y - downY
                                when {
                                    totalDyDown < -touchSlop -> {
                                        canStartPullRefresh = false
                                    }

                                    abs(totalDx) > touchSlop && abs(totalDx) > abs(totalDyDown) * 1.15f -> {
                                        canStartPullRefresh = false
                                    }

                                    totalDyDown > touchSlop * 1.15f && totalDyDown > abs(totalDx) * 1.35f -> {
                                        isPullRefreshing = true
                                        hasSentCancelToSuper = true
                                        pullDistancePx = (totalDyDown - touchSlop).coerceAtLeast(0f)
                                        cumulativeDragX = 0f
                                        cumulativeDragY = 0f

                                        val cancelEvent = MotionEvent.obtain(ev).apply {
                                            action = MotionEvent.ACTION_CANCEL
                                        }
                                        super.dispatchTouchEvent(cancelEvent)
                                        cancelEvent.recycle()

                                        onPullRefreshMove?.invoke(pullDistancePx)
                                        return true
                                    }
                                }
                            }
                        }

                        if ((dyUp > 0f && cumulativeDragY < 0f) || (dyUp < 0f && cumulativeDragY > 0f)) {
                            cumulativeDragX = 0f
                            cumulativeDragY = 0f
                        }
                        cumulativeDragX += dx
                        cumulativeDragY += dyUp

                        val absY = abs(cumulativeDragY)
                        val absX = abs(cumulativeDragX)
                        if (absY >= gestureThresholdPx && absY > absX * 1.15f) {
                            onVerticalTouchGesture?.invoke(cumulativeDragY)
                            cumulativeDragX = 0f
                            cumulativeDragY = 0f
                        }
                    }
                }
            }

            MotionEvent.ACTION_UP -> {
                val wasPulling = isPullRefreshing
                val wasCanceledSuper = hasSentCancelToSuper
                val finalDistance = pullDistancePx
                resetTouchTracking()
                if (wasPulling) {
                    onPullRefreshRelease?.invoke(finalDistance)
                    return true
                }
                if (wasCanceledSuper) {
                    return true
                }
            }

            MotionEvent.ACTION_CANCEL -> {
                val wasPulling = isPullRefreshing
                val wasCanceledSuper = hasSentCancelToSuper
                resetTouchTracking()
                if (wasPulling) {
                    onPullRefreshCancel?.invoke()
                    return true
                }
                if (wasCanceledSuper) {
                    return true
                }
            }
        }
        return super.dispatchTouchEvent(ev)
    }

    private fun resetTouchTracking() {
        activePointerId = MotionEvent.INVALID_POINTER_ID
        cumulativeDragX = 0f
        cumulativeDragY = 0f
        ignoreGesture = false
        canStartPullRefresh = false
        isPullRefreshing = false
        hasSentCancelToSuper = false
        pullDistancePx = 0f
    }
}
