package com.aurral.tv.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathNode
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/**
 * The app's icons, from Lucide (https://lucide.dev, ISC licence, in
 * THIRD_PARTY_NOTICES.md), as path data on a 24-unit grid. They are drawn in
 * thin lines to sit well beside Aurral's own. Don't copy Aurral's icons in:
 * they are Untitled UI's, whose licence forbids passing them on.
 */
object Icons {
    /** As thin as Aurral draws its icons. */
    private const val LINE = 1.5f

    private fun icon(name: String, vararg paths: String, filled: Boolean = false): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
            paths.forEach {
                addPath(
                    absoluteMovesAfterClose(addPathNodes(it)),
                    fill = if (filled) SolidColor(Color.White) else null,
                    stroke = SolidColor(Color.White),
                    strokeLineWidth = LINE,
                    strokeLineCap = StrokeCap.Round,
                    strokeLineJoin = StrokeJoin.Round,
                )
            }
        }.build()

    val Home = icon(
        "house",
        "M15 21v-8a1 1 0 0 0-1-1h-4a1 1 0 0 0-1 1v8",
        "M3 10a2 2 0 0 1 .709-1.528l7-6a2 2 0 0 1 2.582 0l7 6A2 2 0 0 1 21 10v9a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2z",
    )
    val Search = icon(
        "search",
        "m21 21-4.34-4.34",
        "M3 11a8 8 0 1 0 16 0a8 8 0 1 0 -16 0z",
    )
    val Library = icon(
        "book",
        "M4 19.5v-15A2.5 2.5 0 0 1 6.5 2H19a1 1 0 0 1 1 1v18a1 1 0 0 1-1 1H6.5a1 1 0 0 1 0-5H20",
    )
    val Playlists = icon(
        "list-music",
        "M16 5H3",
        "M11 12H3",
        "M11 19H3",
        "M21 16V5",
        "M15 16a3 3 0 1 0 6 0a3 3 0 1 0 -6 0z",
    )
    val Discover = icon(
        "sparkles",
        "M11.017 2.814a1 1 0 0 1 1.966 0l1.051 5.558a2 2 0 0 0 1.594 1.594l5.558 1.051a1 1 0 0 1 0 1.966l-5.558 1.051a2 2 0 0 0-1.594 1.594l-1.051 5.558a1 1 0 0 1-1.966 0l-1.051-5.558a2 2 0 0 0-1.594-1.594l-5.558-1.051a1 1 0 0 1 0-1.966l5.558-1.051a2 2 0 0 0 1.594-1.594z",
        "M20 2v4",
        "M22 4h-4",
        "M2 20a2 2 0 1 0 4 0a2 2 0 1 0 -4 0z",
    )
    val Activity = icon(
        "activity",
        "M22 12h-2.48a2 2 0 0 0-1.93 1.46l-2.35 8.36a.25.25 0 0 1-.48 0L9.24 2.18a.25.25 0 0 0-.48 0l-2.35 8.36A2 2 0 0 1 4.49 12H2",
    )
    val Settings = icon(
        "settings",
        "M9.671 4.136a2.34 2.34 0 0 1 4.659 0 2.34 2.34 0 0 0 3.319 1.915 2.34 2.34 0 0 1 2.33 4.033 2.34 2.34 0 0 0 0 3.831 2.34 2.34 0 0 1-2.33 4.033 2.34 2.34 0 0 0-3.319 1.915 2.34 2.34 0 0 1-4.659 0 2.34 2.34 0 0 0-3.32-1.915 2.34 2.34 0 0 1-2.33-4.033 2.34 2.34 0 0 0 0-3.831A2.34 2.34 0 0 1 6.35 6.051a2.34 2.34 0 0 0 3.319-1.915",
        "M9 12a3 3 0 1 0 6 0a3 3 0 1 0 -6 0z",
    )
    val Play = icon(
        "play",
        "M5 5a2 2 0 0 1 3.008-1.728l11.997 6.998a2 2 0 0 1 .003 3.458l-12 7A2 2 0 0 1 5 19z",
        filled = true,
    )
    val Pause = icon(
        "pause",
        "M15 3h3a1 1 0 0 1 1 1v16a1 1 0 0 1 -1 1h-3a1 1 0 0 1 -1 -1v-16a1 1 0 0 1 1 -1z",
        "M6 3h3a1 1 0 0 1 1 1v16a1 1 0 0 1 -1 1h-3a1 1 0 0 1 -1 -1v-16a1 1 0 0 1 1 -1z",
        filled = true,
    )
    val Next = icon(
        "skip-forward",
        "M21 4v16",
        "M6.029 4.285A2 2 0 0 0 3 6v12a2 2 0 0 0 3.029 1.715l9.997-5.998a2 2 0 0 0 .003-3.432z",
        filled = true,
    )
    val Previous = icon(
        "skip-back",
        "M17.971 4.285A2 2 0 0 1 21 6v12a2 2 0 0 1-3.029 1.715l-9.997-5.998a2 2 0 0 1-.003-3.432z",
        "M3 20V4",
        filled = true,
    )
    val Shuffle = icon(
        "shuffle",
        "m18 14 4 4-4 4",
        "m18 2 4 4-4 4",
        "M2 18h1.973a4 4 0 0 0 3.3-1.7l5.454-8.6a4 4 0 0 1 3.3-1.7H22",
        "M2 6h1.972a4 4 0 0 1 3.6 2.2",
        "M22 18h-6.041a4 4 0 0 1-3.3-1.8l-.359-.45",
    )
    val Repeat = icon(
        "repeat",
        "m17 2 4 4-4 4",
        "M3 11v-1a4 4 0 0 1 4-4h14",
        "m7 22-4-4 4-4",
        "M21 13v1a4 4 0 0 1-4 4H3",
    )
    val RepeatOne = icon(
        "repeat-1",
        "m17 2 4 4-4 4",
        "M3 11v-1a4 4 0 0 1 4-4h14",
        "m7 22-4-4 4-4",
        "M21 13v1a4 4 0 0 1-4 4H3",
        "M11 10h1v4",
    )
    val Favorite = icon(
        "heart",
        "M2 9.5a5.5 5.5 0 0 1 9.591-3.676.56.56 0 0 0 .818 0A5.49 5.49 0 0 1 22 9.5c0 2.29-1.5 4-3 5.5l-5.492 5.313a2 2 0 0 1-3 .019L5 15c-1.5-1.5-3-3.2-3-5.5",
        filled = true,
    )
    val FavoriteBorder = icon(
        "heart",
        "M2 9.5a5.5 5.5 0 0 1 9.591-3.676.56.56 0 0 0 .818 0A5.49 5.49 0 0 1 22 9.5c0 2.29-1.5 4-3 5.5l-5.492 5.313a2 2 0 0 1-3 .019L5 15c-1.5-1.5-3-3.2-3-5.5",
    )
    val Radio = icon(
        "radio",
        "M16.247 7.761a6 6 0 0 1 0 8.478",
        "M19.075 4.933a10 10 0 0 1 0 14.134",
        "M4.925 19.067a10 10 0 0 1 0-14.134",
        "M7.753 16.239a6 6 0 0 1 0-8.478",
        "M10 12a2 2 0 1 0 4 0a2 2 0 1 0 -4 0z",
    )
    val Queue = icon(
        "list-end",
        "M16 5H3",
        "M16 12H3",
        "M9 19H3",
        "m16 16-3 3 3 3",
        "M21 5v12a2 2 0 0 1-2 2h-6",
    )
    val Lyrics = icon(
        "mic-vocal",
        "m11 7.601-5.994 8.19a1 1 0 0 0 .1 1.298l.817.818a1 1 0 0 0 1.314.087L15.09 12",
        "M16.5 21.174C15.5 20.5 14.372 20 13 20c-2.058 0-3.928 2.356-6 2s-2.775-3.369-1.5-4.5",
        "M11 7a5 5 0 1 0 10 0a5 5 0 1 0 -10 0z",
    )
    val Mic = icon(
        "mic",
        "M12 19v3",
        "M19 10v2a7 7 0 0 1-14 0v-2",
        "M12 2h0a3 3 0 0 1 3 3v7a3 3 0 0 1 -3 3h-0a3 3 0 0 1 -3 -3v-7a3 3 0 0 1 3 -3z",
    )
    val Palette = icon(
        "palette",
        "M12 22a1 1 0 0 1 0-20 10 9 0 0 1 10 9 5 5 0 0 1-5 5h-2.25a1.75 1.75 0 0 0-1.4 2.8l.3.4a1.75 1.75 0 0 1-1.4 2.8z",
        "M13 6.5a.5 .5 0 1 0 1 0a.5 .5 0 1 0 -1 0z",
        "M17 10.5a.5 .5 0 1 0 1 0a.5 .5 0 1 0 -1 0z",
        "M6 12.5a.5 .5 0 1 0 1 0a.5 .5 0 1 0 -1 0z",
        "M8 7.5a.5 .5 0 1 0 1 0a.5 .5 0 1 0 -1 0z",
    )
    val Moon = icon(
        "moon",
        "M20.985 12.486a9 9 0 1 1-9.473-9.472c.405-.022.617.46.402.803a6 6 0 0 0 8.268 8.268c.344-.215.825-.004.803.401",
    )
    val Edit = icon(
        "pencil",
        "M21.174 6.812a1 1 0 0 0-3.986-3.987L3.842 16.174a2 2 0 0 0-.5.83l-1.321 4.352a.5.5 0 0 0 .623.622l4.353-1.32a2 2 0 0 0 .83-.497z",
        "m15 5 4 4",
    )
    val Delete = icon(
        "trash-2",
        "M10 11v6",
        "M14 11v6",
        "M19 6v14a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2V6",
        "M3 6h18",
        "M8 6V4a2 2 0 0 1 2-2h4a2 2 0 0 1 2 2v2",
    )
    val Move = icon(
        "grip-horizontal",
        "M11 9a1 1 0 1 0 2 0a1 1 0 1 0 -2 0z",
        "M18 9a1 1 0 1 0 2 0a1 1 0 1 0 -2 0z",
        "M4 9a1 1 0 1 0 2 0a1 1 0 1 0 -2 0z",
        "M11 15a1 1 0 1 0 2 0a1 1 0 1 0 -2 0z",
        "M18 15a1 1 0 1 0 2 0a1 1 0 1 0 -2 0z",
        "M4 15a1 1 0 1 0 2 0a1 1 0 1 0 -2 0z",
    )
    val Up = icon(
        "chevron-up",
        "m18 15-6-6-6 6",
    )
    val Down = icon(
        "chevron-down",
        "m6 9 6 6 6-6",
    )
    val Add = icon(
        "plus",
        "M5 12h14",
        "M12 5v14",
    )
    val Check = icon(
        "check",
        "M20 6 9 17l-5-5",
    )
    val Download = icon(
        "download",
        "M12 15V3",
        "M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4",
        "m7 10 5 5 5-5",
    )
    val Person = icon(
        "user",
        "M19 21v-2a4 4 0 0 0-4-4H9a4 4 0 0 0-4 4v2",
        "M8 7a4 4 0 1 0 8 0a4 4 0 1 0 -8 0z",
    )
    /** Three dots, for a menu of everything else. */
    val More = icon(
        "ellipsis",
        "M11 12a1 1 0 1 0 2 0a1 1 0 1 0 -2 0z",
        "M18 12a1 1 0 1 0 2 0a1 1 0 1 0 -2 0z",
        "M4 12a1 1 0 1 0 2 0a1 1 0 1 0 -2 0z",
        filled = true,
    )
    val Album = icon(
        "disc-3",
        "M2 12a10 10 0 1 0 20 0a10 10 0 1 0 -20 0z",
        "M6 12c0-1.7.7-3.2 1.8-4.2",
        "M10 12a2 2 0 1 0 4 0a2 2 0 1 0 -4 0z",
        "M18 12c0 1.7-.7 3.2-1.8 4.2",
    )
    val Note = icon(
        "music",
        "M21 16V3a1 1 0 0 0-1.28-.96l-10 2.917a1 1 0 0 0-.72.96V19",
        "M15 16a3 3 0 1 0 6 0a3 3 0 1 0 -6 0z",
        "M3 19a3 3 0 1 0 6 0a3 3 0 1 0 -6 0z",
    )
    val Refresh = icon(
        "refresh-cw",
        "M3 12a9 9 0 0 1 9-9 9.75 9.75 0 0 1 6.74 2.74L21 8",
        "M21 3v5h-5",
        "M21 12a9 9 0 0 1-9 9 9.75 9.75 0 0 1-6.74-2.74L3 16",
        "M8 16H3v5",
    )
    val Sort = icon(
        "arrow-up-down",
        "m21 16-4 4-4-4",
        "M17 20V4",
        "m3 8 4-4 4 4",
        "M7 4v16",
    )
    val Filter = icon(
        "list-filter",
        "M2 5h20",
        "M6 12h12",
        "M9 19h6",
    )
    val Info = icon(
        "info",
        "M2 12a10 10 0 1 0 20 0a10 10 0 1 0 -20 0z",
        "M12 16v-4",
        "M12 8h.01",
    )
    val Equalizer = icon(
        "audio-lines",
        "M2 10v3",
        "M6 6v11",
        "M10 3v18",
        "M14 8v7",
        "M18 5v13",
        "M22 10v3",
    )
    val PlayNext = icon(
        "list-start",
        "M3 5h6",
        "M3 12h13",
        "M3 19h13",
        "m16 8-3-3 3-3",
        "M21 19V7a2 2 0 0 0-2-2h-6",
    )
    val Phone = icon(
        "smartphone",
        "M8 2h8a2 2 0 0 1 2 2v16a2 2 0 0 1 -2 2h-8a2 2 0 0 1 -2 -2v-16a2 2 0 0 1 2 -2z",
        "M12 18h.01",
    )
    val Offline = icon(
        "wifi-off",
        "M12 20h.01",
        "M8.5 16.429a5 5 0 0 1 7 0",
        "M5 12.859a10 10 0 0 1 5.17-2.69",
        "M19 12.859a10 10 0 0 0-2.007-1.523",
        "M2 8.82a15 15 0 0 1 4.177-2.643",
        "M22 8.82a15 15 0 0 0-11.288-3.764",
        "m2 2 20 20",
    )
    val Close = icon(
        "x",
        "M18 6 6 18",
        "m6 6 12 12",
    )
}

/**
 * A relative move after a close starts from the closed shape's first point,
 * but Android 12 and older start it from the shape's last point, which draws
 * a shape like the previous icon's triangle in the wrong place. Turning those
 * moves into absolute ones draws the same on every version.
 */
internal fun absoluteMovesAfterClose(nodes: List<PathNode>): List<PathNode> {
    var x = 0f
    var y = 0f
    var startX = 0f
    var startY = 0f
    var closed = false
    return nodes.map { node ->
        val out = if (closed && node is PathNode.RelativeMoveTo) PathNode.MoveTo(x + node.dx, y + node.dy) else node
        closed = false
        when (out) {
            is PathNode.MoveTo -> { x = out.x; y = out.y; startX = x; startY = y }
            is PathNode.RelativeMoveTo -> { x += out.dx; y += out.dy; startX = x; startY = y }
            is PathNode.LineTo -> { x = out.x; y = out.y }
            is PathNode.RelativeLineTo -> { x += out.dx; y += out.dy }
            is PathNode.HorizontalTo -> x = out.x
            is PathNode.RelativeHorizontalTo -> x += out.dx
            is PathNode.VerticalTo -> y = out.y
            is PathNode.RelativeVerticalTo -> y += out.dy
            is PathNode.CurveTo -> { x = out.x3; y = out.y3 }
            is PathNode.RelativeCurveTo -> { x += out.dx3; y += out.dy3 }
            is PathNode.ReflectiveCurveTo -> { x = out.x2; y = out.y2 }
            is PathNode.RelativeReflectiveCurveTo -> { x += out.dx2; y += out.dy2 }
            is PathNode.QuadTo -> { x = out.x2; y = out.y2 }
            is PathNode.RelativeQuadTo -> { x += out.dx2; y += out.dy2 }
            is PathNode.ReflectiveQuadTo -> { x = out.x; y = out.y }
            is PathNode.RelativeReflectiveQuadTo -> { x += out.dx; y += out.dy }
            is PathNode.ArcTo -> { x = out.arcStartX; y = out.arcStartY }
            is PathNode.RelativeArcTo -> { x += out.arcStartDx; y += out.arcStartDy }
            PathNode.Close -> { x = startX; y = startY; closed = true }
        }
        out
    }
}
