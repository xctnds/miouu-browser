package com.miouu.browser.web

import android.content.Context
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.webkit.WebView
import kotlin.math.abs

/**
 * WebView subclass that reports both content scroll deltas and raw single-finger vertical
 * swipe gestures so the bottom navigation bar can auto-hide even on non-scrollable pages.
 */
internal class ObservableWebView(context: Context) : WebView(context) {
    var onVerticalScrollChanged: ((scrollY: Int, deltaY: Int) -> Unit)? = null
    var onVerticalTouchGesture: ((deltaY: Float) -> Unit)? = null

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
    private val gestureThresholdPx =
        (20f * context.resources.displayMetrics.density).coerceAtLeast(touchSlop * 2f)
    private var activePointerId = MotionEvent.INVALID_POINTER_ID
    private var lastTouchX = 0f
    private var lastTouchY = 0f
    private var cumulativeDragX = 0f
    private var cumulativeDragY = 0f
    private var ignoreGesture = false

    override fun onScrollChanged(l: Int, t: Int, oldl: Int, oldt: Int) {
        super.onScrollChanged(l, t, oldl, oldt)
        val deltaY = t - oldt
        if (deltaY != 0) {
            onVerticalScrollChanged?.invoke(t, deltaY)
        }
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                activePointerId = ev.getPointerId(0)
                lastTouchX = ev.x
                lastTouchY = ev.y
                cumulativeDragX = 0f
                cumulativeDragY = 0f
                ignoreGesture = false
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                ignoreGesture = true
                cumulativeDragX = 0f
                cumulativeDragY = 0f
            }

            MotionEvent.ACTION_MOVE -> {
                if (!ignoreGesture && (ev.pointerCount == 1)) {
                    val pointerIndex = ev.findPointerIndex(activePointerId)
                    if (pointerIndex >= 0) {
                        val x = ev.getX(pointerIndex)
                        val y = ev.getY(pointerIndex)
                        val dx = x - lastTouchX
                        // Positive dy = finger swipes up (上滑页面)
                        val dy = lastTouchY - y
                        lastTouchX = x
                        lastTouchY = y

                        if ((dy > 0f && cumulativeDragY < 0f) || (dy < 0f && cumulativeDragY > 0f)) {
                            cumulativeDragX = 0f
                            cumulativeDragY = 0f
                        }
                        cumulativeDragX += dx
                        cumulativeDragY += dy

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

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                activePointerId = MotionEvent.INVALID_POINTER_ID
                cumulativeDragX = 0f
                cumulativeDragY = 0f
                ignoreGesture = false
            }
        }
        return super.dispatchTouchEvent(ev)
    }
}
