package com.xnotes.custom.floating

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/**
 * Self-contained Compose [ImageVector] line icons for the floating document window and
 * drag-tab-to-split overlay, matching XNotes's 24x24 Lucide/Feather stroke language.
 *
 * Every subpath opens with an absolute `M` moveto so joined path segments stay anchored
 * in the 24x24 viewport.
 */
object FloatingIcons {

    private fun icon(vararg pathData: String): ImageVector = build(pathData, filled = false)

    private fun solid(vararg pathData: String): ImageVector = build(pathData, filled = true)

    private fun build(pathData: Array<out String>, filled: Boolean): ImageVector {
        val nodes = PathParser().parsePathString(pathData.joinToString(" ")).toNodes()
        return ImageVector.Builder(
            name = "xn_floating",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).addPath(
            pathData = nodes,
            fill = if (filled) SolidColor(Color.White) else null,
            stroke = if (filled) null else SolidColor(Color.White),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        ).build()
    }

    private fun circle(cx: Double, cy: Double, r: Double): String =
        "M ${cx - r} $cy a $r $r 0 1 0 ${2 * r} 0 a $r $r 0 1 0 ${-2 * r} 0"

    private fun roundRect(x: Double, y: Double, w: Double, h: Double, r: Double): String =
        "M ${x + r} $y h ${w - 2 * r} a $r $r 0 0 1 $r $r v ${h - 2 * r} " +
            "a $r $r 0 0 1 ${-r} $r h ${-(w - 2 * r)} a $r $r 0 0 1 ${-r} ${-r} " +
            "v ${-(h - 2 * r)} a $r $r 0 0 1 $r ${-r} Z"

    /** Six-dot tactile drag grip (2 columns × 3 rows). */
    val dragGrip: ImageVector by lazy {
        solid(
            circle(9.0, 6.0, 1.35),
            circle(9.0, 12.0, 1.35),
            circle(9.0, 18.0, 1.35),
            circle(15.0, 6.0, 1.35),
            circle(15.0, 12.0, 1.35),
            circle(15.0, 18.0, 1.35),
        )
    }

    /** Minimize floating card into a compact draggable pill. */
    val minimize: ImageVector by lazy {
        icon("M5 12h14")
    }

    /** Restore back into a floating card (from fullscreen or minimized pill). */
    val restoreFloating: ImageVector by lazy {
        icon(
            "M21 9V6a2 2 0 0 0-2-2H5a2 2 0 0 0-2 2v12a2 2 0 0 0 2 2h4",
            roundRect(12.0, 12.0, 9.0, 8.0, 1.5),
        )
    }

    /** Dock the floating document into a side-by-side split pane. */
    val dockSplit: ImageVector by lazy {
        icon(
            roundRect(3.0, 4.0, 18.0, 16.0, 2.0),
            "M12 4v16",
        )
    }

    /** Expand into tool-free full-screen viewing mode. */
    val fullscreen: ImageVector by lazy {
        icon(
            "M15 3h6v6",
            "M9 21H3v-6",
            "M21 3l-7 7",
            "M3 21l7-7",
        )
    }

    /** Close (`×`). */
    val close: ImageVector by lazy {
        icon(
            "M18 6L6 18",
            "M6 6l12 12",
        )
    }

    /** Previous page chevron. */
    val chevronLeft: ImageVector by lazy {
        icon("M15 18l-6-6 6-6")
    }

    /** Next page chevron. */
    val chevronRight: ImageVector by lazy {
        icon("M9 18l6-6-6-6")
    }

    /** Fit/reset view icon for infinite canvas / fit-width. */
    val fitReset: ImageVector by lazy {
        icon(
            "M4 8V6a2 2 0 0 1 2-2h2",
            "M4 16v2a2 2 0 0 0 2 2h2",
            "M16 4h2a2 2 0 0 1 2 2v2",
            "M16 20h2a2 2 0 0 0 2-2v-2",
            "M9 12h6",
            "M12 9v6",
        )
    }

    /** Error / alert circle for failed document loads. */
    val alertCircle: ImageVector by lazy {
        icon(
            circle(12.0, 12.0, 9.0),
            "M12 8v4",
            "M12 16h0.01",
        )
    }

    /** Split drop preview: left pane highlighted. */
    val splitLeft: ImageVector by lazy {
        icon(
            roundRect(3.0, 4.0, 18.0, 16.0, 2.0),
            "M11 4v16",
            "M7 9v6",
        )
    }

    /** Split drop preview: right pane highlighted. */
    val splitRight: ImageVector by lazy {
        icon(
            roundRect(3.0, 4.0, 18.0, 16.0, 2.0),
            "M13 4v16",
            "M17 9v6",
        )
    }

    /** Split drop preview: top pane highlighted (portrait). */
    val splitTop: ImageVector by lazy {
        icon(
            roundRect(3.0, 4.0, 18.0, 16.0, 2.0),
            "M3 11h18",
            "M9 7.5h6",
        )
    }

    /** Split drop preview: bottom pane highlighted (portrait). */
    val splitBottom: ImageVector by lazy {
        icon(
            roundRect(3.0, 4.0, 18.0, 16.0, 2.0),
            "M3 13h18",
            "M9 16.5h6",
        )
    }

    /** Floating window drop preview: elevated center window card. */
    val floatingWindow: ImageVector by lazy {
        icon(
            roundRect(3.0, 4.0, 18.0, 16.0, 2.0),
            roundRect(8.0, 8.0, 10.0, 8.0, 1.5),
        )
    }
}
