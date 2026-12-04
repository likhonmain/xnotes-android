package com.xnotes.custom.shapes

import com.xnotes.core.history.Command
import com.xnotes.core.model.CanvasItem
import com.xnotes.core.model.DrawStyle
import com.xnotes.core.model.Page
import com.xnotes.core.model.Rgba
import com.xnotes.core.model.ShapeItem
import com.xnotes.core.model.Stroke
import com.xnotes.core.shapes.ShapeKind
import com.xnotes.core.tools.ShapeConfig
import com.xnotes.core.tools.Tool
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt

/**
 * Live visual attributes of the currently selected pen tool, ready to apply to a selected shape
 * or configure Hold-to-Shape defaults.
 */
data class ActivePenStyle(
    val color: Rgba,
    val shapeWidth: Double,
    val neon: Boolean,
    val neonStrength: Double,
    val dashed: Boolean = false,
    val dashLength: Double = 10.0,
    val dashGap: Double = 8.0,
)

/**
 * Persistent default style applied to freehand strokes snapped via hold-to-shape.
 *
 * When [enabled] is false (factory default), hold-to-shape follows the active pen's colour, width,
 * dash, and neon settings plus [ShapeConfig.fillFor]. When the user taps "Make default" in the
 * Change style popup on any shape, [enabled] turns true and every future hold-to-shape figure uses
 * this saved style automatically. When [followPenStyle] is true, outline colour, width, neon, and
 * neon intensity dynamically follow the currently selected pen while keeping any fill/dash choices.
 */
data class HoldShapeStyle(
    val enabled: Boolean = false,
    /** When true (and [enabled]), outline colour still follows the pen colour drawn with while width/fill/dash/neon use these defaults. */
    val followPenColor: Boolean = false,
    /** When true (and [enabled]), colour, width, neon on/off, and neon intensity all follow the active pen dynamically. */
    val followPenStyle: Boolean = false,
    val strokeColor: Rgba = Rgba(211, 47, 47, 255),
    val strokeWidth: Double = 3.0,
    val fill: Boolean = false,
    /** Custom opaque fill colour, or null to match the resolved outline colour. */
    val fillColor: Rgba? = null,
    val fillAlpha: Double = ShapeConfig.FILL_ALPHA,
    val dashed: Boolean = false,
    val dashLength: Double = 10.0,
    val dashGap: Double = 8.0,
    val neon: Boolean = false,
    val neonStrength: Double = 0.6,
) {
    val isDefault: Boolean get() = this == DEFAULT

    /** Resolve the exact visual properties for a newly hold-snapped shape of [kind]. */
    fun resolveForHold(
        kind: ShapeKind,
        penColor: Rgba,
        penShapeWidth: Double,
        penNeon: Boolean,
        penNeonStrength: Double,
        penDashed: Boolean,
        penDashLength: Double,
        penDashGap: Double,
        shapeConfig: ShapeConfig,
    ): ResolvedShapeStyle {
        val exactPenWidth = penShapeWidth.coerceIn(0.5, DrawStyle.MAX_WIDTH)
        val exactPenNeon = penNeon && !penDashed
        val exactPenNeonStrength = penNeonStrength.coerceIn(0.0, 1.0)
        val exactPenDashLen = penDashLength.coerceIn(2.0, 40.0)
        val exactPenDashGap = penDashGap.coerceIn(2.0, 40.0)

        // Default mode (not enabled, or explicitly following pen style): reproduce the active pen's
        // exact attributes verbatim (zero shrinkage, zero unexpected fill/dash overrides).
        if (!enabled || followPenStyle) {
            val resolvedFill = if (enabled && fill && kind.isClosed) {
                (fillColor ?: penColor.withAlpha(255))
                    .scaleAlpha(fillAlpha.coerceIn(ShapeConfig.FILL_ALPHA_MIN, ShapeConfig.FILL_ALPHA_MAX))
            } else {
                null
            }
            return ResolvedShapeStyle(
                color = penColor,
                width = exactPenWidth,
                fill = resolvedFill,
                neon = exactPenNeon,
                neonStrength = exactPenNeonStrength,
                dashed = penDashed,
                dashLength = exactPenDashLen,
                dashGap = exactPenDashGap,
            )
        }
        val outline = if (followPenColor) penColor else strokeColor
        val resolvedWidth = strokeWidth.coerceIn(0.5, DrawStyle.MAX_WIDTH)
        val resolvedNeon = neon && !dashed
        val resolvedNeonStrength = neonStrength.coerceIn(0.0, 1.0)
        val resolvedDashLength = dashLength.coerceIn(2.0, 40.0)
        val resolvedDashGap = dashGap.coerceIn(2.0, 40.0)
        val resolvedFill = if (fill && kind.isClosed) {
            (fillColor ?: outline.withAlpha(255))
                .scaleAlpha(fillAlpha.coerceIn(ShapeConfig.FILL_ALPHA_MIN, ShapeConfig.FILL_ALPHA_MAX))
        } else {
            null
        }
        return ResolvedShapeStyle(
            color = outline,
            width = resolvedWidth,
            fill = resolvedFill,
            neon = resolvedNeon,
            neonStrength = resolvedNeonStrength,
            dashed = dashed,
            dashLength = resolvedDashLength,
            dashGap = resolvedDashGap,
        )
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("enabled", enabled)
        put("follow_pen_color", followPenColor)
        if (followPenStyle) put("follow_pen_style", true)
        put("stroke_color", rgbaArr(strokeColor))
        put("stroke_width", strokeWidth)
        put("fill", fill)
        fillColor?.let { put("fill_color", rgbaArr(it)) }
        put("fill_alpha", fillAlpha)
        put("dashed", dashed)
        put("dash_length", dashLength)
        put("dash_gap", dashGap)
        put("neon", neon)
        put("neon_strength", neonStrength)
    }

    companion object {
        val DEFAULT = HoldShapeStyle()

        /**
         * Exact visual stroke width for a Hold-to-Draw snap with ZERO upstream `0.675` shrinkage:
         * - When pressure is off (or dashed pen): exact `1.0 × stroke.config.baseWidth`.
         * - When pressure is on: the actual rendered body width from the live stroke's interior
         *   pressure-modulated ribbon (`2 × halfWidth`, 65th percentile skipping touch-down/dwell
         *   endpoints), so the snapped shape stays pixel-identical to what the user just drew.
         */
        fun exactPenHoldWidth(stroke: Stroke): Double {
            val base = stroke.config.baseWidth.coerceIn(0.5, DrawStyle.MAX_WIDTH)
            if (!stroke.config.pressureEnabled || stroke.tool == Tool.DASHED) return base
            val hws = stroke.geometry().halfWidths
            if (hws.isEmpty()) return base
            val n = hws.size
            val trim = if (n >= 8) (n * 0.15).toInt().coerceAtMost(n / 4) else 0
            val sampled = DoubleArray(n - 2 * trim)
            var count = 0
            for (i in trim until (n - trim)) {
                val d = hws[i].toDouble() * 2.0
                if (d.isFinite() && d > 0.0) sampled[count++] = d
            }
            if (count == 0) return base
            sampled.sort(0, count)
            val idx = ((count - 1) * 0.65).roundToInt().coerceIn(0, count - 1)
            return sampled[idx].coerceIn(0.5, DrawStyle.MAX_WIDTH)
        }

        /**
         * Exact ink colour for a Hold-to-Draw snap: full-alpha body when neon is enabled, or the
         * stroke's opacity-scaled render colour when pen opacity is enabled.
         */
        fun exactPenHoldColor(stroke: Stroke): Rgba = when {
            stroke.config.neon && stroke.tool != Tool.DASHED -> stroke.config.rgba.withAlpha(255)
            stroke.config.opacityEnabled -> stroke.renderColor
            else -> stroke.config.rgba
        }

        fun fromSnapshot(
            snap: ShapeStyleSnapshot,
            followPenColor: Boolean = false,
            followPenStyle: Boolean = false,
        ): HoldShapeStyle =
            HoldShapeStyle(
                enabled = true,
                followPenColor = followPenColor || followPenStyle,
                followPenStyle = followPenStyle,
                strokeColor = snap.strokeColor,
                strokeWidth = snap.strokeWidth.coerceIn(0.5, DrawStyle.MAX_WIDTH),
                fill = snap.fill,
                fillColor = snap.fillColor?.copy(a = 255),
                fillAlpha = snap.fillAlpha.coerceIn(ShapeConfig.FILL_ALPHA_MIN, ShapeConfig.FILL_ALPHA_MAX),
                dashed = snap.dashed,
                dashLength = snap.dashLength.coerceIn(2.0, 40.0),
                dashGap = snap.dashGap.coerceIn(2.0, 40.0),
                neon = snap.neon,
                neonStrength = snap.neonStrength.coerceIn(0.0, 1.0),
            )

        fun fromJson(o: JSONObject?): HoldShapeStyle {
            if (o == null) return DEFAULT
            val followStyle = o.optBoolean("follow_pen_style", false)
            return HoldShapeStyle(
                enabled = o.optBoolean("enabled", false),
                followPenColor = o.optBoolean("follow_pen_color", false) || followStyle,
                followPenStyle = followStyle,
                strokeColor = parseRgba(o.optJSONArray("stroke_color")) ?: DEFAULT.strokeColor,
                strokeWidth = o.optDouble("stroke_width", DEFAULT.strokeWidth).coerceIn(1.0, 80.0),
                fill = o.optBoolean("fill", false),
                fillColor = parseRgba(o.optJSONArray("fill_color")),
                fillAlpha = o.optDouble("fill_alpha", ShapeConfig.FILL_ALPHA)
                    .coerceIn(ShapeConfig.FILL_ALPHA_MIN, ShapeConfig.FILL_ALPHA_MAX),
                dashed = o.optBoolean("dashed", false),
                dashLength = o.optDouble("dash_length", 10.0).coerceIn(2.0, 40.0),
                dashGap = o.optDouble("dash_gap", 8.0).coerceIn(2.0, 40.0),
                neon = o.optBoolean("neon", false),
                neonStrength = o.optDouble("neon_strength", 0.6).coerceIn(0.0, 1.0),
            )
        }

        private fun rgbaArr(c: Rgba): JSONArray = JSONArray().put(c.r).put(c.g).put(c.b).put(c.a)

        private fun parseRgba(a: JSONArray?): Rgba? {
            if (a == null || a.length() < 3) return null
            return Rgba(
                a.optInt(0, 0).coerceIn(0, 255),
                a.optInt(1, 0).coerceIn(0, 255),
                a.optInt(2, 0).coerceIn(0, 255),
                a.optInt(3, 255).coerceIn(0, 255),
            )
        }
    }
}

data class ResolvedShapeStyle(
    val color: Rgba,
    val width: Double,
    val fill: Rgba?,
    val neon: Boolean,
    val neonStrength: Double,
    val dashed: Boolean,
    val dashLength: Double,
    val dashGap: Double,
)

/**
 * Editable visual style snapshot for selected [ShapeItem]s in the "Change style" popup.
 */
data class ShapeStyleSnapshot(
    val strokeColor: Rgba,
    val strokeWidth: Double,
    val hasClosedShape: Boolean,
    val fill: Boolean,
    /** Custom opaque fill colour, or null when fill matches outline colour. */
    val fillColor: Rgba?,
    val fillAlpha: Double,
    val dashed: Boolean,
    val dashLength: Double,
    val dashGap: Double,
    val neon: Boolean,
    val neonStrength: Double,
) {
    /** Apply the shape-specific styling fields (fill, dash, neon) to [item]. */
    fun applyExtrasTo(item: ShapeItem) {
        if (item.isFill) return
        if (item.shape.isClosed) {
            item.fillRgba = if (fill) {
                val base = fillColor ?: item.strokeRgba
                val a = (fillAlpha.coerceIn(ShapeConfig.FILL_ALPHA_MIN, ShapeConfig.FILL_ALPHA_MAX) * 255.0).roundToInt().coerceIn(1, 255)
                base.copy(a = a)
            } else {
                null
            }
        }
        item.dashed = dashed
        item.dashLength = dashLength.coerceIn(2.0, 40.0)
        item.dashGap = dashGap.coerceIn(2.0, 40.0)
        item.neon = neon
        item.neonStrength = neonStrength.coerceIn(0.0, 1.0)
    }

    companion object {
        fun fromShapes(shapes: List<ShapeItem>): ShapeStyleSnapshot? {
            val editable = shapes.filter { !it.isFill }
            val first = editable.firstOrNull() ?: return null
            val hasClosed = editable.any { it.shape.isClosed }
            val filledShape = editable.firstOrNull { it.shape.isClosed && it.fillRgba != null }
            val existingFill = filledShape?.fillRgba
            val fillMatchesOutline = existingFill != null &&
                existingFill.r == filledShape.strokeRgba.r &&
                existingFill.g == filledShape.strokeRgba.g &&
                existingFill.b == filledShape.strokeRgba.b
            return ShapeStyleSnapshot(
                strokeColor = first.strokeRgba.copy(a = 255),
                strokeWidth = first.strokeWidth,
                hasClosedShape = hasClosed,
                fill = existingFill != null,
                fillColor = if (existingFill != null && !fillMatchesOutline) existingFill.copy(a = 255) else null,
                fillAlpha = existingFill?.let { (it.a / 255.0).coerceIn(ShapeConfig.FILL_ALPHA_MIN, ShapeConfig.FILL_ALPHA_MAX) }
                    ?: ShapeConfig.FILL_ALPHA,
                dashed = first.dashed,
                dashLength = first.dashLength,
                dashGap = first.dashGap,
                neon = first.neon,
                neonStrength = first.neonStrength,
            )
        }
    }
}

/** Exact per-shape visual state snapshot used for single-step Undo/Redo of shape style edits. */
data class ShapeAppearance(
    val fillRgba: Rgba?,
    val dashed: Boolean,
    val dashLength: Double,
    val dashGap: Double,
    val neon: Boolean,
    val neonStrength: Double,
) {
    fun applyTo(item: ShapeItem) {
        item.fillRgba = fillRgba
        item.dashed = dashed
        item.dashLength = dashLength
        item.dashGap = dashGap
        item.neon = neon
        item.neonStrength = neonStrength
    }

    companion object {
        fun of(item: ShapeItem): ShapeAppearance = ShapeAppearance(
            fillRgba = item.fillRgba,
            dashed = item.dashed,
            dashLength = item.dashLength,
            dashGap = item.dashGap,
            neon = item.neon,
            neonStrength = item.neonStrength,
        )
    }
}

/** Atomic undoable command updating fill, dash, and neon properties on one or more [ShapeItem]s. */
class RestyleShapeExtras(private val entries: List<Entry>) : Command {
    class Entry(val shape: ShapeItem, val before: ShapeAppearance, val after: ShapeAppearance)

    override fun redo() {
        for (e in entries) e.after.applyTo(e.shape)
    }

    override fun undo() {
        for (e in entries) e.before.applyTo(e.shape)
    }

    override fun touched(locate: (CanvasItem) -> Page?): List<Pair<Page, CanvasItem>> =
        entries.mapNotNull { e -> locate(e.shape)?.let { it to e.shape } }
}
