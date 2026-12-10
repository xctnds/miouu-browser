package com.miouu.browser.ui.browser

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.miouu.browser.ui.theme.BrowserColors

@Composable
fun BookmarkEditorDialog(
    dialogTitle: String,
    initialTitle: String = "",
    initialUrl: String = "",
    confirmLabel: String = "保存",
    deleteLabel: String? = null,
    onDelete: (() -> Unit)? = null,
    onDismiss: () -> Unit,
    onConfirm: (title: String, url: String) -> Unit,
) {
    var title by remember(initialTitle) { mutableStateOf(initialTitle) }
    var url by remember(initialUrl) { mutableStateOf(initialUrl) }
    var urlError by remember { mutableStateOf(false) }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = BrowserColors.TextPrimary,
        unfocusedBorderColor = BrowserColors.Border,
        focusedContainerColor = BrowserColors.SurfaceMuted,
        unfocusedContainerColor = BrowserColors.SurfaceMuted,
        cursorColor = BrowserColors.TextPrimary,
        focusedTextColor = BrowserColors.TextPrimary,
        unfocusedTextColor = BrowserColors.TextPrimary,
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = BrowserColors.Background,
        shape = RoundedCornerShape(24.dp),
        title = {
            Text(
                text = dialogTitle,
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
                color = BrowserColors.TextPrimary,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("网站名称", fontSize = 13.sp) },
                    placeholder = { Text("例如：知乎", color = BrowserColors.TextSecondary) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = url,
                    onValueChange = {
                        url = it
                        if (urlError) urlError = false
                    },
                    label = { Text("网址", fontSize = 13.sp) },
                    placeholder = { Text("example.com", color = BrowserColors.TextSecondary) },
                    supportingText = {
                        Text(
                            text = if (urlError) "请输入有效网址" else "未填写 https:// 将自动补全",
                            fontSize = 11.sp,
                            color = if (urlError) BrowserColors.Danger else BrowserColors.TextSecondary,
                        )
                    },
                    isError = urlError,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Done,
                    ),
                    shape = RoundedCornerShape(14.dp),
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val trimmedUrl = url.trim()
                    if (trimmedUrl.isEmpty()) {
                        urlError = true
                    } else {
                        onConfirm(title.trim(), trimmedUrl)
                    }
                },
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = BrowserColors.TextPrimary,
                    contentColor = BrowserColors.Background,
                ),
            ) {
                Text(confirmLabel, fontSize = 14.sp)
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (deleteLabel != null && onDelete != null) {
                    TextButton(onClick = onDelete) {
                        Text(
                            text = deleteLabel,
                            color = BrowserColors.Danger,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
                TextButton(onClick = onDismiss) {
                    Text("取消", color = BrowserColors.TextSecondary, fontSize = 14.sp)
                }
            }
        },
    )
}
