package com.miouu.browser.ui.home

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector2D
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridItemInfo
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.miouu.browser.R
import com.miouu.browser.data.rememberAddressSuggestions
import com.miouu.browser.model.Bookmark
import com.miouu.browser.model.HistoryItem
import com.miouu.browser.model.SearchEngine
import com.miouu.browser.ui.components.AddressSuggestionList
import com.miouu.browser.ui.components.BookmarkEditorDialog
import com.miouu.browser.ui.components.SiteFavicon
import com.miouu.browser.ui.theme.BrowserColors
import com.miouu.browser.ui.theme.BrowserIcons
import com.miouu.browser.ui.theme.BrowserTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.coroutines.cancellation.CancellationException

private const val HOME_HEADER_KEY = "home_header"
private const val ADD_BOOKMARK_KEY = "add_bookmark_card"
private const val HEADER_ITEM_COUNT = 1
private val HOME_GRID_HORIZONTAL_PADDING = 20.dp

@Composable
fun HomeScreen(
    searchEngine: SearchEngine,
    bookmarks: List<Bookmark>,
    isIncognito: Boolean,
    onSelectSearchEngine: (SearchEngine) -> Unit,
    onSubmitQuery: (String) -> Unit,
    onOpenBookmark: (Bookmark) -> Unit,
    onAddBookmark: (title: String, url: String) -> Unit,
    onUpdateBookmark: (bookmarkId: String, title: String, url: String) -> Unit,
    onDeleteBookmark: (Bookmark) -> Unit,
    onReorderBookmarks: (orderedIds: List<String>) -> Unit = {},
    history: List<HistoryItem> = emptyList(),
    isTraditionalBottomBar: Boolean = false,
    modifier: Modifier = Modifier,
) {
    var queryValue by remember { mutableStateOf(TextFieldValue("")) }
    var showSuggestions by remember { mutableStateOf(false) }
    var showAddDialog by remember { mutableStateOf(false) }
    var isEditingBookmarks by remember { mutableStateOf(false) }
    var bookmarkBeingEdited by remember { mutableStateOf<Bookmark?>(null) }

    val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val bottomContentPadding = if (isTraditionalBottomBar) 24.dp else navBarBottom + 108.dp
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val gridState = rememberLazyGridState()
    val dragState = rememberBookmarkGridDragState(
        gridState = gridState,
        bookmarks = bookmarks,
        horizontalPaddingPx = with(density) { HOME_GRID_HORIZONTAL_PADDING.toPx() },
        haptic = haptic,
        onReorderCommit = onReorderBookmarks,
    )

    val statusBarTopPx = with(density) { statusBarTop.toPx() }
    val bottomScrollInsetPx = with(density) { bottomContentPadding.toPx() }

    val suggestions = rememberAddressSuggestions(
        query = queryValue.text,
        searchEngine = searchEngine,
        bookmarks = bookmarks,
        history = history,
        enabled = showSuggestions && queryValue.text.isNotBlank(),
        maxTotal = 6,
    )

    LaunchedEffect(bookmarks, dragState.draggingId) {
        if (dragState.draggingId == null) {
            dragState.syncBookmarks(bookmarks)
        }
    }

    LaunchedEffect(bookmarks.isEmpty()) {
        if (bookmarks.isEmpty()) {
            isEditingBookmarks = false
        }
    }

    LaunchedEffect(isEditingBookmarks) {
        if (!isEditingBookmarks) {
            dragState.cancelDrag()
        }
    }

    LaunchedEffect(dragState.draggingId) {
        if (dragState.draggingId == null) return@LaunchedEffect
        val edgeThresholdPx = with(density) { 88.dp.toPx() }
        val maxStepPx = with(density) { 14.dp.toPx() }
        while (dragState.draggingId != null) {
            val scrollDelta = withFrameNanos {
                val y = dragState.pointerPosition.y
                val viewportHeight = gridState.layoutInfo.viewportSize.height.toFloat()
                if (viewportHeight <= 0f) {
                    0f
                } else {
                    val topEdge = statusBarTopPx + edgeThresholdPx
                    val bottomEdge = viewportHeight - bottomScrollInsetPx - edgeThresholdPx
                    when {
                        y < topEdge && gridState.canScrollBackward -> {
                            val ratio = ((topEdge - y) / edgeThresholdPx).coerceIn(0f, 1f)
                            -maxStepPx * (0.25f + 0.75f * ratio)
                        }

                        y > bottomEdge && gridState.canScrollForward -> {
                            val ratio = ((y - bottomEdge) / edgeThresholdPx).coerceIn(0f, 1f)
                            maxStepPx * (0.25f + 0.75f * ratio)
                        }

                        else -> 0f
                    }
                }
            }
            if (scrollDelta != 0f) {
                val consumed = gridState.scrollBy(scrollDelta)
                if (consumed != 0f) {
                    dragState.checkSwapAtCurrentPointer()
                }
            }
        }
    }

    val canDismissSuggestions = showSuggestions && suggestions.isNotEmpty()

    BackHandler(enabled = isEditingBookmarks || canDismissSuggestions) {
        if (isEditingBookmarks) {
            dragState.cancelDrag()
            isEditingBookmarks = false
        } else {
            showSuggestions = false
            focusManager.clearFocus()
            keyboardController?.hide()
        }
    }

    fun submitRaw(rawInput: String) {
        val trimmed = rawInput.trim()
        if (trimmed.isNotEmpty()) {
            dragState.cancelDrag()
            isEditingBookmarks = false
            showSuggestions = false
            focusManager.clearFocus()
            keyboardController?.hide()
            onSubmitQuery(trimmed)
            queryValue = TextFieldValue("")
        }
    }

    fun submit() {
        submitRaw(queryValue.text)
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(BrowserColors.Background)
            .clickable(
                enabled = (isEditingBookmarks && dragState.draggingId == null) || canDismissSuggestions,
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) {
                dragState.cancelDrag()
                isEditingBookmarks = false
                showSuggestions = false
                focusManager.clearFocus()
                keyboardController?.hide()
            }
            .imePadding()
    ) {
        LazyVerticalGrid(
            state = gridState,
            userScrollEnabled = dragState.draggingId == null,
            columns = GridCells.Fixed(4),
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(isEditingBookmarks) {
                    if (!isEditingBookmarks) return@pointerInput
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        if (!dragState.canStartDragAt(down.position)) return@awaitEachGesture
                        val longPress = awaitLongPressOrCancellation(down.id) ?: return@awaitEachGesture
                        if (!dragState.startDrag(longPress.position)) return@awaitEachGesture

                        var activePointerId = longPress.id
                        try {
                            while (true) {
                                // 在 Initial 阶段拦截事件，避免纵向拖动被网格滚动或子组件点击抢占
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                val change = event.changes.firstOrNull { it.id == activePointerId }
                                    ?: event.changes.firstOrNull()
                                    ?: break
                                activePointerId = change.id
                                if (change.changedToUpIgnoreConsumed() || !change.pressed) {
                                    change.consume()
                                    dragState.finishDrag()
                                    break
                                }
                                change.consume()
                                dragState.onDragMove(change.position)
                            }
                        } catch (e: CancellationException) {
                            dragState.cancelDrag()
                            throw e
                        }
                    }
                },
            contentPadding = PaddingValues(
                start = HOME_GRID_HORIZONTAL_PADDING,
                end = HOME_GRID_HORIZONTAL_PADDING,
                top = statusBarTop,
                bottom = bottomContentPadding,
            ),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item(key = HOME_HEADER_KEY, span = { GridItemSpan(maxLineSpan) }) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    // Keep the search bar at the same vertical position (118.dp below status bar)
                    // and center either the brand logo or the incognito pill in this space.
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(118.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        androidx.compose.animation.AnimatedVisibility(
                            visible = !isIncognito,
                            enter = fadeIn(tween(180)),
                            exit = fadeOut(tween(140)),
                            modifier = Modifier.align(Alignment.Center),
                        ) {
                            Image(
                                painter = painterResource(id = R.drawable.logo_miouu),
                                contentDescription = "Miouu",
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.height(40.dp),
                            )
                        }

                        androidx.compose.animation.AnimatedVisibility(
                            visible = isIncognito,
                            enter = fadeIn(tween(180)),
                            exit = fadeOut(tween(140)),
                            modifier = Modifier.align(Alignment.Center),
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = BrowserColors.IncognitoBg,
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(
                                        imageVector = BrowserIcons.Incognito,
                                        contentDescription = null,
                                        tint = BrowserColors.IncognitoText,
                                        modifier = Modifier.size(14.dp),
                                    )
                                    Text(
                                        text = "无痕模式",
                                        color = BrowserColors.IncognitoText,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium,
                                    )
                                }
                            }
                        }
                    }

                    HomeSearchBar(
                        queryValue = queryValue,
                        onQueryValueChange = { newValue ->
                            if (isEditingBookmarks) isEditingBookmarks = false
                            queryValue = newValue
                            showSuggestions = newValue.text.isNotBlank()
                        },
                        onFocusChanged = { focused ->
                            if (focused && queryValue.text.isNotBlank()) {
                                showSuggestions = true
                            }
                        },
                        searchEngine = searchEngine,
                        onSelectSearchEngine = onSelectSearchEngine,
                        onSubmit = ::submit,
                    )

                    androidx.compose.animation.AnimatedVisibility(
                        visible = showSuggestions && suggestions.isNotEmpty(),
                        enter = fadeIn(tween(140)),
                        exit = fadeOut(tween(100)),
                    ) {
                        AddressSuggestionList(
                            suggestions = suggestions,
                            query = queryValue.text,
                            isCardStyle = true,
                            onSuggestionClick = { suggestion ->
                                submitRaw(suggestion.submitValue)
                            },
                            onFillClick = { fillText ->
                                queryValue = TextFieldValue(
                                    text = fillText,
                                    selection = TextRange(fillText.length),
                                )
                                showSuggestions = true
                            },
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }

                    Spacer(modifier = Modifier.height(32.dp))

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 2.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = "书签",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                color = BrowserColors.TextSecondary,
                            )
                            if (isEditingBookmarks) {
                                Text(
                                    text = "点击编辑 · 长按图标拖动排序",
                                    fontSize = 11.sp,
                                    color = BrowserColors.TextSecondary.copy(alpha = 0.75f),
                                )
                            }
                        }
                        if (isEditingBookmarks) {
                            Surface(
                                shape = CircleShape,
                                color = BrowserColors.TextPrimary,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .clickable {
                                        dragState.cancelDrag()
                                        isEditingBookmarks = false
                                    },
                            ) {
                                Text(
                                    text = "完成",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = BrowserColors.Background,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                                )
                            }
                        } else {
                            Text(
                                text = "长按书签编辑、排序或删除",
                                fontSize = 11.sp,
                                color = BrowserColors.TextSecondary.copy(alpha = 0.75f),
                            )
                        }
                    }
                }
            }

            itemsIndexed(dragState.workingBookmarks, key = { _, item -> item.id }) { index, bookmark ->
                val isDragging = dragState.draggingId == bookmark.id
                val isDropping = !isDragging && dragState.droppingId == bookmark.id
                val tileModifier = when {
                    isDragging -> Modifier
                        .zIndex(1f)
                        .graphicsLayer {
                            val offset = dragState.currentVisualOffset(bookmark.id)
                            translationX = offset.x
                            translationY = offset.y
                        }

                    isDropping -> Modifier
                        .zIndex(0.5f)
                        .graphicsLayer {
                            val offset = dragState.dropAnim?.value ?: Offset.Zero
                            translationX = offset.x
                            translationY = offset.y
                        }

                    else -> Modifier
                        .zIndex(0f)
                        .animateItem(
                            fadeInSpec = null,
                            placementSpec = spring(
                                stiffness = Spring.StiffnessMediumLow,
                                visibilityThreshold = IntOffset.VisibilityThreshold,
                            ),
                            fadeOutSpec = null,
                        )
                }

                BookmarkTile(
                    bookmark = bookmark,
                    index = index,
                    isEditMode = isEditingBookmarks,
                    isDragging = isDragging,
                    modifier = tileModifier,
                    onClick = { onOpenBookmark(bookmark) },
                    onLongClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        isEditingBookmarks = true
                    },
                    onEditClick = {
                        if (dragState.draggingId == null) {
                            bookmarkBeingEdited = bookmark
                        }
                    },
                    onDeleteClick = {
                        if (dragState.draggingId == null) {
                            onDeleteBookmark(bookmark)
                        }
                    },
                )
            }

            if (!isEditingBookmarks) {
                item(key = ADD_BOOKMARK_KEY) {
                    AddBookmarkTile(
                        onClick = { showAddDialog = true }
                    )
                }
            }
        }
    }

    if (showAddDialog) {
        BookmarkEditorDialog(
            dialogTitle = "添加书签",
            onDismiss = { showAddDialog = false },
            onConfirm = { title, url ->
                onAddBookmark(title, url)
                showAddDialog = false
            },
        )
    }

    bookmarkBeingEdited?.let { target ->
        BookmarkEditorDialog(
            dialogTitle = "编辑书签",
            initialTitle = target.title,
            initialUrl = target.url,
            onDismiss = { bookmarkBeingEdited = null },
            onConfirm = { title, url ->
                onUpdateBookmark(target.id, title, url)
                bookmarkBeingEdited = null
            },
        )
    }
}

@Composable
private fun HomeSearchBar(
    queryValue: TextFieldValue,
    onQueryValueChange: (TextFieldValue) -> Unit,
    onFocusChanged: (Boolean) -> Unit,
    searchEngine: SearchEngine,
    onSelectSearchEngine: (SearchEngine) -> Unit,
    onSubmit: () -> Unit,
) {
    var engineMenuExpanded by remember { mutableStateOf(false) }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .height(54.dp),
        shape = RoundedCornerShape(28.dp),
        color = BrowserColors.SurfaceMuted,
        border = BorderStroke(1.dp, BrowserColors.Border),
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 8.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box {
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable { engineMenuExpanded = true }
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SearchEngineBadge(engine = searchEngine, sizeDp = 28)
                    Spacer(modifier = Modifier.width(2.dp))
                    Icon(
                        imageVector = BrowserIcons.ChevronDown,
                        contentDescription = "切换搜索引擎",
                        tint = BrowserColors.TextSecondary,
                        modifier = Modifier.size(15.dp),
                    )
                }

                DropdownMenu(
                    expanded = engineMenuExpanded,
                    onDismissRequest = { engineMenuExpanded = false },
                    containerColor = BrowserColors.Background,
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, BrowserColors.Border),
                    shadowElevation = 4.dp,
                ) {
                    SearchEngine.entries.forEach { engine ->
                        val isSelected = engine == searchEngine
                        DropdownMenuItem(
                            text = {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    SearchEngineBadge(engine = engine, sizeDp = 24)
                                    Text(
                                        text = engine.displayName,
                                        color = BrowserColors.TextPrimary,
                                        fontSize = 14.sp,
                                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                    )
                                }
                            },
                            trailingIcon = if (isSelected) {
                                {
                                    Icon(
                                        imageVector = BrowserIcons.Check,
                                        contentDescription = null,
                                        tint = BrowserColors.TextPrimary,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            } else {
                                null
                            },
                            onClick = {
                                onSelectSearchEngine(engine)
                                engineMenuExpanded = false
                            },
                        )
                    }
                }
            }

            Box(
                modifier = Modifier
                    .width(1.dp)
                    .height(20.dp)
                    .background(BrowserColors.Border)
            )

            Spacer(modifier = Modifier.width(12.dp))

            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (queryValue.text.isEmpty()) {
                    Text(
                        text = "搜索或输入网址 · ${searchEngine.displayName}",
                        color = BrowserColors.TextSecondary,
                        fontSize = 15.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                BasicTextField(
                    value = queryValue,
                    onValueChange = onQueryValueChange,
                    singleLine = true,
                    textStyle = TextStyle(
                        color = BrowserColors.TextPrimary,
                        fontSize = 15.sp,
                    ),
                    cursorBrush = SolidColor(BrowserColors.TextPrimary),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Go,
                    ),
                    keyboardActions = KeyboardActions(
                        onGo = { onSubmit() },
                        onSearch = { onSubmit() },
                        onDone = { onSubmit() },
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .onFocusChanged { onFocusChanged(it.isFocused) },
                )
            }

            AnimatedVisibility(
                visible = queryValue.text.isNotEmpty(),
                enter = fadeIn(tween(140)),
                exit = fadeOut(tween(100)),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = { onQueryValueChange(TextFieldValue("")) },
                        modifier = Modifier.size(34.dp),
                    ) {
                        Icon(
                            imageVector = BrowserIcons.Close,
                            contentDescription = "清空",
                            tint = BrowserColors.TextSecondary,
                            modifier = Modifier.size(17.dp),
                        )
                    }
                    IconButton(
                        onClick = onSubmit,
                        modifier = Modifier.size(36.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .background(BrowserColors.TextPrimary),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = BrowserIcons.ArrowForward,
                                contentDescription = "前往",
                                tint = BrowserColors.Background,
                                modifier = Modifier.size(15.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchEngineBadge(
    engine: SearchEngine,
    sizeDp: Int,
) {
    Box(
        modifier = Modifier.size(sizeDp.dp),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            painter = painterResource(id = engine.iconRes),
            contentDescription = engine.displayName,
            contentScale = ContentScale.Fit,
            modifier = Modifier.size((sizeDp * 0.86f).dp),
        )
    }
}

private class BookmarkGridDragState(
    private val gridState: LazyGridState,
    initialBookmarks: List<Bookmark>,
    private val horizontalPaddingPx: Float,
    private val haptic: HapticFeedback,
    private val scope: CoroutineScope,
    private val latestBookmarks: () -> List<Bookmark>,
    private val onReorderCommit: (orderedIds: List<String>) -> Unit,
) {
    var workingBookmarks by mutableStateOf(initialBookmarks)
        private set
    var draggingId by mutableStateOf<String?>(null)
        private set
    var pointerPosition by mutableStateOf(Offset.Zero)
        private set
    var droppingId by mutableStateOf<String?>(null)
        private set
    var dropAnim by mutableStateOf<Animatable<Offset, AnimationVector2D>?>(null)
        private set

    private var grabOffsetInItem: Offset = Offset.Zero
    private var draggedItemSize: IntSize = IntSize.Zero
    private var dropJob: Job? = null

    fun syncBookmarks(latest: List<Bookmark>) {
        if (workingBookmarks != latest) {
            workingBookmarks = latest
        }
    }

    fun canStartDragAt(positionInGrid: Offset): Boolean {
        return findBookmarkItemAt(positionInGrid) != null
    }

    fun startDrag(positionInGrid: Offset): Boolean {
        val target = findBookmarkItemAt(positionInGrid) ?: return false
        val id = target.key as? String ?: return false

        dropJob?.cancel()
        dropJob = null
        dropAnim = null
        droppingId = null

        val contentPos = toContentPosition(positionInGrid)
        grabOffsetInItem = Offset(
            x = contentPos.x - target.offset.x,
            y = contentPos.y - target.offset.y,
        )
        draggedItemSize = target.size
        pointerPosition = positionInGrid
        draggingId = id
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        return true
    }

    fun onDragMove(positionInGrid: Offset) {
        if (draggingId == null) return
        pointerPosition = positionInGrid
        checkSwapAtCurrentPointer()
    }

    fun currentVisualOffset(bookmarkId: String): Offset {
        if (draggingId != bookmarkId) return Offset.Zero
        val itemInfo = gridState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == bookmarkId }
            ?: return Offset.Zero
        val contentPos = toContentPosition(pointerPosition)
        val desiredTopLeftX = contentPos.x - grabOffsetInItem.x
        val desiredTopLeftY = contentPos.y - grabOffsetInItem.y
        return Offset(
            x = desiredTopLeftX - itemInfo.offset.x,
            y = desiredTopLeftY - itemInfo.offset.y,
        )
    }

    fun checkSwapAtCurrentPointer() {
        val activeId = draggingId ?: return
        val layoutInfo = gridState.layoutInfo
        val draggedItem = layoutInfo.visibleItemsInfo.firstOrNull { it.key == activeId } ?: return
        val draggedListIndex = draggedItem.index - HEADER_ITEM_COUNT
        // 布局索引与内存列表尚未同步时跳过，避免高刷屏同帧多次 move 触发反向抖动
        if (workingBookmarks.getOrNull(draggedListIndex)?.id != activeId) return

        val contentPos = toContentPosition(pointerPosition)
        val centerX = (contentPos.x - grabOffsetInItem.x) + draggedItemSize.width / 2f
        val centerY = (contentPos.y - grabOffsetInItem.y) + draggedItemSize.height / 2f

        val bookmarkIdSet = workingBookmarks.mapTo(HashSet(workingBookmarks.size)) { it.id }
        val targetItem = layoutInfo.visibleItemsInfo.firstOrNull { item ->
            val key = item.key
            key != activeId &&
                key in bookmarkIdSet &&
                centerX >= item.offset.x &&
                centerX <= item.offset.x + item.size.width &&
                centerY >= item.offset.y &&
                centerY <= item.offset.y + item.size.height
        }

        val toIndex = if (targetItem != null) {
            val candidateIndex = targetItem.index - HEADER_ITEM_COUNT
            if (workingBookmarks.getOrNull(candidateIndex)?.id == targetItem.key) {
                candidateIndex
            } else {
                return
            }
        } else {
            val lastBookmarkId = workingBookmarks.lastOrNull()?.id
            val lastBookmarkItem = lastBookmarkId?.let { id ->
                layoutInfo.visibleItemsInfo.firstOrNull { it.key == id }
            }
            val inTrailingEmptySlot = lastBookmarkItem != null &&
                centerY >= lastBookmarkItem.offset.y &&
                centerY <= lastBookmarkItem.offset.y + lastBookmarkItem.size.height &&
                centerX > lastBookmarkItem.offset.x + lastBookmarkItem.size.width
            if (inTrailingEmptySlot && draggedListIndex != workingBookmarks.lastIndex) {
                workingBookmarks.lastIndex
            } else {
                return
            }
        }

        if (toIndex != draggedListIndex) {
            val mutable = workingBookmarks.toMutableList()
            val moved = mutable.removeAt(draggedListIndex)
            mutable.add(toIndex, moved)
            workingBookmarks = mutable
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
    }

    fun finishDrag() {
        val activeId = draggingId ?: return
        val remainingOffset = currentVisualOffset(activeId)
        val finalOrderedIds = workingBookmarks.map { it.id }
        val changed = finalOrderedIds != latestBookmarks().map { it.id }

        dropJob?.cancel()
        if (remainingOffset.getDistanceSquared() > 0.25f) {
            val anim = Animatable(remainingOffset, Offset.VectorConverter)
            droppingId = activeId
            dropAnim = anim
            dropJob = scope.launch {
                try {
                    anim.animateTo(
                        targetValue = Offset.Zero,
                        animationSpec = spring(
                            dampingRatio = Spring.DampingRatioNoBouncy,
                            stiffness = Spring.StiffnessMedium,
                        ),
                    )
                } finally {
                    if (dropAnim === anim) {
                        dropAnim = null
                        droppingId = null
                    }
                }
            }
        } else {
            dropAnim = null
            droppingId = null
        }

        // 先提交新顺序再清空 draggingId，避免界面短暂闪回旧顺序
        if (changed) {
            onReorderCommit(finalOrderedIds)
        }
        draggingId = null
        grabOffsetInItem = Offset.Zero
        draggedItemSize = IntSize.Zero
    }

    fun cancelDrag() {
        dropJob?.cancel()
        dropJob = null
        dropAnim = null
        droppingId = null
        draggingId = null
        grabOffsetInItem = Offset.Zero
        draggedItemSize = IntSize.Zero
        workingBookmarks = latestBookmarks()
    }

    private fun toContentPosition(positionInGrid: Offset): Offset {
        return Offset(
            x = positionInGrid.x - horizontalPaddingPx,
            y = positionInGrid.y - gridState.layoutInfo.beforeContentPadding,
        )
    }

    private fun findBookmarkItemAt(positionInGrid: Offset): LazyGridItemInfo? {
        if (workingBookmarks.size <= 1) return null
        val contentPos = toContentPosition(positionInGrid)
        val bookmarkIdSet = workingBookmarks.mapTo(HashSet(workingBookmarks.size)) { it.id }
        return gridState.layoutInfo.visibleItemsInfo.firstOrNull { item ->
            item.key in bookmarkIdSet &&
                contentPos.x >= item.offset.x &&
                contentPos.x <= item.offset.x + item.size.width &&
                contentPos.y >= item.offset.y &&
                contentPos.y <= item.offset.y + item.size.height
        }
    }
}

@Composable
private fun rememberBookmarkGridDragState(
    gridState: LazyGridState,
    bookmarks: List<Bookmark>,
    horizontalPaddingPx: Float,
    haptic: HapticFeedback,
    onReorderCommit: (orderedIds: List<String>) -> Unit,
): BookmarkGridDragState {
    val scope = rememberCoroutineScope()
    val latestBookmarks by rememberUpdatedState(bookmarks)
    val latestOnReorderCommit by rememberUpdatedState(onReorderCommit)
    return remember(gridState, horizontalPaddingPx, haptic, scope) {
        BookmarkGridDragState(
            gridState = gridState,
            initialBookmarks = latestBookmarks,
            horizontalPaddingPx = horizontalPaddingPx,
            haptic = haptic,
            scope = scope,
            latestBookmarks = { latestBookmarks },
            onReorderCommit = { ids -> latestOnReorderCommit(ids) },
        )
    }
}

@Composable
private fun BookmarkTile(
    bookmark: Bookmark,
    index: Int,
    isEditMode: Boolean,
    isDragging: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onEditClick: () -> Unit,
    onDeleteClick: () -> Unit,
) {
    val wobbleAngleState: State<Float>? = if (isEditMode && !isDragging) {
        val infiniteTransition = rememberInfiniteTransition(label = "bookmark_jiggle")
        val direction = if (index % 2 == 0) 1f else -1f
        infiniteTransition.animateFloat(
            initialValue = -2.3f * direction,
            targetValue = 2.3f * direction,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 125 + (index % 3) * 12, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "bookmark_rotation",
        )
    } else {
        null
    }

    val dragScale by animateFloatAsState(
        targetValue = if (isDragging) 1.12f else 1f,
        label = "bookmark_drag_scale",
    )
    val dragAlpha by animateFloatAsState(
        targetValue = if (isDragging) 0.94f else 1f,
        label = "bookmark_drag_alpha",
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp)
            .graphicsLayer {
                scaleX = dragScale
                scaleY = dragScale
                alpha = dragAlpha
            },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(64.dp)
                .graphicsLayer { rotationZ = wobbleAngleState?.value ?: 0f },
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .then(
                        if (isDragging) {
                            Modifier.shadow(10.dp, RoundedCornerShape(18.dp))
                        } else {
                            Modifier
                        }
                    )
                    .clip(RoundedCornerShape(18.dp))
                    .background(BrowserColors.SurfaceMuted)
                    .border(
                        width = if (isDragging) 1.5.dp else 1.dp,
                        color = if (isDragging) {
                            BrowserColors.TextPrimary.copy(alpha = 0.28f)
                        } else {
                            BrowserColors.Border
                        },
                        shape = RoundedCornerShape(18.dp),
                    )
                    .combinedClickable(
                        onClick = {
                            if (isEditMode) {
                                onEditClick()
                            } else {
                                onClick()
                            }
                        },
                        onLongClick = if (!isEditMode) onLongClick else null,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                SiteFavicon(
                    url = bookmark.url,
                    title = bookmark.title,
                    iconPath = bookmark.iconPath,
                    iconSize = 31.dp,
                    fallbackCircleSize = 28.dp,
                    fallbackFontSize = 14.sp,
                    contentDescription = bookmark.title,
                )
            }

            if (isEditMode && !isDragging) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .size(24.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onDeleteClick),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .size(20.dp)
                            .clip(CircleShape)
                            .background(BrowserColors.TextPrimary)
                            .border(1.5.dp, BrowserColors.Background, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = BrowserIcons.Close,
                            contentDescription = "删除书签",
                            tint = BrowserColors.Background,
                            modifier = Modifier.size(11.dp),
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(4.dp))

        Text(
            text = bookmark.title,
            fontSize = 12.sp,
            color = BrowserColors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(6.dp))
                .clickable {
                    if (isEditMode) onEditClick() else onClick()
                },
        )
    }
}

@Composable
private fun AddBookmarkTile(onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier.size(64.dp),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(BrowserColors.Background)
                    .border(1.dp, BrowserColors.Border, RoundedCornerShape(18.dp))
                    .clickable(onClick = onClick),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = BrowserIcons.Add,
                    contentDescription = "添加书签",
                    tint = BrowserColors.TextSecondary,
                    modifier = Modifier.size(22.dp),
                )
            }
        }

        Spacer(modifier = Modifier.height(4.dp))

        Text(
            text = "添加书签",
            fontSize = 12.sp,
            color = BrowserColors.TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Preview(showSystemUi = true, name = "Minimalist Home")
@Composable
private fun HomeScreenPreview() {
    BrowserTheme {
        HomeScreen(
            searchEngine = SearchEngine.GOOGLE,
            bookmarks = listOf(
                Bookmark("1", "Google", "https://www.google.com"),
                Bookmark("2", "B站", "https://www.bilibili.com"),
                Bookmark("3", "GitHub", "https://github.com"),
            ),
            isIncognito = false,
            onSelectSearchEngine = {},
            onSubmitQuery = {},
            onOpenBookmark = {},
            onAddBookmark = { _, _ -> },
            onUpdateBookmark = { _, _, _ -> },
            onDeleteBookmark = {},
        )
    }
}
