package com.miouu.browser.customtab

import android.app.PendingIntent
import android.content.Intent
import android.os.Bundle
import androidx.annotation.ColorInt
import androidx.browser.customtabs.CustomTabsIntent
import androidx.core.content.IntentCompat
import androidx.core.os.BundleCompat

internal data class CustomTabMenuItem(
    val title: String,
    val pendingIntent: PendingIntent,
)

internal data class CustomTabConfig(
    val initialUrl: String,
    val isCustomTabRequest: Boolean,
    @get:ColorInt val toolbarColor: Int?,
    val showTitle: Boolean,
    val showShareAction: Boolean,
    val customMenuItems: List<CustomTabMenuItem>,
) {
    companion object {
        fun fromIntent(intent: Intent?): CustomTabConfig? {
            if (intent == null) return null
            val url = intent.dataString?.trim().orEmpty()
            if (!url.startsWith("http://", ignoreCase = true) &&
                !url.startsWith("https://", ignoreCase = true)
            ) {
                return null
            }

            val isCustomTabRequest = intent.hasExtra(CustomTabsIntent.EXTRA_SESSION)

            val colorScheme = intent.getIntExtra(
                CustomTabsIntent.EXTRA_COLOR_SCHEME,
                CustomTabsIntent.COLOR_SCHEME_LIGHT,
            ).let { scheme ->
                if (scheme == CustomTabsIntent.COLOR_SCHEME_DARK) {
                    CustomTabsIntent.COLOR_SCHEME_DARK
                } else {
                    CustomTabsIntent.COLOR_SCHEME_LIGHT
                }
            }

            val toolbarColor = runCatching {
                CustomTabsIntent.getColorSchemeParams(intent, colorScheme).toolbarColor
            }.getOrNull()

            val showTitle = if (isCustomTabRequest &&
                intent.hasExtra(CustomTabsIntent.EXTRA_TITLE_VISIBILITY_STATE)
            ) {
                intent.getIntExtra(
                    CustomTabsIntent.EXTRA_TITLE_VISIBILITY_STATE,
                    CustomTabsIntent.SHOW_PAGE_TITLE,
                ) == CustomTabsIntent.SHOW_PAGE_TITLE
            } else {
                true
            }

            val shareState = intent.getIntExtra(
                CustomTabsIntent.EXTRA_SHARE_STATE,
                CustomTabsIntent.SHARE_STATE_DEFAULT,
            )
            val showShareAction = shareState != CustomTabsIntent.SHARE_STATE_OFF

            val customMenuItems = parseMenuItems(intent)

            return CustomTabConfig(
                initialUrl = url,
                isCustomTabRequest = isCustomTabRequest,
                toolbarColor = toolbarColor,
                showTitle = showTitle,
                showShareAction = showShareAction,
                customMenuItems = customMenuItems,
            )
        }

        private fun parseMenuItems(intent: Intent): List<CustomTabMenuItem> {
            val bundles = runCatching {
                IntentCompat.getParcelableArrayListExtra(
                    intent,
                    CustomTabsIntent.EXTRA_MENU_ITEMS,
                    Bundle::class.java,
                )
            }.getOrNull().orEmpty()

            return bundles.mapNotNull { bundle ->
                val title = bundle.getString(CustomTabsIntent.KEY_MENU_ITEM_TITLE)?.trim()
                val pendingIntent = BundleCompat.getParcelable(
                    bundle,
                    CustomTabsIntent.KEY_PENDING_INTENT,
                    PendingIntent::class.java,
                )
                if (!title.isNullOrEmpty() && pendingIntent != null) {
                    CustomTabMenuItem(title = title, pendingIntent = pendingIntent)
                } else {
                    null
                }
            }
        }
    }
}
