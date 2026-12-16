package com.miouu.browser.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.miouu.browser.data.AddressSuggestion
import com.miouu.browser.model.Bookmark
import com.miouu.browser.model.HistoryItem
import com.miouu.browser.model.SearchEngine
import com.miouu.browser.ui.theme.BrowserColors
import com.miouu.browser.ui.theme.BrowserIcons
import com.miouu.browser.ui.theme.BrowserTheme
import com.miouu.browser.util.UrlUtils

/**
 * 地址栏 / 主页搜索栏复用的联想建议列表。
 *
 * @param isCardStyle true 时以圆角卡片形态展示（适用于主页内嵌）；
 *                    false 时以顶部吸附的下拉抽屉形态展示（适用于网页地址栏编辑态）。
 */
@Composable
fun AddressSuggestionList(
    suggestions: List<AddressSuggestion>,
    query: String,
    onSuggestionClick: (AddressSuggestion) -> Unit,
    onFillClick: (String) -> Unit,
    modifier: Modifier = Modifier,
    isCardStyle: Boolean = false,
) {
    if (suggestions.isEmpty()) return

    val shape = if (isCardStyle) {
        RoundedCornerShape(20.dp)
    } else {
        RoundedCornerShape(bottomStart = 18.dp, bottomEnd = 18.dp)
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = shape,
        color = BrowserColors.Background,
        border = if (isCardStyle) BorderStroke(1.dp, BrowserColors.Border) else null,
        shadowElevation = if (isCardStyle) 3.dp else 5.dp,
    ) {
        if (isCardStyle) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
            ) {
                suggestions.forEachIndexed { index, suggestion ->
                    AddressSuggestionRow(
                        suggestion = suggestion,
                        query = query,
                        onClick = { onSuggestionClick(suggestion) },
                        onFillClick = { onFillClick(suggestion.fillText) },
                    )
                    if (index < suggestions.lastIndex) {
                        HorizontalDivider(
                            thickness = 0.5.dp,
                            color = BrowserColors.Border.copy(alpha = 0.7f),
                            modifier = Modifier.padding(start = 54.dp, end = 14.dp),
                        )
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp)
                    .padding(vertical = 4.dp),
            ) {
                itemsIndexed(
                    items = suggestions,
                    key = { _, item -> item.key },
                ) { index, suggestion ->
                    AddressSuggestionRow(
                        suggestion = suggestion,
                        query = query,
                        onClick = { onSuggestionClick(suggestion) },
                        onFillClick = { onFillClick(suggestion.fillText) },
                    )
                    if (index < suggestions.lastIndex) {
                        HorizontalDivider(
                            thickness = 0.5.dp,
                            color = BrowserColors.Border.copy(alpha = 0.7f),
                            modifier = Modifier.padding(start = 54.dp, end = 14.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AddressSuggestionRow(
    suggestion: AddressSuggestion,
    query: String,
    onClick: () -> Unit,
    onFillClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .clickable(onClick = onClick)
            .padding(start = 14.dp, end = 6.dp, top = 7.dp, bottom = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SuggestionLeadingIcon(suggestion = suggestion)

        Spacer(modifier = Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            when (suggestion) {
                is AddressSuggestion.DirectUrl -> {
                    Text(
                        text = suggestion.displayUrl,
                        color = BrowserColors.TextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "访问网站",
                        color = BrowserColors.TextSecondary,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                is AddressSuggestion.BookmarkMatch -> {
                    val displayUrl = remember(suggestion.bookmark.url) {
                        UrlUtils.formatUrlForDisplay(suggestion.bookmark.url)
                    }
                    Text(
                        text = suggestion.bookmark.title.ifBlank { displayUrl },
                        color = BrowserColors.TextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "书签 · $displayUrl",
                        color = BrowserColors.TextSecondary,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                is AddressSuggestion.HistoryMatch -> {
                    val displayUrl = remember(suggestion.item.url) {
                        UrlUtils.formatUrlForDisplay(suggestion.item.url)
                    }
                    Text(
                        text = suggestion.item.title.ifBlank { displayUrl },
                        color = BrowserColors.TextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "历史 · $displayUrl",
                        color = BrowserColors.TextSecondary,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                is AddressSuggestion.SearchQuery -> {
                    val styledQuery = remember(suggestion.query, query) {
                        buildHighlightedQuery(suggestion.query, query)
                    }
                    Text(
                        text = styledQuery,
                        color = BrowserColors.TextPrimary,
                        fontSize = 14.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                is AddressSuggestion.SearchAction -> {
                    Text(
                        text = suggestion.query,
                        color = BrowserColors.TextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "使用 ${suggestion.engine.displayName} 搜索",
                        color = BrowserColors.TextSecondary,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        val showFillAction = suggestion !is AddressSuggestion.DirectUrl &&
            suggestion !is AddressSuggestion.SearchAction
        if (showFillAction) {
            IconButton(
                onClick = onFillClick,
                modifier = Modifier.size(34.dp),
            ) {
                Icon(
                    imageVector = BrowserIcons.ArrowUpLeft,
                    contentDescription = "填入输入框",
                    tint = BrowserColors.TextSecondary,
                    modifier = Modifier.size(16.dp),
                )
            }
        } else {
            Spacer(modifier = Modifier.width(8.dp))
        }
    }
}

@Composable
private fun SuggestionLeadingIcon(suggestion: AddressSuggestion) {
    when (suggestion) {
        is AddressSuggestion.BookmarkMatch -> {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(BrowserColors.SurfaceMuted),
                contentAlignment = Alignment.Center,
            ) {
                SiteFavicon(
                    url = suggestion.bookmark.url,
                    title = suggestion.bookmark.title,
                    iconPath = suggestion.bookmark.iconPath,
                    iconSize = 18.dp,
                    fallbackCircleSize = 22.dp,
                    fallbackFontSize = 10.sp,
                )
            }
        }

        is AddressSuggestion.HistoryMatch -> {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(BrowserColors.SurfaceMuted),
                contentAlignment = Alignment.Center,
            ) {
                SiteFavicon(
                    url = suggestion.item.url,
                    title = suggestion.item.title,
                    iconPath = suggestion.item.iconPath,
                    iconSize = 18.dp,
                    fallbackCircleSize = 22.dp,
                    fallbackFontSize = 10.sp,
                )
            }
        }

        is AddressSuggestion.DirectUrl -> {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(BrowserColors.SurfaceMuted),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = BrowserIcons.Globe,
                    contentDescription = null,
                    tint = BrowserColors.TextPrimary,
                    modifier = Modifier.size(15.dp),
                )
            }
        }

        is AddressSuggestion.SearchQuery,
        is AddressSuggestion.SearchAction -> {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(BrowserColors.SurfaceMuted),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = BrowserIcons.Search,
                    contentDescription = null,
                    tint = BrowserColors.TextSecondary,
                    modifier = Modifier.size(15.dp),
                )
            }
        }
    }
}

private fun buildHighlightedQuery(suggestion: String, rawQuery: String): AnnotatedString {
    val trimmedQuery = rawQuery.trim()
    if (trimmedQuery.isEmpty()) {
        return AnnotatedString(suggestion)
    }
    val matchStart = suggestion.indexOf(trimmedQuery, ignoreCase = true)
    if (matchStart < 0) {
        return buildAnnotatedString {
            withStyle(SpanStyle(fontWeight = FontWeight.Medium)) {
                append(suggestion)
            }
        }
    }
    val matchEnd = (matchStart + trimmedQuery.length).coerceAtMost(suggestion.length)
    return buildAnnotatedString {
        if (matchStart > 0) {
            withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) {
                append(suggestion.substring(0, matchStart))
            }
        }
        withStyle(SpanStyle(fontWeight = FontWeight.Normal)) {
            append(suggestion.substring(matchStart, matchEnd))
        }
        if (matchEnd < suggestion.length) {
            withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) {
                append(suggestion.substring(matchEnd))
            }
        }
    }
}

@Preview(name = "Address Suggestions Card")
@Composable
private fun AddressSuggestionListPreview() {
    BrowserTheme {
        AddressSuggestionList(
            suggestions = listOf(
                AddressSuggestion.DirectUrl("github.com", "https://github.com"),
                AddressSuggestion.BookmarkMatch(
                    Bookmark(id = "1", title = "GitHub", url = "https://github.com"),
                ),
                AddressSuggestion.HistoryMatch(
                    HistoryItem(
                        id = "2",
                        title = "GitHub Trending",
                        url = "https://github.com/trending",
                        visitedAt = 1L,
                    ),
                ),
                AddressSuggestion.SearchQuery("github desktop"),
                AddressSuggestion.SearchAction("github", SearchEngine.GOOGLE),
            ),
            query = "github",
            onSuggestionClick = {},
            onFillClick = {},
            isCardStyle = true,
            modifier = Modifier.padding(16.dp),
        )
    }
}
