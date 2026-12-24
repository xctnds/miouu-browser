package com.miouu.browser.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * Lightweight inline vector icons so the app doesn't bundle the ~16MB material-icons-extended pack.
 */
object BrowserIcons {

    private fun strokeIcon(
        name: String,
        strokeWidth: Float = 1.9f,
        block: PathBuilder.() -> Unit,
    ): ImageVector = ImageVector.Builder(
        name = name,
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        path(
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = strokeWidth,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
            pathBuilder = block,
        )
    }.build()

    private fun fillIcon(
        name: String,
        block: PathBuilder.() -> Unit,
    ): ImageVector = ImageVector.Builder(
        name = name,
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        path(
            fill = SolidColor(Color.Black),
            pathBuilder = block,
        )
    }.build()

    val ArrowBack: ImageVector by lazy {
        strokeIcon("ArrowBack") {
            moveTo(19.5f, 12f)
            lineTo(4.5f, 12f)
            moveTo(11f, 5.5f)
            lineTo(4.5f, 12f)
            lineTo(11f, 18.5f)
        }
    }

    val ArrowForward: ImageVector by lazy {
        strokeIcon("ArrowForward") {
            moveTo(4.5f, 12f)
            lineTo(19.5f, 12f)
            moveTo(13f, 5.5f)
            lineTo(19.5f, 12f)
            lineTo(13f, 18.5f)
        }
    }

    val Add: ImageVector by lazy {
        strokeIcon("Add") {
            moveTo(12f, 5f)
            lineTo(12f, 19f)
            moveTo(5f, 12f)
            lineTo(19f, 12f)
        }
    }

    val Close: ImageVector by lazy {
        strokeIcon("Close") {
            moveTo(5.5f, 5.5f)
            lineTo(18.5f, 18.5f)
            moveTo(18.5f, 5.5f)
            lineTo(5.5f, 18.5f)
        }
    }

    val Menu: ImageVector by lazy {
        strokeIcon("Menu") {
            moveTo(4f, 5.5f)
            lineTo(20f, 5.5f)
            moveTo(4f, 12f)
            lineTo(20f, 12f)
            moveTo(4f, 18.5f)
            lineTo(20f, 18.5f)
        }
    }

    val Refresh: ImageVector by lazy {
        strokeIcon("Refresh") {
            moveTo(19.5f, 12f)
            arcTo(7.5f, 7.5f, 0f, true, true, 17.3f, 6.7f)
            moveTo(19.5f, 4.5f)
            lineTo(19.5f, 8.7f)
            lineTo(15.3f, 8.7f)
        }
    }

    val Check: ImageVector by lazy {
        strokeIcon("Check") {
            moveTo(5f, 13f)
            lineTo(9.5f, 17.5f)
            lineTo(19f, 7.5f)
        }
    }

    val ChevronDown: ImageVector by lazy {
        strokeIcon("ChevronDown") {
            moveTo(6f, 9f)
            lineTo(12f, 15f)
            lineTo(18f, 9f)
        }
    }

    val Lock: ImageVector by lazy {
        strokeIcon("Lock", strokeWidth = 1.8f) {
            moveTo(7f, 11f)
            horizontalLineTo(17f)
            arcTo(2f, 2f, 0f, false, true, 19f, 13f)
            verticalLineTo(19f)
            arcTo(2f, 2f, 0f, false, true, 17f, 21f)
            horizontalLineTo(7f)
            arcTo(2f, 2f, 0f, false, true, 5f, 19f)
            verticalLineTo(13f)
            arcTo(2f, 2f, 0f, false, true, 7f, 11f)
            close()
            moveTo(8.5f, 11f)
            verticalLineTo(8f)
            arcTo(3.5f, 3.5f, 0f, false, true, 15.5f, 8f)
            verticalLineTo(11f)
        }
    }

    val Globe: ImageVector by lazy {
        strokeIcon("Globe", strokeWidth = 1.7f) {
            moveTo(12f, 3f)
            arcTo(9f, 9f, 0f, true, false, 12f, 21f)
            arcTo(9f, 9f, 0f, true, false, 12f, 3f)
            close()
            moveTo(3.6f, 9f)
            horizontalLineTo(20.4f)
            moveTo(3.6f, 15f)
            horizontalLineTo(20.4f)
            moveTo(12f, 3f)
            curveTo(14.5f, 5.5f, 15.5f, 8.6f, 15.5f, 12f)
            curveTo(15.5f, 15.4f, 14.5f, 18.5f, 12f, 21f)
            moveTo(12f, 3f)
            curveTo(9.5f, 5.5f, 8.5f, 8.6f, 8.5f, 12f)
            curveTo(8.5f, 15.4f, 9.5f, 18.5f, 12f, 21f)
        }
    }

    val Incognito: ImageVector by lazy {
        strokeIcon("Incognito", strokeWidth = 1.8f) {
            moveTo(3f, 12f)
            curveTo(5.2f, 7.8f, 8.4f, 6f, 12f, 6f)
            curveTo(15.6f, 6f, 18.8f, 7.8f, 21f, 12f)
            curveTo(18.8f, 16.2f, 15.6f, 18f, 12f, 18f)
            curveTo(8.4f, 18f, 5.2f, 16.2f, 3f, 12f)
            close()
            moveTo(4f, 4f)
            lineTo(20f, 20f)
        }
    }

    val Desktop: ImageVector by lazy {
        strokeIcon("Desktop", strokeWidth = 1.8f) {
            moveTo(4f, 5f)
            horizontalLineTo(20f)
            arcTo(1.5f, 1.5f, 0f, false, true, 21.5f, 6.5f)
            verticalLineTo(15.5f)
            arcTo(1.5f, 1.5f, 0f, false, true, 20f, 17f)
            horizontalLineTo(4f)
            arcTo(1.5f, 1.5f, 0f, false, true, 2.5f, 15.5f)
            verticalLineTo(6.5f)
            arcTo(1.5f, 1.5f, 0f, false, true, 4f, 5f)
            close()
            moveTo(8.5f, 20f)
            horizontalLineTo(15.5f)
            moveTo(12f, 17f)
            verticalLineTo(20f)
        }
    }

    val BookmarkAdd: ImageVector by lazy {
        strokeIcon("BookmarkAdd", strokeWidth = 1.8f) {
            moveTo(6f, 4f)
            horizontalLineTo(18f)
            verticalLineTo(20f)
            lineTo(12f, 16f)
            lineTo(6f, 20f)
            close()
            moveTo(12f, 8f)
            verticalLineTo(13f)
            moveTo(9.5f, 10.5f)
            horizontalLineTo(14.5f)
        }
    }

    val BookmarkAdded: ImageVector by lazy {
        fillIcon("BookmarkAdded") {
            moveTo(6f, 3.5f)
            horizontalLineTo(18f)
            arcTo(1f, 1f, 0f, false, true, 19f, 4.5f)
            verticalLineTo(20.5f)
            lineTo(12f, 16f)
            lineTo(5f, 20.5f)
            verticalLineTo(4.5f)
            arcTo(1f, 1f, 0f, false, true, 6f, 3.5f)
            close()
        }
    }

    val Copy: ImageVector by lazy {
        strokeIcon("Copy", strokeWidth = 1.8f) {
            moveTo(9f, 9f)
            horizontalLineTo(19f)
            arcTo(1.5f, 1.5f, 0f, false, true, 20.5f, 10.5f)
            verticalLineTo(19.5f)
            arcTo(1.5f, 1.5f, 0f, false, true, 19f, 21f)
            horizontalLineTo(9f)
            arcTo(1.5f, 1.5f, 0f, false, true, 7.5f, 19.5f)
            verticalLineTo(10.5f)
            arcTo(1.5f, 1.5f, 0f, false, true, 9f, 9f)
            close()
            moveTo(16f, 9f)
            verticalLineTo(5.5f)
            arcTo(1.5f, 1.5f, 0f, false, false, 14.5f, 4f)
            horizontalLineTo(5.5f)
            arcTo(1.5f, 1.5f, 0f, false, false, 4f, 5.5f)
            verticalLineTo(14.5f)
            arcTo(1.5f, 1.5f, 0f, false, false, 5.5f, 16f)
            horizontalLineTo(7.5f)
        }
    }

    val Share: ImageVector by lazy {
        strokeIcon("Share", strokeWidth = 1.8f) {
            moveTo(12f, 15f)
            verticalLineTo(4f)
            moveTo(8f, 8f)
            lineTo(12f, 4f)
            lineTo(16f, 8f)
            moveTo(5f, 13f)
            verticalLineTo(19f)
            arcTo(1.5f, 1.5f, 0f, false, false, 6.5f, 20.5f)
            horizontalLineTo(17.5f)
            arcTo(1.5f, 1.5f, 0f, false, false, 19f, 19f)
            verticalLineTo(13f)
        }
    }

    val Home: ImageVector by lazy {
        strokeIcon("Home", strokeWidth = 1.8f) {
            moveTo(4f, 11f)
            lineTo(12f, 4f)
            lineTo(20f, 11f)
            moveTo(6.5f, 10f)
            verticalLineTo(19.5f)
            horizontalLineTo(17.5f)
            verticalLineTo(10f)
        }
    }

    val Trash: ImageVector by lazy {
        strokeIcon("Trash", strokeWidth = 1.8f) {
            moveTo(4f, 7f)
            horizontalLineTo(20f)
            moveTo(9f, 7f)
            verticalLineTo(5f)
            arcTo(1f, 1f, 0f, false, true, 10f, 4f)
            horizontalLineTo(14f)
            arcTo(1f, 1f, 0f, false, true, 15f, 5f)
            verticalLineTo(7f)
            moveTo(6.5f, 7f)
            lineTo(7.5f, 19.5f)
            arcTo(1.5f, 1.5f, 0f, false, false, 9f, 21f)
            horizontalLineTo(15f)
            arcTo(1.5f, 1.5f, 0f, false, false, 16.5f, 19.5f)
            lineTo(17.5f, 7f)
        }
    }

    val Opacity: ImageVector by lazy {
        strokeIcon("Opacity", strokeWidth = 1.8f) {
            moveTo(12f, 3.5f)
            curveTo(12f, 3.5f, 6f, 10.2f, 6f, 14.5f)
            arcTo(6f, 6f, 0f, true, false, 18f, 14.5f)
            curveTo(18f, 10.2f, 12f, 3.5f, 12f, 3.5f)
            close()
            moveTo(7.2f, 14.5f)
            horizontalLineTo(16.8f)
        }
    }

    val ScrollHide: ImageVector by lazy {
        strokeIcon("ScrollHide", strokeWidth = 1.8f) {
            moveTo(12f, 5f)
            verticalLineTo(15f)
            moveTo(8.5f, 11.5f)
            lineTo(12f, 15f)
            lineTo(15.5f, 11.5f)
            moveTo(5f, 19f)
            horizontalLineTo(19f)
        }
    }

    val ChevronRight: ImageVector by lazy {
        strokeIcon("ChevronRight", strokeWidth = 1.8f) {
            moveTo(9.5f, 6.5f)
            lineTo(15f, 12f)
            lineTo(9.5f, 17.5f)
        }
    }

    val History: ImageVector by lazy {
        strokeIcon("History", strokeWidth = 1.8f) {
            // Clock circle arc with top-left gap + arrow
            moveTo(4.2f, 12f)
            arcTo(7.8f, 7.8f, 0f, true, false, 6.5f, 6.5f)
            lineTo(4.5f, 8.3f)
            moveTo(4.5f, 4.8f)
            verticalLineTo(8.3f)
            horizontalLineTo(8f)
            // Clock hands
            moveTo(12f, 8f)
            verticalLineTo(12.2f)
            lineTo(15f, 14f)
        }
    }

    val Settings: ImageVector by lazy {
        strokeIcon("Settings", strokeWidth = 1.8f) {
            // Clean 3-slider minimalist settings icon
            moveTo(4f, 7f)
            horizontalLineTo(8.5f)
            moveTo(12.5f, 7f)
            horizontalLineTo(20f)
            moveTo(12.5f, 7f)
            arcTo(2f, 2f, 0f, true, true, 8.5f, 7f)
            arcTo(2f, 2f, 0f, true, true, 12.5f, 7f)

            moveTo(4f, 12f)
            horizontalLineTo(13.5f)
            moveTo(17.5f, 12f)
            horizontalLineTo(20f)
            moveTo(17.5f, 12f)
            arcTo(2f, 2f, 0f, true, true, 13.5f, 12f)
            arcTo(2f, 2f, 0f, true, true, 17.5f, 12f)

            moveTo(4f, 17f)
            horizontalLineTo(7.5f)
            moveTo(11.5f, 17f)
            horizontalLineTo(20f)
            moveTo(11.5f, 17f)
            arcTo(2f, 2f, 0f, true, true, 7.5f, 17f)
            arcTo(2f, 2f, 0f, true, true, 11.5f, 17f)
        }
    }

    val Key: ImageVector by lazy {
        strokeIcon("Key", strokeWidth = 1.8f) {
            // Key head circle
            moveTo(11.8f, 10.5f)
            arcTo(3.8f, 3.8f, 0f, true, true, 4.2f, 10.5f)
            arcTo(3.8f, 3.8f, 0f, true, true, 11.8f, 10.5f)
            // Key shaft & teeth
            moveTo(11.8f, 10.5f)
            horizontalLineTo(20f)
            moveTo(17f, 10.5f)
            verticalLineTo(13.8f)
            moveTo(19.6f, 10.5f)
            verticalLineTo(13f)
        }
    }

    val BottomBar: ImageVector by lazy {
        strokeIcon("BottomBar", strokeWidth = 1.8f) {
            // Rounded screen frame
            moveTo(6f, 4f)
            horizontalLineTo(18f)
            arcTo(2f, 2f, 0f, false, true, 20f, 6f)
            verticalLineTo(18f)
            arcTo(2f, 2f, 0f, false, true, 18f, 20f)
            horizontalLineTo(6f)
            arcTo(2f, 2f, 0f, false, true, 4f, 18f)
            verticalLineTo(6f)
            arcTo(2f, 2f, 0f, false, true, 6f, 4f)
            close()
            // Docked bottom bar divider
            moveTo(4f, 15.5f)
            horizontalLineTo(20f)
        }
    }

    val CloudSync: ImageVector by lazy {
        strokeIcon("CloudSync", strokeWidth = 1.8f) {
            // Minimalist cloud silhouette
            moveTo(7.2f, 18.2f)
            horizontalLineTo(17.2f)
            arcTo(3.6f, 3.6f, 0f, false, false, 17.8f, 11.1f)
            arcTo(5.2f, 5.2f, 0f, false, false, 7.8f, 9.6f)
            arcTo(4.1f, 4.1f, 0f, false, false, 7.2f, 18.2f)
            close()
        }
    }

    val Download: ImageVector by lazy {
        strokeIcon("Download", strokeWidth = 1.8f) {
            moveTo(12f, 4.5f)
            verticalLineTo(14.8f)
            moveTo(8.3f, 11.3f)
            lineTo(12f, 15f)
            lineTo(15.7f, 11.3f)
            moveTo(5f, 16.5f)
            verticalLineTo(18.5f)
            arcTo(1.5f, 1.5f, 0f, false, false, 6.5f, 20f)
            horizontalLineTo(17.5f)
            arcTo(1.5f, 1.5f, 0f, false, false, 19f, 18.5f)
            verticalLineTo(16.5f)
        }
    }

    val Exit: ImageVector by lazy {
        strokeIcon("Exit", strokeWidth = 1.8f) {
            moveTo(13.5f, 5f)
            horizontalLineTo(7f)
            arcTo(1.5f, 1.5f, 0f, false, false, 5.5f, 6.5f)
            verticalLineTo(17.5f)
            arcTo(1.5f, 1.5f, 0f, false, false, 7f, 19f)
            horizontalLineTo(13.5f)
            moveTo(10.5f, 12f)
            horizontalLineTo(19.5f)
            moveTo(16.3f, 8.8f)
            lineTo(19.5f, 12f)
            lineTo(16.3f, 15.2f)
        }
    }

    val Pause: ImageVector by lazy {
        strokeIcon("Pause", strokeWidth = 2f) {
            moveTo(9f, 5.5f)
            verticalLineTo(18.5f)
            moveTo(15f, 5.5f)
            verticalLineTo(18.5f)
        }
    }

    val Play: ImageVector by lazy {
        strokeIcon("Play", strokeWidth = 1.8f) {
            moveTo(8f, 5.5f)
            lineTo(18.5f, 12f)
            lineTo(8f, 18.5f)
            close()
        }
    }

    val FileDocument: ImageVector by lazy {
        strokeIcon("FileDocument", strokeWidth = 1.7f) {
            moveTo(7f, 3.5f)
            horizontalLineTo(14f)
            lineTo(18.5f, 8f)
            verticalLineTo(19f)
            arcTo(1.5f, 1.5f, 0f, false, true, 17f, 20.5f)
            horizontalLineTo(7f)
            arcTo(1.5f, 1.5f, 0f, false, true, 5.5f, 19f)
            verticalLineTo(5f)
            arcTo(1.5f, 1.5f, 0f, false, true, 7f, 3.5f)
            close()
            moveTo(14f, 3.5f)
            verticalLineTo(8f)
            horizontalLineTo(18.5f)
            moveTo(9f, 12.5f)
            horizontalLineTo(15f)
            moveTo(9f, 16f)
            horizontalLineTo(13.5f)
        }
    }

    val Edit: ImageVector by lazy {
        strokeIcon("Edit", strokeWidth = 1.8f) {
            moveTo(4.5f, 19.5f)
            lineTo(8.5f, 18.5f)
            lineTo(18.8f, 8.2f)
            arcTo(1.8f, 1.8f, 0f, false, false, 18.8f, 5.6f)
            lineTo(18.4f, 5.2f)
            arcTo(1.8f, 1.8f, 0f, false, false, 15.8f, 5.2f)
            lineTo(5.5f, 15.5f)
            lineTo(4.5f, 19.5f)
            close()
            moveTo(14.2f, 6.8f)
            lineTo(17.2f, 9.8f)
        }
    }

    val Search: ImageVector by lazy {
        strokeIcon("Search", strokeWidth = 1.9f) {
            moveTo(11f, 4.5f)
            arcTo(6.5f, 6.5f, 0f, true, false, 11f, 17.5f)
            arcTo(6.5f, 6.5f, 0f, true, false, 11f, 4.5f)
            close()
            moveTo(15.8f, 15.8f)
            lineTo(19.5f, 19.5f)
        }
    }

    val ArrowUpLeft: ImageVector by lazy {
        strokeIcon("ArrowUpLeft", strokeWidth = 1.85f) {
            moveTo(17f, 17f)
            lineTo(7.5f, 7.5f)
            moveTo(7.5f, 15f)
            lineTo(7.5f, 7.5f)
            lineTo(15f, 7.5f)
        }
    }

    val Image: ImageVector by lazy {
        strokeIcon("Image", strokeWidth = 1.8f) {
            // Rounded rectangle frame
            moveTo(5.5f, 4.5f)
            lineTo(18.5f, 4.5f)
            arcTo(2f, 2f, 0f, false, true, 20.5f, 6.5f)
            lineTo(20.5f, 17.5f)
            arcTo(2f, 2f, 0f, false, true, 18.5f, 19.5f)
            lineTo(5.5f, 19.5f)
            arcTo(2f, 2f, 0f, false, true, 3.5f, 17.5f)
            lineTo(3.5f, 6.5f)
            arcTo(2f, 2f, 0f, false, true, 5.5f, 4.5f)
            close()
            // Sun circle
            moveTo(9.8f, 9f)
            arcTo(1.3f, 1.3f, 0f, true, false, 7.2f, 9f)
            arcTo(1.3f, 1.3f, 0f, true, false, 9.8f, 9f)
            close()
            // Mountain line
            moveTo(3.5f, 16.5f)
            lineTo(8.5f, 12f)
            lineTo(12.2f, 15.2f)
            lineTo(15.2f, 12.2f)
            lineTo(20.5f, 16.8f)
        }
    }

    val Eye: ImageVector by lazy {
        strokeIcon("Eye", strokeWidth = 1.8f) {
            moveTo(2.5f, 12f)
            curveTo(4.8f, 7.6f, 8.1f, 5.5f, 12f, 5.5f)
            curveTo(15.9f, 5.5f, 19.2f, 7.6f, 21.5f, 12f)
            curveTo(19.2f, 16.4f, 15.9f, 18.5f, 12f, 18.5f)
            curveTo(8.1f, 18.5f, 4.8f, 16.4f, 2.5f, 12f)
            close()
            moveTo(14.8f, 12f)
            arcTo(2.8f, 2.8f, 0f, true, false, 9.2f, 12f)
            arcTo(2.8f, 2.8f, 0f, true, false, 14.8f, 12f)
            close()
        }
    }

    val Translate: ImageVector by lazy {
        strokeIcon("Translate", strokeWidth = 1.8f) {
            // Left: simplified "文"
            moveTo(4f, 7f)
            lineTo(13f, 7f)
            moveTo(8.5f, 4.5f)
            lineTo(8.5f, 7f)
            moveTo(11f, 7f)
            curveTo(10.5f, 10.6f, 8f, 13.5f, 4.5f, 15.5f)
            moveTo(6.2f, 9.8f)
            curveTo(7.4f, 11.7f, 9.5f, 13.6f, 12f, 14.8f)
            // Right: simplified "A"
            moveTo(13f, 19.5f)
            lineTo(16.5f, 11f)
            lineTo(20f, 19.5f)
            moveTo(14.2f, 16.8f)
            lineTo(18.8f, 16.8f)
        }
    }
}
