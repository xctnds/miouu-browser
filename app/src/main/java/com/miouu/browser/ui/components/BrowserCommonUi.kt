package com.miouu.browser.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.miouu.browser.ui.theme.BrowserColors
import com.miouu.browser.ui.theme.BrowserIcons

@Composable
fun BrowserSubScreenTopBar(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    trailingActions: @Composable RowScope.() -> Unit = {},
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.size(40.dp),
            ) {
                Icon(
                    imageVector = BrowserIcons.ArrowBack,
                    contentDescription = "返回",
                    tint = BrowserColors.TextPrimary,
                    modifier = Modifier.size(19.dp),
                )
            }

            Spacer(modifier = Modifier.width(4.dp))

            Text(
                text = title,
                color = BrowserColors.TextPrimary,
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
            )

            Box(modifier = Modifier.weight(1f))

            trailingActions()
        }

        HorizontalDivider(thickness = 0.5.dp, color = BrowserColors.Border)
    }
}

@Composable
fun BrowserConfirmDialog(
    title: String,
    message: String,
    confirmText: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    dismissText: String = "取消",
    isDestructive: Boolean = false,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = BrowserColors.Background,
        shape = RoundedCornerShape(22.dp),
        title = {
            Text(
                text = title,
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                color = BrowserColors.TextPrimary,
            )
        },
        text = {
            Text(
                text = message,
                fontSize = 14.sp,
                lineHeight = 20.sp,
                color = BrowserColors.TextSecondary,
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(
                    text = confirmText,
                    color = if (isDestructive) BrowserColors.Danger else BrowserColors.TextPrimary,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(text = dismissText, color = BrowserColors.TextSecondary)
            }
        },
    )
}

@Composable
fun browserOutlinedFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = BrowserColors.TextPrimary,
    unfocusedBorderColor = BrowserColors.Border,
    focusedContainerColor = BrowserColors.SurfaceMuted,
    unfocusedContainerColor = BrowserColors.SurfaceMuted,
    cursorColor = BrowserColors.TextPrimary,
    focusedTextColor = BrowserColors.TextPrimary,
    unfocusedTextColor = BrowserColors.TextPrimary,
)

@Composable
fun browserSwitchColors() = SwitchDefaults.colors(
    checkedThumbColor = BrowserColors.Background,
    checkedTrackColor = BrowserColors.TextPrimary,
    uncheckedThumbColor = BrowserColors.Background,
    uncheckedTrackColor = BrowserColors.Border,
    uncheckedBorderColor = Color.Transparent,
)
