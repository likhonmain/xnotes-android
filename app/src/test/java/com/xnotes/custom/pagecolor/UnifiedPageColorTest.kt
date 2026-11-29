package com.xnotes.custom.pagecolor

import com.xnotes.canvas.PdfColorFilter
import com.xnotes.canvas.PdfPageFilter
import com.xnotes.canvas.ViewOverrides
import com.xnotes.canvas.ViewSettings
import com.xnotes.core.model.Document
import com.xnotes.core.model.PageStyle
import com.xnotes.core.model.Rgba
import com.xnotes.settings.SwatchRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UnifiedPageColorTest {

    @Test
    fun detectsPdfAndRasterImageMagicBytesAccurately() {
        assertTrue(UnifiedPageColor.isPdfMagic("%PDF-1.7\n".toByteArray()))
        assertTrue(UnifiedPageColor.isPdfMagic("%PDF-1.4 binary".toByteArray()))
        assertFalse(UnifiedPageColor.isPdfMagic("{\"xtemplate\":1}".toByteArray()))
        assertFalse(UnifiedPageColor.isPdfMagic("PK\u0003\u0004".toByteArray()))
        assertFalse(UnifiedPageColor.isPdfMagic("%PDF".toByteArray()))

        assertTrue(UnifiedPageColor.isRasterImageMagic(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A)))
        assertTrue(UnifiedPageColor.isRasterImageMagic(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte())))
        assertTrue(UnifiedPageColor.isRasterImageMagic("RIFF1234WEBP".toByteArray()))
        assertFalse(UnifiedPageColor.isRasterImageMagic("RIFF1234WAVE".toByteArray()))
        assertFalse(UnifiedPageColor.isRasterImageMagic("%PDF-1.7".toByteArray()))
    }

    @Test
    fun whiteGlobalPageColorPreventsDarkModePdfAutoInversion() {
        val darkThemePaper = Rgba(22, 22, 22, 255)
        val white = Rgba(255, 255, 255, 255)

        // With dark UI theme + "follow theme" (global == null), dark defaults apply.
        assertTrue(UnifiedPageColor.shouldUseDarkViewDefaults(null, darkThemePaper))
        // With dark UI theme + explicit White page color, dark PDF defaults MUST NOT activate!
        assertFalse(UnifiedPageColor.shouldUseDarkViewDefaults(white, darkThemePaper))
        // Even if dark ViewSettings (invert = 95) were still supplied, explicit white paper produces PdfPageFilter.NONE!
        val doc = Document.blankPixels(2, 1000.0, 1400.0)
        val darkVs = ViewSettings.factory(dark = true)
        val filter = UnifiedPageColor.effectivePdfFilterForPage(
            page = doc.pages[0],
            doc = doc,
            globalPageColor = white,
            viewSettings = darkVs,
            viewOverrides = ViewOverrides(),
        )
        assertNull("White global paper must never invert imported PDFs", filter.pageMatrix)
    }

    @Test
    fun singlePageAndAllPagesColorAffectPdfFilterIndependently() {
        val doc = Document.blankPixels(2, 1000.0, 1400.0)
        val white = Rgba(255, 255, 255, 255)
        val cream = Rgba(247, 243, 233, 255)
        val dark = Rgba(22, 22, 22, 255)
        val lightVs = ViewSettings.factory(dark = false)

        // All pages = White, Page 2 = Cream
        doc.style = PageStyle(pageColor = white)
        doc.pages[1].style = PageStyle(pageColor = cream)

        val f0 = UnifiedPageColor.effectivePdfFilterForPage(doc.pages[0], doc, null, lightVs)
        val f1 = UnifiedPageColor.effectivePdfFilterForPage(doc.pages[1], doc, null, lightVs)
        assertNull("Page 1 is pure white -> identity filter", f0.pageMatrix)
        assertNotNull("Page 2 is cream -> multiply tint matrix", f1.pageMatrix)
        val outCream = PdfColorFilter.apply(f1.pageMatrix!!, white)
        assertEquals(cream.r, outCream.r)
        assertEquals(cream.g, outCream.g)
        assertEquals(cream.b, outCream.b)
        assertFalse("Light cream page must not invert black ink", PdfColorFilter.lightensBlack(f1.pageMatrix!!))

        // Page 2 switched to Dark -> inverts white paper onto dark paper while keeping images
        doc.pages[1].style = PageStyle(pageColor = dark)
        val f1Dark = UnifiedPageColor.effectivePdfFilterForPage(doc.pages[1], doc, null, lightVs)
        assertNotNull(f1Dark.pageMatrix)
        assertTrue("Dark paper must invert black ink to light", PdfColorFilter.lightensBlack(f1Dark.pageMatrix!!))
        assertTrue("Dark paper must preserve embedded images", f1Dark.stampImages)
        val outDark = PdfColorFilter.apply(f1Dark.pageMatrix!!, white)
        assertEquals(dark.r, outDark.r)
        assertEquals(dark.g, outDark.g)
        assertEquals(dark.b, outDark.b)
    }

    @Test
    fun explicitManualPdfFilterOverridesTakePriorityOverPageColor() {
        val doc = Document.blankPixels(1, 1000.0, 1400.0)
        doc.style = PageStyle(pageColor = Rgba(255, 255, 255, 255))
        val overrides = ViewOverrides(sepia = 80)
        val resolved = overrides.resolve(ViewSettings.factory(dark = false))
        val filter = UnifiedPageColor.effectivePdfFilterForPage(doc.pages[0], doc, Rgba(255, 255, 255, 255), resolved, overrides)
        assertNotNull("Manual sepia override must still apply", filter.pageMatrix)
    }

    @Test
    fun unfollowingDarkThemeDefaultsToPureWhitePaper() {
        val picked = UnifiedPageColor.defaultUnfollowedPaper(Rgba(22, 22, 22, 255), SwatchRole.PAPER.defaults)
        assertEquals(UnifiedPageColor.WHITE, picked)
    }
}
