package com.miouu.browser.ui.home

import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.miouu.browser.R
import com.miouu.browser.model.Bookmark
import com.miouu.browser.model.SearchEngine
import com.miouu.browser.ui.browser.BookmarkEditorDialog
import com.miouu.browser.ui.theme.BrowserColors
import com.miouu.browser.ui.theme.BrowserIcons
import com.miouu.browser.ui.theme.BrowserTheme
import com.miouu.browser.util.UrlUtils
import java.io.File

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
    isTraditionalBottomBar: Boolean = false,
    modifier: Modifier = Modifier,
) {
    var query by remember { mutableStateOf("") }
    var showAddDialog by remember { mutableStateOf(false) }
    var isEditingBookmarks by remember { mutableStateOf(false) }
    var bookmarkBeingEdited by remember { mutableStateOf<Bookmark?>(null) }

    val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val haptic = LocalHapticFeedback.current

    LaunchedEffect(bookmarks.isEmpty()) {
        if (bookmarks.isEmpty()) {
            isEditingBookmarks = false
        }
    }

    BackHandler(enabled = isEditingBookmarks) {
        isEditingBookmarks = false
    }

    fun submit() {
        val trimmed = query.trim()
        if (trimmed.isNotEmpty()) {
            isEditingBookmarks = false
            focusManager.clearFocus()
            keyboardController?.hide()
            onSubmitQuery(trimmed)
            query = ""
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(BrowserColors.Background)
            .clickable(
                enabled = isEditingBookmarks,
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) {
                isEditingBookmarks = false
            }
            .imePadding()
    ) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(4),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 20.dp,
                end = 20.dp,
                top = statusBarTop,
                bottom = if (isTraditionalBottomBar) 24.dp else navBarBottom + 108.dp,
            ),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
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
                        query = query,
                        onQueryChange = {
                            if (isEditingBookmarks) isEditingBookmarks = false
                            query = it
                        },
                        searchEngine = searchEngine,
                        onSelectSearchEngine = onSelectSearchEngine,
                        onSubmit = ::submit,
                    )

                    Spacer(modifier = Modifier.height(32.dp))

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 2.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "书签",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            color = BrowserColors.TextSecondary,
                        )
                        if (isEditingBookmarks) {
                            Surface(
                                shape = CircleShape,
                                color = BrowserColors.TextPrimary,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .clickable { isEditingBookmarks = false },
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
                                text = "长按书签编辑或删除",
                                fontSize = 11.sp,
                                color = BrowserColors.TextSecondary.copy(alpha = 0.75f),
                            )
                        }
                    }
                }
            }

            itemsIndexed(bookmarks, key = { _, item -> item.id }) { index, bookmark ->
                BookmarkTile(
                    bookmark = bookmark,
                    index = index,
                    isEditMode = isEditingBookmarks,
                    onClick = { onOpenBookmark(bookmark) },
                    onLongClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        isEditingBookmarks = true
                    },
                    onEditClick = { bookmarkBeingEdited = bookmark },
                    onDeleteClick = { onDeleteBookmark(bookmark) },
                )
            }

            item(key = "add_bookmark_card") {
                AddBookmarkTile(
                    onClick = {
                        isEditingBookmarks = false
                        showAddDialog = true
                    }
                )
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
    query: String,
    onQueryChange: (String) -> Unit,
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
                if (query.isEmpty()) {
                    Text(
                        text = "搜索或输入网址 · ${searchEngine.displayName}",
                        color = BrowserColors.TextSecondary,
                        fontSize = 15.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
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
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            AnimatedVisibility(
                visible = query.isNotEmpty(),
                enter = fadeIn(tween(140)),
                exit = fadeOut(tween(100)),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = { onQueryChange("") },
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

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BookmarkTile(
    bookmark: Bookmark,
    index: Int,
    isEditMode: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onEditClick: () -> Unit,
    onDeleteClick: () -> Unit,
) {
    val host = remember(bookmark.url) { UrlUtils.extractNormalizedHost(bookmark.url) }
    val builtInIconRes = remember(host) {
        when {
            host == "google.com" || host.endsWith(".google.com") || host.startsWith("google.") ->
                R.drawable.ic_search_google
            host == "bilibili.com" || host.endsWith(".bilibili.com") ->
                R.drawable.ic_bookmark_bilibili
            host == "bing.com" || host.endsWith(".bing.com") ->
                R.drawable.ic_search_bing
            else -> null
        }
    }
    val faviconBitmap = remember(bookmark.iconPath, builtInIconRes) {
        if (builtInIconRes != null) {
            null
        } else {
            bookmark.iconPath?.takeIf { File(it).exists() }?.let { path ->
                runCatching { BitmapFactory.decodeFile(path)?.asImageBitmap() }.getOrNull()
            }
        }
    }
    val badgeColor = remember(bookmark.url, bookmark.title) {
        when {
            host.contains("google", ignoreCase = true) -> Color(0xFF4285F4)
            host.contains("bilibili", ignoreCase = true) -> Color(0xFFFB7299)
            host.contains("github", ignoreCase = true) -> Color(0xFF111827)
            host.contains("bing", ignoreCase = true) -> Color(0xFF008373)
            host.contains("baidu", ignoreCase = true) -> Color(0xFF2932E1)
            else -> BrowserColors.TextPrimary
        }
    }
    val badgeLetter = remember(bookmark.title, host) {
        val raw = bookmark.title.trim().ifBlank { host }
        raw.firstOrNull()?.uppercaseChar()?.toString() ?: "W"
    }

    val wobbleAngle = if (isEditMode) {
        val infiniteTransition = rememberInfiniteTransition(label = "bookmark_jiggle")
        val direction = if (index % 2 == 0) 1f else -1f
        val angle by infiniteTransition.animateFloat(
            initialValue = -2.3f * direction,
            targetValue = 2.3f * direction,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 125 + (index % 3) * 12, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "bookmark_rotation",
        )
        angle
    } else {
        0f
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(64.dp)
                .graphicsLayer { rotationZ = wobbleAngle },
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(BrowserColors.SurfaceMuted)
                    .border(1.dp, BrowserColors.Border, RoundedCornerShape(18.dp))
                    .combinedClickable(
                        onClick = {
                            if (isEditMode) {
                                onEditClick()
                            } else {
                                onClick()
                            }
                        },
                        onLongClick = {
                            if (!isEditMode) {
                                onLongClick()
                            }
                        },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                when {
                    builtInIconRes != null -> {
                        Image(
                            painter = painterResource(id = builtInIconRes),
                            contentDescription = bookmark.title,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.size(30.dp),
                        )
                    }

                    faviconBitmap != null -> {
                        Image(
                            bitmap = faviconBitmap,
                            contentDescription = bookmark.title,
                            contentScale = ContentScale.Fit,
                            filterQuality = FilterQuality.High,
                            modifier = Modifier.size(32.dp),
                        )
                    }

                    else -> {
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(badgeColor.copy(alpha = 0.12f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = badgeLetter,
                                color = badgeColor,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
            }

            if (isEditMode) {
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
