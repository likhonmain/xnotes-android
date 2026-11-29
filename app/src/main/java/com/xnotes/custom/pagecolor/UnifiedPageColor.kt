package com.xnotes.custom.pagecolor

import com.xnotes.canvas.PdfColorFilter
import com.xnotes.canvas.PdfPageFilter
import com.xnotes.canvas.ViewOverrides
import com.xnotes.canvas.ViewSettings
import com.xnotes.core.model.Document
import com.xnotes.core.model.Page
import com.xnotes.core.model.Rgba
import com.xnotes.core.model.resolvedPageColor

/**
 * Unified page-color and template-import helpers for XNotes MD.
 *
 * Bridges global paper preference ([com.xnotes.settings.Preferences.pageColor]), per-note
 * ("All Pages") and per-page [com.xnotes.core.model.PageStyle.pageColor], and PDF rendering
 * filters so imported PDFs and blank pages obey the exact same paper-color hierarchy instead
 * of forcing dark-mode PDF inversion when the user chose white/light paper.
 */
object UnifiedPageColor {

    /** Pure white paper constant. */
    val WHITE = Rgba(255, 255, 255, 255)

    /** True when the leading bytes match the `%PDF-` header of a PDF document. */
    fun isPdfMagic(head: ByteArray, len: Int = head.size): Boolean =
        len >= 5 &&
            head[0] == 0x25.toByte() && // %
            head[1] == 0x50.toByte() && // P
            head[2] == 0x44.toByte() && // D
            head[3] == 0x46.toByte() && // F
            head[4] == 0x2D.toByte()    // -

    /** True when the leading bytes match PNG, JPEG, or WebP raster image magic bytes. */
    fun isRasterImageMagic(head: ByteArray, len: Int = head.size): Boolean {
        if (len >= 4 &&
            head[0] == 0x89.toByte() && head[1] == 0x50.toByte() &&
            head[2] == 0x4E.toByte() && head[3] == 0x47.toByte()
        ) return true // PNG
        if (len >= 3 &&
            head[0] == 0xFF.toByte() && head[1] == 0xD8.toByte() && head[2] == 0xFF.toByte()
        ) return true // JPEG
        if (len >= 12 &&
            head[0] == 'R'.code.toByte() && head[1] == 'I'.code.toByte() &&
            head[2] == 'F'.code.toByte() && head[3] == 'F'.code.toByte() &&
            head[8] == 'W'.code.toByte() && head[9] == 'E'.code.toByte() &&
            head[10] == 'B'.code.toByte() && head[11] == 'P'.code.toByte()
        ) return true // WebP
        return false
    }

    /**
     * Whether the global/effective default paper is dark. Used to select light vs. dark PDF
     * [ViewSettings] defaults so choosing White page color in dark UI mode never auto-inverts PDFs.
     */
    fun shouldUseDarkViewDefaults(globalPageColor: Rgba?, themePaper: Rgba): Boolean =
        (globalPageColor ?: themePaper).luminance() < 0.5

    /** True when the user explicitly adjusted any PDF colour filter slider/blend on this note. */
    fun hasExplicitColorFilters(overrides: ViewOverrides): Boolean =
        overrides.contrast != null ||
            overrides.invert != null ||
            overrides.brightness != null ||
            overrides.sepia != null ||
            overrides.multiply != null ||
            overrides.screen != null

    /** True when [c] is pure or near-pure white (within 7/255 per channel). */
    fun isNearWhite(c: Rgba): Boolean = c.r >= 248 && c.g >= 248 && c.b >= 248

    /**
     * Resolves the effective [PdfPageFilter] for a specific [page] in [doc]:
     * 1. Explicit per-note PDF filter overrides (View -> PDF Filters) always win.
     * 2. Otherwise, if a page/document/global paper colour is explicitly set:
     *    - Pure/near white -> [PdfPageFilter.NONE] (original crisp white PDF, never inverted).
     *    - Light tinted paper (cream/sepia/pastel) -> soft multiply tint with that exact paper color.
     *    - Dark paper (dark grey/OLED black/navy) -> invert + screen tint onto that dark paper, keeping images true.
     * 3. Otherwise (following system/theme paper with no explicit colour override), falls back to [viewSettings].
     */
    fun effectivePdfFilterForPage(
        page: Page,
        doc: Document,
        globalPageColor: Rgba?,
        viewSettings: ViewSettings,
        viewOverrides: ViewOverrides = ViewOverrides(),
    ): PdfPageFilter {
        if (hasExplicitColorFilters(viewOverrides)) {
            return PdfPageFilter.of(
                viewSettings.contrast,
                viewSettings.invert,
                viewSettings.brightness,
                viewSettings.sepia,
                viewSettings.multiply,
                viewSettings.screen,
                keepImages = viewSettings.keepImages,
            )
        }
        val resolved = page.resolvedPageColor(doc, globalPageColor)
        if (resolved != null) {
            return when {
                isNearWhite(resolved) -> PdfPageFilter.NONE
                resolved.luminance() >= 0.5 -> PdfPageFilter.of(
                    contrast = 100,
                    invert = 0,
                    brightness = 100,
                    sepia = 0,
                    multiply = resolved.copy(a = 255),
                    screen = PdfColorFilter.SCREEN_OFF,
                    keepImages = true,
                )
                else -> PdfPageFilter.of(
                    contrast = 100,
                    invert = 100,
                    brightness = 100,
                    sepia = 0,
                    multiply = PdfColorFilter.MULTIPLY_OFF,
                    screen = resolved.copy(a = 255),
                    keepImages = true,
                )
            }
        }
        return PdfPageFilter.of(
            viewSettings.contrast,
            viewSettings.invert,
            viewSettings.brightness,
            viewSettings.sepia,
            viewSettings.multiply,
            viewSettings.screen,
            keepImages = viewSettings.keepImages,
        )
    }

    /**
     * Smart initial paper colour when the user unchecks "Page colour follows theme":
     * picks crisp White when the active theme paper is dark (the overwhelmingly common reason
     * users disable theme-following), or warm off-white/dark contrast if already light.
     */
    fun defaultUnfollowedPaper(themePaper: Rgba, swatches: List<Rgba>): Rgba =
        if (themePaper.luminance() < 0.5) WHITE else swatches.firstOrNull { it != themePaper } ?: WHITE
}
