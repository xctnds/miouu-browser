package com.miouu.browser.ui.browser

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.miouu.browser.ui.theme.BrowserColors
import com.miouu.browser.ui.theme.BrowserIcons
import com.miouu.browser.ui.theme.BrowserTheme

private val StarActiveColor = Color(0xFFF59E0B)

@Composable
fun AddressBar(
    displayTitle: String,
    currentUrl: String,
    progress: Int,
    isLoading: Boolean,
    isIncognito: Boolean,
    isDesktopMode: Boolean,
    isBookmarked: Boolean,
    isEditing: Boolean,
    onStartEditing: () -> Unit,
    onStopEditing: () -> Unit,
    onToggleBookmark: () -> Unit,
    onSubmit: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var editValue by remember { mutableStateOf(TextFieldValue("")) }
    val focusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current

    LaunchedEffect(isEditing) {
        if (isEditing) {
            if (editValue.text != currentUrl) {
                editValue = TextFieldValue(
                    text = currentUrl,
                    selection = TextRange(0, currentUrl.length),
                )
            }
            focusRequester.requestFocus()
            keyboardController?.show()
        } else {
            keyboardController?.hide()
        }
    }

    val animatedProgress by animateFloatAsState(
        targetValue = (progress.coerceIn(0, 100)) / 100f,
        label = "page_progress",
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(BrowserColors.Background)
            .statusBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                modifier = Modifier
                    .weight(1f)
                    .height(38.dp),
                shape = CircleShape,
                color = BrowserColors.SurfaceMuted,
                border = BorderStroke(
                    width = 1.dp,
                    color = if (isEditing) BrowserColors.TextPrimary.copy(alpha = 0.35f) else BrowserColors.Border,
                ),
            ) {
                if (isEditing) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .fillMaxHeight()
                            .padding(start = 14.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier.weight(1f),
                            contentAlignment = Alignment.CenterStart,
                        ) {
                            if (editValue.text.isEmpty()) {
                                Text(
                                    text = "搜索或输入网址",
                                    color = BrowserColors.TextSecondary,
                                    fontSize = 14.sp,
                                    maxLines = 1,
                                )
                            }
                            BasicTextField(
                                value = editValue,
                                onValueChange = { editValue = it },
                                singleLine = true,
                                textStyle = TextStyle(
                                    color = BrowserColors.TextPrimary,
                                    fontSize = 14.sp,
                                ),
                                cursorBrush = SolidColor(BrowserColors.TextPrimary),
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = KeyboardType.Uri,
                                    imeAction = ImeAction.Go,
                                ),
                                keyboardActions = KeyboardActions(
                                    onGo = {
                                        val input = editValue.text.trim()
                                        onStopEditing()
                                        if (input.isNotEmpty()) onSubmit(input)
                                    },
                                    onSearch = {
                                        val input = editValue.text.trim()
                                        onStopEditing()
                                        if (input.isNotEmpty()) onSubmit(input)
                                    },
                                    onDone = {
                                        val input = editValue.text.trim()
                                        onStopEditing()
                                        if (input.isNotEmpty()) onSubmit(input)
                                    },
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .focusRequester(focusRequester),
                            )
                        }

                        if (editValue.text.isNotEmpty()) {
                            IconButton(
                                onClick = { editValue = TextFieldValue("") },
                                modifier = Modifier.size(30.dp),
                            ) {
                                Icon(
                                    imageVector = BrowserIcons.Close,
                                    contentDescription = "清除地址",
                                    tint = BrowserColors.TextSecondary,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .fillMaxHeight()
                            .padding(start = 14.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .clickable {
                                    editValue = TextFieldValue(
                                        text = currentUrl,
                                        selection = TextRange(0, currentUrl.length),
                                    )
                                    onStartEditing()
                                },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val isHttps = currentUrl.startsWith("https://", ignoreCase = true)
                            Icon(
                                imageVector = when {
                                    isIncognito -> BrowserIcons.Incognito
                                    isHttps -> BrowserIcons.Lock
                                    else -> BrowserIcons.Globe
                                },
                                contentDescription = null,
                                tint = if (isIncognito) BrowserColors.TextPrimary else BrowserColors.TextSecondary,
                                modifier = Modifier.size(14.dp),
                            )

                            Spacer(modifier = Modifier.width(8.dp))

                            Text(
                                text = displayTitle.ifBlank { "浏览器" },
                                color = BrowserColors.TextPrimary,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )

                            if (isDesktopMode) {
                                Spacer(modifier = Modifier.width(4.dp))
                                Icon(
                                    imageVector = BrowserIcons.Desktop,
                                    contentDescription = "桌面版模式",
                                    tint = BrowserColors.TextSecondary,
                                    modifier = Modifier.size(14.dp),
                                )
                            }
                        }

                        IconButton(
                            onClick = onToggleBookmark,
                            modifier = Modifier.size(32.dp),
                        ) {
                            Icon(
                                imageVector = if (isBookmarked) BrowserIcons.StarFilled else BrowserIcons.StarOutline,
                                contentDescription = if (isBookmarked) "已收藏" else "快捷添加书签",
                                tint = if (isBookmarked) StarActiveColor else BrowserColors.TextSecondary,
                                modifier = Modifier.size(17.dp),
                            )
                        }
                    }
                }
            }

            if (isEditing) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "取消",
                        color = BrowserColors.TextSecondary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier
                            .clickable(onClick = onStopEditing)
                            .padding(horizontal = 4.dp, vertical = 6.dp),
                    )
                }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(2.dp)
        ) {
            if (isLoading && progress in 1..99) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.dp)
                        .background(BrowserColors.ProgressTrack)
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth(animatedProgress.coerceIn(0.05f, 1f))
                        .height(2.dp)
                        .background(BrowserColors.ProgressIndicator)
                )
            } else {
                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = BrowserColors.Border,
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            }
        }
    }
}

@Preview(name = "Address Bar Normal")
@Composable
private fun AddressBarPreview() {
    BrowserTheme {
        AddressBar(
            displayTitle = "哔哩哔哩 (゜-゜)つロ 干杯~-bilibili",
            currentUrl = "https://www.bilibili.com",
            progress = 65,
            isLoading = true,
            isIncognito = false,
            isDesktopMode = false,
            isBookmarked = true,
            isEditing = false,
            onStartEditing = {},
            onStopEditing = {},
            onToggleBookmark = {},
            onSubmit = {},
        )
    }
}
