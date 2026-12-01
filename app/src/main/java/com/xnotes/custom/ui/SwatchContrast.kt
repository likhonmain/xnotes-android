package com.xnotes.custom.ui

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.xnotes.core.model.Rgba
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * WCAG relative-luminance contrast helpers for ink & colour palette swatches.
 *
 * Guarantees that every colour swatch (including pure black on OLED/dark toolbars and pure white on
 * light toolbars) has:
 * - a clearly visible hairline edge even when unselected,
 * - a guaranteed-contrast outer selection ring (switching from the swatch's own hue to crisp
 *   luminous off-white on dark surfaces or deep graphite on light surfaces whenever contrast drops
 *   below 3.0:1),
 * - an outer-only soft radial halo glow that highlights the active swatch without muddying the gap,
 * - and a high-contrast inner active dot for instant visual confirmation.
 */
object SwatchContrast {

    /** Minimum WCAG contrast ratio for using the swatch's own colour as its selection ring. */
    const val MIN_RING_CONTRAST = 3.0

    /** Below this contrast ratio, an unselected colour disc gets a stronger visibility hairline. */
    const val LOW_DISC_CONTRAST = 2.2

    private val LIGHT_RING = Rgba(242, 244, 248, 255)
    private val DARK_RING = Rgba(28, 30, 36, 255)

    private val DARK_SURF_STRONG_BORDER = Rgba(255, 255, 255, 145)
    private val DARK_SURF_SUBTLE_BORDER = Rgba(255, 255, 255, 44)
    private val LIGHT_SURF_STRONG_BORDER = Rgba(0, 0, 0, 115)
    private val LIGHT_SURF_SUBTLE_BORDER = Rgba(0, 0, 0, 38)

    private val LIGHT_CENTER_DOT = Rgba(255, 255, 255, 238)
    private val DARK_CENTER_DOT = Rgba(24, 24, 28, 228)

    /** Standard WCAG 2.1 sRGB relative luminance in [0.0, 1.0]. */
    fun relativeLuminance(c: Rgba): Double {
        fun lin(channel: Int): Double {
            val v = channel.coerceIn(0, 255) / 255.0
            return if (v <= 0.03928) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * lin(c.r) + 0.7152 * lin(c.g) + 0.0722 * lin(c.b)
    }

    /** WCAG 2.1 contrast ratio in [1.0, 21.0]. */
    fun contrastRatio(a: Rgba, b: Rgba): Double {
        val la = relativeLuminance(a)
        val lb = relativeLuminance(b)
        val hi = max(la, lb)
        val lo = min(la, lb)
        return (hi + 0.05) / (lo + 0.05)
    }

    /**
     * Selection ring colour for [swatch] sitting over [surface]:
     * uses [swatch] itself when it has strong contrast (>= 3.0:1) against [surface], else switches
     * to luminous off-white (on dark/OLED surfaces) or deep graphite (on light surfaces).
     */
    fun selectionRingColor(swatch: Rgba, surface: Rgba): Rgba {
        val opaqueSwatch = swatch.copy(a = 255)
        val opaqueSurface = surface.copy(a = 255)
        if (contrastRatio(opaqueSwatch, opaqueSurface) >= MIN_RING_CONTRAST) return opaqueSwatch
        return if (relativeLuminance(opaqueSurface) < 0.5) LIGHT_RING else DARK_RING
    }

    /**
     * Contrast-adaptive hairline around the colour disc itself so pure black on OLED black or pure
     * white on white stays clearly visible even when unselected.
     */
    fun discBorderColor(swatch: Rgba, surface: Rgba): Rgba {
        val opaqueSwatch = swatch.copy(a = 255)
        val opaqueSurface = surface.copy(a = 255)
        val darkSurface = relativeLuminance(opaqueSurface) < 0.5
        val lowContrast = contrastRatio(opaqueSwatch, opaqueSurface) < LOW_DISC_CONTRAST
        return when {
            darkSurface && lowContrast -> DARK_SURF_STRONG_BORDER
            darkSurface -> DARK_SURF_SUBTLE_BORDER
            lowContrast -> LIGHT_SURF_STRONG_BORDER
            else -> LIGHT_SURF_SUBTLE_BORDER
        }
    }

    /** High-contrast tiny center indicator dot inside an active swatch disc. */
    fun centerIndicatorColor(swatch: Rgba): Rgba =
        if (relativeLuminance(swatch.copy(a = 255)) < 0.42) LIGHT_CENTER_DOT else DARK_CENTER_DOT

    /** Recommended outer-halo peak alpha for [surface] (luminous on dark, gentle shadow-like on light). */
    fun outerGlowAlpha(surface: Rgba): Float =
        if (relativeLuminance(surface.copy(a = 255)) < 0.5) 0.44f else 0.26f
}

/**
 * Draws a crisp outer-only luminous halo around a circular selected swatch without clouding the
 * inner ring-to-disc gap.
 */
internal fun Modifier.swatchOuterGlow(
    ringColor: Color,
    peakAlpha: Float,
    spread: Dp = 5.dp,
): Modifier = drawBehind {
    val ringRadius = size.minDimension / 2f
    if (ringRadius <= 0f || peakAlpha <= 0f) return@drawBehind
    val glowRadius = ringRadius + spread.toPx()
    val edgeStop = ((ringRadius - 0.5.dp.toPx()) / glowRadius).coerceIn(0.05f, 0.92f)
    val midStop = (edgeStop + (1f - edgeStop) * 0.45f).coerceIn(edgeStop + 0.01f, 0.99f)
    drawCircle(
        brush = Brush.radialGradient(
            colorStops = arrayOf(
                0f to Color.Transparent,
                (edgeStop - 0.02f).coerceAtLeast(0f) to Color.Transparent,
                edgeStop to ringColor.copy(alpha = peakAlpha),
                midStop to ringColor.copy(alpha = peakAlpha * 0.35f),
                1f to Color.Transparent,
            ),
            center = Offset(size.width / 2f, size.height / 2f),
            radius = glowRadius,
        ),
        radius = glowRadius,
    )
}
