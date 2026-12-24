package com.miouu.browser.web

import android.content.Context
import android.view.ActionMode
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.webkit.WebView
import kotlin.math.abs

/**
 * WebView subclass that reports:
 * 1. Content scroll deltas and single-finger vertical swipe gestures for auto-hiding the bottom bar.
 * 2. Top-of-page pull-down-to-refresh gestures while suppressing bottom-bar hide gestures during
 *    an active pull-to-refresh drag (including sliding back up to cancel).
 *
 * Uses an on-demand `evaluateJavascript` DOM hit-test on `ACTION_DOWN` (when the outer WebView is
 * at the top) to avoid triggering pull-to-refresh when dragging inside a scrolled inner container,
 * `overscroll-behavior-y: contain/none` scope, shadow root, or iframe — without registering any
 * persistent JS bridge or listener, preserving Chromium WebView BFCache eligibility.
 */
internal class ObservableWebView(context: Context) : WebView(context) {
    var onVerticalScrollChanged: ((scrollY: Int, deltaY: Int) -> Unit)? = null
    var onVerticalTouchGesture: ((deltaY: Float) -> Unit)? = null
    var onPullRefreshMove: ((pullDistancePx: Float) -> Unit)? = null
    var onPullRefreshRelease: ((pullDistancePx: Float) -> Unit)? = null
    var onPullRefreshCancel: (() -> Unit)? = null
    var onOpenSelectedUrl: ((url: String) -> Unit)? = null
    var onSearchSelectedText: ((query: String) -> Unit)? = null
    var onSelectionMessage: ((message: String) -> Unit)? = null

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
    private var pullRefreshGate = PullRefreshGate.BLOCKED
    private var touchGestureId = 0
    private var isPullRefreshing = false
    private var hasSentCancelToSuper = false
    private var pullDistancePx = 0f

    private enum class PullRefreshGate {
        BLOCKED,
        PENDING,
        ALLOWED,
    }

    override fun onScrollChanged(l: Int, t: Int, oldl: Int, oldt: Int) {
        super.onScrollChanged(l, t, oldl, oldt)
        if (isPullRefreshing) return
        val deltaY = t - oldt
        if (deltaY != 0) {
            onVerticalScrollChanged?.invoke(t, deltaY)
        }
    }

    override fun startActionMode(callback: ActionMode.Callback?): ActionMode? {
        return super.startActionMode(wrapActionModeCallback(callback))
    }

    override fun startActionMode(callback: ActionMode.Callback?, type: Int): ActionMode? {
        return super.startActionMode(wrapActionModeCallback(callback), type)
    }

    private fun wrapActionModeCallback(callback: ActionMode.Callback?): ActionMode.Callback? {
        val openHandler = onOpenSelectedUrl ?: return callback
        val delegate = callback ?: return null
        return WebTextSelectionActionModeCallback(
            webView = this,
            delegate = delegate,
            onOpenUrl = openHandler,
            onSearchText = { query -> onSearchSelectedText?.invoke(query) },
            onMessage = { msg -> onSelectionMessage?.invoke(msg) },
        )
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
                isPullRefreshing = false
                hasSentCancelToSuper = false
                pullDistancePx = 0f
                val gestureId = ++touchGestureId
                val nativeCanStart =
                    onPullRefreshMove != null && scrollY <= 1 && !canScrollVertically(-1)
                if (!nativeCanStart) {
                    pullRefreshGate = PullRefreshGate.BLOCKED
                } else if (!settings.javaScriptEnabled || width <= 0 || height <= 0) {
                    pullRefreshGate = PullRefreshGate.ALLOWED
                } else {
                    pullRefreshGate = PullRefreshGate.PENDING
                    probeCanPullRefresh(
                        gestureId = gestureId,
                        normX = downX / width.toFloat(),
                        normY = downY / height.toFloat(),
                    )
                }
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                ignoreGesture = true
                touchGestureId++
                pullRefreshGate = PullRefreshGate.BLOCKED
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

                        if (pullRefreshGate != PullRefreshGate.BLOCKED && onPullRefreshMove != null) {
                            if (scrollY > 1 || canScrollVertically(-1)) {
                                pullRefreshGate = PullRefreshGate.BLOCKED
                            } else {
                                val totalDx = x - downX
                                val totalDyDown = y - downY
                                when {
                                    totalDyDown < -touchSlop -> {
                                        pullRefreshGate = PullRefreshGate.BLOCKED
                                    }

                                    abs(totalDx) > touchSlop && abs(totalDx) > abs(totalDyDown) * 1.15f -> {
                                        pullRefreshGate = PullRefreshGate.BLOCKED
                                    }

                                    pullRefreshGate == PullRefreshGate.ALLOWED &&
                                        totalDyDown > touchSlop * 1.15f &&
                                        totalDyDown > abs(totalDx) * 1.35f -> {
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

    private fun probeCanPullRefresh(gestureId: Int, normX: Float, normY: Float) {
        val nx = normX.coerceIn(0f, 0.9999f)
        val ny = normY.coerceIn(0f, 0.9999f)
        val script = buildPullRefreshProbeJs(nx, ny)
        try {
            evaluateJavascript(script) { rawResult ->
                if (gestureId != touchGestureId ||
                    pullRefreshGate != PullRefreshGate.PENDING ||
                    !isAttachedToWindow ||
                    onPullRefreshMove == null
                ) {
                    return@evaluateJavascript
                }
                val allowed = rawResult == "true" &&
                    scrollY <= 1 &&
                    !canScrollVertically(-1)
                pullRefreshGate = if (allowed) {
                    PullRefreshGate.ALLOWED
                } else {
                    PullRefreshGate.BLOCKED
                }
            }
        } catch (_: Throwable) {
            if (gestureId == touchGestureId && pullRefreshGate == PullRefreshGate.PENDING) {
                pullRefreshGate = PullRefreshGate.BLOCKED
            }
        }
    }

    private fun resetTouchTracking() {
        activePointerId = MotionEvent.INVALID_POINTER_ID
        touchGestureId++
        cumulativeDragX = 0f
        cumulativeDragY = 0f
        ignoreGesture = false
        pullRefreshGate = PullRefreshGate.BLOCKED
        isPullRefreshing = false
        hasSentCancelToSuper = false
        pullDistancePx = 0f
    }

    private companion object {
        fun buildPullRefreshProbeJs(normX: Float, normY: Float): String {
            return """
                (function() {
                    try {
                        var vv = window.visualViewport;
                        var vx = vv ? (vv.offsetLeft + $normX * vv.width) : ($normX * window.innerWidth);
                        var vy = vv ? (vv.offsetTop + $normY * vv.height) : ($normY * window.innerHeight);

                        function isOverscrollBlocked(obY) {
                            return obY === 'contain' || obY === 'none';
                        }

                        function checkRoot(win, doc) {
                            if (win.scrollY > 1) return false;
                            var se = doc.scrollingElement;
                            if (se && se.scrollTop > 1) return false;
                            var docEl = doc.documentElement;
                            if (docEl) {
                                if (docEl.scrollTop > 1) return false;
                                var rootCs = win.getComputedStyle(docEl);
                                if (rootCs && isOverscrollBlocked(rootCs.overscrollBehaviorY)) return false;
                            }
                            var body = doc.body;
                            if (body) {
                                if (body.scrollTop > 1) return false;
                                var bodyCs = win.getComputedStyle(body);
                                if (bodyCs && isOverscrollBlocked(bodyCs.overscrollBehaviorY)) return false;
                            }
                            return true;
                        }

                        function checkAncestors(startEl, win) {
                            var cur = startEl;
                            while (cur && cur.nodeType === 1) {
                                var cs = win.getComputedStyle(cur);
                                if (cs) {
                                    var ovY = cs.overflowY;
                                    var isScrollContainer =
                                        ovY === 'auto' || ovY === 'scroll' || ovY === 'overlay';
                                    if (isScrollContainer && cur.scrollHeight > cur.clientHeight + 1) {
                                        if (isOverscrollBlocked(cs.overscrollBehaviorY)) return false;
                                        var isColRev = cs.flexDirection === 'column-reverse';
                                        var canScrollUp = (isColRev && cur.scrollTop <= 0)
                                            ? (-cur.scrollTop + cur.clientHeight < cur.scrollHeight - 1)
                                            : (cur.scrollTop > 1);
                                        if (canScrollUp) return false;
                                    }
                                }
                                var next = cur.assignedSlot || cur.parentElement;
                                if (!next && cur.getRootNode) {
                                    var rn = cur.getRootNode();
                                    if (rn && rn.host) next = rn.host;
                                }
                                cur = next;
                            }
                            return true;
                        }

                        var curDoc = document;
                        var curWin = window;
                        var cx = vx;
                        var cy = vy;
                        for (var depth = 0; depth < 6; depth++) {
                            if (!checkRoot(curWin, curDoc)) return false;
                            var el = curDoc.elementFromPoint(cx, cy);
                            if (!el) return true;
                            var guard = 0;
                            while (el && el.shadowRoot && typeof el.shadowRoot.elementFromPoint === 'function' && guard < 10) {
                                var innerEl = el.shadowRoot.elementFromPoint(cx, cy);
                                if (!innerEl || innerEl === el) break;
                                el = innerEl;
                                guard++;
                            }
                            if (!checkAncestors(el, curWin)) return false;
                            var tag = (el.tagName || '').toUpperCase();
                            if (tag === 'IFRAME' || tag === 'FRAME') {
                                var rect = el.getBoundingClientRect();
                                var subDoc = null;
                                var subWin = null;
                                try {
                                    subDoc = el.contentDocument;
                                    subWin = el.contentWindow;
                                } catch (err) {
                                    subDoc = null;
                                    subWin = null;
                                }
                                if (subDoc && subWin) {
                                    var ow = el.offsetWidth;
                                    var oh = el.offsetHeight;
                                    var sx = (ow > 0 && rect.width > 0) ? (ow / rect.width) : 1;
                                    var sy = (oh > 0 && rect.height > 0) ? (oh / rect.height) : 1;
                                    cx = (cx - rect.left) * sx - (el.clientLeft || 0);
                                    cy = (cy - rect.top) * sy - (el.clientTop || 0);
                                    curDoc = subDoc;
                                    curWin = subWin;
                                    continue;
                                }
                                var vw = (curWin.visualViewport && curWin.visualViewport.width) || curWin.innerWidth || 0;
                                var vh = (curWin.visualViewport && curWin.visualViewport.height) || curWin.innerHeight || 0;
                                if (vw > 0 && vh > 0 && rect.width >= vw * 0.5 && rect.height >= vh * 0.35) {
                                    return false;
                                }
                            }
                            return true;
                        }
                        return true;
                    } catch (e) {
                        return false;
                    }
                })();
            """.trimIndent()
        }
    }
}
