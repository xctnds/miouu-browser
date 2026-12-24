package com.miouu.browser.web

import android.graphics.Rect
import android.view.ActionMode
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.webkit.WebView
import androidx.core.view.get
import androidx.core.view.size
import com.miouu.browser.util.UrlUtils
import org.json.JSONTokener
import java.util.Locale

/**
 * 接管 WebView 选中文本时的浮动 ActionMode 菜单：
 * - 彻底清除系统自带与 TextClassifier 注入的菜单项（避免触发系统外部跳转）；
 * - 检测到网址时优先提供「打开」（直接在主浏览器新标签页打开）；
 * - 普通文本提供「复制」「全选」「搜索」「分享」（输入框内自动保留「剪切」「粘贴」）；
 * - 仅使用一次性 evaluateJavascript 读取选中文本，保持 WebView BFCache 资格。
 */
internal class WebTextSelectionActionModeCallback(
    private val webView: WebView,
    private val delegate: ActionMode.Callback,
    private val onOpenUrl: (String) -> Unit,
    private val onSearchText: (String) -> Unit,
    private val onMessage: (String) -> Unit,
) : ActionMode.Callback2() {

    private var savedCutItem: MenuItem? = null
    private var savedCopyItem: MenuItem? = null
    private var savedPasteItem: MenuItem? = null
    private var savedSelectAllItem: MenuItem? = null

    private var cachedSelectedText: String = ""
    private var detectedUrl: String? = null
    private var lastContentRect: Rect? = null
    private var isDestroyed = false
    private var querySeq = 0

    override fun onCreateActionMode(mode: ActionMode, menu: Menu): Boolean {
        val created = delegate.onCreateActionMode(mode, menu)
        if (!created) return false
        captureOriginalItems(menu)
        rebuildCustomMenu(menu)
        requestSelectionText(mode)
        return true
    }

    override fun onPrepareActionMode(mode: ActionMode, menu: Menu): Boolean {
        delegate.onPrepareActionMode(mode, menu)
        captureOriginalItems(menu)
        rebuildCustomMenu(menu)
        return true
    }

    override fun onGetContentRect(mode: ActionMode?, view: View?, outRect: Rect?) {
        if (delegate is ActionMode.Callback2) {
            delegate.onGetContentRect(mode, view, outRect)
        } else {
            super.onGetContentRect(mode, view, outRect)
        }
        if (mode != null && outRect != null && !outRect.isEmpty) {
            val prev = lastContentRect
            if (prev == null || prev != outRect) {
                lastContentRect = Rect(outRect)
                requestSelectionText(mode)
            }
        }
    }

    override fun onActionItemClicked(mode: ActionMode, item: MenuItem): Boolean {
        return when (item.itemId) {
            MENU_ID_OPEN_URL -> {
                val url = detectedUrl
                if (!url.isNullOrBlank()) {
                    onOpenUrl(url)
                }
                mode.finish()
                true
            }

            MENU_ID_COPY -> {
                val text = cachedSelectedText
                if (text.isNotEmpty()) {
                    WebContextMenuHelper.copyUrlToClipboard(
                        context = webView.context,
                        url = text,
                        label = "Text",
                        successMessage = "已复制",
                        onMessage = onMessage,
                    )
                    mode.finish()
                } else {
                    val origCopy = savedCopyItem
                    if (origCopy != null && runCatching { delegate.onActionItemClicked(mode, origCopy) }.getOrDefault(false)) {
                        // 原始复制已处理并自动结束 ActionMode
                    } else {
                        fetchSelectionOnce { latest ->
                            if (latest.isNotEmpty()) {
                                WebContextMenuHelper.copyUrlToClipboard(
                                    context = webView.context,
                                    url = latest,
                                    label = "Text",
                                    successMessage = "已复制",
                                    onMessage = onMessage,
                                )
                            }
                            if (!isDestroyed) mode.finish()
                        }
                    }
                }
                true
            }

            MENU_ID_CUT -> {
                val origCut = savedCutItem
                if (origCut != null) {
                    runCatching { delegate.onActionItemClicked(mode, origCut) }.getOrDefault(false)
                } else {
                    false
                }
            }

            MENU_ID_PASTE -> {
                val origPaste = savedPasteItem
                if (origPaste != null) {
                    runCatching { delegate.onActionItemClicked(mode, origPaste) }.getOrDefault(false)
                } else {
                    false
                }
            }

            MENU_ID_SELECT_ALL -> {
                val origSelectAll = savedSelectAllItem
                val handled = origSelectAll != null &&
                    runCatching { delegate.onActionItemClicked(mode, origSelectAll) }.getOrDefault(false)
                if (!handled) {
                    runCatching {
                        webView.evaluateJavascript("document.execCommand('selectAll');", null)
                    }
                }
                webView.postDelayed(
                    {
                        if (!isDestroyed) requestSelectionText(mode)
                    },
                    60L,
                )
                true
            }

            MENU_ID_SEARCH -> {
                val text = cachedSelectedText.trim()
                if (text.isNotEmpty()) {
                    onSearchText(text)
                    mode.finish()
                } else {
                    fetchSelectionOnce { latest ->
                        val trimmed = latest.trim()
                        if (trimmed.isNotEmpty()) {
                            onSearchText(trimmed)
                        }
                        if (!isDestroyed) mode.finish()
                    }
                }
                true
            }

            MENU_ID_SHARE -> {
                val text = cachedSelectedText.trim()
                if (text.isNotEmpty()) {
                    WebContextMenuHelper.shareUrl(
                        context = webView.context,
                        url = text,
                        chooserTitle = "分享文本",
                        onMessage = onMessage,
                    )
                    mode.finish()
                } else {
                    fetchSelectionOnce { latest ->
                        val trimmed = latest.trim()
                        if (trimmed.isNotEmpty()) {
                            WebContextMenuHelper.shareUrl(
                                context = webView.context,
                                url = trimmed,
                                chooserTitle = "分享文本",
                                onMessage = onMessage,
                            )
                        }
                        if (!isDestroyed) mode.finish()
                    }
                }
                true
            }

            else -> delegate.onActionItemClicked(mode, item)
        }
    }

    override fun onDestroyActionMode(mode: ActionMode) {
        isDestroyed = true
        querySeq++
        delegate.onDestroyActionMode(mode)
    }

    private fun captureOriginalItems(menu: Menu) {
        var foundCut: MenuItem? = null
        var foundCopy: MenuItem? = null
        var foundPaste: MenuItem? = null
        var foundSelectAll: MenuItem? = null

        for (i in 0 until menu.size) {
            val item = menu[i]
            val id = item.itemId
            if (id in CUSTOM_MENU_IDS) continue

            val entryName = runCatching {
                webView.resources.getResourceEntryName(id).lowercase(Locale.ROOT)
            }.getOrNull().orEmpty()
            val title = item.title?.toString()?.trim()?.lowercase(Locale.ROOT).orEmpty()

            when {
                id == android.R.id.cut ||
                    entryName.endsWith("_cut") ||
                    entryName == "cut" ||
                    title == "剪切" ||
                    title == "cut" -> {
                    if (foundCut == null) foundCut = item
                }

                id == android.R.id.copy ||
                    entryName.endsWith("_copy") ||
                    entryName == "copy" ||
                    title == "复制" ||
                    title == "copy" -> {
                    if (foundCopy == null) foundCopy = item
                }

                id == android.R.id.paste ||
                    entryName.endsWith("_paste") ||
                    entryName == "paste" ||
                    title == "粘贴" ||
                    title == "paste" -> {
                    if (foundPaste == null) foundPaste = item
                }

                id == android.R.id.selectAll ||
                    entryName.contains("select_all") ||
                    entryName == "selectall" ||
                    title == "全选" ||
                    title == "select all" -> {
                    if (foundSelectAll == null) foundSelectAll = item
                }
            }
        }

        if (foundCut != null) savedCutItem = foundCut
        if (foundCopy != null) savedCopyItem = foundCopy
        if (foundPaste != null) savedPasteItem = foundPaste
        if (foundSelectAll != null) savedSelectAllItem = foundSelectAll
    }

    private fun rebuildCustomMenu(menu: Menu) {
        menu.clear()
        var order = 0

        if (!detectedUrl.isNullOrBlank()) {
            menu.add(Menu.NONE, MENU_ID_OPEN_URL, order++, "打开")
                .setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
        }

        menu.add(Menu.NONE, MENU_ID_COPY, order++, "复制")
            .setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)

        if (savedCutItem != null) {
            menu.add(Menu.NONE, MENU_ID_CUT, order++, "剪切")
                .setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
        }

        if (savedPasteItem != null) {
            menu.add(Menu.NONE, MENU_ID_PASTE, order++, "粘贴")
                .setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
        }

        menu.add(Menu.NONE, MENU_ID_SELECT_ALL, order++, "全选")
            .setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)

        if (detectedUrl.isNullOrBlank()) {
            menu.add(Menu.NONE, MENU_ID_SEARCH, order++, "搜索")
                .setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
        }

        menu.add(Menu.NONE, MENU_ID_SHARE, order, "分享")
            .setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
    }

    private fun requestSelectionText(mode: ActionMode) {
        val seq = ++querySeq
        fetchSelectionOnce { text ->
            if (isDestroyed || seq != querySeq) return@fetchSelectionOnce
            val nextUrl = UrlUtils.extractUrlFromSelectedText(text)
            val urlChanged = nextUrl != detectedUrl
            cachedSelectedText = text
            detectedUrl = nextUrl
            if (urlChanged) {
                runCatching { mode.invalidate() }
            }
        }
    }

    private fun fetchSelectionOnce(onResult: (String) -> Unit) {
        runCatching {
            webView.evaluateJavascript(GET_SELECTED_TEXT_JS) { raw ->
                val text = decodeJsString(raw)
                onResult(text)
            }
        }.onFailure {
            onResult("")
        }
    }

    private fun decodeJsString(raw: String?): String {
        if (raw.isNullOrBlank() || raw == "null") return ""
        return runCatching {
            val parsed = JSONTokener(raw).nextValue()
            parsed as? String ?: ""
        }.getOrDefault("")
    }

    companion object {
        private const val MENU_ID_OPEN_URL = 0x7101
        private const val MENU_ID_COPY = 0x7102
        private const val MENU_ID_CUT = 0x7103
        private const val MENU_ID_PASTE = 0x7104
        private const val MENU_ID_SELECT_ALL = 0x7105
        private const val MENU_ID_SEARCH = 0x7106
        private const val MENU_ID_SHARE = 0x7107

        private val CUSTOM_MENU_IDS = setOf(
            MENU_ID_OPEN_URL,
            MENU_ID_COPY,
            MENU_ID_CUT,
            MENU_ID_PASTE,
            MENU_ID_SELECT_ALL,
            MENU_ID_SEARCH,
            MENU_ID_SHARE,
        )

        private val GET_SELECTED_TEXT_JS = """
            (function() {
                try {
                    var active = document.activeElement;
                    if (active && (active.tagName === 'INPUT' || active.tagName === 'TEXTAREA')) {
                        var s = active.selectionStart;
                        var e = active.selectionEnd;
                        if (typeof s === 'number' && typeof e === 'number' && e > s) {
                            return active.value.substring(s, e);
                        }
                    }
                    var sel = window.getSelection();
                    if (sel && sel.toString()) return sel.toString();
                    var frames = document.querySelectorAll('iframe');
                    for (var i = 0; i < frames.length; i++) {
                        try {
                            var subWin = frames[i].contentWindow;
                            var subSel = subWin && subWin.getSelection ? subWin.getSelection() : null;
                            if (subSel && subSel.toString()) return subSel.toString();
                        } catch (err) {}
                    }
                    return '';
                } catch (err) {
                    return '';
                }
            })();
        """.trimIndent()
    }
}
