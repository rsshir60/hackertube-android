package org.hackertube.android.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * Lightweight inline vector icons matching hackertube.org's SVGs.
 * Avoids pulling material-icons-extended (~3 MB+) so the release APK stays under 17 MB.
 */
object HtIcons {
    private fun vec(name: String, d: String, evenOdd: Boolean = false): ImageVector =
        ImageVector.Builder(
            name = name,
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply {
            path(
                fill = SolidColor(Color.Black),
                pathFillType = if (evenOdd) PathFillType.EvenOdd else PathFillType.NonZero
            ) {
                parsePathData(this, d)
            }
        }.build()

    // Simple SVG path builder for compact M/L/H/V/C/Q/Z paths (relative & absolute)
    private fun parsePathData(b: androidx.compose.ui.graphics.vector.PathBuilder, d: String) {
        androidx.compose.ui.graphics.vector.PathParser().parsePathString(d).toNodes().forEach { node ->
            when (node) {
                is androidx.compose.ui.graphics.vector.PathNode.MoveTo -> b.moveTo(node.x, node.y)
                is androidx.compose.ui.graphics.vector.PathNode.RelativeMoveTo -> b.moveToRelative(node.dx, node.dy)
                is androidx.compose.ui.graphics.vector.PathNode.LineTo -> b.lineTo(node.x, node.y)
                is androidx.compose.ui.graphics.vector.PathNode.RelativeLineTo -> b.lineToRelative(node.dx, node.dy)
                is androidx.compose.ui.graphics.vector.PathNode.HorizontalTo -> b.horizontalLineTo(node.x)
                is androidx.compose.ui.graphics.vector.PathNode.RelativeHorizontalTo -> b.horizontalLineToRelative(node.dx)
                is androidx.compose.ui.graphics.vector.PathNode.VerticalTo -> b.verticalLineTo(node.y)
                is androidx.compose.ui.graphics.vector.PathNode.RelativeVerticalTo -> b.verticalLineToRelative(node.dy)
                is androidx.compose.ui.graphics.vector.PathNode.CurveTo -> b.curveTo(node.x1, node.y1, node.x2, node.y2, node.x3, node.y3)
                is androidx.compose.ui.graphics.vector.PathNode.RelativeCurveTo -> b.curveToRelative(node.dx1, node.dy1, node.dx2, node.dy2, node.dx3, node.dy3)
                is androidx.compose.ui.graphics.vector.PathNode.ReflectiveCurveTo -> b.reflectiveCurveTo(node.x1, node.y1, node.x2, node.y2)
                is androidx.compose.ui.graphics.vector.PathNode.RelativeReflectiveCurveTo -> b.reflectiveCurveToRelative(node.dx1, node.dy1, node.dx2, node.dy2)
                is androidx.compose.ui.graphics.vector.PathNode.QuadTo -> b.quadTo(node.x1, node.y1, node.x2, node.y2)
                is androidx.compose.ui.graphics.vector.PathNode.RelativeQuadTo -> b.quadToRelative(node.dx1, node.dy1, node.dx2, node.dy2)
                is androidx.compose.ui.graphics.vector.PathNode.ReflectiveQuadTo -> b.reflectiveQuadTo(node.x, node.y)
                is androidx.compose.ui.graphics.vector.PathNode.RelativeReflectiveQuadTo -> b.reflectiveQuadToRelative(node.dx, node.dy)
                is androidx.compose.ui.graphics.vector.PathNode.ArcTo -> b.arcTo(node.horizontalEllipseRadius, node.verticalEllipseRadius, node.theta, node.isMoreThanHalf, node.isPositiveArc, node.arcStartX, node.arcStartY)
                is androidx.compose.ui.graphics.vector.PathNode.RelativeArcTo -> b.arcToRelative(node.horizontalEllipseRadius, node.verticalEllipseRadius, node.theta, node.isMoreThanHalf, node.isPositiveArc, node.arcStartDx, node.arcStartDy)
                androidx.compose.ui.graphics.vector.PathNode.Close -> b.close()
            }
        }
    }

    val Home by lazy { vec("Home", "M4 21V10.08l8-6.96 8 6.96V21h-6v-6h-4v6H4z") }
    val Search by lazy { vec("Search", "M20.87 20.17l-5.59-5.59A6.95 6.95 0 0 0 17 10a7 7 0 1 0-7 7c1.75 0 3.35-.64 4.58-1.71l5.59 5.59.7-.71zM10 16a6 6 0 1 1 0-12 6 6 0 0 1 0 12z") }
    val Longs by lazy { vec("Longs", "M3 6h18v12H3zm2 2v8h14V8zm4 1.5v5l4.5-2.5z") }
    val ThumbUp by lazy { vec("ThumbUp", "M18.77 11h-4.23l1.52-4.94C16.38 5.03 15.54 4 14.38 4c-.58 0-1.14.24-1.52.65L7 11H3v10h12.43c1.06 0 1.98-.67 2.19-1.61l1.34-6c.27-1.24-.78-2.39-2.19-2.39zM7 20H4v-8h3v8z") }
    val ThumbDown by lazy { vec("ThumbDown", "M17 4h-1H6.57c-1.07 0-1.98.67-2.19 1.61l-1.34 6C2.77 12.85 3.82 14 5.23 14h4.23l-1.52 4.94C7.62 19.97 8.46 21 9.62 21c.58 0 1.14-.24 1.52-.65L17 14h4V4h-4zm3 9h-3V5h3v8z") }
    val History by lazy { vec("History", "M13 3a9 9 0 0 0-9 9H1l3.89 3.89.07.14L9 12H6c0-3.87 3.13-7 7-7s7 3.13 7 7-3.13 7-7 7c-1.93 0-3.68-.79-4.94-2.06l-1.42 1.42A8.954 8.954 0 0 0 13 21a9 9 0 0 0 0-18zm-1 5v5l4.28 2.54.72-1.21-3.5-2.08V8H12z") }
    val WatchLater by lazy { vec("WatchLater", "M14.97 16.95 10 13.87V7h2v5.76l4.03 2.49-1.06 1.7zM12 2C6.48 2 2 6.48 2 12s4.48 10 10 10 10-4.48 10-10S17.52 2 12 2zm0 18c-4.41 0-8-3.59-8-8s3.59-8 8-8 8 3.59 8 8-3.59 8-8 8z") }
    val Check by lazy { vec("Check", "M9 16.17 4.83 12l-1.42 1.41L9 19 21 7l-1.41-1.41z") }
    val Categories by lazy { vec("Categories", "M4 4h7v7H4zm2 2v3h3V6zm7-2h7v7h-7zm2 2v3h3V6zM4 13h7v7H4zm2 2v3h3v-3zm7-2h7v7h-7zm2 2v3h3v-3z") }
    val Playlists by lazy { vec("Playlists", "M3 6h12v2H3zm0 4h12v2H3zm0 4h8v2H3zm12 0v6l5-3z") }
    val Settings by lazy { vec("Settings", "M19.14 12.94c.04-.31.06-.62.06-.94s-.02-.63-.06-.94l2.03-1.58a.49.49 0 0 0 .12-.61l-1.92-3.32a.49.49 0 0 0-.59-.22l-2.39.96c-.5-.38-1.03-.7-1.62-.94l-.36-2.54a.48.48 0 0 0-.48-.41h-3.84c-.24 0-.43.17-.47.41l-.36 2.54c-.59.24-1.13.57-1.62.94l-2.39-.96a.49.49 0 0 0-.59.22L2.74 8.87c-.12.21-.08.47.12.61l2.03 1.58c-.04.31-.06.63-.06.94s.02.63.06.94l-2.03 1.58a.49.49 0 0 0-.12.61l1.92 3.32c.12.22.37.29.59.22l2.39-.96c.5.38 1.03.7 1.62.94l.36 2.54c.05.24.24.41.48.41h3.84c.24 0 .44-.17.47-.41l.36-2.54c.59-.24 1.13-.56 1.62-.94l2.39.96c.22.08.47 0 .59-.22l1.92-3.32a.49.49 0 0 0-.12-.61l-2.01-1.58zM12 15.6A3.6 3.6 0 1 1 12 8.4a3.6 3.6 0 0 1 0 7.2z") }
    val Download by lazy { vec("Download", "M5 20h14v-2H5v2zM19 9h-4V3H9v6H5l7 7 7-7z") }
    val Play by lazy { vec("Play", "M8 5v14l11-7z") }
    val Pause by lazy { vec("Pause", "M6 19h4V5H6v14zm8-14v14h4V5h-4z") }
    val Back by lazy { vec("Back", "M20 11H7.83l5.59-5.59L12 4l-8 8 8 8 1.41-1.41L7.83 13H20v-2z") }
    val Close by lazy { vec("Close", "M19 6.41 17.59 5 12 10.59 6.41 5 5 6.41 10.59 12 5 17.59 6.41 19 12 13.41 17.59 19 19 17.59 13.41 12z") }
    val Share by lazy { vec("Share", "M18 16.08c-.76 0-1.44.3-1.96.77L8.91 12.7c.05-.23.09-.46.09-.7s-.04-.47-.09-.7l7.05-4.11c.54.5 1.25.81 2.04.81 1.66 0 3-1.34 3-3s-1.34-3-3-3-3 1.34-3 3c0 .24.04.47.09.7L8.04 9.81C7.5 9.31 6.79 9 6 9c-1.66 0-3 1.34-3 3s1.34 3 3 3c.79 0 1.5-.31 2.04-.81l7.12 4.16c-.05.21-.08.43-.08.65 0 1.61 1.31 2.92 2.92 2.92s2.92-1.31 2.92-2.92-1.31-2.92-2.92-2.92z") }
    val Filter by lazy { vec("Filter", "M15 17h6v1h-6v-1zm-4 0H3v1h8v2h1v-5h-1v2zm3-9h1V3h-1v2H3v1h11v2zm4-3v1h3V5h-3zM6 14h1V9H6v2H3v1h3v2zm4-2h11v-1H10v1z") }
    val Info by lazy { vec("Info", "M11 17h2v-6h-2v6zm1-15C6.48 2 2 6.48 2 12s4.48 10 10 10 10-4.48 10-10S17.52 2 12 2zm0 18c-4.41 0-8-3.59-8-8s3.59-8 8-8 8 3.59 8 8-3.59 8-8 8zM11 9h2V7h-2v2z") }
    val Theme by lazy { vec("Theme", "M12 3a9 9 0 1 0 9 9c0-.46-.04-.92-.1-1.36a5.39 5.39 0 0 1-4.4 2.26 5.4 5.4 0 0 1-3.14-9.8c-.44-.06-.9-.1-1.36-.1z") }
    val Fullscreen by lazy { vec("Fullscreen", "M7 14H5v5h5v-2H7v-3zm-2-4h2V7h3V5H5v5zm12 7h-3v2h5v-5h-2v3zM14 5v2h3v3h2V5h-5z") }
    val FullscreenExit by lazy { vec("FullscreenExit", "M5 16h3v3h2v-5H5v2zm3-8H5v2h5V5H8v3zm6 11h2v-3h3v-2h-5v5zm2-11V5h-2v5h5V8h-3z") }
    val Pip by lazy { vec("Pip", "M19 11h-8v6h8v-6zm4 8V4.98C23 3.88 22.1 3 21 3H3c-1.1 0-2 .88-2 1.98V19c0 1.1.9 2 2 2h18c1.1 0 2-.9 2-2zm-2 .02H3V4.97h18v14.05z") }
    val Headphones by lazy { vec("Headphones", "M12 3a9 9 0 0 0-9 9v7c0 1.1.9 2 2 2h4v-8H5v-1c0-3.87 3.13-7 7-7s7 3.13 7 7v1h-4v8h4c1.1 0 2-.9 2-2v-7a9 9 0 0 0-9-9z") }
    val Subtitles by lazy { vec("Subtitles", "M20 4H4c-1.1 0-2 .9-2 2v12c0 1.1.9 2 2 2h16c1.1 0 2-.9 2-2V6c0-1.1-.9-2-2-2zM4 12h4v2H4v-2zm10 6H4v-2h10v2zm6 0h-4v-2h4v2zm0-4H10v-2h10v2z") }
    val Delete by lazy { vec("Delete", "M6 19c0 1.1.9 2 2 2h8c1.1 0 2-.9 2-2V7H6v12zM19 4h-3.5l-1-1h-5l-1 1H5v2h14V4z") }
    val Library by lazy { vec("Library", "M4 6H2v14c0 1.1.9 2 2 2h14v-2H4V6zm16-4H8c-1.1 0-2 .9-2 2v12c0 1.1.9 2 2 2h12c1.1 0 2-.9 2-2V4c0-1.1-.9-2-2-2zm-8 12.5v-9l6 4.5-6 4.5z") }
    val Add by lazy { vec("Add", "M19 13h-6v6h-2v-6H5v-2h6V5h2v6h6v2z") }
    val Refresh by lazy { vec("Refresh", "M17.65 6.35A7.958 7.958 0 0 0 12 4c-4.42 0-7.99 3.58-7.99 8s3.57 8 7.99 8c3.73 0 6.84-2.55 7.73-6h-2.08A5.99 5.99 0 0 1 12 18c-3.31 0-6-2.69-6-6s2.69-6 6-6c1.66 0 3.14.69 4.22 1.78L13 11h7V4l-2.35 2.35z") }
    val OpenExternal by lazy { vec("OpenExternal", "M19 19H5V5h7V3H5a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h14c1.1 0 2-.9 2-2v-7h-2v7zM14 3v2h3.59l-9.83 9.83 1.41 1.41L19 6.41V10h2V3h-7z") }
    val SkipNext by lazy { vec("SkipNext", "M6 18l8.5-6L6 6v12zM16 6v12h2V6h-2z") }
    val Shuffle by lazy { vec("Shuffle", "M10.59 9.17 5.41 4 4 5.41l5.17 5.17 1.42-1.41zM14.5 4l2.04 2.04L4 18.59 5.41 20 17.96 7.46 20 9.5V4h-5.5zm.33 9.41-1.41 1.41 3.13 3.13L14.5 20H20v-5.5l-2.04 2.04-3.13-3.13z") }
    val Speed by lazy { vec("Speed", "M20.38 8.57l-1.23 1.85a8 8 0 0 1-.22 7.58H5.07A8 8 0 0 1 15.58 6.85l1.85-1.23A10 10 0 0 0 3.35 19a2 2 0 0 0 1.72 1h13.85a2 2 0 0 0 1.74-1 10 10 0 0 0-.27-10.44zm-9.79 6.84a2 2 0 0 0 2.83 0l5.66-8.49-8.49 5.66a2 2 0 0 0 0 2.83z") }
    val Shield by lazy { vec("Shield", "M12 1L3 5v6c0 5.55 3.84 10.74 9 12 5.16-1.26 9-6.45 9-12V5l-9-4zm0 10.99h7c-.53 4.12-3.28 7.79-7 8.94V12H5V6.3l7-3.11v8.8z") }
    val Lock by lazy { vec("Lock", "M18 8h-1V6c0-2.76-2.24-5-5-5S7 3.24 7 6v2H6c-1.1 0-2 .9-2 2v10c0 1.1.9 2 2 2h12c1.1 0 2-.9 2-2V10c0-1.1-.9-2-2-2zm-6 9c-1.1 0-2-.9-2-2s.9-2 2-2 2 .9 2 2-.9 2-2 2zm3.1-9H8.9V6c0-1.71 1.39-3.1 3.1-3.1 1.71 0 3.1 1.39 3.1 3.1v2z") }
    val Replay10 by lazy { vec("Replay10", "M12 5V1L7 6l5 5V7c3.31 0 6 2.69 6 6s-2.69 6-6 6-6-2.69-6-6H4c0 4.42 3.58 8 8 8s8-3.58 8-8-3.58-8-8-8z") }
    val Forward10 by lazy { vec("Forward10", "M12 5V1l5 5-5 5V7c-3.31 0-6 2.69-6 6s2.69 6 6 6 6-2.69 6-6h2c0 4.42-3.58 8-8 8s-8-3.58-8-8 3.58-8 8-8z") }
}
