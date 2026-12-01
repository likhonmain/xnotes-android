package com.xnotes.custom.tabs

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/**
 * Self-contained 24x24 Lucide-style line icons for the Tab Bar and customizable `ToolbarItem.TABS`
 * button. Every path segment opens with an absolute moveto (`M`).
 */
object TabIcons {

    private fun icon(vararg pathData: String): ImageVector {
        val nodes = PathParser().parsePathString(pathData.joinToString(" ")).toNodes()
        return ImageVector.Builder(
            name = "xnotes_tab_icon",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).addPath(
            pathData = nodes,
            fill = null,
            stroke = SolidColor(Color.White),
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

    /** Browser-style tabs toggle icon: rounded frame with top tab strip and active left tab. */
    val tabs: ImageVector = icon(
        roundRect(2.5, 4.0, 19.0, 16.0, 2.0),
        "M9.5 4v5.5h12",
        "M15.5 4v5.5",
    )

    /** Picture-in-picture / floating window card over a main workspace frame. */
    val floatingWindow: ImageVector = icon(
        "M21 9V6a2 2 0 0 0-2-2H5a2 2 0 0 0-2 2v12a2 2 0 0 0 2 2h4",
        roundRect(11.0, 11.0, 10.0, 9.0, 2.0),
        "M11 14.5h10",
    )

    /** Side-by-side split screen panes. */
    val splitScreen: ImageVector = icon(
        roundRect(3.0, 4.0, 18.0, 16.0, 2.0),
        "M12 4v16",
    )

    /** Unsplit / close split divider icon. */
    val unsplit: ImageVector = icon(
        roundRect(3.0, 4.0, 18.0, 16.0, 2.0),
        "M12 4v4.5",
        "M12 15.5V20",
        "M9 12h6",
    )

    /** Swap left/right split sides. */
    val swapSides: ImageVector = icon(
        "M7 8l-4 4 4 4",
        "M3 12h18",
        "M17 8l4 4-4 4",
    )

    /** Move tab to the first slot. */
    val moveFirst: ImageVector = icon(
        "M4 5h16",
        "M12 19V9",
        "M8 13l4-4 4 4",
    )

    /** Paged `.xnote` document icon. */
    val noteDoc: ImageVector = icon(
        "M14 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V8Z",
        "M14 2v6h6",
        "M8 13h8",
        "M8 17h5",
    )

    /** PDF document icon. */
    val pdfDoc: ImageVector = icon(
        "M4 11V4a2 2 0 0 1 2-2h9l5 5v4",
        "M14 2v4a2 2 0 0 0 2 2h4",
        "M4.5 21v-6h1.5a1.5 1.5 0 0 1 0 3h-1.5",
        "M10.5 15v6h1a2 2 0 0 0 2-2v-2a2 2 0 0 0-2-2Z",
        "M19.5 15h-3v6",
        "M16.5 18h2",
    )

    /** Infinite `.xcanvas` grid icon. */
    val canvasDoc: ImageVector = icon(
        roundRect(3.0, 3.0, 18.0, 18.0, 2.0),
        "M3 9h18",
        "M3 15h18",
        "M9 3v18",
        "M15 3v18",
    )

    val openFolder: ImageVector = icon(
        "M22 19a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h5l2 3h9a2 2 0 0 1 2 2Z",
    )

    val close: ImageVector = icon(
        "M18 6 6 18",
        "M6 6l12 12",
    )

    val more: ImageVector = icon(
        circle(12.0, 5.0, 1.0),
        circle(12.0, 12.0, 1.0),
        circle(12.0, 19.0, 1.0),
    )

    val chevronDown: ImageVector = icon("M6 9l6 6 6-6")

    val palette: ImageVector = icon(
        "M12 2C6.5 2 2 6.5 2 12s4.5 10 10 10c.93 0 1.65-.75 1.65-1.69 0-.44-.18-.83-.44-1.12-.29-.29-.44-.65-.44-1.13a1.64 1.64 0 0 1 1.67-1.67h2c3.05 0 5.55-2.5 5.55-5.55C21.97 6.01 17.46 2 12 2Z",
        circle(13.5, 6.5, 0.5),
        circle(17.5, 10.5, 0.5),
        circle(8.5, 7.5, 0.5),
        circle(6.5, 12.5, 0.5),
    )

    val check: ImageVector = icon("M20 6 9 17l-5-5")
}
